package com.pomodorotimer.app.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.pomodorotimer.app.PomodoroApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Drain pending writes even after the launcher activity has been closed. */
class WorkspaceSyncWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.Main.immediate) {
        val store = WorkspaceStore(applicationContext)
        if (store.activeAccount() == null || store.loadActive()?.pending != true) return@withContext Result.success()
        val controller = (applicationContext as PomodoroApp).workspace
        controller.switchWorkspace()
        controller.refresh()
        controller.syncCloud()
        if (store.loadActive()?.pending == true) Result.retry() else Result.success()
    }

    companion object {
        fun enqueue(context: Context) {
            if (WorkspaceStore(context).activeAccount() == null) return
            val request = OneTimeWorkRequestBuilder<WorkspaceSyncWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("workspace-sync", ExistingWorkPolicy.KEEP, request)
        }
    }
}
