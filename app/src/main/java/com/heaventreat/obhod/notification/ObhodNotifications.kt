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

object ObhodNotifications {
    private const val LEGACY_TELEGRAM_NOTIFICATION_ID = 41
    private const val LEGACY_ENGINE_NOTIFICATION_ID = 43
    const val CHANNEL_ID = "obhod_status"
    const val NOTIFICATION_ID = 42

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
        manager.cancel(LEGACY_TELEGRAM_NOTIFICATION_ID)
        manager.cancel(LEGACY_ENGINE_NOTIFICATION_ID)
    }

    fun markStarting(context: Context) {
        VpnPreferences.get(context)
            .edit()
            .putBoolean(VpnPreferences.STARTING, true)
            .apply()
        ObhodTileService.requestUpdate(context)
    }

    fun build(context: Context) =
        NotificationCompat.Builder(context, CHANNEL_ID)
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
