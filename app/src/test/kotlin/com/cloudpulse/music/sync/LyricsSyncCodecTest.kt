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

  @Test
  fun studioLocked_beatsAllOtherSourcesAndCannotBeOverwrittenByAutoOrManual() {
    assertTrue(LyricsSyncCodec.isStudioLocked("studio_locked"))
    val meta = LyricsSourceMeta.decode("studio_locked")
    assertTrue(meta.isStudioLocked)
    assertEquals("🔒 Studio", meta.displayOrigin)

    // Remote studio_locked beats even a newer manual local record
    assertTrue(
      LyricsSyncCodec.shouldRemoteWin(
        localSource = "manual",
        localUpdatedAtMs = 99_999L,
        localHasSynced = true,
        remoteSource = "studio_locked",
        remoteUpdatedAtMs = 1_000L,
        remoteHasSynced = true
      )
    )

    // Non-studio remote (manual/user_picked/lrclib) NEVER overwrites local studio_locked
    assertFalse(
      LyricsSyncCodec.shouldRemoteWin(
        localSource = "studio_locked",
        localUpdatedAtMs = 1_000L,
        localHasSynced = true,
        remoteSource = "manual",
        remoteUpdatedAtMs = 99_999L,
        remoteHasSynced = true
      )
    )

    // Newer studio_locked beats older studio_locked
    assertTrue(
      LyricsSyncCodec.shouldRemoteWin(
        localSource = "studio_locked",
        localUpdatedAtMs = 1_000L,
        localHasSynced = true,
        remoteSource = "studio_locked",
        remoteUpdatedAtMs = 5_000L,
        remoteHasSynced = true
      )
    )
  }

  @Test
  fun buildTrackFingerprint_separatesCueTracksSharingSameDiscFile() {
    val regularFp = LyricsSyncCodec.buildTrackFingerprint("google_drive", "disc_file_01", cueTrackNumber = 0)
    val cue1Fp = LyricsSyncCodec.buildTrackFingerprint("google_drive", "disc_file_01", cueTrackNumber = 1)
    val cue2Fp = LyricsSyncCodec.buildTrackFingerprint("google_drive", "disc_file_01", cueTrackNumber = 2)

    assertEquals("google_drive:disc_file_01", regularFp)
    assertEquals("google_drive:disc_file_01#cue:1", cue1Fp)
    assertEquals("google_drive:disc_file_01#cue:2", cue2Fp)
    assertFalse(cue1Fp == cue2Fp)
    assertFalse(
      LyricsSyncCodec.deterministicRowUuid("user-1", cue1Fp) ==
        LyricsSyncCodec.deterministicRowUuid("user-1", cue2Fp)
    )
  }
}
