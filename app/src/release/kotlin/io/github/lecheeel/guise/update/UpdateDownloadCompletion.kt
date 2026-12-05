package io.github.lecheeel.guise.update

import android.app.DownloadManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.app.job.JobWorkItem
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext

internal class UpdateDownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
        if (id <= 0) return
        val job = JobInfo.Builder(10247, ComponentName(context, UpdateDownloadJob::class.java)).setOverrideDeadline(0).build()
        val work = Intent().putExtra(DownloadManager.EXTRA_DOWNLOAD_ID, id)
        val result = context.getSystemService(JobScheduler::class.java).enqueue(job, JobWorkItem(work))
        if (result != JobScheduler.RESULT_SUCCESS) Log.w("GuiseUpdate", "Could not queue download completion")
    }
}

internal class UpdateDownloadJob : JobService() {
    private var worker: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        worker = CoroutineScope(Dispatchers.Main).launch {
            val downloads = GlobalContext.get().get<UpdateDownloads>()
            while (true) {
                val work = params.dequeueWork() ?: break
                try {
                    downloads.completed(work.intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L))
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w("GuiseUpdate", "Could not process download completion", error)
                }
                params.completeWork(work)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        worker?.cancel()
        worker = null
        return true
    }
}
