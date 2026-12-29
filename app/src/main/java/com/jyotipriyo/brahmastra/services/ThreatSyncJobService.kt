package com.jyotipriyo.brahmastra.services

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context

class ThreatSyncJobService : JobService() {

    companion object {
        private const val JOB_ID = 7001
        private const val ONE_DAY_MS = 24L * 60L * 60L * 1000L

        fun scheduleDailySync(context: Context) {
            try {
                val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
                if (scheduler.getPendingJob(JOB_ID) != null) return

                val component = ComponentName(context, ThreatSyncJobService::class.java)
                val job = JobInfo.Builder(JOB_ID, component)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(ONE_DAY_MS)
                    .setPersisted(true)
                    .build()
                scheduler.schedule(job)
            } catch (_: Exception) {}
        }
    }

    override fun onStartJob(params: JobParameters?): Boolean {
        Thread {
            val res = ThreatIntelManager.syncRulesOnline(applicationContext)
            jobFinished(params, res.isFailure)
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean = true
}
