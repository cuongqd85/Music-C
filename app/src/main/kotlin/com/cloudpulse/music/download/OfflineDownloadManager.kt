package com.cloudpulse.music.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.cloudpulse.music.data.local.TrackDao
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.model.CloudProviderType
import com.cloudpulse.music.domain.model.DownloadState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class OfflineCacheStats(
  val fileCount: Int = 0,
  val totalBytes: Long = 0L
)

/**
 * Pure-Kotlin snapshot of offline download progress for a track collection (e.g. an Album).
 */
data class AlbumDownloadSummary(
  val cloudTrackCount: Int = 0,
  val downloadedCount: Int = 0,
  val inProgressCount: Int = 0,
  val remainingCount: Int = 0
) {
  val hasCloudTracks: Boolean get() = cloudTrackCount > 0
  val isDownloading: Boolean get() = inProgressCount > 0
  val hasDownloadedFiles: Boolean get() = downloadedCount > 0
  val isFullyDownloaded: Boolean get() = cloudTrackCount > 0 && downloadedCount == cloudTrackCount

  companion object {
    fun fromTracks(tracks: List<TrackEntity>): AlbumDownloadSummary {
      val cloud = tracks.filter { it.provider != CloudProviderType.LOCAL.dbValue }
      if (cloud.isEmpty()) return AlbumDownloadSummary()
      var downloaded = 0
      var inProgress = 0
      var remaining = 0
      for (t in cloud) {
        when (t.downloadState) {
          DownloadState.DOWNLOADED.name -> downloaded++
          DownloadState.QUEUED.name, DownloadState.DOWNLOADING.name -> inProgress++
          else -> remaining++
        }
      }
      return AlbumDownloadSummary(
        cloudTrackCount = cloud.size,
        downloadedCount = downloaded,
        inProgressCount = inProgress,
        remainingCount = remaining
      )
    }
  }
}

/**
 * Coordinates WorkManager offline downloads for individual tracks and whole albums,
 * and manages local cache inspection & cleanup in `filesDir/offline/`.
 */
class OfflineDownloadManager(
  private val appContext: Context,
  private val trackDao: TrackDao
) {
  private val workManager: WorkManager by lazy { WorkManager.getInstance(appContext) }

  fun observeOfflineCachedCount(): Flow<Int> = trackDao.observeOfflineCachedCount()

  /**
   * Enqueues a single non-local track for offline download.
   * Returns `true` if queued, or `false` if already available locally/offline.
   */
  suspend fun enqueueTrackDownload(track: TrackEntity): Boolean = withContext(Dispatchers.IO) {
    if (!isDownloadableTrack(track)) return@withContext false

    trackDao.updateDownloadState(track.id, DownloadState.QUEUED.name)

    val constraints = Constraints.Builder()
      .setRequiredNetworkType(NetworkType.CONNECTED)
      .build()

    val input = Data.Builder()
      .putString(OfflineDownloadWorker.KEY_TRACK_ID, track.id)
      .build()

    val request = OneTimeWorkRequestBuilder<OfflineDownloadWorker>()
      .setConstraints(constraints)
      .setInputData(input)
      .addTag(TAG_OFFLINE_DOWNLOAD)
      .addTag(trackWorkTag(track.id))
      .build()

    workManager.enqueueUniqueWork(
      uniqueWorkName(track.id),
      ExistingWorkPolicy.REPLACE,
      request
    )
    true
  }

  /**
   * Enqueues all eligible tracks in an album for offline download.
   * Returns the number of tracks newly queued.
   */
  suspend fun enqueueAlbumDownload(tracks: List<TrackEntity>): Int = withContext(Dispatchers.IO) {
    var queued = 0
    for (track in tracks) {
      if (enqueueTrackDownload(track)) {
        queued++
      }
    }
    queued
  }

  /**
   * Stops/cancels all queued or active offline downloads in [tracks] while keeping
   * any tracks that already finished downloading untouched.
   */
  suspend fun cancelAlbumDownload(tracks: List<TrackEntity>): Int = withContext(Dispatchers.IO) {
    var cancelled = 0
    val dir = offlineDirectory(appContext)
    for (track in tracks) {
      if (track.provider == CloudProviderType.LOCAL.dbValue) continue
      if (
        track.downloadState == DownloadState.QUEUED.name ||
        track.downloadState == DownloadState.DOWNLOADING.name
      ) {
        workManager.cancelUniqueWork(uniqueWorkName(track.id))
        dir.listFiles { file -> file.name.startsWith("${track.id}.") && file.name.endsWith(".part") }
          ?.forEach { runCatching { it.delete() } }
        trackDao.updateDownloadState(track.id, DownloadState.NOT_DOWNLOADED.name)
        cancelled++
      }
    }
    cancelled
  }

  /**
   * Cancels any active downloads and deletes all downloaded offline files for [tracks].
   * Returns the number of tracks whose offline files/tasks were cleared.
   */
  suspend fun removeOfflineAlbum(tracks: List<TrackEntity>): Int = withContext(Dispatchers.IO) {
    var removed = 0
    for (track in tracks) {
      if (track.provider == CloudProviderType.LOCAL.dbValue) continue
      val hadOffline = track.downloadState != DownloadState.NOT_DOWNLOADED.name ||
        !track.localFilePath.isNullOrBlank()
      if (hadOffline) {
        removeOfflineTrack(track)
        removed++
      }
    }
    removed
  }

  /**
   * Cancels any active download work for [track], deletes its local cached file,
   * and resets Room DB state back to [DownloadState.NOT_DOWNLOADED].
   */
  suspend fun removeOfflineTrack(track: TrackEntity) = withContext(Dispatchers.IO) {
    if (track.provider == CloudProviderType.LOCAL.dbValue) return@withContext
    workManager.cancelUniqueWork(uniqueWorkName(track.id))
    track.localFilePath?.let { path ->
      runCatching { File(path).delete() }
    }
    offlineDirectory(appContext)
      .listFiles { file -> file.name.startsWith("${track.id}.") }
      ?.forEach { runCatching { it.delete() } }
    trackDao.clearOfflineFile(track.id)
  }

  suspend fun calculateCacheStats(): OfflineCacheStats = withContext(Dispatchers.IO) {
    val dir = offlineDirectory(appContext)
    if (!dir.exists() || !dir.isDirectory) {
      return@withContext OfflineCacheStats()
    }
    val files = dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }.orEmpty()
    OfflineCacheStats(
      fileCount = files.size,
      totalBytes = files.sumOf { it.length().coerceAtLeast(0L) }
    )
  }

  /**
   * Cancels all pending offline downloads, deletes all cached audio files,
   * and resets cloud tracks in Room DB back to [DownloadState.NOT_DOWNLOADED].
   */
  suspend fun clearAllOfflineCache(): Int = withContext(Dispatchers.IO) {
    workManager.cancelAllWorkByTag(TAG_OFFLINE_DOWNLOAD)
    val dir = offlineDirectory(appContext)
    var removedCount = 0
    if (dir.exists() && dir.isDirectory) {
      dir.listFiles()?.forEach { file ->
        if (file.isFile && file.delete()) {
          if (!file.name.endsWith(".part")) removedCount++
        }
      }
    }
    trackDao.clearAllOfflineFiles()
    removedCount
  }

  private fun isDownloadableTrack(track: TrackEntity): Boolean {
    if (track.provider == CloudProviderType.LOCAL.dbValue) return false
    val existingPath = track.localFilePath
    if (
      track.downloadState == DownloadState.DOWNLOADED.name &&
      !existingPath.isNullOrBlank() &&
      File(existingPath).exists() &&
      File(existingPath).length() > 0L
    ) {
      return false
    }
    return true
  }

  companion object {
    const val TAG_OFFLINE_DOWNLOAD = "cloudpulse_offline_download"

    fun offlineDirectory(context: Context): File =
      File(context.applicationContext.filesDir, "offline")

    fun uniqueWorkName(trackId: String): String = "offline_download_$trackId"
    fun trackWorkTag(trackId: String): String = "offline_track_$trackId"

    fun formatBytes(bytes: Long): String {
      val safe = bytes.coerceAtLeast(0L)
      return when {
        safe < 1024L -> "$safe B"
        safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
        safe < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
        else -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
      }
    }
  }
}
