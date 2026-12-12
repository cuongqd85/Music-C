package com.cloudpulse.music.domain.cue

import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import kotlin.math.roundToLong

/**
 * A single audio track parsed from a `.cue` sheet, referencing a slice `[startMs, endMs)`
 * inside [fileName].
 */
data class CueTrack(
  val trackNumber: Int,
  val title: String,
  val performer: String,
  val fileName: String,
  val startMs: Long,
  val pregapStartMs: Long? = null,
  val endMs: Long? = null,
  val durationMs: Long = 0L
)

/**
 * Parsed CUE sheet metadata and ordered audio track entries.
 */
data class CueSheet(
  val albumTitle: String? = null,
  val albumPerformer: String? = null,
  val genre: String? = null,
  val date: String? = null,
  val files: List<String> = emptyList(),
  val tracks: List<CueTrack> = emptyList()
) {
  /**
   * Resolves exact `endMs` and `durationMs` for the final track(s) of [fileName] (or all single-file
   * trailing tracks when [fileName] is null) once the full audio file's duration is known.
   */
  fun withResolvedAudioDuration(
    totalAudioDurationMs: Long?,
    fileName: String? = null
  ): CueSheet {
    if (totalAudioDurationMs == null || totalAudioDurationMs <= 0L || tracks.isEmpty()) return this
    val targetBase = fileName?.let(CueSheetParser::extractBaseFileName)?.lowercase(Locale.US)
    val updated = tracks.map { track ->
      val sameFile = targetBase == null ||
        CueSheetParser.extractBaseFileName(track.fileName).lowercase(Locale.US) == targetBase
      if (sameFile && track.endMs == null && totalAudioDurationMs > track.startMs) {
        track.copy(
          endMs = totalAudioDurationMs,
          durationMs = (totalAudioDurationMs - track.startMs).coerceAtLeast(0L)
        )
      } else {
        track
      }
    }
    return copy(tracks = updated)
  }
}

/**
 * Pure-Kotlin `.cue` sheet parser (100% JVM unit-testable, zero Android dependencies).
 *
 * - Decodes **UTF-8**, **UTF-8 BOM**, **UTF-16 LE/BE** (with or without BOM), and falls back cleanly
 *   to **Windows-1252** when non-UTF-8 legacy bytes are encountered.
 * - Parses `PERFORMER`, `TITLE`, `REM GENRE`, `REM DATE`, `FILE "..." ...`, `TRACK nn AUDIO`,
 *   `INDEX 00 mm:ss:ff`, and `INDEX 01 mm:ss:ff`.
 * - Converts CD audio frames (75 frames/second) to exact rounded milliseconds.
 * - Computes track `endMs` and `durationMs` automatically from the next track's `INDEX 01`
 *   within the same `FILE`, and resolves the last track's duration from `totalAudioDurationMs`
 *   when provided.
 */
object CueSheetParser {

  const val FRAMES_PER_SECOND = 75

  private val FILE_QUOTED_REGEX = Regex(
    """^FILE\s+"([^"]+)"(?:\s+\S.*)?$""",
    RegexOption.IGNORE_CASE
  )
  private val FILE_UNQUOTED_REGEX = Regex(
    """^FILE\s+(\S+)(?:\s+\S.*)?$""",
    RegexOption.IGNORE_CASE
  )
  private val TRACK_REGEX = Regex(
    """^TRACK\s+(\d{1,3})\s+(\S+)$""",
    RegexOption.IGNORE_CASE
  )
  private val INDEX_REGEX = Regex(
    """^INDEX\s+(\d{1,2})\s+(\d{1,4}):(\d{1,2}):(\d{1,2})\b""",
    RegexOption.IGNORE_CASE
  )
  private val REM_REGEX = Regex(
    """^REM\s+([A-Za-z0-9_-]+)\s+(.+)$""",
    RegexOption.IGNORE_CASE
  )
  private val DIRECTIVE_REGEX = Regex(
    """^(TITLE|PERFORMER)\s+(.+)$""",
    RegexOption.IGNORE_CASE
  )

  /**
   * Decodes raw `.cue` file bytes supporting UTF-8 BOM, UTF-16 LE/BE, UTF-8, and Windows-1252 fallback.
   */
  fun decodeCueBytes(bytes: ByteArray): String {
    if (bytes.isEmpty()) return ""

    // 1. UTF-8 BOM: EF BB BF
    if (bytes.size >= 3 &&
      bytes[0] == 0xEF.toByte() &&
      bytes[1] == 0xBB.toByte() &&
      bytes[2] == 0xBF.toByte()
    ) {
      return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
    }

    // 2. UTF-16 LE BOM: FF FE
    if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
      return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
    }

    // 3. UTF-16 BE BOM: FE FF
    if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
      return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
    }

    // 4. BOM-less UTF-16 heuristic (NUL bytes alternating in ASCII header tokens like FILE / TRACK)
    detectBomlessUtf16Charset(bytes)?.let { utf16 ->
      return String(bytes, utf16)
    }

    // 5. Strict UTF-8 decoding (preserves Vietnamese diacritics when saved as UTF-8 without BOM)
    val strictUtf8 = runCatching {
      val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
      decoder.decode(ByteBuffer.wrap(bytes)).toString()
    }.getOrNull()
    if (strictUtf8 != null) return strictUtf8

    // 6. Legacy ANSI / Windows-1252 fallback
    return String(bytes, Charset.forName("windows-1252"))
  }

  private fun detectBomlessUtf16Charset(bytes: ByteArray): Charset? {
    if (bytes.size < 8 || bytes.size % 2 != 0) return null
    val sampleLimit = minOf(bytes.size, 128)
    var evenZeros = 0
    var oddZeros = 0
    var pairs = 0
    var i = 0
    while (i + 1 < sampleLimit) {
      if (bytes[i] == 0.toByte()) evenZeros++
      if (bytes[i + 1] == 0.toByte()) oddZeros++
      pairs++
      i += 2
    }
    if (pairs < 4) return null
    return when {
      oddZeros >= pairs * 0.6 && evenZeros == 0 -> Charsets.UTF_16LE
      evenZeros >= pairs * 0.6 && oddZeros == 0 -> Charsets.UTF_16BE
      else -> null
    }
  }

  /**
   * Converts a CUE timestamp (`mm:ss:ff`, 75 frames/second) into exact rounded milliseconds.
   */
  fun cueTimeToMs(minutes: Int, seconds: Int, frames: Int): Long {
    val safeMin = minutes.coerceAtLeast(0).toLong()
    val safeSec = seconds.coerceAtLeast(0).toLong()
    val safeFrames = frames.coerceIn(0, FRAMES_PER_SECOND - 1).toLong()
    val totalFrames = (safeMin * 60L + safeSec) * FRAMES_PER_SECOND + safeFrames
    return (totalFrames * 1000.0 / FRAMES_PER_SECOND.toDouble()).roundToLong()
  }

  fun parse(bytes: ByteArray, totalAudioDurationMs: Long? = null): Result<CueSheet> =
    parse(decodeCueBytes(bytes), totalAudioDurationMs)

  fun parse(rawText: String, totalAudioDurationMs: Long? = null): Result<CueSheet> = runCatching {
    val text = rawText.removePrefix("\uFEFF")
    require(text.isNotBlank()) { "File .cue bị rỗng." }

    var albumTitle: String? = null
    var albumPerformer: String? = null
    var genre: String? = null
    var date: String? = null
    val files = LinkedHashSet<String>()
    var currentFile: String? = null

    data class MutableCueTrack(
      val trackNumber: Int,
      val fileName: String,
      val isAudio: Boolean,
      var title: String? = null,
      var performer: String? = null,
      var index00Ms: Long? = null,
      var index01Ms: Long? = null
    )

    val rawTracks = mutableListOf<MutableCueTrack>()
    var currentTrack: MutableCueTrack? = null

    for (rawLine in text.lineSequence()) {
      val line = rawLine.trim()
      if (line.isEmpty()) continue

      REM_REGEX.find(line)?.let { rem ->
        val key = rem.groupValues[1].uppercase(Locale.US)
        val value = unquote(rem.groupValues[2])
        when (key) {
          "GENRE" -> if (genre == null && value.isNotBlank()) genre = value
          "DATE" -> if (date == null && value.isNotBlank()) date = value
        }
        continue
      }

      FILE_QUOTED_REGEX.find(line)?.let { m ->
        val fName = m.groupValues[1].trim()
        if (fName.isNotBlank()) {
          currentFile = fName
          files += fName
        }
        continue
      }
      if (line.startsWith("FILE ", ignoreCase = true)) {
        FILE_UNQUOTED_REGEX.find(line)?.let { m ->
          val fName = unquote(m.groupValues[1])
          if (fName.isNotBlank()) {
            currentFile = fName
            files += fName
          }
          continue
        }
      }

      TRACK_REGEX.find(line)?.let { m ->
        val number = m.groupValues[1].toIntOrNull() ?: continue
        val mode = m.groupValues[2].uppercase(Locale.US)
        val track = MutableCueTrack(
          trackNumber = number,
          fileName = currentFile.orEmpty(),
          isAudio = mode == "AUDIO"
        )
        rawTracks += track
        currentTrack = track
        continue
      }

      INDEX_REGEX.find(line)?.let { m ->
        val track = currentTrack ?: continue
        val idxNum = m.groupValues[1].toIntOrNull() ?: continue
        val mm = m.groupValues[2].toIntOrNull() ?: continue
        val ss = m.groupValues[3].toIntOrNull() ?: continue
        val ff = m.groupValues[4].toIntOrNull() ?: continue
        val ms = cueTimeToMs(mm, ss, ff)
        when (idxNum) {
          0 -> if (track.index00Ms == null) track.index00Ms = ms
          1 -> track.index01Ms = ms
        }
        continue
      }

      DIRECTIVE_REGEX.find(line)?.let { m ->
        val directive = m.groupValues[1].uppercase(Locale.US)
        val value = unquote(m.groupValues[2])
        if (value.isBlank()) continue
        val track = currentTrack
        when (directive) {
          "TITLE" -> {
            if (track == null) {
              if (albumTitle == null) albumTitle = value
            } else if (track.title == null) {
              track.title = value
            }
          }
          "PERFORMER" -> {
            if (track == null) {
              if (albumPerformer == null) albumPerformer = value
            } else if (track.performer == null) {
              track.performer = value
            }
          }
        }
      }
    }

    val audioTracks = rawTracks.filter { it.isAudio && (it.index01Ms != null || it.index00Ms != null) }
    require(audioTracks.isNotEmpty()) { "File .cue không chứa TRACK AUDIO hợp lệ nào." }

    val resolvedTracks = audioTracks.mapIndexed { idx, track ->
      val startMs = track.index01Ms ?: track.index00Ms ?: 0L
      val nextInSameFile = audioTracks.getOrNull(idx + 1)?.takeIf {
        it.fileName.equals(track.fileName, ignoreCase = true)
      }
      val nextStartMs = nextInSameFile?.let { it.index01Ms ?: it.index00Ms }
      val computedEndMs = when {
        nextStartMs != null && nextStartMs > startMs -> nextStartMs
        nextInSameFile == null && totalAudioDurationMs != null && totalAudioDurationMs > startMs -> totalAudioDurationMs
        else -> null
      }
      val computedDurationMs = if (computedEndMs != null && computedEndMs > startMs) {
        computedEndMs - startMs
      } else {
        0L
      }

      CueTrack(
        trackNumber = track.trackNumber,
        title = track.title?.takeIf { it.isNotBlank() }
          ?: String.format(Locale.US, "Track %02d", track.trackNumber),
        performer = track.performer?.takeIf { it.isNotBlank() }
          ?: albumPerformer?.takeIf { it.isNotBlank() }
          ?: "",
        fileName = track.fileName,
        startMs = startMs,
        pregapStartMs = track.index00Ms,
        endMs = computedEndMs,
        durationMs = computedDurationMs
      )
    }

    CueSheet(
      albumTitle = albumTitle,
      albumPerformer = albumPerformer,
      genre = genre,
      date = date,
      files = files.toList(),
      tracks = resolvedTracks
    )
  }

  internal fun unquote(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
      return trimmed.substring(1, trimmed.length - 1).trim()
    }
    return trimmed
  }

  internal fun extractBaseFileName(rawPath: String): String =
    rawPath.trim().substringAfterLast('/').substringAfterLast('\\')

  internal fun fileStem(fileName: String): String {
    val base = extractBaseFileName(fileName)
    val dot = base.lastIndexOf('.')
    return if (dot > 0) base.substring(0, dot).trim() else base.trim()
  }
}

/**
 * Pure-Kotlin matcher linking a `.cue` file + its `FILE "..."` directives to the corresponding
 * full-disc lossless audio file (`.flac`, `.wav`, `.ape`, `.wv`, `.alac`, `.m4a`, etc.) inside a folder.
 */
object CueSheetMatcher {

  private val DISC_LOSSLESS_EXTENSIONS = setOf("flac", "wav", "ape", "wv", "alac", "aiff", "aif", "m4a", "mp3")

  fun isCueFileName(name: String?): Boolean =
    name?.trim()?.endsWith(".cue", ignoreCase = true) == true

  /**
   * Finds the best matching audio item in [candidates] for a given [cueFileName] and a [referencedFileName]
   * from a `FILE "..."` directive inside the `.cue` sheet.
   */
  fun <T> matchAudioItem(
    cueFileName: String,
    referencedFileName: String?,
    candidates: List<T>,
    nameOf: (T) -> String,
    totalCueFilesInFolder: Int = 1
  ): T? {
    if (candidates.isEmpty()) return null

    val refBase = referencedFileName?.let(CueSheetParser::extractBaseFileName)?.takeIf { it.isNotBlank() }
    val refStem = refBase?.let(CueSheetParser::fileStem)?.takeIf { it.isNotBlank() }

    // 1. Exact case-insensitive filename match against FILE directive
    if (refBase != null) {
      candidates.firstOrNull {
        CueSheetParser.extractBaseFileName(nameOf(it)).equals(refBase, ignoreCase = true)
      }?.let { return it }
    }

    // 2. Stem match against FILE directive (classic EAC rip: .cue says "CDImage.wav", folder has "CDImage.flac" or ".ape")
    if (refStem != null) {
      candidates.firstOrNull {
        CueSheetParser.fileStem(nameOf(it)).equals(refStem, ignoreCase = true)
      }?.let { return it }
    }

    // 3. Stem match against the .cue filename itself (handles "Album.cue" -> "Album.flac" AND "Album.flac.cue" -> "Album.flac")
    val cueBase = CueSheetParser.extractBaseFileName(cueFileName)
    val cueWithoutCueExt = cueBase.removeSuffix(".cue").removeSuffix(".CUE").trim()
    val cueStem = CueSheetParser.fileStem(cueWithoutCueExt)
    candidates.firstOrNull { cand ->
      val candBase = CueSheetParser.extractBaseFileName(nameOf(cand))
      candBase.equals(cueWithoutCueExt, ignoreCase = true) ||
        CueSheetParser.fileStem(candBase).equals(cueWithoutCueExt, ignoreCase = true) ||
        CueSheetParser.fileStem(candBase).equals(cueStem, ignoreCase = true)
    }?.let { return it }

    // 4. Single-disc folder fallback: 1 .cue + 1 lossless disc audio file in the folder
    if (totalCueFilesInFolder == 1) {
      val discCandidates = candidates.filter { cand ->
        val ext = nameOf(cand).substringAfterLast('.', "").lowercase(Locale.US)
        ext in DISC_LOSSLESS_EXTENSIONS
      }
      if (discCandidates.size == 1) {
        return discCandidates.first()
      }
    }

    return null
  }
}
