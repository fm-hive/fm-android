package lan.fmnode.android.notifications

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat

/** Schedules the local background checks and the optional online service. */
object NotificationScheduler {
    private const val JOB_ID = 9001

    fun ensurePeriodic(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (scheduler.getPendingJob(JOB_ID) != null) return
        val info = JobInfo.Builder(JOB_ID, ComponentName(context, NotificationJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(15 * 60_000L)
            .build()
        runCatching { scheduler.schedule(info) }
    }

    fun setOnline(context: Context, enabled: Boolean, pollSeconds: Int) {
        context.getSharedPreferences("fm_notifications", Context.MODE_PRIVATE)
            .edit().putInt("online_poll_seconds", pollSeconds.coerceAtLeast(10)).apply()
        val intent = Intent(context, NotificationOnlineService::class.java)
        if (enabled) {
            if (Build.VERSION.SDK_INT >= 26) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
        } else {
            context.stopService(intent)
        }
    }
}
