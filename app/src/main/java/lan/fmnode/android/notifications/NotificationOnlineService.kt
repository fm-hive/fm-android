package lan.fmnode.android.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import lan.fmnode.android.R

/** "Online" mode: a foreground service polls the node while it is running. */
class NotificationOnlineService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: Job? = null
    private val channelId = "fm_online"

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(channelId) == null) {
            manager.createNotificationChannel(
                NotificationChannel(channelId, getString(R.string.notification_online_channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notification: Notification = Notification.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_stat_fm)
            .setContentTitle(getString(R.string.notification_online_title))
            .setContentText(getString(R.string.notification_online_text))
            .setOngoing(true)
            .build()
        startForeground(7001, notification)
        loop = scope.launch {
            while (isActive) {
                runCatching { NotificationSync.run(this@NotificationOnlineService, onlineOnly = true) }
                val seconds = getSharedPreferences("fm_notifications", MODE_PRIVATE)
                    .getInt("online_poll_seconds", 60)
                    .coerceAtLeast(10)
                delay(seconds * 1000L)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        loop?.cancel()
        scope.coroutineContext[Job]?.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
