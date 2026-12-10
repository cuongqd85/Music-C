package com.cloudpulse.music.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFormatHelperTest {

  @Test
  fun detectBadge_identifiesLosslessAndLossyFormats() {
    val flac = AudioFormatHelper.detectBadge("audio/flac")
    assertEquals("FLAC", flac?.codecLabel)
    assertTrue(flac?.isLossless == true)

    val wav = AudioFormatHelper.detectBadge("audio/x-wav")
    assertEquals("WAV", wav?.codecLabel)
    assertTrue(wav?.isLossless == true)

    val mp3 = AudioFormatHelper.detectBadge("audio/mpeg")
    assertEquals("MP3", mp3?.codecLabel)
    assertFalse(mp3?.isLossless == true)

    val aac = AudioFormatHelper.detectBadge("audio/mp4a-latm")
    assertEquals("AAC", aac?.codecLabel)
    assertFalse(aac?.isLossless == true)

    val fromExt = AudioFormatHelper.detectBadge(null, "https://cdn.example.com/song.opus?dl=1")
    assertEquals("OPUS", fromExt?.codecLabel)
    assertFalse(fromExt?.isLossless == true)

    assertNull(AudioFormatHelper.detectBadge(null, "https://cdn.example.com/noext"))
  }

  @Test
  fun formatFileSize_formatsBytesKbMbGbCleanly() {
    assertNull(AudioFormatHelper.formatFileSize(0L))
    assertNull(AudioFormatHelper.formatFileSize(-10L))
    assertEquals("512 B", AudioFormatHelper.formatFileSize(512L))
    assertEquals("450 KB", AudioFormatHelper.formatFileSize(450L * 1024L))
    assertEquals("8.5 MB", AudioFormatHelper.formatFileSize((8.5 * 1024 * 1024).toLong()))
    assertEquals("1.25 GB", AudioFormatHelper.formatFileSize((1.25 * 1024 * 1024 * 1024).toLong()))
  }

  @Test
  fun formatSpecLine_combinesCodecSizeSampleRateAndBitrate() {
    val lossless = AudioFormatHelper.formatSpecLine(
      mimeType = "audio/flac",
      fileSizeBytes = 34_000_000L,
      bitrateKbps = 1411,
      sampleRateHz = 96000,
      includeLosslessTag = true
    )
    assertEquals("FLAC Lossless • 32.4 MB • 96 kHz • 1411 kbps", lossless)

    val mp3 = AudioFormatHelper.formatSpecLine(
      mimeType = "audio/mpeg",
      fileSizeBytes = 8_600_000L,
      bitrateKbps = 320,
      sampleRateHz = 44100
    )
    assertEquals("MP3 • 8.2 MB • 44.1 kHz • 320 kbps", mp3)

    assertNull(AudioFormatHelper.formatSpecLine(null, 0L))
  }
}
