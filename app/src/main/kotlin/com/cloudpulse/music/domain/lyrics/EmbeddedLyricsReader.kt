package com.cloudpulse.music.domain.lyrics

import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

data class EmbeddedLyricsResult(
  val rawText: String,
  val sourceTag: String // "sidecar_lrc", "flac_vorbis", "id3_uslt"
)

/**
 * Pure-Kotlin reader for zero-token, 100%-accurate local lyrics:
 * 1. Sidecar `.lrc` file next to the audio file (`Song.flac` -> `Song.lrc`)
 * 2. FLAC Vorbis Comment tags (`LYRICS`, `UNSYNCEDLYRICS`, `SYNCEDLYRICS`)
 * 3. ID3v2.3 / ID3v2.4 `USLT` frames embedded in MP3 / AIFF files
 *
 * Reads ONLY the metadata header (never decodes full audio). Works both on local files
 * and on a small header byte slice (e.g., 64 KB HTTP Range peek from Google Drive).
 */
object EmbeddedLyricsReader {
  private const val MAX_HEADER_READ_BYTES = 256 * 1024
  private val VORBIS_LYRIC_KEYS = setOf(
    "LYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS", "SYNCEDLYRICS", "LYRIC"
  )

  /**
   * Checks sidecar `.lrc` first, then parses embedded FLAC / ID3v2 lyrics from [filePath].
   */
  fun readFromLocalFile(filePath: String?): EmbeddedLyricsResult? {
    val clean = filePath?.trim().orEmpty()
    if (clean.isEmpty()) return null
    val audioFile = File(clean)
    if (!audioFile.exists() || !audioFile.isFile) return null

    // 1. Sidecar .lrc in the same folder
    findSidecarLrc(audioFile)?.let { lrcFile ->
      val text = runCatching { lrcFile.readText(StandardCharsets.UTF_8).trim() }.getOrNull()
      if (!text.isNullOrBlank()) {
        return EmbeddedLyricsResult(rawText = text, sourceTag = "sidecar_lrc")
      }
    }

    // 2. Embedded metadata header (max 256 KB)
    val headerBytes = runCatching {
      val len = audioFile.length().coerceAtMost(MAX_HEADER_READ_BYTES.toLong()).toInt()
      if (len < 16) return null
      val buf = ByteArray(len)
      FileInputStream(audioFile).use { input ->
        var offset = 0
        while (offset < len) {
          val read = input.read(buf, offset, len - offset)
          if (read <= 0) break
          offset += read
        }
        if (offset < len) buf.copyOf(offset) else buf
      }
    }.getOrNull() ?: return null

    return parseFromHeaderBytes(headerBytes)
  }

  /**
   * Looks ONLY for a track-specific sidecar `.lrc` file next to a CUE full-disc audio file
   * (e.g. `01 - Diễm Xưa.lrc`, `01. Diễm Xưa.lrc`, `Diễm Xưa.lrc`) so virtual CUE tracks never
   * accidentally inherit a whole-disc `.lrc` or container-level embedded lyrics tag.
   */
  fun readSidecarLrcForCueTrack(
    audioFilePath: String?,
    trackNumber: Int,
    trackTitle: String
  ): EmbeddedLyricsResult? {
    val clean = audioFilePath?.trim().orEmpty()
    if (clean.isEmpty() || trackTitle.isBlank()) return null
    val parent = File(clean).parentFile ?: return null
    if (!parent.exists() || !parent.isDirectory) return null

    val lrcFiles = runCatching {
      parent.listFiles { f ->
        f.isFile && f.name.endsWith(".lrc", ignoreCase = true) && f.length() in 1L..512_000L
      }
    }.getOrNull().orEmpty()
    if (lrcFiles.isEmpty()) return null

    val cleanTitle = trackTitle.trim()
    val padded = if (trackNumber > 0) String.format(java.util.Locale.US, "%02d", trackNumber) else ""
    val candidateNames = buildSet {
      add(cleanTitle.lowercase())
      if (trackNumber > 0) {
        add("$padded - $cleanTitle".lowercase())
        add("$padded. $cleanTitle".lowercase())
        add("$padded $cleanTitle".lowercase())
        add("$trackNumber - $cleanTitle".lowercase())
        add("$trackNumber. $cleanTitle".lowercase())
      }
    }

    val matched = lrcFiles.firstOrNull { f ->
      f.nameWithoutExtension.trim().lowercase() in candidateNames
    } ?: return null

    val text = runCatching { matched.readText(StandardCharsets.UTF_8).trim() }.getOrNull()
    return text?.takeIf { it.isNotBlank() }?.let {
      EmbeddedLyricsResult(rawText = it, sourceTag = "sidecar_lrc")
    }
  }

  /**
   * Parses embedded lyrics directly from the first N header bytes of an MP3 or FLAC file.
   */
  fun parseFromHeaderBytes(bytes: ByteArray): EmbeddedLyricsResult? {
    if (bytes.size < 16) return null

    // FLAC magic: "fLaC"
    if (bytes[0] == 'f'.code.toByte() && bytes[1] == 'L'.code.toByte() &&
      bytes[2] == 'a'.code.toByte() && bytes[3] == 'C'.code.toByte()
    ) {
      parseFlacVorbisLyrics(bytes)?.let {
        return EmbeddedLyricsResult(rawText = it, sourceTag = "flac_vorbis")
      }
    }

    // ID3v2 magic: "ID3"
    if (bytes[0] == 'I'.code.toByte() && bytes[1] == 'D'.code.toByte() &&
      bytes[2] == '3'.code.toByte()
    ) {
      parseId3v2Uslt(bytes)?.let {
        return EmbeddedLyricsResult(rawText = it, sourceTag = "id3_uslt")
      }
    }
    return null
  }

  private fun findSidecarLrc(audioFile: File): File? {
    val parent = audioFile.parentFile ?: return null
    val baseName = audioFile.nameWithoutExtension
    if (baseName.isBlank()) return null
    val candidates = listOf(File(parent, "$baseName.lrc"), File(parent, "$baseName.LRC"))
    return candidates.firstOrNull { it.exists() && it.isFile && it.length() in 1L..512_000L }
  }

  fun parseFlacVorbisLyrics(bytes: ByteArray): String? {
    if (bytes.size < 8) return null
    var pos = 4
    while (pos + 4 <= bytes.size) {
      val header = bytes[pos].toInt() and 0xFF
      val isLast = (header and 0x80) != 0
      val blockType = header and 0x7F
      val blockLen = ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
        ((bytes[pos + 2].toInt() and 0xFF) shl 8) or
        (bytes[pos + 3].toInt() and 0xFF)
      pos += 4

      if (blockLen < 0 || pos + blockLen > bytes.size) break
      if (blockType == 4) { // VORBIS_COMMENT
        extractVorbisCommentLyrics(bytes, pos, blockLen)?.let { return it }
      }
      pos += blockLen
      if (isLast) break
    }
    return null
  }

  private fun extractVorbisCommentLyrics(bytes: ByteArray, offset: Int, length: Int): String? {
    val end = offset + length
    if (end > bytes.size || length < 8) return null
    val bb = ByteBuffer.wrap(bytes, offset, length).order(ByteOrder.LITTLE_ENDIAN)
    val vendorLen = bb.int
    if (vendorLen < 0 || bb.remaining() < vendorLen + 4) return null
    bb.position(bb.position() + vendorLen)

    val count = bb.int
    if (count <= 0 || count > 2000) return null

    var syncedCandidate: String? = null
    var plainCandidate: String? = null
    for (i in 0 until count) {
      if (bb.remaining() < 4) break
      val entryLen = bb.int
      if (entryLen <= 0 || entryLen > bb.remaining()) break
      val entryBytes = ByteArray(entryLen)
      bb.get(entryBytes)
      val entry = String(entryBytes, StandardCharsets.UTF_8)
      val eq = entry.indexOf('=')
      if (eq <= 0) continue
      val key = entry.substring(0, eq).trim().uppercase()
      if (key in VORBIS_LYRIC_KEYS) {
        val value = entry.substring(eq + 1).trim()
        if (value.isNotBlank()) {
          if (key == "SYNCEDLYRICS" || LrcParser.parse(value).isSynced) {
            syncedCandidate = value
          } else if (plainCandidate == null) {
            plainCandidate = value
          }
        }
      }
    }
    return syncedCandidate ?: plainCandidate
  }

  fun parseId3v2Uslt(bytes: ByteArray): String? {
    if (bytes.size < 10) return null
    val majorVersion = bytes[3].toInt() and 0xFF
    if (majorVersion != 3 && majorVersion != 4) return null
    val flags = bytes[5].toInt() and 0xFF
    val tagSize = readSynchsafeInt(bytes, 6)
    val tagEnd = (10 + tagSize).coerceAtMost(bytes.size)

    var pos = 10
    if ((flags and 0x40) != 0 && pos + 4 <= tagEnd) {
      val extSize = if (majorVersion == 4) readSynchsafeInt(bytes, pos) else readBigEndianInt(bytes, pos)
      pos += if (majorVersion == 4) extSize else (extSize + 4)
    }

    while (pos + 10 <= tagEnd) {
      if (bytes[pos] == 0.toByte()) break // padding
      val frameId = String(bytes, pos, 4, StandardCharsets.ISO_8859_1)
      val frameSize = if (majorVersion == 4) readSynchsafeInt(bytes, pos + 4) else readBigEndianInt(bytes, pos + 4)
      pos += 10
      if (frameSize <= 0 || pos + frameSize > tagEnd) break

      if (frameId == "USLT" && frameSize > 5) {
        decodeUsltPayload(bytes, pos, frameSize)?.let { return it }
      }
      pos += frameSize
    }
    return null
  }

  private fun decodeUsltPayload(bytes: ByteArray, offset: Int, length: Int): String? {
    val encoding = bytes[offset].toInt() and 0xFF
    // Bytes offset+1 .. offset+3 are 3-char ISO-639-2 language code
    var cursor = offset + 4
    val end = offset + length
    if (cursor >= end) return null

    // Skip null-terminated content descriptor
    val isTwoByteNull = encoding == 1 || encoding == 2
    if (isTwoByteNull) {
      while (cursor + 1 < end) {
        if (bytes[cursor] == 0.toByte() && bytes[cursor + 1] == 0.toByte()) {
          cursor += 2
          break
        }
        cursor += 2
      }
    } else {
      while (cursor < end) {
        if (bytes[cursor] == 0.toByte()) {
          cursor += 1
          break
        }
        cursor += 1
      }
    }

    if (cursor >= end) return null
    val textLen = end - cursor
    val charset: Charset = when (encoding) {
      0 -> StandardCharsets.ISO_8859_1
      1 -> StandardCharsets.UTF_16
      2 -> StandardCharsets.UTF_16BE
      3 -> StandardCharsets.UTF_8
      else -> StandardCharsets.UTF_8
    }
    val text = runCatching { String(bytes, cursor, textLen, charset).trim('\u0000', ' ', '\r', '\n') }
      .getOrNull()
    return text?.takeIf { it.isNotBlank() }
  }

  private fun readSynchsafeInt(bytes: ByteArray, offset: Int): Int =
    ((bytes[offset].toInt() and 0x7F) shl 21) or
      ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
      ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
      (bytes[offset + 3].toInt() and 0x7F)

  private fun readBigEndianInt(bytes: ByteArray, offset: Int): Int =
    ((bytes[offset].toInt() and 0xFF) shl 24) or
      ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
      ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
      (bytes[offset + 3].toInt() and 0xFF)
}
