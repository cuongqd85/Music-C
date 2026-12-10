package com.cloudpulse.music.playback

import com.cloudpulse.music.download.OfflineDownloadManager
import com.cloudpulse.music.download.OfflineDownloadWorker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerAndSpeedTest {

  @Test
  fun playbackSpeed_snapsCleanlyToPointZeroFiveSteps() {
    assertEquals(0.50f, PlaybackSpeedHelper.snapToStep(0.10f), 0.0001f)
    assertEquals(0.50f, PlaybackSpeedHelper.snapToStep(0.50f), 0.0001f)
    assertEquals(1.00f, PlaybackSpeedHelper.snapToStep(Float.NaN), 0.0001f)
    assertEquals(1.10f, PlaybackSpeedHelper.snapToStep(1.12f), 0.0001f)
    assertEquals(1.15f, PlaybackSpeedHelper.snapToStep(1.13f), 0.0001f)
    assertEquals(1.25f, PlaybackSpeedHelper.snapToStep(1.274f), 0.0001f)
    assertEquals(1.30f, PlaybackSpeedHelper.snapToStep(1.276f), 0.0001f)
    assertEquals(2.00f, PlaybackSpeedHelper.snapToStep(3.50f), 0.0001f)
  }

  @Test
  fun playbackSpeed_stepByRespectsBoundsAndStepSize() {
    assertEquals(1.05f, PlaybackSpeedHelper.stepBy(1.00f, +1), 0.0001f)
    assertEquals(0.95f, PlaybackSpeedHelper.stepBy(1.00f, -1), 0.0001f)
    assertEquals(0.50f, PlaybackSpeedHelper.stepBy(0.50f, -1), 0.0001f)
    assertEquals(2.00f, PlaybackSpeedHelper.stepBy(2.00f, +1), 0.0001f)
  }

  @Test
  fun playbackSpeed_formatsDisplayLabelsCleanly() {
    assertEquals("0.5x", PlaybackSpeedHelper.formatSpeed(0.50f))
    assertEquals("1.0x", PlaybackSpeedHelper.formatSpeed(1.00f))
    assertEquals("1.05x", PlaybackSpeedHelper.formatSpeed(1.05f))
    assertEquals("1.25x", PlaybackSpeedHelper.formatSpeed(1.25f))
    assertEquals("2.0x", PlaybackSpeedHelper.formatSpeed(2.00f))
  }

  @Test
  fun sleepTimer_countdownAndRemainingCalculationWorkAccurately() {
    assertEquals(900_000L, SleepTimerLogic.minutesToMs(15))
    assertEquals(60_000L, SleepTimerLogic.minutesToMs(0))

    assertEquals(45_000L, SleepTimerLogic.calculateRemainingMs(targetEndTimeMs = 100_000L, nowMs = 55_000L))
    assertEquals(0L, SleepTimerLogic.calculateRemainingMs(targetEndTimeMs = 100_000L, nowMs = 120_000L))

    assertEquals("00:00", SleepTimerLogic.formatCountdown(0L))
    assertEquals("00:01", SleepTimerLogic.formatCountdown(100L))
    assertEquals("15:00", SleepTimerLogic.formatCountdown(900_000L))
    assertEquals("1:00:00", SleepTimerLogic.formatCountdown(3_600_000L))
  }

  @Test
  fun sleepTimer_fadeOutCurveDecreasesMonotonicallyToZero() {
    val curve = SleepTimerLogic.computeFadeOutVolumes(initialVolume = 0.8f, steps = 15)
    assertEquals(15, curve.size)
    assertTrue(curve.first() < 0.8f)
    assertEquals(0f, curve.last(), 0.0001f)
    for (i in 1 until curve.size) {
      assertTrue("Expected strictly decreasing fade curve at step $i", curve[i] <= curve[i - 1])
    }
  }

  @Test
  fun sleepTimer_chipLabelsReflectActiveStates() {
    assertEquals("Hẹn giờ", SleepTimerLogic.formatChipLabel(SleepTimerState()))
    assertEquals(
      "05:00",
      SleepTimerLogic.formatChipLabel(SleepTimerState(SleepTimerMode.COUNTDOWN, 300_000L))
    )
    assertEquals(
      "Hết bài",
      SleepTimerLogic.formatChipLabel(SleepTimerState(SleepTimerMode.END_OF_TRACK))
    )
    assertEquals(
      "Đang tắt...",
      SleepTimerLogic.formatChipLabel(SleepTimerState(SleepTimerMode.COUNTDOWN, 0L, isFadingOut = true))
    )
  }

  @Test
  fun offlineDownloadHelpers_resolveExtensionsAndFormatBytes() {
    assertEquals("flac", OfflineDownloadWorker.resolveAudioExtension("audio/flac", "https://example.com/a", "Song"))
    assertEquals("m4a", OfflineDownloadWorker.resolveAudioExtension(null, "https://example.com/track.m4a?dl=1", "Song"))
    assertEquals("mp3", OfflineDownloadWorker.resolveAudioExtension(null, "https://drive.google.com/uc?id=123", "Song"))

    assertEquals("0 B", OfflineDownloadManager.formatBytes(0L))
    assertEquals("512 B", OfflineDownloadManager.formatBytes(512L))
    assertEquals("2.0 KB", OfflineDownloadManager.formatBytes(2048L))
    assertEquals("5.0 MB", OfflineDownloadManager.formatBytes(5L * 1024L * 1024L))
  }
}
