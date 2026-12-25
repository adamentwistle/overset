package app.overset

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import overset.core.Proof

/** Once a day, looks for updated apps, so that two updates in a week give two proofs. */
class NightShift : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = scope.launch {
            val news = shop.read()
            if (shop.tellMe && news.isNotEmpty()) tell(news)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    override fun onDestroy() = scope.cancel()

    private fun tell(news: List<Proof>) {
        val manager = getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.updates), NotificationManager.IMPORTANCE_LOW))
        val first = news.maxBy { it.revision.size }
        val title = if (news.size == 1) getString(R.string.notice_one, first.label)
        else resources.getQuantityString(R.plurals.notice_many, news.size - 1, first.label, news.size - 1)
        val line = (first.revision.added.map { it.text } + first.revision.changed.map { it.after }).firstOrNull()?.shown()
            ?: getString(R.string.spoken_cut, first.revision.removed.first().text.shown())
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).setAction(MainActivity.UPDATES), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        manager.notify(
            1,
            android.app.Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notice).setContentTitle(title)
                .setContentText(line).setStyle(android.app.Notification.BigTextStyle().bigText(line)).setContentIntent(open).setAutoCancel(true).build(),
        )
    }

    companion object {
        private const val CHANNEL = "updates"
        private const val JOB = 1

        fun schedule(context: Context) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            if (jobs.getPendingJob(JOB) != null) return
            jobs.schedule(
                JobInfo.Builder(JOB, ComponentName(context, NightShift::class.java))
                    .setPeriodic(TimeUnit.DAYS.toMillis(1)).setRequiresBatteryNotLow(true).build(),
            )
        }
    }
}
