package com.transformer.anyformat.music

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.transformer.anyformat.R
import com.transformer.anyformat.core.App
import com.transformer.anyformat.ui.Library
import com.transformer.anyformat.ui.MainActivity
import com.transformer.anyformat.ui.Permissions
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** How the phone says that there are new songs, and how the app gets to look for them while it's closed. */
internal object News {
    /** Asks whether it may tell. */
    fun ask(then: (Boolean) -> Unit) { if (Build.VERSION.SDK_INT < 33) then(true) else Permissions.ask(Manifest.permission.POST_NOTIFICATIONS) { yes -> then(yes) } }

    fun show(title: String, text: String) {
        val manager = App.context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("news", "New songs", NotificationManager.IMPORTANCE_DEFAULT))
        val way = Intent(Intent.ACTION_VIEW, Uri.parse("transformer:show:fresh"), App.context, MainActivity::class.java)
        manager.notify(8, NotificationCompat.Builder(App.context, "news").setSmallIcon(R.drawable.mark).setContentTitle(title).setContentText(text.replace("\n", ", ")).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true).setCategory(NotificationCompat.CATEGORY_RECOMMENDATION).setContentIntent(PendingIntent.getActivity(App.context, 8, way, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build())
    }

    fun plan() {
        val wish = PeriodicWorkRequestBuilder<FreshWorker>(6, TimeUnit.HOURS).setInitialDelay(5, TimeUnit.HOURS).setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED)).build()
        WorkManager.getInstance(App.context).enqueueUniquePeriodicWork("fresh", ExistingPeriodicWorkPolicy.KEEP, wish)
    }
}

class FreshWorker(context: Context, settings: WorkerParameters) : CoroutineWorker(context, settings) {
    override suspend fun doWork(): Result = withContext(Dispatchers.Main) {
        Fresh.wake()
        // Lists that are kept on the phone fetch their new songs, which only goes on while somebody works. Android gives ten minutes.
        if (Offline.lists.isNotEmpty()) withTimeoutOrNull(8 * 60_000L) { delay(3000); while (Library.jobs.isNotEmpty()) delay(1000) }
        Result.success()
    }
}
