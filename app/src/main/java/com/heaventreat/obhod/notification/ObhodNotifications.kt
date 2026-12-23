package com.heaventreat.obhod.notification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.heaventreat.obhod.R
import com.heaventreat.obhod.ui.MainActivity
import com.heaventreat.obhod.vpn.VpnPreferences

// foreground notif
// FIXME: when open its bugs with on/off state
object ObhodNotifications {
    private const val LEGACY_TELEGRAM_NOTIFICATION_ID = 41
    const val CHANNEL_ID = "obhod_status"
    const val ENGINE_CHANNEL_ID = "obhod_engine"
    const val NOTIFICATION_ID = 42
    const val ENGINE_NOTIFICATION_ID = 43

    private object Text {
        const val CHANNEL_NAME = "Обход"
        const val TITLE = "Обход работает"
        const val SUBTITLE = "Просто фоновое уведомление :D"
    }

    fun createChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            Text.CHANNEL_NAME,
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)
        manager.createNotificationChannel(
            NotificationChannel(
                ENGINE_CHANNEL_ID,
                Text.CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW
            )
        )
        manager.cancel(LEGACY_TELEGRAM_NOTIFICATION_ID)
    }

    fun markStarting(context: Context) {
        VpnPreferences.get(context)
            .edit()
            .putBoolean(VpnPreferences.STARTING, true)
            .apply()
        ObhodTileService.requestUpdate(context)
    }

    private fun build(context: Context, channelId: String) =
        NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle(Text.TITLE)
            .setContentText(Text.SUBTITLE)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    context,
                    0,
                    Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()

    fun build(context: Context) = build(context, CHANNEL_ID)

    fun buildEngine(context: Context) = build(context, ENGINE_CHANNEL_ID)

    fun refreshEngine(context: Context, active: Boolean) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (active) manager.notify(ENGINE_NOTIFICATION_ID, buildEngine(context))
        else manager.cancel(ENGINE_NOTIFICATION_ID)
    }

    fun refresh(context: Context) {
        val vpnPrefs = VpnPreferences.get(context)
        val hasActiveService = vpnPrefs.getBoolean(VpnPreferences.RUNNING, false) ||
                vpnPrefs.getBoolean(VpnPreferences.STARTING, false)
        val manager = context.getSystemService(NotificationManager::class.java)
        if (hasActiveService) manager.notify(NOTIFICATION_ID, build(context))
        else manager.cancel(NOTIFICATION_ID)
        ObhodTileService.requestUpdate(context)
    }
}
