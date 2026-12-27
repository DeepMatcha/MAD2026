package org.deepmatcha.mad.backend

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import org.deepmatcha.mad.backend.school.awaitSchoolSync

private const val SYNTHETIC_SYNC_JOB_ID = 0x4D414401 // Also identifies existing openSynthetic registrations.
private const val CANVAS_SYNC_JOB_ID = 0x4D414402

internal fun scheduleSyntheticSchoolSync(context: Context, intervalMinutes: Int) =
    scheduleSchoolSync(context, SYNTHETIC_SYNC_JOB_ID, intervalMinutes)

internal fun updateCanvasSchoolSync(context: Context, intervalMinutes: Int?) {
    if (intervalMinutes == null) context.getSystemService(JobScheduler::class.java).cancel(CANVAS_SYNC_JOB_ID)
    else scheduleSchoolSync(context, CANVAS_SYNC_JOB_ID, intervalMinutes)
}

private fun scheduleSchoolSync(context: Context, jobId: Int, intervalMinutes: Int) {
    val scheduler = context.getSystemService(JobScheduler::class.java)
    val interval = TimeUnit.MINUTES.toMillis(intervalMinutes.toLong())
    val service = ComponentName(context, SchoolSyncJobService::class.java)
    val current = scheduler.getPendingJob(jobId)
    if (current?.service == service && current.isPeriodic && current.intervalMillis == interval) return

    val job = JobInfo.Builder(jobId, service)
        .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
        .setPersisted(true)
        .setPeriodic(interval, JobInfo.getMinFlexMillis())
        .build()
    check(scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS) { "Could not schedule school sync" }
}

/** Android dispatches the periodic run in the app process, including after a process restart. */
internal class SchoolSyncJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val runs = mutableMapOf<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val session = when (params.jobId) {
            CANVAS_SYNC_JOB_ID -> (application as? CanvasAccountSessionOwner)?.accountSession ?: return false
            SYNTHETIC_SYNC_JOB_ID -> null
            else -> return false
        }
        runs.remove(params.jobId)?.cancel()
        runs[params.jobId] = scope.launch {
            val run = coroutineContext.job
            try {
                if (session != null) session.runScheduledSync()
                else SyntheticSchoolRuntime.get(applicationContext).sync.awaitSchoolSync()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                // Keep the periodic registration after a local I/O failure.
            } catch (_: IllegalStateException) {
                // An unsuccessful opening can be retried at the next scheduled run.
            } finally {
                if (runs[params.jobId] === run) {
                    runs.remove(params.jobId)
                    jobFinished(params, false)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        runs.remove(params.jobId)?.cancel()
        return false
    }

    override fun onDestroy() {
        runs.clear()
        scope.cancel()
        super.onDestroy()
    }
}
