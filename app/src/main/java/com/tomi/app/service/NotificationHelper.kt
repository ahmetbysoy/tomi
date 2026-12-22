package com.tomi.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.tomi.app.R
import com.tomi.app.ui.MainActivity

/** Notification helper using distinct IDs so held privacy alerts are never overwritten. */
object NotificationHelper {
    const val CHANNEL_MONITOR = "tomi_monitor"
    const val CHANNEL_CAPTURE = "tomi_capture"

    const val NOTIF_ID_MONITOR = 2001
    const val NOTIF_ID_SAVED = 2002
    private const val NOTIF_ID_HELD_BASE = 2100

    fun createChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val monitor = NotificationChannel(
            CHANNEL_MONITOR,
            context.getString(R.string.channel_monitor_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.channel_monitor_desc)
            setShowBadge(false)
        }
        val capture = NotificationChannel(
            CHANNEL_CAPTURE,
            context.getString(R.string.channel_capture_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.channel_capture_desc)
        }
        manager.createNotificationChannel(monitor)
        manager.createNotificationChannel(capture)
    }

    fun buildMonitorNotification(context: Context): Notification {
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            context,
            1,
            Intent(context, TomiMonitorService::class.java).setAction(TomiMonitorService.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_stat_tomi)
            .setContentTitle(context.getString(R.string.notif_monitor_title))
            .setContentText(context.getString(R.string.notif_monitor_text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp)
            .addAction(0, context.getString(R.string.notif_action_stop), stopIntent)
            .build()
    }

    fun showSaved(context: Context) {
        if (!canPostNotifications(context)) return
        val notification = NotificationCompat.Builder(context, CHANNEL_CAPTURE)
            .setSmallIcon(R.drawable.ic_stat_tomi)
            .setContentTitle(context.getString(R.string.notif_saved_title))
            .setContentText(context.getString(R.string.notif_saved_text))
            .setAutoCancel(true)
            .build()
        notifySafe(context, NOTIF_ID_SAVED, notification)
    }

    fun showHeldWarning(context: Context, pending: PendingItem, kindLabel: String) {
        if (!canPostNotifications(context)) return
        val notifId = NOTIF_ID_HELD_BASE + (pending.id.hashCode() and 0x3FF)

        val savePending = PendingIntent.getBroadcast(
            context,
            notifId * 2,
            Intent(context, CaptureActionReceiver::class.java)
                .setAction(CaptureActionReceiver.ACTION_SAVE)
                .putExtra(CaptureActionReceiver.EXTRA_PENDING_ID, pending.id)
                .putExtra(CaptureActionReceiver.EXTRA_NOTIF_ID, notifId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val skipPending = PendingIntent.getBroadcast(
            context,
            notifId * 2 + 1,
            Intent(context, CaptureActionReceiver::class.java)
                .setAction(CaptureActionReceiver.ACTION_SKIP)
                .putExtra(CaptureActionReceiver.EXTRA_PENDING_ID, pending.id)
                .putExtra(CaptureActionReceiver.EXTRA_NOTIF_ID, notifId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_CAPTURE)
            .setSmallIcon(R.drawable.ic_stat_tomi)
            .setContentTitle(context.getString(R.string.notif_privacy_title))
            .setContentText(context.getString(R.string.notif_privacy_body, kindLabel))
            .setAutoCancel(true)
            .addAction(0, context.getString(R.string.notif_action_save), savePending)
            .addAction(0, context.getString(R.string.notif_action_skip), skipPending)
            .build()
        notifySafe(context, notifId, notification)
    }

    fun cancel(context: Context, notifId: Int) {
        NotificationManagerCompat.from(context).cancel(notifId)
    }

    fun canPostNotifications(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }

    private fun notifySafe(context: Context, id: Int, notification: Notification) {
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // Permission revoked mid-flight.
        }
    }
}
