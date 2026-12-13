package com.cloudpulse.music.sync

import com.cloudpulse.music.domain.lyrics.LyricsSourceMeta
import java.util.Locale
import java.util.UUID

/**
 * Pure-Kotlin cross-device lyrics matching & confidence-priority conflict resolver.
 *
 * Matches songs across Phone and Android TV using canonical `provider:remoteFileId` fingerprints
 * (immune to differing local Room UUIDs when devices independently scan the same Google Drive folder)
 * and resolves conflicts by source confidence (`manual > user_picked > ai_fingerprint > embedded > lrclib`).
 */
object LyricsSyncCodec {

  const val SOURCE_STUDIO_LOCKED = "studio_locked"

  const val RANK_STUDIO_LOCKED = 1000
  const val RANK_MANUAL = 500
  const val RANK_USER_PICKED = 400
  const val RANK_AI_FINGERPRINT = 300
  const val RANK_EMBEDDED = 200
  const val RANK_LRCLIB_AUTO = 100
  const val RANK_UNKNOWN = 50

  fun isStudioLocked(rawSource: String?): Boolean =
    LyricsSourceMeta.decode(rawSource).origin.equals(SOURCE_STUDIO_LOCKED, ignoreCase = true)

  fun buildTrackFingerprint(
    provider: String,
    remoteFileId: String,
    title: String = "",
    artist: String = "",
    cueTrackNumber: Int = 0
  ): String {
    val cleanProvider = provider.trim().lowercase(Locale.US)
    val cleanRemoteId = remoteFileId.trim()
    if (cleanProvider.isNotBlank() && cleanProvider != "local" && cleanRemoteId.isNotBlank()) {
      return if (cueTrackNumber > 0) {
        "$cleanProvider:$cleanRemoteId#cue:$cueTrackNumber"
      } else {
        "$cleanProvider:$cleanRemoteId"
      }
    }
    val normTitle = normalizeKeyPart(title)
    val normArtist = normalizeKeyPart(artist)
    return "local:$normTitle|$normArtist"
  }

  fun deterministicRowUuid(userId: String, trackFingerprint: String): String {
    val seed = "${userId.trim()}:${trackFingerprint.trim()}"
    return UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8)).toString()
  }

  fun sourceConfidenceRank(rawSource: String?): Int {
    val parsed = LyricsSourceMeta.decode(rawSource)
    val origin = parsed.origin.trim().lowercase(Locale.US)
    return when {
      origin == SOURCE_STUDIO_LOCKED -> RANK_STUDIO_LOCKED
      origin == "manual" -> RANK_MANUAL
      origin == "user_picked" || origin == "lrclib_picked" -> RANK_USER_PICKED
      origin.startsWith("ai") || origin.contains("fingerprint") -> RANK_AI_FINGERPRINT
      origin.startsWith("embedded") || origin.startsWith("sidecar") || origin == "flac_vorbis" || origin == "id3_uslt" -> RANK_EMBEDDED
      origin == "lrclib" -> RANK_LRCLIB_AUTO
      else -> RANK_UNKNOWN
    }
  }

  /**
   * Returns `true` if the remote lyrics record should overwrite the local record.
   * Higher human/AI curation confidence ALWAYS beats automated blind LRCLIB lookups,
   * preventing an automatic TV lookup from overwriting curated Phone lyrics or offsets.
   */
  fun shouldRemoteWin(
    localSource: String?,
    localUpdatedAtMs: Long,
    localHasSynced: Boolean,
    remoteSource: String?,
    remoteUpdatedAtMs: Long,
    remoteHasSynced: Boolean
  ): Boolean {
    val localRank = sourceConfidenceRank(localSource)
    val remoteRank = sourceConfidenceRank(remoteSource)
    if (remoteRank != localRank) {
      return remoteRank > localRank
    }
    if (remoteHasSynced != localHasSynced) {
      return remoteHasSynced
    }
    return remoteUpdatedAtMs > localUpdatedAtMs
  }

  private fun normalizeKeyPart(raw: String): String =
    raw.trim()
      .lowercase(Locale.US)
      .replace(Regex("""\s+"""), " ")
}
