package com.example.utils

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R

object JicNotifications {
    const val CHANNEL_VPN = "jic_vpn_channel"
    const val CHANNEL_GATEWAY = "jic_gateway_channel"
    const val CHANNEL_REQUESTS = "jic_requests_channel"

    const val NOTIF_ID_VPN = 4101
    const val NOTIF_ID_GATEWAY = 4102
    const val NOTIF_ID_REQUEST = 4103

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val vpn = NotificationChannel(
                CHANNEL_VPN,
                context.getString(R.string.notif_channel_vpn),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.notif_channel_vpn_desc)
            }
            val gateway = NotificationChannel(
                CHANNEL_GATEWAY,
                context.getString(R.string.notif_channel_gateway),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.notif_channel_gateway_desc)
            }
            val requests = NotificationChannel(
                CHANNEL_REQUESTS,
                context.getString(R.string.notif_channel_requests),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.notif_channel_requests_desc)
            }
            nm.createNotificationChannels(listOf(vpn, gateway, requests))
        }
    }

    private fun mainIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun buildVpnNotification(
        context: Context,
        title: String,
        subtitle: String,
        disconnectIntent: PendingIntent
    ): Notification {
        ensureChannels(context)
        return NotificationCompat.Builder(context, CHANNEL_VPN)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(mainIntent(context))
            .addAction(0, context.getString(R.string.action_disconnect), disconnectIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    fun buildGatewayNotification(
        context: Context,
        title: String,
        subtitle: String,
        stopIntent: PendingIntent
    ): Notification {
        ensureChannels(context)
        return NotificationCompat.Builder(context, CHANNEL_GATEWAY)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(mainIntent(context))
            .addAction(0, context.getString(R.string.action_stop_sharing), stopIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    fun postIncomingRequestNotification(context: Context, deviceName: String, deviceCode: String) {
        ensureChannels(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notif = NotificationCompat.Builder(context, CHANNEL_REQUESTS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Incoming JIC request")
            .setContentText("$deviceName ($deviceCode) wants to use your internet")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(mainIntent(context))
            .build()
        runCatching { nm.notify(NOTIF_ID_REQUEST, notif) }
    }
}
