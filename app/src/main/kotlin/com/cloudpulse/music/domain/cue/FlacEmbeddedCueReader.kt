package com.cloudpulse.music.domain.cue

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Pure-Kotlin reader for embedded CUE sheets inside single-image `.flac` files (100% JVM unit-testable):
 * 1. FLAC `VORBIS_COMMENT` metadata block (type 4) tag `CUESHEET=...` (rich UTF-8 CUE text with track titles & performers).
 * 2. FLAC binary `CUESHEET` metadata block (type 5) combined with `STREAMINFO` (type 0) sample rate & total samples.
 *
 * When both blocks exist (standard `metaflac` output), prefers `VORBIS_COMMENT` `CUESHEET` for full
 * track titles/performers while enriching exact disc duration from `STREAMINFO`.
 *
 * Works both on local files (streaming metadata headers while skipping huge `PICTURE` blocks without
 * allocating cover art) and on a small header slice (e.g., 128 KB HTTP Range peek from Google Drive).
 */
object FlacEmbeddedCueReader {

  const val CLOUD_HEADER_PEEK_BYTES = 128 * 1024
  private const val MAX_METADATA_BLOCK_BYTES = 512 * 1024
  private const val MIN_LOCAL_FLAC_DURATION_MS = 10L * 60_000L
  private const val MIN_LOCAL_FLAC_BYTES = 45L * 1024L * 1024L
  private const val MIN_CLOUD_FLAC_BYTES = 80L * 1024L * 1024L

  private const val BLOCK_TYPE_STREAMINFO = 0
  private const val BLOCK_TYPE_VORBIS_COMMENT = 4
  private const val BLOCK_TYPE_CUESHEET = 5

  fun isFlacFileName(name: String?): Boolean =
    name?.trim()?.endsWith(".flac", ignoreCase = true) == true

  fun isLocalCandidate(file: File, durationMs: Long): Boolean {
    if (!isFlacFileName(file.name) || !file.exists() || !file.isFile) return false
    return durationMs >= MIN_LOCAL_FLAC_DURATION_MS || file.length() >= MIN_LOCAL_FLAC_BYTES
  }

  fun isCloudCandidate(fileName: String?, fileSizeBytes: Long): Boolean {
    if (!isFlacFileName(fileName)) return false
    return fileSizeBytes >= MIN_CLOUD_FLAC_BYTES
  }

  /**
   * Reads embedded CUE metadata from a local `.flac` file using random-access block skipping so even
   * multi-megabyte embedded `PICTURE` cover art blocks before `VORBIS_COMMENT`/`CUESHEET` are skipped
   * with near-zero memory and I/O overhead.
   */
  fun readFromLocalFile(file: File, fallbackDurationMs: Long? = null): CueSheet? {
    if (!file.exists() || !file.isFile || file.length() < 42L) return null
    return runCatching {
      RandomAccessFile(file, "r").use { raf ->
        val fileLen = raf.length()
        val magicPos = locateFlacMagic(raf, fileLen) ?: return@use null
        raf.seek(magicPos + 4L)

        var streamInfo: StreamInfo? = null
        var vorbis: VorbisMetadata? = null
        var binaryCue: BinaryCueBlock? = null
        val headerBuf = ByteArray(4)

        while (raf.filePointer + 4L <= fileLen) {
          raf.readFully(headerBuf)
          val first = headerBuf[0].toInt() and 0xFF
          val isLast = (first and 0x80) != 0
          val blockType = first and 0x7F
          val blockLen = ((headerBuf[1].toInt() and 0xFF) shl 16) or
            ((headerBuf[2].toInt() and 0xFF) shl 8) or
            (headerBuf[3].toInt() and 0xFF)
          val nextPos = raf.filePointer + blockLen.toLong()
          if (blockLen < 0 || nextPos > fileLen) break

          when (blockType) {
            BLOCK_TYPE_STREAMINFO -> {
              if (blockLen >= 34) {
                val payload = ByteArray(34)
                raf.readFully(payload)
                streamInfo = parseStreamInfo(payload, 0, payload.size)
              }
            }
            BLOCK_TYPE_VORBIS_COMMENT -> {
              if (blockLen in 8..MAX_METADATA_BLOCK_BYTES) {
                val payload = ByteArray(blockLen)
                raf.readFully(payload)
                vorbis = parseVorbisComments(payload, 0, payload.size)
              }
            }
            BLOCK_TYPE_CUESHEET -> {
              if (blockLen in 396..MAX_METADATA_BLOCK_BYTES) {
                val payload = ByteArray(blockLen)
                raf.readFully(payload)
                binaryCue = parseBinaryCueSheetBlock(payload, 0, payload.size)
              }
            }
          }

          raf.seek(nextPos)
          if (isLast) break
        }

        buildResolvedCueSheet(
          fileName = file.name,
          streamInfo = streamInfo,
          vorbis = vorbis,
          binaryCue = binaryCue,
          fallbackDurationMs = fallbackDurationMs
        )
      }
    }.getOrNull()
  }

  /**
   * Parses embedded CUE metadata directly from an in-memory FLAC header byte slice (e.g. a 128 KB
   * HTTP Range peek from Google Drive / Cloud).
   */
  fun parseFromFlacBytes(
    bytes: ByteArray,
    fileName: String = "disc.flac",
    fallbackDurationMs: Long? = null
  ): CueSheet? {
    if (bytes.size < 42) return null
    val magicPos = locateFlacMagic(bytes) ?: return null
    var pos = magicPos + 4

    var streamInfo: StreamInfo? = null
    var vorbis: VorbisMetadata? = null
    var binaryCue: BinaryCueBlock? = null

    while (pos + 4 <= bytes.size) {
      val first = bytes[pos].toInt() and 0xFF
      val isLast = (first and 0x80) != 0
      val blockType = first and 0x7F
      val blockLen = ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
        ((bytes[pos + 2].toInt() and 0xFF) shl 8) or
        (bytes[pos + 3].toInt() and 0xFF)
      pos += 4
      if (blockLen < 0 || pos + blockLen > bytes.size) break

      when (blockType) {
        BLOCK_TYPE_STREAMINFO -> {
          if (blockLen >= 34) {
            streamInfo = parseStreamInfo(bytes, pos, blockLen)
          }
        }
        BLOCK_TYPE_VORBIS_COMMENT -> {
          if (blockLen in 8..MAX_METADATA_BLOCK_BYTES) {
            vorbis = parseVorbisComments(bytes, pos, blockLen)
          }
        }
        BLOCK_TYPE_CUESHEET -> {
          if (blockLen in 396..MAX_METADATA_BLOCK_BYTES) {
            binaryCue = parseBinaryCueSheetBlock(bytes, pos, blockLen)
          }
        }
      }

      pos += blockLen
      if (isLast) break
    }

    return buildResolvedCueSheet(
      fileName = fileName,
      streamInfo = streamInfo,
      vorbis = vorbis,
      binaryCue = binaryCue,
      fallbackDurationMs = fallbackDurationMs
    )
  }

  private data class StreamInfo(
    val sampleRateHz: Int,
    val totalSamples: Long
  ) {
    val durationMs: Long?
      get() = if (sampleRateHz > 0 && totalSamples > 0L) (totalSamples * 1000L) / sampleRateHz.toLong() else null
  }

  private data class VorbisMetadata(
    val cueSheetText: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val artist: String? = null,
    val genre: String? = null,
    val date: String? = null
  )

  private data class BinaryCueTrack(
    val trackNumber: Int,
    val isAudio: Boolean,
    val startSample: Long,
    val pregapSample: Long?
  )

  private data class BinaryCueBlock(
    val tracks: List<BinaryCueTrack>,
    val leadOutSample: Long?
  )

  private fun buildResolvedCueSheet(
    fileName: String,
    streamInfo: StreamInfo?,
    vorbis: VorbisMetadata?,
    binaryCue: BinaryCueBlock?,
    fallbackDurationMs: Long?
  ): CueSheet? {
    val sampleRateHz = streamInfo?.sampleRateHz?.takeIf { it > 0 } ?: 44_100
    val leadOutMs = binaryCue?.leadOutSample?.takeIf { it > 0L }?.let { (it * 1000L) / sampleRateHz.toLong() }
    val resolvedDiscDurationMs = streamInfo?.durationMs
      ?: leadOutMs
      ?: fallbackDurationMs?.takeIf { it > 0L }

    // 1. Prefer Vorbis Comment CUESHEET (preserves full UTF-8 track titles & performers)
    val cueText = vorbis?.cueSheetText?.takeIf { it.isNotBlank() }
    if (cueText != null) {
      val parsed = CueSheetParser.parse(cueText, totalAudioDurationMs = resolvedDiscDurationMs).getOrNull()
      if (parsed != null && parsed.tracks.size >= 2) {
        val enrichedAlbum = parsed.albumTitle?.takeIf { it.isNotBlank() } ?: vorbis.album
        val enrichedPerformer = parsed.albumPerformer?.takeIf { it.isNotBlank() }
          ?: vorbis.albumArtist
          ?: vorbis.artist
        val enrichedGenre = parsed.genre?.takeIf { it.isNotBlank() } ?: vorbis.genre
        val enrichedDate = parsed.date?.takeIf { it.isNotBlank() } ?: vorbis.date
        return parsed.copy(
          albumTitle = enrichedAlbum,
          albumPerformer = enrichedPerformer,
          genre = enrichedGenre,
          date = enrichedDate,
          files = listOf(fileName),
          tracks = parsed.tracks.map { t -> t.copy(fileName = fileName) }
        )
      }
    }

    // 2. Fallback to FLAC binary CUESHEET metadata block (type 5)
    val audioBinaryTracks = binaryCue?.tracks
      ?.filter { it.isAudio && it.trackNumber in 1..99 }
      ?.sortedBy { it.trackNumber }
      .orEmpty()
    if (audioBinaryTracks.size < 2) return null

    val albumPerformer = vorbis?.albumArtist?.takeIf { it.isNotBlank() }
      ?: vorbis?.artist?.takeIf { it.isNotBlank() }
    val albumTitle = vorbis?.album?.takeIf { it.isNotBlank() }
      ?: CueSheetParser.fileStem(fileName).takeIf { it.isNotBlank() }

    val resolvedTracks = audioBinaryTracks.mapIndexed { idx, track ->
      val startMs = (track.startSample * 1000L) / sampleRateHz.toLong()
      val pregapMs = track.pregapSample?.let { (it * 1000L) / sampleRateHz.toLong() }
      val nextTrack = audioBinaryTracks.getOrNull(idx + 1)
      val endMs: Long? = when {
        nextTrack != null -> {
          val nextMs = (nextTrack.startSample * 1000L) / sampleRateHz.toLong()
          if (nextMs > startMs) nextMs else null
        }
        resolvedDiscDurationMs != null && resolvedDiscDurationMs > startMs -> resolvedDiscDurationMs
        else -> null
      }
      val durationMs = if (endMs != null && endMs > startMs) endMs - startMs else 0L
      CueTrack(
        trackNumber = track.trackNumber,
        title = String.format(Locale.US, "Track %02d", track.trackNumber),
        performer = albumPerformer.orEmpty(),
        fileName = fileName,
        startMs = startMs,
        pregapStartMs = pregapMs,
        endMs = endMs,
        durationMs = durationMs
      )
    }

    return CueSheet(
      albumTitle = albumTitle,
      albumPerformer = albumPerformer,
      genre = vorbis?.genre,
      date = vorbis?.date,
      files = listOf(fileName),
      tracks = resolvedTracks
    )
  }

  private fun locateFlacMagic(bytes: ByteArray): Int? {
    if (isFlacMagicAt(bytes, 0)) return 0
    // Gracefully skip optional prepended ID3v2 tag before "fLaC"
    if (bytes.size >= 14 && bytes[0] == 'I'.code.toByte() && bytes[1] == 'D'.code.toByte() && bytes[2] == '3'.code.toByte()) {
      val id3Size = readSynchsafeInt(bytes, 6)
      val offset = 10 + id3Size
      if (offset >= 10 && offset + 4 <= bytes.size && isFlacMagicAt(bytes, offset)) {
        return offset
      }
    }
    return null
  }

  private fun locateFlacMagic(raf: RandomAccessFile, fileLen: Long): Long? {
    if (fileLen < 14L) return null
    val head = ByteArray(10)
    raf.seek(0L)
    raf.readFully(head)
    if (isFlacMagicAt(head, 0)) return 0L
    if (head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte()) {
      val id3Size = readSynchsafeInt(head, 6).toLong()
      val offset = 10L + id3Size
      if (offset + 4L <= fileLen) {
        val probe = ByteArray(4)
        raf.seek(offset)
        raf.readFully(probe)
        if (isFlacMagicAt(probe, 0)) return offset
      }
    }
    return null
  }

  private fun isFlacMagicAt(bytes: ByteArray, offset: Int): Boolean =
    offset + 4 <= bytes.size &&
      bytes[offset] == 'f'.code.toByte() &&
      bytes[offset + 1] == 'L'.code.toByte() &&
      bytes[offset + 2] == 'a'.code.toByte() &&
      bytes[offset + 3] == 'C'.code.toByte()

  private fun readSynchsafeInt(bytes: ByteArray, offset: Int): Int =
    ((bytes[offset].toInt() and 0x7F) shl 21) or
      ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
      ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
      (bytes[offset + 3].toInt() and 0x7F)

  private fun parseStreamInfo(bytes: ByteArray, offset: Int, length: Int): StreamInfo? {
    if (length < 18 || offset + 18 > bytes.size) return null
    val b10 = bytes[offset + 10].toInt() and 0xFF
    val b11 = bytes[offset + 11].toInt() and 0xFF
    val b12 = bytes[offset + 12].toInt() and 0xFF
    val b13 = bytes[offset + 13].toInt() and 0xFF
    val b14 = bytes[offset + 14].toInt() and 0xFF
    val b15 = bytes[offset + 15].toInt() and 0xFF
    val b16 = bytes[offset + 16].toInt() and 0xFF
    val b17 = bytes[offset + 17].toInt() and 0xFF

    val sampleRate = (b10 shl 12) or (b11 shl 4) or (b12 ushr 4)
    val totalSamples = ((b13 and 0x0F).toLong() shl 32) or
      (b14.toLong() shl 24) or
      (b15.toLong() shl 16) or
      (b16.toLong() shl 8) or
      b17.toLong()
    if (sampleRate <= 0) return null
    return StreamInfo(sampleRateHz = sampleRate, totalSamples = totalSamples)
  }

  private fun parseVorbisComments(bytes: ByteArray, offset: Int, length: Int): VorbisMetadata? {
    if (length < 8 || offset + length > bytes.size) return null
    val bb = ByteBuffer.wrap(bytes, offset, length).order(ByteOrder.LITTLE_ENDIAN)
    val vendorLen = bb.int
    if (vendorLen < 0 || bb.remaining() < vendorLen + 4) return null
    bb.position(bb.position() + vendorLen)

    val count = bb.int
    if (count <= 0 || count > 4000) return null

    var cueText: String? = null
    var album: String? = null
    var albumArtist: String? = null
    var artist: String? = null
    var genre: String? = null
    var date: String? = null

    for (i in 0 until count) {
      if (bb.remaining() < 4) break
      val entryLen = bb.int
      if (entryLen <= 0 || entryLen > bb.remaining()) break
      val entryBytes = ByteArray(entryLen)
      bb.get(entryBytes)
      val entry = String(entryBytes, StandardCharsets.UTF_8)
      val eq = entry.indexOf('=')
      if (eq <= 0) continue
      val key = entry.substring(0, eq).trim().uppercase(Locale.US)
      val value = entry.substring(eq + 1).trim()
      if (value.isEmpty()) continue
      when (key) {
        "CUESHEET" -> if (cueText == null) cueText = value
        "ALBUM" -> if (album == null) album = value
        "ALBUMARTIST", "ALBUM ARTIST" -> if (albumArtist == null) albumArtist = value
        "ARTIST" -> if (artist == null) artist = value
        "GENRE" -> if (genre == null) genre = value
        "DATE", "YEAR" -> if (date == null) date = value
      }
    }

    return VorbisMetadata(
      cueSheetText = cueText,
      album = album,
      albumArtist = albumArtist,
      artist = artist,
      genre = genre,
      date = date
    )
  }

  private fun parseBinaryCueSheetBlock(bytes: ByteArray, offset: Int, length: Int): BinaryCueBlock? {
    // Header: 128 (MCN) + 8 (lead-in) + 1 (flags) + 258 (reserved) + 1 (numTracks) = 396 bytes
    if (length < 396 || offset + length > bytes.size) return null
    val bb = ByteBuffer.wrap(bytes, offset, length).order(ByteOrder.BIG_ENDIAN)
    bb.position(offset + 395)
    val numTracks = bb.get().toInt() and 0xFF
    if (numTracks <= 0) return null

    val tracks = ArrayList<BinaryCueTrack>(numTracks)
    var leadOutSample: Long? = null

    for (t in 0 until numTracks) {
      // Track header: 8 + 1 + 12 + 1 + 13 + 1 = 36 bytes
      if (bb.remaining() < 36) break
      val trackOffset = bb.long
      val trackNumber = bb.get().toInt() and 0xFF
      bb.position(bb.position() + 12) // ISRC
      val trackFlags = bb.get().toInt() and 0xFF
      val isAudio = (trackFlags and 0x80) == 0
      bb.position(bb.position() + 13) // reserved
      val numIndices = bb.get().toInt() and 0xFF

      var index00Offset: Long? = null
      var index01Offset: Long? = null
      var firstIndexOffset: Long? = null

      for (idx in 0 until numIndices) {
        if (bb.remaining() < 12) break
        val idxOffset = bb.long
        val idxNum = bb.get().toInt() and 0xFF
        bb.position(bb.position() + 3) // reserved
        if (firstIndexOffset == null) firstIndexOffset = idxOffset
        if (idxNum == 0 && index00Offset == null) index00Offset = idxOffset
        if (idxNum == 1 && index01Offset == null) index01Offset = idxOffset
      }

      if (trackNumber == 170 || trackNumber == 255) {
        if (trackOffset > 0L) leadOutSample = trackOffset
      } else {
        val resolvedIndexOffset = index01Offset ?: firstIndexOffset ?: 0L
        tracks += BinaryCueTrack(
          trackNumber = trackNumber,
          isAudio = isAudio,
          startSample = (trackOffset + resolvedIndexOffset).coerceAtLeast(0L),
          pregapSample = index00Offset?.let { (trackOffset + it).coerceAtLeast(0L) }
        )
      }
    }

    return BinaryCueBlock(tracks = tracks, leadOutSample = leadOutSample)
  }
}
