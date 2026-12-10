package com.cloudpulse.music.audio

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin PCM downmix/resampling & WAV container utilities used to slice a compact
 * 12-second 16 kHz mono audio clip (~375 KB, ~384 Gemini audio tokens) for fast,
 * ultra-low-token AI Speech-to-Text song identification.
 */
object WavEncoder {
  const val TARGET_SAMPLE_RATE_HZ = 16_000
  const val SPEECH_COMPACT_SAMPLE_RATE_HZ = 12_000
  const val DEFAULT_CLIP_DURATION_MS = 12_000L
  const val MULTI_WINDOW_CLIP_MS = 7_000L
  const val MAX_PCM_BYTES_12S = TARGET_SAMPLE_RATE_HZ * 2 * 12 // 384,000 bytes
  const val MAX_PCM_BYTES_COLLAGE = SPEECH_COMPACT_SAMPLE_RATE_HZ * 2 * 15 // 360,000 bytes (~15s mono 12k)

  /**
   * Plans 2 well-spaced vocal windows (`attemptIndex = 0, 1, 2...`) so a single intro/solo
   * does not fool AI, and each retry ("Nghe thêm đoạn khác") samples fresh parts of the song.
   */
  fun chooseMultiWindowStartsMs(
    currentPositionMs: Long,
    durationMs: Long,
    attemptIndex: Int = 0,
    windowMs: Long = MULTI_WINDOW_CLIP_MS
  ): List<Long> {
    val safePos = currentPositionMs.coerceAtLeast(0L)
    val safeDur = durationMs.coerceAtLeast(0L)
    if (safeDur in 1L..(windowMs * 2)) {
      return listOf(0L)
    }

    val maxStart = if (safeDur > windowMs) safeDur - windowMs else Long.MAX_VALUE
    fun clamp(ms: Long): Long = if (safeDur > 0L) ms.coerceIn(0L, maxStart) else ms.coerceAtLeast(0L)

    val rawStarts: List<Long> = when (attemptIndex.coerceAtLeast(0) % 3) {
      0 -> {
        if (safePos >= 15_000L) {
          val cur = clamp(safePos - 2_000L)
          val chorus = if (safeDur > 0L) clamp((safeDur * 0.50).toLong()) else clamp(safePos + 35_000L)
          listOf(cur, chorus)
        } else if (safeDur > 45_000L) {
          listOf(clamp((safeDur * 0.22).toLong()), clamp((safeDur * 0.52).toLong()))
        } else {
          listOf(0L, clamp(25_000L))
        }
      }
      1 -> {
        if (safeDur > 45_000L) {
          listOf(clamp((safeDur * 0.36).toLong()), clamp((safeDur * 0.68).toLong()))
        } else {
          listOf(clamp(safePos + 15_000L), clamp(safePos + 45_000L))
        }
      }
      else -> {
        if (safeDur > 45_000L) {
          listOf(clamp((safeDur * 0.14).toLong()), clamp((safeDur * 0.78).toLong()))
        } else {
          listOf(clamp(safePos + 30_000L), clamp(safePos + 60_000L))
        }
      }
    }

    // Deduplicate overlapping windows (keep at least `windowMs` apart)
    val distinct = mutableListOf<Long>()
    for (s in rawStarts) {
      if (distinct.none { kotlin.math.abs(it - s) < windowMs }) {
        distinct.add(s)
      }
    }
    return distinct.ifEmpty { listOf(clamp(safePos)) }
  }

  /**
   * Computes normalized RMS energy `[0.0..1.0]` of 16-bit LE PCM samples to detect near-silent windows.
   */
  fun computeRmsLevel(pcm16Le: ByteArray): Double {
    val sampleCount = pcm16Le.size / 2
    if (sampleCount <= 0) return 0.0
    val buf = ByteBuffer.wrap(pcm16Le, 0, sampleCount * 2).order(ByteOrder.LITTLE_ENDIAN)
    var sumSquares = 0.0
    for (i in 0 until sampleCount) {
      val s = buf.short.toDouble() / Short.MAX_VALUE.toDouble()
      sumSquares += s * s
    }
    return kotlin.math.sqrt(sumSquares / sampleCount)
  }

  /**
   * Picks the best 12-second window to listen for vocals:
   * - If playback is already >= 10s in, samples right around the user's current position (`pos - 2s`)
   * - If near the very start of a normal song (> 45s), skips typical intro instruments to `25s`
   * - Otherwise starts at `0ms`
   */
  fun chooseSnippetStartMs(
    currentPositionMs: Long,
    durationMs: Long,
    clipDurationMs: Long = DEFAULT_CLIP_DURATION_MS
  ): Long {
    val safePos = currentPositionMs.coerceAtLeast(0L)
    val safeDuration = durationMs.coerceAtLeast(0L)
    val maxStart = if (safeDuration > clipDurationMs) safeDuration - clipDurationMs else 0L

    val ideal = when {
      safePos >= 10_000L -> (safePos - 2_000L).coerceAtLeast(0L)
      safeDuration > 45_000L -> 25_000L
      else -> 0L
    }
    return if (safeDuration > 0L) ideal.coerceIn(0L, maxStart) else ideal
  }

  /**
   * Downmixes 16-bit little-endian PCM (mono or multi-channel) and resamples to 16 kHz mono 16-bit LE.
   */
  fun resamplePcm16ToMono16k(
    pcmBytes: ByteArray,
    length: Int = pcmBytes.size,
    sourceSampleRateHz: Int,
    sourceChannels: Int,
    targetSampleRateHz: Int = TARGET_SAMPLE_RATE_HZ
  ): ByteArray {
    if (length <= 0 || sourceSampleRateHz <= 0 || sourceChannels <= 0) return ByteArray(0)
    val bytesPerFrame = sourceChannels * 2
    val frameCount = length / bytesPerFrame
    if (frameCount <= 0) return ByteArray(0)

    val buf = ByteBuffer.wrap(pcmBytes, 0, frameCount * bytesPerFrame).order(ByteOrder.LITTLE_ENDIAN)
    val mono = ShortArray(frameCount)
    for (i in 0 until frameCount) {
      var sum = 0
      for (ch in 0 until sourceChannels) {
        sum += buf.short.toInt()
      }
      mono[i] = (sum / sourceChannels).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }

    if (sourceSampleRateHz == targetSampleRateHz) {
      val out = ByteBuffer.allocate(mono.size * 2).order(ByteOrder.LITTLE_ENDIAN)
      for (s in mono) out.putShort(s)
      return out.array()
    }

    val ratio = sourceSampleRateHz.toDouble() / targetSampleRateHz.toDouble()
    val outCount = (frameCount / ratio).toInt().coerceAtLeast(1)
    val out = ByteBuffer.allocate(outCount * 2).order(ByteOrder.LITTLE_ENDIAN)
    for (i in 0 until outCount) {
      val srcPos = i * ratio
      val idx0 = srcPos.toInt().coerceIn(0, frameCount - 1)
      val idx1 = (idx0 + 1).coerceIn(0, frameCount - 1)
      val frac = srcPos - idx0
      val interpolated = mono[idx0] + (mono[idx1] - mono[idx0]) * frac
      out.putShort(interpolated.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
    }
    return out.array()
  }

  /**
   * Wraps raw 16-bit little-endian mono PCM bytes with a standard 44-byte RIFF/WAVE header.
   */
  fun wrapMono16kPcmAsWav(
    monoPcm: ByteArray,
    sampleRateHz: Int = TARGET_SAMPLE_RATE_HZ
  ): ByteArray {
    val channels = 1
    val bitsPerSample = 16
    val byteRate = sampleRateHz * channels * bitsPerSample / 8
    val blockAlign = channels * bitsPerSample / 8
    val dataSize = monoPcm.size
    val chunkSize = 36 + dataSize

    val out = ByteArrayOutputStream(44 + dataSize)
    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
      put('R'.code.toByte()); put('I'.code.toByte()); put('F'.code.toByte()); put('F'.code.toByte())
      putInt(chunkSize)
      put('W'.code.toByte()); put('A'.code.toByte()); put('V'.code.toByte()); put('E'.code.toByte())
      put('f'.code.toByte()); put('m'.code.toByte()); put('t'.code.toByte()); put(' '.code.toByte())
      putInt(16) // PCM subchunk size
      putShort(1) // PCM format
      putShort(channels.toShort())
      putInt(sampleRateHz)
      putInt(byteRate)
      putShort(blockAlign.toShort())
      putShort(bitsPerSample.toShort())
      put('d'.code.toByte()); put('a'.code.toByte()); put('t'.code.toByte()); put('a'.code.toByte())
      putInt(dataSize)
    }
    out.write(header.array())
    out.write(monoPcm)
    return out.toByteArray()
  }
}
