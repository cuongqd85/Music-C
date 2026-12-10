package com.cloudpulse.music.domain.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class EmbeddedLyricsReaderTest {

  @Test
  fun parseFromHeaderBytes_extractsFlacVorbisCommentLyrics() {
    val vendor = "reference libFLAC".toByteArray(StandardCharsets.UTF_8)
    val c1 = "TITLE=Diễm Xưa".toByteArray(StandardCharsets.UTF_8)
    val c2 = "LYRICS=[00:10.00]Mưa vẫn mưa bay trên tầng tháp cổ".toByteArray(StandardCharsets.UTF_8)

    val vorbisBuf = ByteArrayOutputStream().apply {
      write(intLe(vendor.size)); write(vendor)
      write(intLe(2))
      write(intLe(c1.size)); write(c1)
      write(intLe(c2.size)); write(c2)
    }.toByteArray()

    val flacHeader = ByteArrayOutputStream().apply {
      write("fLaC".toByteArray(StandardCharsets.US_ASCII))
      // Last block (0x80) | blockType 4 (VORBIS_COMMENT)
      write(0x80 or 4)
      write((vorbisBuf.size shr 16) and 0xFF)
      write((vorbisBuf.size shr 8) and 0xFF)
      write(vorbisBuf.size and 0xFF)
      write(vorbisBuf)
    }.toByteArray()

    val result = EmbeddedLyricsReader.parseFromHeaderBytes(flacHeader)
    assertNotNull(result)
    assertEquals("flac_vorbis", result!!.sourceTag)
    assertEquals("[00:10.00]Mưa vẫn mưa bay trên tầng tháp cổ", result.rawText)
  }

  @Test
  fun parseFromHeaderBytes_extractsId3v23Utf8UsltLyrics() {
    val lyricText = "Listen to the rhythm of the falling rain"
    val usltPayload = ByteArrayOutputStream().apply {
      write(3) // UTF-8
      write("eng".toByteArray(StandardCharsets.US_ASCII))
      write(0) // empty descriptor null terminator
      write(lyricText.toByteArray(StandardCharsets.UTF_8))
    }.toByteArray()

    val frame = ByteArrayOutputStream().apply {
      write("USLT".toByteArray(StandardCharsets.ISO_8859_1))
      write(intBe(usltPayload.size))
      write(0); write(0) // flags
      write(usltPayload)
    }.toByteArray()

    val tagSize = frame.size
    val mp3Header = ByteArrayOutputStream().apply {
      write("ID3".toByteArray(StandardCharsets.ISO_8859_1))
      write(3); write(0); write(0) // ID3v2.3, no flags
      write(synchsafe(tagSize))
      write(frame)
    }.toByteArray()

    val result = EmbeddedLyricsReader.parseFromHeaderBytes(mp3Header)
    assertNotNull(result)
    assertEquals("id3_uslt", result!!.sourceTag)
    assertEquals(lyricText, result.rawText)
  }

  @Test
  fun parseFromHeaderBytes_returnsNullForNonTaggedData() {
    assertNull(EmbeddedLyricsReader.parseFromHeaderBytes(ByteArray(32)))
  }

  private fun intLe(v: Int): ByteArray =
    ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()

  private fun intBe(v: Int): ByteArray =
    ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(v).array()

  private fun synchsafe(v: Int): ByteArray = byteArrayOf(
    ((v shr 21) and 0x7F).toByte(),
    ((v shr 14) and 0x7F).toByte(),
    ((v shr 7) and 0x7F).toByte(),
    (v and 0x7F).toByte()
  )
}
