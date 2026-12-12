package com.example.scanner

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import com.example.data.firebase.GodmodeRepository
import com.example.data.market.MarketDataService
import com.example.data.market.ProviderSecretsStore
import com.example.model.ScanType
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MarketScannerJobService : JobService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters?): Boolean {
        val currentUser = Firebase.auth.currentUser
        if (currentUser == null) {
            Log.d("ScannerJob", "Skipping scheduled scan: user not authenticated.")
            return false
        }

        serviceScope.launch {
            try {
                val secrets = ProviderSecretsStore(applicationContext)
                val repo = GodmodeRepository(applicationContext)
                val marketData = MarketDataService(secrets)
                val runner = MarketScannerRunner(applicationContext, repo, marketData, secrets)
                runner.runFullScan(
                    userId = currentUser.uid,
                    scanType = ScanType.SCHEDULED
                )
            } catch (e: Exception) {
                Log.e("ScannerJob", "Scheduled 30-min scan failed", e)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        serviceScope.cancel()
        return true
    }

    companion object {
        private const val JOB_ID = 3030

        fun schedulePeriodicScan(context: Context, intervalMinutes: Long = 30L) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            val component = ComponentName(context, MarketScannerJobService::class.java)
            val intervalMs = (intervalMinutes.coerceAtLeast(15L)) * 60_000L
            val info = JobInfo.Builder(JOB_ID, component)
                .setPeriodic(intervalMs)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(false)
                .build()
            scheduler.schedule(info)
        }

        fun cancelPeriodicScan(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            scheduler.cancel(JOB_ID)
        }
    }
}
