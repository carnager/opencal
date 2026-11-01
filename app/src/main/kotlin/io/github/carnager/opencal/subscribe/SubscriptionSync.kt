package io.github.carnager.opencal.subscribe

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import io.github.carnager.opencal.widget.Widgets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Refreshes every subscription a few times a day, whenever there is a network. */
class SubscriptionSyncJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        running = scope.launch {
            val results = runCatching { Subscriptions(applicationContext).syncAll() }.getOrDefault(emptyList())
            if (results.any { it is SyncResult.Updated }) Widgets.updateAll(applicationContext)
            jobFinished(params, results.any { it is SyncResult.Failed })
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }

    companion object {
        private const val JOB_ID = 4712
        private const val INTERVAL_MS = 6 * 60 * 60 * 1000L

        /** Schedules the periodic refresh while there are subscriptions, and drops it when there are none. */
        fun schedule(context: Context, any: Boolean) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (!any) {
                scheduler.cancel(JOB_ID)
                return
            }
            if (scheduler.getPendingJob(JOB_ID) != null) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, SubscriptionSyncJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(INTERVAL_MS, INTERVAL_MS / 4)
                .setPersisted(true)
                .build()
            runCatching { scheduler.schedule(job) }
        }
    }
}
