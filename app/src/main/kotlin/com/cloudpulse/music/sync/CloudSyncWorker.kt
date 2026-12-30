package com.cloudpulse.music.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.cloudpulse.music.CloudPulseApplication

/**
 * Periodic WorkManager worker that silently synchronizes CloudPulse library metadata,
 * playlists, and custom EQ presets with Supabase whenever the user is signed in and online.
 */
class CloudSyncWorker(
  appContext: Context,
  workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

  override suspend fun doWork(): Result {
    val app = applicationContext as? CloudPulseApplication ?: return Result.failure()
    val syncManager = app.appContainer.cloudSyncManager
    if (!syncManager.state.value.isSignedIn) {
      return Result.success()
    }
    return syncManager.syncNow().fold(
      onSuccess = { summary ->
        if (summary.unscannedSourcesCount > 0) {
          runCatching {
            val pendingSources = syncManager.findUnscannedSyncedSources()
            if (pendingSources.isNotEmpty()) {
              val (scannedCount, _) = app.appContainer.libraryRepository.materializeUnscannedSyncedSources(
                sources = pendingSources,
                googleDriveProvider = app.appContainer.googleDriveProvider,
                multiHostCloudProvider = app.appContainer.multiHostCloudProvider,
                megaPublicProvider = app.appContainer.megaPublicProvider,
                youTubeProvider = app.appContainer.youTubeProvider
              )
              if (scannedCount > 0) {
                syncManager.pushLightweightTracksIndexIfSignedIn()
              }
            }
          }
        }
        Result.success()
      },
      onFailure = { if (runAttemptCount < 2) Result.retry() else Result.failure() }
    )
  }
}
