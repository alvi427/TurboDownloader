package com.alvi.turbodl

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import kotlinx.coroutines.*

class DlService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(i: Intent?): IBinder? = null

    private fun notif(n: Int, speed: Long): Notification =
        Notification.Builder(this, "dl")
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle("Turbo Downloader")
            .setContentText("$n running  •  ${fmt(speed)}/s")
            .setOngoing(true)
            .build()

    override fun onStartCommand(i: Intent?, f: Int, s: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("dl", "Downloads", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, notif(0, 0))
        scope.coroutineContext.cancelChildren()
        scope.launch {
            DM.items.collect { l ->
                val r = l.filter { it.state == "RUNNING" }
                if (r.isEmpty()) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                } else nm.notify(1, notif(r.size, r.sumOf { it.speed }))
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
