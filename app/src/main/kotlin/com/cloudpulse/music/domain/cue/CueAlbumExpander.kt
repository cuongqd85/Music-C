package com.cloudpulse.music.domain.cue

import com.cloudpulse.music.cloud.CloudItem
import com.cloudpulse.music.data.local.TrackEntity
import java.util.UUID

/**
 * Represents a downloaded & parsed `.cue` sheet paired with its original filename in the folder.
 */
data class ParsedCueEntry(
  val cueFileName: String,
  val sheet: CueSheet
)

/**
 * Pure-Kotlin expander that splits full-disc audio items (`.flac` / `.wav` / `.ape` / ...) matched
 * by `.cue` sheets in the same folder into virtual [TrackEntity] rows with exact `cueStartMs`,
 * `cueEndMs`, and `cueTrackNumber`, while keeping unmatched audio items intact.
 */
object CueAlbumExpander {

  fun canonicalCueTrackId(
    provider: String,
    remoteFileId: String,
    trackNumber: Int,
    startMs: Long
  ): String = UUID.nameUUIDFromBytes(
    "track:$provider:$remoteFileId#cue:$trackNumber:$startMs".toByteArray()
  ).toString()

  /**
   * Expands a list of audio [CloudItem]s using [parsedCues] in the same folder.
   *
   * - Any audio file matched by a `.cue` is replaced by virtual tracks (one per `TRACK nn AUDIO`).
   * - Unmatched audio files are turned into normal tracks via [buildRegularTrack].
   * - If [parsedCues] is empty or none match, behaves identically to regular folder indexing.
   */
  fun expandCloudFolder(
    audioItems: List<CloudItem>,
    parsedCues: List<ParsedCueEntry>,
    defaultAlbumName: String,
    fallbackArtist: String,
    artistOverride: String = "",
    buildRegularTrack: (CloudItem) -> TrackEntity
  ): List<TrackEntity> {
    val files = audioItems.filterNot { it.isFolder }
    if (files.isEmpty()) return emptyList()
    if (parsedCues.isEmpty()) return files.map(buildRegularTrack)

    val matchedRemoteIds = HashSet<String>()
    val expandedTracks = mutableListOf<TrackEntity>()
    val totalCues = parsedCues.size

    for (entry in parsedCues) {
      val sheet = entry.sheet
      // Group CUE tracks by their FILE directive (supports both single-image & multi-FILE cues)
      val tracksByFile = sheet.tracks.groupBy { it.fileName }
      for ((refFileName, cueTracks) in tracksByFile) {
        val matchedAudio = CueSheetMatcher.matchAudioItem(
          cueFileName = entry.cueFileName,
          referencedFileName = refFileName.ifBlank { null },
          candidates = files,
          nameOf = { it.name },
          totalCueFilesInFolder = totalCues
        ) ?: continue

        // Avoid splitting the same disc twice if two .cue files point to it
        if (!matchedRemoteIds.add(matchedAudio.remoteId)) continue

        val template = buildRegularTrack(matchedAudio)
        val albumName = sheet.albumTitle?.takeIf { it.isNotBlank() }
          ?: defaultAlbumName.ifBlank { template.album }
        val albumArtist = sheet.albumPerformer?.takeIf { it.isNotBlank() }
          ?: template.albumArtist

        for (cueTrack in cueTracks) {
          val resolvedArtist = artistOverride.trim().ifBlank {
            cueTrack.performer.ifBlank {
              sheet.albumPerformer?.takeIf { it.isNotBlank() }
                ?: fallbackArtist.ifBlank { template.artist }
            }
          }
          expandedTracks += template.copy(
            id = canonicalCueTrackId(
              provider = template.provider,
              remoteFileId = template.remoteFileId,
              trackNumber = cueTrack.trackNumber,
              startMs = cueTrack.startMs
            ),
            title = cueTrack.title,
            artist = resolvedArtist,
            album = albumName,
            albumArtist = albumArtist,
            genre = sheet.genre ?: template.genre,
            durationMs = cueTrack.durationMs,
            cueStartMs = cueTrack.startMs,
            cueEndMs = cueTrack.endMs,
            cueTrackNumber = cueTrack.trackNumber
          )
        }
      }
    }

    val unmatchedRegular = files
      .filterNot { it.remoteId in matchedRemoteIds }
      .map(buildRegularTrack)

    return expandedTracks + unmatchedRegular
  }

  /**
   * Expands a single local full-disc [baseTrack] using a parsed [CueSheet] (with duration resolved
   * from MediaStore / file metadata).
   */
  fun expandLocalDiscTrack(
    baseTrack: TrackEntity,
    sheet: CueSheet,
    totalDiscDurationMs: Long? = null
  ): List<TrackEntity> {
    val resolvedSheet = sheet.withResolvedAudioDuration(
      totalAudioDurationMs = totalDiscDurationMs?.takeIf { it > 0L } ?: baseTrack.durationMs.takeIf { it > 0L }
    )
    if (resolvedSheet.tracks.isEmpty()) return listOf(baseTrack)

    val albumName = resolvedSheet.albumTitle?.takeIf { it.isNotBlank() } ?: baseTrack.album
    val albumArtist = resolvedSheet.albumPerformer?.takeIf { it.isNotBlank() } ?: baseTrack.albumArtist

    return resolvedSheet.tracks.map { cueTrack ->
      val resolvedArtist = cueTrack.performer.ifBlank {
        resolvedSheet.albumPerformer?.takeIf { it.isNotBlank() } ?: baseTrack.artist
      }
      baseTrack.copy(
        id = canonicalCueTrackId(
          provider = baseTrack.provider,
          remoteFileId = baseTrack.remoteFileId,
          trackNumber = cueTrack.trackNumber,
          startMs = cueTrack.startMs
        ),
        title = cueTrack.title,
        artist = resolvedArtist,
        album = albumName,
        albumArtist = albumArtist,
        genre = resolvedSheet.genre ?: baseTrack.genre,
        durationMs = cueTrack.durationMs,
        cueStartMs = cueTrack.startMs,
        cueEndMs = cueTrack.endMs,
        cueTrackNumber = cueTrack.trackNumber
      )
    }
  }
}
