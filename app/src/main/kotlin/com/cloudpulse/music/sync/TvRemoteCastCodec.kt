package com.cloudpulse.music.sync

import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.model.CloudProviderType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class TvRemoteCommandType(val dbValue: String) {
  PLAY_TRACK("play_track"),
  PLAY_PAUSE("play_pause"),
  PAUSE("pause"),
  NEXT("next"),
  PREVIOUS("previous"),
  SEEK_BY("seek_by");

  companion object {
    fun fromDb(value: String?): TvRemoteCommandType? =
      entries.firstOrNull { it.dbValue.equals(value?.trim(), ignoreCase = true) }
  }
}

@Serializable
data class TvCastTrackPayload(
  val trackId: String,
  val provider: String,
  val remoteFileId: String,
  val title: String,
  val artist: String = "Nghệ sĩ chưa rõ",
  val album: String = "Album",
  val artworkUrl: String? = null,
  val mimeType: String? = null,
  val durationMs: Long = 0L,
  val fileSizeBytes: Long = 0L,
  val bitrateKbps: Int? = null,
  val sampleRateHz: Int? = null
)

@Serializable
data class TvCastCommandPayload(
  val startIndex: Int = 0,
  val positionMs: Long = 0L,
  val seekDeltaMs: Long = 0L,
  val senderName: String = "Điện thoại",
  val tracks: List<TvCastTrackPayload> = emptyList()
)

@Serializable
data class TvRemoteCommandDto(
  val id: String = "",
  @SerialName("user_id") val userId: String = "",
  @SerialName("command_type") val commandType: String = "",
  val payload: TvCastCommandPayload = TvCastCommandPayload(),
  val status: String = "pending",
  @SerialName("created_at") val createdAt: String? = null,
  @SerialName("executed_at") val executedAt: String? = null
)

/**
 * Pure-Kotlin helper that builds compact Phone -> Android TV cast payloads, filters out
 * phone-only local storage files, slices large queues around the active track, and reconstructs
 * playable [TrackEntity] lists on Android TV.
 */
object TvRemoteCastCodec {
  const val MAX_CAST_QUEUE_SIZE = 40
  const val MAX_COMMAND_AGE_MS = 120_000L

  fun canCastTrack(track: TrackEntity): Boolean {
    if (track.provider.equals(CloudProviderType.LOCAL.dbValue, ignoreCase = true)) return false
    val remote = track.remoteFileId.trim()
    if (remote.isBlank()) return false
    if (remote.startsWith("content://", ignoreCase = true) || remote.startsWith("file://", ignoreCase = true)) {
      return false
    }
    return true
  }

  /**
   * Builds a [TvCastCommandPayload] centered around [currentIndex] (keeping up to [maxQueueSize]
   * cloud-playable tracks so the TV can continue playing the rest of the album smoothly).
   */
  fun buildPlayQueuePayload(
    tracks: List<TrackEntity>,
    currentIndex: Int,
    positionMs: Long,
    senderName: String = "Điện thoại",
    maxQueueSize: Int = MAX_CAST_QUEUE_SIZE
  ): Result<TvCastCommandPayload> = runCatching {
    require(tracks.isNotEmpty()) { "Không có bài hát nào đang phát để đẩy lên TV." }
    val safeIndex = currentIndex.coerceIn(0, tracks.lastIndex)
    val activeTrack = tracks[safeIndex]
    require(canCastTrack(activeTrack)) {
      "Bài \"${activeTrack.title}\" nằm trong bộ nhớ điện thoại (không phải nguồn Cloud) nên TV không thể tải trực tiếp."
    }

    // Filter only cloud-castable tracks while preserving relative position of activeTrack
    val castable = mutableListOf<TrackEntity>()
    var activeMappedIndex = 0
    for ((idx, item) in tracks.withIndex()) {
      if (canCastTrack(item)) {
        if (idx == safeIndex) {
          activeMappedIndex = castable.size
        }
        castable += item
      }
    }

    val safeMax = maxQueueSize.coerceAtLeast(1)
    val windowStart = if (castable.size <= safeMax) {
      0
    } else {
      (activeMappedIndex - (safeMax / 4)).coerceIn(0, castable.size - safeMax)
    }
    val windowEnd = minOf(castable.size, windowStart + safeMax)
    val sliced = castable.subList(windowStart, windowEnd)
    val adjustedIndex = (activeMappedIndex - windowStart).coerceIn(0, sliced.lastIndex)

    TvCastCommandPayload(
      startIndex = adjustedIndex,
      positionMs = positionMs.coerceAtLeast(0L),
      senderName = senderName.trim().ifBlank { "Điện thoại" },
      tracks = sliced.map { t ->
        val shareableArt = t.artworkUrl?.takeIf {
          it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
        }
        TvCastTrackPayload(
          trackId = t.id,
          provider = t.provider,
          remoteFileId = t.remoteFileId,
          title = t.title,
          artist = t.artist,
          album = t.album,
          artworkUrl = shareableArt,
          mimeType = t.mimeType,
          durationMs = t.durationMs,
          fileSizeBytes = t.fileSizeBytes,
          bitrateKbps = t.bitrateKbps,
          sampleRateHz = t.sampleRateHz
        )
      }
    )
  }

  /**
   * Reconstructs playable [TrackEntity] items on Android TV, preferring local Room entries
   * (for cached artwork/lyrics/favorite state) and clearing Phone's `cloudAccountId` so TV
   * resolves Google Drive automatically with its own account or public fallback.
   */
  fun toPlayableTrackEntities(
    payload: TvCastCommandPayload,
    localTracksById: Map<String, TrackEntity> = emptyMap()
  ): List<TrackEntity> {
    return payload.tracks.map { item ->
      val local = localTracksById[item.trackId]
      if (local != null && local.deletedAtEpochMs == null) {
        local.copy(
          artworkUrl = local.artworkUrl?.takeIf { it.isNotBlank() } ?: item.artworkUrl,
          mimeType = local.mimeType ?: item.mimeType,
          durationMs = if (local.durationMs > 0L) local.durationMs else item.durationMs
        )
      } else {
        TrackEntity(
          id = item.trackId,
          cloudAccountId = null,
          provider = item.provider,
          remoteFileId = item.remoteFileId,
          title = item.title,
          artist = item.artist,
          album = item.album,
          artworkUrl = item.artworkUrl,
          mimeType = item.mimeType,
          durationMs = item.durationMs,
          fileSizeBytes = item.fileSizeBytes,
          bitrateKbps = item.bitrateKbps,
          sampleRateHz = item.sampleRateHz
        )
      }
    }
  }

  fun isCommandFresh(
    createdAtEpochMs: Long?,
    nowEpochMs: Long = System.currentTimeMillis(),
    maxAgeMs: Long = MAX_COMMAND_AGE_MS
  ): Boolean {
    if (createdAtEpochMs == null || createdAtEpochMs <= 0L) return false
    return (nowEpochMs - createdAtEpochMs) in -30_000L..maxAgeMs
  }
}
