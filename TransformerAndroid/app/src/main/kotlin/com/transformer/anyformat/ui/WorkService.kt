package com.transformer.anyformat.ui

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.transformer.anyformat.R
import com.transformer.anyformat.core.App
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps the app going while files are converted or downloaded, and shows how far they are. */
class WorkService : Service() {
    private var showing: Job? = null
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) Library.cancelEverything()
        try { ServiceCompat.startForeground(this, ID, picture(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) } catch (_: Exception) { stopSelf(); return START_NOT_STICKY }
        if (showing == null) showing = App.scope.launch {
            val manager = getSystemService(NotificationManager::class.java)
            while (Library.jobs.isNotEmpty()) { manager.notify(ID, picture()); delay(700) }
            ServiceCompat.stopForeground(this@WorkService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            showing = null
            stopSelf()
        }
        return START_NOT_STICKY
    }
    override fun onTimeout(startId: Int, type: Int) { stopSelf() }  // Android allows six hours a day
    override fun onDestroy() { showing?.cancel(); super.onDestroy() }

    private fun picture(): Notification {
        val jobs = Library.active
        val job = jobs.firstOrNull()
        return NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.mark).setContentTitle(if (job?.isPrivate == true) "Working on a private file" else job?.title ?: "Working").setContentText(job?.detail?.ifEmpty { null } ?: if (Library.jobs.size > 1) "${Library.jobs.size - 1} more waiting" else null)
            .setProgress(1000, ((job?.progress ?: 0.0) * 1000).toInt(), (job?.progress ?: 0.0) <= 0).setOngoing(true).setSilent(true).setOnlyAlertOnce(true).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .addAction(0, "Stop", PendingIntent.getService(this, 1, Intent(this, WorkService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)).build()
    }

    companion object {
        private const val CHANNEL = "work"
        private const val STOP = "stop"
        private const val ID = 7
        fun start() {
            val manager = App.context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads and conversions", NotificationManager.IMPORTANCE_LOW))
            // Not allowed when the app is in the background already: then it works for as long as the system lets it.
            runCatching { ContextCompat.startForegroundService(App.context, Intent(App.context, WorkService::class.java)) }
        }
    }
}
