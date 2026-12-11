package com.cloudpulse.music.sync

import com.cloudpulse.music.domain.lyrics.LyricsSourceMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsSyncCodecTest {

  @Test
  fun buildTrackFingerprint_matchesCloudFilesRegardlessOfLocalUuid() {
    val phoneFp = LyricsSyncCodec.buildTrackFingerprint(
      provider = "google_drive",
      remoteFileId = "1aBcDeFgHiJkLmN",
      title = "Track 01",
      artist = "Unknown"
    )
    val tvFp = LyricsSyncCodec.buildTrackFingerprint(
      provider = "GOOGLE_DRIVE",
      remoteFileId = "1aBcDeFgHiJkLmN",
      title = "Nữ Nhi Tình",
      artist = "La Chấn Hoan"
    )
    assertEquals("google_drive:1aBcDeFgHiJkLmN", phoneFp)
    assertEquals(phoneFp, tvFp)
    assertEquals(
      LyricsSyncCodec.deterministicRowUuid("user-1", phoneFp),
      LyricsSyncCodec.deterministicRowUuid("user-1", tvFp)
    )
  }

  @Test
  fun shouldRemoteWin_prioritizesCuratedAndManualLyricsOverAutoLrcLib() {
    // Automated TV lrclib lookup with newer timestamp MUST NOT overwrite user-picked Phone lyrics!
    assertFalse(
      LyricsSyncCodec.shouldRemoteWin(
        localSource = LyricsSourceMeta.encode("user_picked", "Nữ Nhi Tình", "Ngô Tĩnh"),
        localUpdatedAtMs = 1_000L,
        localHasSynced = true,
        remoteSource = LyricsSourceMeta.encode("lrclib", "Wrong Song", "Other"),
        remoteUpdatedAtMs = 9_999L,
        remoteHasSynced = true
      )
    )

    // Manual Phone lyrics MUST win over TV auto-lookup even if older
    assertTrue(
      LyricsSyncCodec.shouldRemoteWin(
        localSource = LyricsSourceMeta.encode("lrclib", "Auto", null),
        localUpdatedAtMs = 9_999L,
        localHasSynced = true,
        remoteSource = "manual",
        remoteUpdatedAtMs = 1_000L,
        remoteHasSynced = true
      )
    )

    // Same confidence: synced .lrc beats plain-only; if both synced, newer timestamp wins (e.g. offset adjusted)
    assertTrue(
      LyricsSyncCodec.shouldRemoteWin(
        localSource = "user_picked",
        localUpdatedAtMs = 2_000L,
        localHasSynced = false,
        remoteSource = "user_picked",
        remoteUpdatedAtMs = 1_000L,
        remoteHasSynced = true
      )
    )
    assertTrue(
      LyricsSyncCodec.shouldRemoteWin(
        localSource = "user_picked",
        localUpdatedAtMs = 2_000L,
        localHasSynced = true,
        remoteSource = "user_picked",
        remoteUpdatedAtMs = 5_000L,
        remoteHasSynced = true
      )
    )
  }
}
