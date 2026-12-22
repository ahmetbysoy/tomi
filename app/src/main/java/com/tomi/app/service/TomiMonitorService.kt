package com.tomi.app.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.tomi.app.TomiApplication

class TomiMonitorService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            (application as TomiApplication).preferences.monitoringEnabled = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = NotificationHelper.buildMonitorNotification(this)
        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NotificationHelper.NOTIF_ID_MONITOR, notification, fgsType)
        (application as TomiApplication).preferences.monitoringEnabled = true
        return START_STICKY
    }

    companion object {
        const val ACTION_START = "com.tomi.app.action.START_MONITOR"
        const val ACTION_STOP = "com.tomi.app.action.STOP_MONITOR"

        fun start(context: Context) {
            val intent = Intent(context, TomiMonitorService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        /** Uses stopService() safely (never calls startService(ACTION_STOP) from background). */
        fun stop(context: Context) {
            (context.applicationContext as TomiApplication).preferences.monitoringEnabled = false
            context.stopService(Intent(context, TomiMonitorService::class.java))
        }
    }
}
