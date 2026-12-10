package com.cloudpulse.music.playback

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import com.cloudpulse.music.cloud.GoogleDriveConfig
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.model.CloudProviderType
import com.cloudpulse.music.domain.model.DownloadState
import com.cloudpulse.music.domain.model.RepeatMode
import java.io.File

object MediaItemMapper {
  private const val EXTRA_PROVIDER = "cloudpulse.provider"
  private const val EXTRA_DURATION_MS = "cloudpulse.duration_ms"
  private const val EXTRA_OFFLINE = "cloudpulse.offline"
  private const val EXTRA_ARTWORK_URL = "cloudpulse.artwork_url"
  private const val EXTRA_FILE_SIZE_BYTES = "cloudpulse.file_size_bytes"
  private const val EXTRA_MIME_TYPE = "cloudpulse.mime_type"
  private const val EXTRA_BITRATE_KBPS = "cloudpulse.bitrate_kbps"
  private const val EXTRA_SAMPLE_RATE_HZ = "cloudpulse.sample_rate_hz"

  fun resolvePlaybackUri(track: TrackEntity): String {
    val localPath = track.localFilePath
    if (!localPath.isNullOrBlank() && File(localPath).exists()) {
      return Uri.fromFile(File(localPath)).toString()
    }
    if (track.provider == CloudProviderType.GOOGLE_DRIVE.dbValue) {
      val remote = track.remoteFileId.trim()
      if (remote.startsWith("http://", ignoreCase = true) || remote.startsWith("https://", ignoreCase = true)) {
        return remote
      }
      val effectiveAccountId = track.cloudAccountId?.takeIf { it.isNotBlank() }
        ?: GoogleDriveConfig.AUTO_ACCOUNT_ID
      return GoogleDriveConfig.buildMediaUri(effectiveAccountId, remote)
    }
    return track.remoteFileId
  }

  fun toMediaItem(track: TrackEntity): MediaItem {
    val hasLocalCachedFile = !track.localFilePath.isNullOrBlank() && File(track.localFilePath).exists()
    val isOffline = track.provider == CloudProviderType.LOCAL.dbValue ||
      (track.downloadState == DownloadState.DOWNLOADED.name && hasLocalCachedFile)

    val extras = Bundle().apply {
      putString(EXTRA_PROVIDER, track.provider)
      putLong(EXTRA_DURATION_MS, track.durationMs)
      putBoolean(EXTRA_OFFLINE, isOffline)
      track.artworkUrl?.let { putString(EXTRA_ARTWORK_URL, it) }
      putLong(EXTRA_FILE_SIZE_BYTES, track.fileSizeBytes)
      track.mimeType?.let { putString(EXTRA_MIME_TYPE, it) }
      track.bitrateKbps?.let { putInt(EXTRA_BITRATE_KBPS, it) }
      track.sampleRateHz?.let { putInt(EXTRA_SAMPLE_RATE_HZ, it) }
    }

    val metadata = MediaMetadata.Builder()
      .setTitle(track.title)
      .setArtist(track.artist)
      .setAlbumTitle(track.album)
      .apply {
        track.artworkUrl?.takeIf { it.isNotBlank() }?.let { setArtworkUri(Uri.parse(it)) }
      }
      .setExtras(extras)
      .build()

    return MediaItem.Builder()
      .setMediaId(track.id)
      .setUri(resolvePlaybackUri(track))
      .setMediaMetadata(metadata)
      .build()
  }

  fun toQueueTrackItem(item: MediaItem): QueueTrackItem {
    val meta = item.mediaMetadata
    val extras = meta.extras
    return QueueTrackItem(
      trackId = item.mediaId,
      title = meta.title?.toString().orEmpty().ifBlank { "Không rõ tên bài" },
      artist = meta.artist?.toString().orEmpty().ifBlank { "Nghệ sĩ chưa rõ" },
      album = meta.albumTitle?.toString().orEmpty().ifBlank { "Album chưa rõ" },
      artworkUrl = extras?.getString(EXTRA_ARTWORK_URL) ?: meta.artworkUri?.toString(),
      provider = CloudProviderType.fromDb(extras?.getString(EXTRA_PROVIDER).orEmpty()),
      durationMs = extras?.getLong(EXTRA_DURATION_MS, 0L) ?: 0L,
      isOfflineAvailable = extras?.getBoolean(EXTRA_OFFLINE, false) ?: false,
      fileSizeBytes = extras?.getLong(EXTRA_FILE_SIZE_BYTES, 0L) ?: 0L,
      mimeType = extras?.getString(EXTRA_MIME_TYPE),
      bitrateKbps = extras?.getInt(EXTRA_BITRATE_KBPS, 0)?.takeIf { it > 0 },
      sampleRateHz = extras?.getInt(EXTRA_SAMPLE_RATE_HZ, 0)?.takeIf { it > 0 }
    )
  }

  fun toDomainRepeatMode(playerRepeatMode: Int): RepeatMode = when (playerRepeatMode) {
    Player.REPEAT_MODE_ONE -> RepeatMode.ONE
    Player.REPEAT_MODE_ALL -> RepeatMode.ALL
    else -> RepeatMode.OFF
  }

  fun nextRepeatMode(current: RepeatMode): RepeatMode = when (current) {
    RepeatMode.OFF -> RepeatMode.ALL
    RepeatMode.ALL -> RepeatMode.ONE
    RepeatMode.ONE -> RepeatMode.OFF
  }

  fun toPlayerRepeatMode(mode: RepeatMode): Int = when (mode) {
    RepeatMode.OFF -> Player.REPEAT_MODE_OFF
    RepeatMode.ALL -> Player.REPEAT_MODE_ALL
    RepeatMode.ONE -> Player.REPEAT_MODE_ONE
  }

  fun clampPlaybackSpeed(speed: Float): Float = PlaybackSpeedHelper.snapToStep(speed)
}
