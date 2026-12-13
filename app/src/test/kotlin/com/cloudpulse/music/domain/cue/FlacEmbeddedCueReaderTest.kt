package com.cloudpulse.music.domain.cue

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class FlacEmbeddedCueReaderTest {

  private fun buildStreamInfoPayload(sampleRateHz: Int, totalSamples: Long): ByteArray {
    val out = ByteArray(34)
    // Bytes 10..17: 20-bit sampleRate | 3-bit (channels-1) | 5-bit (bps-1) | 36-bit totalSamples
    val channelsMinus1 = 1 // stereo
    val bpsMinus1 = 15 // 16-bit
    out[10] = ((sampleRateHz ushr 12) and 0xFF).toByte()
    out[11] = ((sampleRateHz ushr 4) and 0xFF).toByte()
    out[12] = (((sampleRateHz and 0x0F) shl 4) or (channelsMinus1 shl 1) or (bpsMinus1 ushr 4)).toByte()
    out[13] = (((bpsMinus1 and 0x0F) shl 4) or ((totalSamples ushr 32) and 0x0FL).toInt()).toByte()
    out[14] = ((totalSamples ushr 24) and 0xFFL).toByte()
    out[15] = ((totalSamples ushr 16) and 0xFFL).toByte()
    out[16] = ((totalSamples ushr 8) and 0xFFL).toByte()
    out[17] = (totalSamples and 0xFFL).toByte()
    return out
  }

  private fun buildVorbisCommentPayload(comments: List<String>): ByteArray {
    val vendor = "reference libFLAC 1.4.3".toByteArray(StandardCharsets.UTF_8)
    val encoded = comments.map { it.toByteArray(StandardCharsets.UTF_8) }
    val totalLen = 4 + vendor.size + 4 + encoded.sumOf { 4 + it.size }
    val bb = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN)
    bb.putInt(vendor.size)
    bb.put(vendor)
    bb.putInt(encoded.size)
    for (entry in encoded) {
      bb.putInt(entry.size)
      bb.put(entry)
    }
    return bb.array()
  }

  private data class TestBinTrack(
    val trackNumber: Int,
    val offsetSamples: Long,
    val isAudio: Boolean = true,
    val indices: List<Pair<Int, Long>> = listOf(1 to 0L)
  )

  private fun buildBinaryCueSheetPayload(tracks: List<TestBinTrack>): ByteArray {
    val bodyLen = 396 + tracks.sumOf { 36 + it.indices.size * 12 }
    val bb = ByteBuffer.allocate(bodyLen).order(ByteOrder.BIG_ENDIAN)
    bb.position(395) // 128 MCN + 8 lead-in + 1 flags + 258 reserved
    bb.put(tracks.size.toByte())
    for (t in tracks) {
      bb.putLong(t.offsetSamples)
      bb.put(t.trackNumber.toByte())
      bb.position(bb.position() + 12) // ISRC
      bb.put(if (t.isAudio) 0 else 0x80.toByte())
      bb.position(bb.position() + 13) // reserved
      bb.put(t.indices.size.toByte())
      for ((idxNum, idxOffset) in t.indices) {
        bb.putLong(idxOffset)
        bb.put(idxNum.toByte())
        bb.put(0); bb.put(0); bb.put(0)
      }
    }
    return bb.array()
  }

  private fun buildFlacBytes(
    blocks: List<Pair<Int, ByteArray>>,
    prependId3Bytes: Int = 0
  ): ByteArray {
    val out = ByteArrayOutputStream()
    if (prependId3Bytes > 0) {
      val synch = ByteArray(4)
      synch[0] = ((prependId3Bytes ushr 21) and 0x7F).toByte()
      synch[1] = ((prependId3Bytes ushr 14) and 0x7F).toByte()
      synch[2] = ((prependId3Bytes ushr 7) and 0x7F).toByte()
      synch[3] = (prependId3Bytes and 0x7F).toByte()
      out.write(byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0))
      out.write(synch)
      out.write(ByteArray(prependId3Bytes))
    }
    out.write("fLaC".toByteArray(StandardCharsets.US_ASCII))
    blocks.forEachIndexed { idx, (type, payload) ->
      val isLast = idx == blocks.lastIndex
      val header0 = (if (isLast) 0x80 else 0) or (type and 0x7F)
      val len = payload.size
      out.write(header0)
      out.write((len ushr 16) and 0xFF)
      out.write((len ushr 8) and 0xFF)
      out.write(len and 0xFF)
      out.write(payload)
    }
    return out.toByteArray()
  }

  @Test
  fun parseFromFlacBytes_vorbisCommentCuesheet_parsesVietnameseTracksAndStreamInfoDuration() {
    val cueText = """
      REM GENRE "Nhạc Trịnh"
      REM DATE 1995
      PERFORMER "Khánh Ly"
      TITLE "Sơn Ca 7"
      FILE "SonCa7.wav" WAVE
        TRACK 01 AUDIO
          TITLE "Diễm Xưa"
          PERFORMER "Khánh Ly"
          INDEX 01 00:00:00
        TRACK 02 AUDIO
          TITLE "Hạ Trắng"
          INDEX 00 04:10:00
          INDEX 01 04:12:00
        TRACK 03 AUDIO
          TITLE "Cát Bụi"
          INDEX 01 08:30:00
    """.trimIndent()

    // 44.1 kHz, exact 12 minutes 00 seconds = 720 * 44100 samples
    val streamInfo = buildStreamInfoPayload(sampleRateHz = 44_100, totalSamples = 720L * 44_100L)
    val vorbis = buildVorbisCommentPayload(
      listOf(
        "ALBUM=Sơn Ca 7 (Master)",
        "ALBUMARTIST=Khánh Ly",
        "CUESHEET=$cueText"
      )
    )
    val flacBytes = buildFlacBytes(listOf(0 to streamInfo, 4 to vorbis))

    val parsed = FlacEmbeddedCueReader.parseFromFlacBytes(flacBytes, fileName = "SonCa7.flac")
    assertNotNull(parsed)
    assertEquals("Sơn Ca 7", parsed!!.albumTitle)
    assertEquals("Khánh Ly", parsed.albumPerformer)
    assertEquals("Nhạc Trịnh", parsed.genre)
    assertEquals(3, parsed.tracks.size)
    assertEquals("SonCa7.flac", parsed.tracks[0].fileName)
    assertEquals("Diễm Xưa", parsed.tracks[0].title)
    assertEquals(0L, parsed.tracks[0].startMs)
    assertEquals(252_000L, parsed.tracks[0].endMs) // Seamless boundary at Track 02 INDEX 01 (04:12:00)
    assertEquals("Hạ Trắng", parsed.tracks[1].title)
    assertEquals(252_000L, parsed.tracks[1].startMs)
    assertEquals(250_000L, parsed.tracks[1].pregapStartMs) // Track 02 INDEX 00 at 04:10:00
    assertEquals(510_000L, parsed.tracks[1].endMs)
    assertEquals("Cát Bụi", parsed.tracks[2].title)
    assertEquals(510_000L, parsed.tracks[2].startMs)
    assertEquals(720_000L, parsed.tracks[2].endMs) // Exact duration from STREAMINFO!
    assertEquals(210_000L, parsed.tracks[2].durationMs)
  }

  @Test
  fun parseFromFlacBytes_binaryCuesheetBlockType5_convertsSampleOffsetsToMs() {
    val sr = 48_000
    val totalSamples = 600L * sr // 10 minutes
    val streamInfo = buildStreamInfoPayload(sampleRateHz = sr, totalSamples = totalSamples)
    val vorbis = buildVorbisCommentPayload(
      listOf(
        "ALBUM=Live Acoustic 24-bit",
        "ALBUMARTIST=Ngô Thụy Miên",
        "GENRE=Acoustic"
      )
    )
    val binaryCue = buildBinaryCueSheetPayload(
      listOf(
        TestBinTrack(trackNumber = 1, offsetSamples = 0L, indices = listOf(1 to 0L)),
        TestBinTrack(
          trackNumber = 2,
          offsetSamples = 180L * sr, // 03:00
          indices = listOf(0 to 0L, 1 to 2L * sr) // INDEX 00 at 03:00, INDEX 01 at 03:02
        ),
        TestBinTrack(trackNumber = 3, offsetSamples = 400L * sr, indices = listOf(1 to 0L)),
        TestBinTrack(trackNumber = 170, offsetSamples = totalSamples, isAudio = false, indices = emptyList())
      )
    )

    val flacBytes = buildFlacBytes(listOf(0 to streamInfo, 4 to vorbis, 5 to binaryCue))
    val parsed = FlacEmbeddedCueReader.parseFromFlacBytes(flacBytes, fileName = "LiveAcoustic.flac")
    assertNotNull(parsed)
    assertEquals("Live Acoustic 24-bit", parsed!!.albumTitle)
    assertEquals("Ngô Thụy Miên", parsed.albumPerformer)
    assertEquals(3, parsed.tracks.size)

    assertEquals("Track 01", parsed.tracks[0].title)
    assertEquals(0L, parsed.tracks[0].startMs)
    assertEquals(182_000L, parsed.tracks[0].endMs)
    assertEquals(182_000L, parsed.tracks[0].durationMs)

    assertEquals("Track 02", parsed.tracks[1].title)
    assertEquals(182_000L, parsed.tracks[1].startMs)
    assertEquals(180_000L, parsed.tracks[1].pregapStartMs)
    assertEquals(400_000L, parsed.tracks[1].endMs)

    assertEquals("Track 03", parsed.tracks[2].title)
    assertEquals(400_000L, parsed.tracks[2].startMs)
    assertEquals(600_000L, parsed.tracks[2].endMs)
    assertEquals(200_000L, parsed.tracks[2].durationMs)
  }

  @Test
  fun readFromLocalFile_skipsPrependedId3AndLargePictureBlockBeforeVorbisCue() {
    val cueText = """
      TITLE "Album Có Ảnh Bìa Lớn"
      PERFORMER "Ca Sĩ Thử Nghiệm"
      FILE "disc.flac" WAVE
        TRACK 01 AUDIO
          TITLE "Bài Một"
          INDEX 01 00:00:00
        TRACK 02 AUDIO
          TITLE "Bài Hai"
          INDEX 01 03:30:00
    """.trimIndent()

    val streamInfo = buildStreamInfoPayload(sampleRateHz = 44_100, totalSamples = 420L * 44_100L)
    val hugePictureBlock = ByteArray(300 * 1024) { 0x5A } // 300 KB embedded cover art (block type 6)
    val vorbis = buildVorbisCommentPayload(listOf("CUESHEET=$cueText"))
    val flacBytes = buildFlacBytes(
      blocks = listOf(0 to streamInfo, 6 to hugePictureBlock, 4 to vorbis),
      prependId3Bytes = 128
    )

    val tempFile = File.createTempFile("embedded_cue_test_", ".flac")
    try {
      tempFile.writeBytes(flacBytes)
      val parsed = FlacEmbeddedCueReader.readFromLocalFile(tempFile)
      assertNotNull("Expected local reader to skip ID3 + 300 KB PICTURE block", parsed)
      assertEquals("Album Có Ảnh Bìa Lớn", parsed!!.albumTitle)
      assertEquals(2, parsed.tracks.size)
      assertEquals("Bài Một", parsed.tracks[0].title)
      assertEquals("Bài Hai", parsed.tracks[1].title)
      assertEquals(420_000L, parsed.tracks[1].endMs)
    } finally {
      tempFile.delete()
    }
  }

  @Test
  fun parseFromFlacBytes_nonFlacOrSingleTrack_returnsNull() {
    assertNull(FlacEmbeddedCueReader.parseFromFlacBytes("not a flac file".toByteArray()))
    val singleTrackCue = """
      TITLE "Single"
      FILE "single.flac" WAVE
        TRACK 01 AUDIO
          TITLE "Only One"
          INDEX 01 00:00:00
    """.trimIndent()
    val flacBytes = buildFlacBytes(
      listOf(
        0 to buildStreamInfoPayload(44_100, 180L * 44_100L),
        4 to buildVorbisCommentPayload(listOf("CUESHEET=$singleTrackCue"))
      )
    )
    assertNull(FlacEmbeddedCueReader.parseFromFlacBytes(flacBytes))
    assertTrue(FlacEmbeddedCueReader.isCloudCandidate("CDImage.FLAC", 200L * 1024 * 1024))
    assertTrue(!FlacEmbeddedCueReader.isCloudCandidate("SingleSong.flac", 30L * 1024 * 1024))
    assertTrue(!FlacEmbeddedCueReader.isCloudCandidate("Album.mp3", 200L * 1024 * 1024))
  }
}
