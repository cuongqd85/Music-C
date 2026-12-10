package com.cloudpulse.music.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavEncoderTest {

  @Test
  fun chooseSnippetStartMs_skipsIntroAndFollowsPlaybackPosition() {
    // At start of a 3-minute song -> jumps to 25s where vocals usually start
    assertEquals(25_000L, WavEncoder.chooseSnippetStartMs(currentPositionMs = 2_000L, durationMs = 180_000L))
    // Mid-song at 52s -> samples right around 50s
    assertEquals(50_000L, WavEncoder.chooseSnippetStartMs(currentPositionMs = 52_000L, durationMs = 180_000L))
    // Near end of song -> clamps so a full 12s clip fits
    assertEquals(168_000L, WavEncoder.chooseSnippetStartMs(currentPositionMs = 175_000L, durationMs = 180_000L))
    // Short clip < 45s at start -> starts from 0
    assertEquals(0L, WavEncoder.chooseSnippetStartMs(currentPositionMs = 0L, durationMs = 30_000L))
  }

  @Test
  fun resampleAndWrapWav_producesValidRiffWave16kMonoHeader() {
    // 1 second of stereo 48kHz PCM (48000 frames * 2 channels * 2 bytes)
    val stereo48k = ByteArray(48_000 * 4)
    val bb = ByteBuffer.wrap(stereo48k).order(ByteOrder.LITTLE_ENDIAN)
    for (i in 0 until 48_000) {
      bb.putShort(1000)
      bb.putShort(3000)
    }

    val mono16k = WavEncoder.resamplePcm16ToMono16k(
      pcmBytes = stereo48k,
      sourceSampleRateHz = 48_000,
      sourceChannels = 2
    )
    // 1 second at 16 kHz mono 16-bit = 32,000 bytes
    assertEquals(32_000, mono16k.size)
    // Downmixed average of (1000, 3000) = 2000
    val firstSample = ByteBuffer.wrap(mono16k, 0, 2).order(ByteOrder.LITTLE_ENDIAN).short
    assertEquals(2000.toShort(), firstSample)

    val wav = WavEncoder.wrapMono16kPcmAsWav(mono16k)
    assertEquals(44 + 32_000, wav.size)
    assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
    assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
    val headerBuf = ByteBuffer.wrap(wav, 0, 44).order(ByteOrder.LITTLE_ENDIAN)
    assertEquals(1.toShort(), headerBuf.getShort(22)) // mono
    assertEquals(16_000, headerBuf.getInt(24)) // 16 kHz
    assertEquals(32_000, headerBuf.getInt(40)) // data size
    assertTrue(wav.size <= WavEncoder.MAX_PCM_BYTES_12S + 44)
  }

  @Test
  fun chooseMultiWindowStartsMs_samplesTwoFreshNonOverlappingWindowsPerAttempt() {
    val dur = 240_000L
    val a0 = WavEncoder.chooseMultiWindowStartsMs(currentPositionMs = 5_000L, durationMs = dur, attemptIndex = 0)
    val a1 = WavEncoder.chooseMultiWindowStartsMs(currentPositionMs = 5_000L, durationMs = dur, attemptIndex = 1)
    val a2 = WavEncoder.chooseMultiWindowStartsMs(currentPositionMs = 5_000L, durationMs = dur, attemptIndex = 2)

    assertEquals(2, a0.size)
    assertEquals(2, a1.size)
    assertEquals(2, a2.size)
    assertTrue(kotlin.math.abs(a0[0] - a0[1]) >= WavEncoder.MULTI_WINDOW_CLIP_MS)
    assertTrue(a0 != a1 && a1 != a2)

    val silent = ByteArray(1000)
    assertEquals(0.0, WavEncoder.computeRmsLevel(silent), 0.0001)
  }
}
