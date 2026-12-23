package com.heaventreat.obhod.notification

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.heaventreat.obhod.strategy.StrategyProfiles
import com.heaventreat.obhod.ui.QuickSettingsIntent
import com.heaventreat.obhod.vpn.service.ObhodVpnService
import com.heaventreat.obhod.vpn.VpnPreferences

// FIXME: tile isn't working properly and ISN'T dynamic
// how it needs to be
class ObhodTileService : TileService() {
    private var preferenceListenerRegistered = false
    private var stateReceiverRegistered = false
    private val preferenceListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == VpnPreferences.RUNNING ||
                key == VpnPreferences.STARTING ||
                key == VpnPreferences.PROFILE ||
                key == VpnPreferences.SELECTED_PROFILE
            ) {
                updateTileState()
            }
        }
    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateTileState()
        }
    }

    override fun onTileAdded() {
        super.onTileAdded()
        updateTileState()
    }

    override fun onStartListening() {
        super.onStartListening()
        if (!preferenceListenerRegistered) {
            VpnPreferences.get(this).registerOnSharedPreferenceChangeListener(preferenceListener)
            preferenceListenerRegistered = true
        }
        if (!stateReceiverRegistered) {
            ContextCompat.registerReceiver(
                this,
                stateReceiver,
                IntentFilter(ObhodVpnService.ACTION_STATE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            stateReceiverRegistered = true
        }
        updateTileState()
    }

    override fun onStopListening() {
        if (preferenceListenerRegistered) {
            VpnPreferences.get(this).unregisterOnSharedPreferenceChangeListener(preferenceListener)
            preferenceListenerRegistered = false
        }
        if (stateReceiverRegistered) {
            unregisterReceiver(stateReceiver)
            stateReceiverRegistered = false
        }
        super.onStopListening()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val prefs = VpnPreferences.get(this)
        val active = prefs.getBoolean(VpnPreferences.RUNNING, false) ||
                prefs.getBoolean(VpnPreferences.STARTING, false)
        if (active) {
            runCatching {
                ContextCompat.startForegroundService(
                    this,
                    Intent(this, ObhodVpnService::class.java)
                        .setAction(ObhodVpnService.ACTION_STOP)
                )
            }.onFailure { updateTileState() }
            return
        }
        val kernelMode = prefs.getString(
            VpnPreferences.SELECTED_PROFILE,
            StrategyProfiles.DEFAULT_ID
        ) == StrategyProfiles.ROOT_ID
        if (kernelMode) {
            ObhodNotifications.markStarting(this)
            val started = runCatching {
                ContextCompat.startForegroundService(
                    this,
                    Intent(this, ObhodVpnService::class.java)
                        .setAction(ObhodVpnService.ACTION_START)
                )
            }.isSuccess
            if (started) {
                updateTileState()
                return
            }
            prefs.edit().putBoolean(VpnPreferences.STARTING, false).apply()
        }
        val activityIntent = QuickSettingsIntent.createIntent(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    this,
                    0,
                    activityIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(activityIntent)
        }
        updateTileState()
    }

    // FIXME: yeah that's what i meant to fix 60 lines early
    private fun updateTileState() {
        val prefs = VpnPreferences.get(this)
        val running = prefs.getBoolean(VpnPreferences.RUNNING, false)
        val starting = prefs.getBoolean(VpnPreferences.STARTING, false)
        val active = running || starting
        val kernelMode = prefs.getString(
            VpnPreferences.SELECTED_PROFILE,
            StrategyProfiles.DEFAULT_ID
        ) == StrategyProfiles.ROOT_ID
        qsTile?.apply {
            state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = if (active) "Обход включён" else "Обход выключен"
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                subtitle = when {
                    starting -> "Запуск…"
                    running && kernelMode -> "nZAPRET (root)"
                    running -> "Включён"
                    kernelMode -> "nZAPRET: нужен root"
                    else -> "Нажмите, чтобы включить"
                }
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                contentDescription = when {
                    starting -> "Обход запускается. Нажмите, чтобы остановить."
                    running -> "Обход включён. Нажмите, чтобы выключить."
                    else -> "Обход выключен. Нажмите, чтобы включить."
                }
            }
            updateTile()
        }
    }

    companion object {
        fun requestUpdate(context: Context) {
            requestListeningState(
                context,
                ComponentName(context, ObhodTileService::class.java)
            )
        }
    }
}
