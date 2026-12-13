package com.cloudpulse.music.domain.model

import com.cloudpulse.music.data.local.TrackEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.Normalizer

class AlbumDuplicateFinderTest {

  private fun track(
    id: String,
    title: String,
    artist: String = "Sơn Tùng M-TP",
    album: String = "Tuyển Tập",
    mimeType: String? = "audio/mpeg",
    fileSizeBytes: Long = 5_000_000L,
    bitrateKbps: Int? = null,
    sampleRateHz: Int? = null,
    durationMs: Long = 240_000L,
    remoteFileId: String = "remote_$id",
    downloadState: String = DownloadState.NOT_DOWNLOADED.name,
    isFavorite: Boolean = false,
    playCount: Int = 0
  ) = TrackEntity(
    id = id,
    provider = CloudProviderType.GOOGLE_DRIVE.dbValue,
    remoteFileId = remoteFileId,
    title = title,
    artist = artist,
    album = album,
    mimeType = mimeType,
    fileSizeBytes = fileSizeBytes,
    bitrateKbps = bitrateKbps,
    sampleRateHz = sampleRateHz,
    durationMs = durationMs,
    downloadState = downloadState,
    isFavorite = isFavorite,
    playCount = playCount
  )

  @Test
  fun normalizeTitleKey_stripsTrackNumbersExtensionsCopyAndQualityTags() {
    val base = AlbumDuplicateFinder.normalizeTitleKey("Lạc Trôi")
    assertEquals(base, AlbumDuplicateFinder.normalizeTitleKey("01. Lạc Trôi"))
    assertEquals(base, AlbumDuplicateFinder.normalizeTitleKey("01 - Lạc Trôi.flac"))
    assertEquals(base, AlbumDuplicateFinder.normalizeTitleKey("1_Lạc Trôi (1).mp3"))
    assertEquals(base, AlbumDuplicateFinder.normalizeTitleKey("Lạc Trôi [FLAC]"))
    assertEquals(base, AlbumDuplicateFinder.normalizeTitleKey("Lạc Trôi (320kbps)"))
    assertEquals(base, AlbumDuplicateFinder.normalizeTitleKey("Lạc Trôi - Lossless"))
    assertEquals(base, AlbumDuplicateFinder.normalizeTitleKey("CD1 - 01. Lạc Trôi (24bit/96kHz)"))

    // Vietnamese NFC vs NFD normalization should match
    val nfd = Normalizer.normalize("Lạc Trôi", Normalizer.Form.NFD)
    assertEquals(base, AlbumDuplicateFinder.normalizeTitleKey(nfd))

    // Embedded artist prefix/suffix matches cleanly when artist matches
    assertEquals(base, AlbumDuplicateFinder.normalizeTitleKey("Sơn Tùng M-TP - Lạc Trôi", "Sơn Tùng M-TP"))
  }

  @Test
  fun normalizeTitleKey_preservesDistinctVersionsAndVietnameseDiacritics() {
    val orig = AlbumDuplicateFinder.normalizeTitleKey("Lạc Trôi")
    val remix = AlbumDuplicateFinder.normalizeTitleKey("Lạc Trôi (Remix)")
    val live = AlbumDuplicateFinder.normalizeTitleKey("Lạc Trôi (Live)")
    val acoustic = AlbumDuplicateFinder.normalizeTitleKey("Lạc Trôi (Acoustic)")
    val karaoke = AlbumDuplicateFinder.normalizeTitleKey("Lạc Trôi (Karaoke)")

    assertTrue(orig != remix)
    assertTrue(orig != live)
    assertTrue(orig != acoustic)
    assertTrue(orig != karaoke)

    // Distinct Vietnamese words with different diacritics must NOT collide
    assertTrue(AlbumDuplicateFinder.normalizeTitleKey("Mơ") != AlbumDuplicateFinder.normalizeTitleKey("Mở"))

    // Numeric song titles must NOT be stripped away
    assertEquals("2002", AlbumDuplicateFinder.normalizeTitleKey("2002"))
    assertEquals("7 rings", AlbumDuplicateFinder.normalizeTitleKey("7 Rings"))
  }

  @Test
  fun findDuplicatesInAlbum_keepsLosslessOverLossy() {
    val mp3 = track(
      id = "t_mp3",
      title = "01. Em Của Ngày Hôm Qua.mp3",
      mimeType = "audio/mpeg",
      bitrateKbps = 320,
      fileSizeBytes = 9_600_000L
    )
    val flac = track(
      id = "t_flac",
      title = "01. Em Của Ngày Hôm Qua.flac",
      mimeType = "audio/flac",
      bitrateKbps = 920,
      fileSizeBytes = 28_000_000L
    )
    val unique = track(id = "t_unique", title = "Nơi Này Có Anh")

    val album = AlbumGrouper.groupTracks(listOf(mp3, flac, unique)).single()
    val report = AlbumDuplicateFinder.findDuplicatesInAlbum(album)

    assertNotNull(report)
    assertEquals(1, report!!.groups.size)
    assertEquals(1, report.duplicateTrackCount)
    assertEquals("t_flac", report.groups.first().recommendedKeep.id)
    assertEquals(setOf("t_mp3"), report.recommendedDeleteIds)
  }

  @Test
  fun rankByQualityDesc_prefersHigherUnplayedFileSizeOverPlayedLowBitrate() {
    // Played 128kbps MP3 has explicit bitrateKbps & sampleRateHz populated
    val playedLow = track(
      id = "low_128",
      title = "Chạy Ngay Đi",
      mimeType = "audio/mpeg",
      bitrateKbps = 128,
      sampleRateHz = 44100,
      durationMs = 240_000L,
      fileSizeBytes = 3_840_000L
    )
    // Unplayed 320kbps MP3 from Google Drive only has fileSizeBytes so far
    val unplayedHigh = track(
      id = "high_320",
      title = "Chạy Ngay Đi (1)",
      mimeType = "audio/mpeg",
      bitrateKbps = null,
      sampleRateHz = null,
      durationMs = 0L,
      fileSizeBytes = 9_600_000L
    )

    val ranked = AlbumDuplicateFinder.rankByQualityDesc(listOf(playedLow, unplayedHigh))
    assertEquals("high_320", ranked.first().id)
    assertEquals("low_128", ranked.last().id)
  }

  @Test
  fun rankByQualityDesc_usesOfflineAndFavoriteAsTieBreakersForIdenticalQuality() {
    val plain = track(
      id = "b_plain",
      title = "Nắng Ấm Xa Dần",
      mimeType = "audio/mpeg",
      bitrateKbps = 320,
      fileSizeBytes = 8_000_000L
    )
    val downloadedFav = track(
      id = "a_fav",
      title = "Nắng Ấm Xa Dần (1)",
      mimeType = "audio/mpeg",
      bitrateKbps = 320,
      fileSizeBytes = 8_000_000L,
      downloadState = DownloadState.DOWNLOADED.name,
      isFavorite = true
    )

    val ranked = AlbumDuplicateFinder.rankByQualityDesc(listOf(plain, downloadedFav))
    assertEquals("a_fav", ranked.first().id)
  }

  @Test
  fun findDuplicatesAcrossAlbums_aggregatesOnlyAlbumsWithWithinAlbumDuplicates() {
    val tracks = listOf(
      // Album A: 2 duplicates of same song
      track(id = "a1", title = "Song X", album = "Album A", mimeType = "audio/flac", fileSizeBytes = 30_000_000L),
      track(id = "a2", title = "Song X (1)", album = "Album A", mimeType = "audio/mpeg", fileSizeBytes = 5_000_000L),
      track(id = "a3", title = "Song X [128kbps]", album = "Album A", mimeType = "audio/mpeg", fileSizeBytes = 3_000_000L),
      // Album B: same song name as Album A, but NO duplicates inside Album B itself
      track(id = "b1", title = "Song X", album = "Album B", mimeType = "audio/mpeg", fileSizeBytes = 5_000_000L),
      track(id = "b2", title = "Song Y", album = "Album B", mimeType = "audio/mpeg", fileSizeBytes = 5_000_000L)
    )

    val albums = AlbumGrouper.groupTracks(tracks)
    val summary = AlbumDuplicateFinder.findDuplicatesAcrossAlbums(albums)

    assertTrue(summary.hasDuplicates)
    assertEquals(1, summary.affectedAlbumCount)
    assertEquals(2, summary.totalDuplicateTrackCount)
    assertEquals(setOf("a2", "a3"), summary.recommendedDeleteIds)
    assertEquals(8_000_000L, summary.estimatedReclaimableBytes)

    val cleanAlbum = albums.first { it.name == "Album B" }
    assertNull(AlbumDuplicateFinder.findDuplicatesInAlbum(cleanAlbum))
  }

  @Test
  fun findDuplicatesAcrossAlbums_returnsEmptySummaryWhenNoDuplicatesExist() {
    val albums = AlbumGrouper.groupTracks(
      listOf(
        track(id = "1", title = "Bài 1", album = "Album 1"),
        track(id = "2", title = "Bài 2", album = "Album 1")
      )
    )
    val summary = AlbumDuplicateFinder.findDuplicatesAcrossAlbums(albums)
    assertFalse(summary.hasDuplicates)
    assertEquals(0, summary.totalDuplicateTrackCount)
  }

  @Test
  fun splitFilenameArtistAndTitle_handlesVietnameseNumberedTitleDashArtist() {
    assertEquals(
      "Duong Hong Loan" to "02. Boi Bac",
      AlbumDuplicateFinder.splitFilenameArtistAndTitle("02. Boi Bac - Duong Hong Loan", "Google Drive")
    )
    assertEquals(
      "Duong Hong Loan" to "09. Nhung Chieu Mua Yeu Dau",
      AlbumDuplicateFinder.splitFilenameArtistAndTitle("09. Nhung Chieu Mua Yeu Dau - Duong Hong Loan", "Google Drive")
    )
    assertEquals(
      "Duong Hong Loan" to "[01] Sau Le Bong",
      AlbumDuplicateFinder.splitFilenameArtistAndTitle("[01] Sau Le Bong - Duong Hong Loan", "Google Drive")
    )
    assertEquals(
      "Duong Hong Loan" to "02 Boi Bac",
      AlbumDuplicateFinder.splitFilenameArtistAndTitle("02 Boi Bac - Duong Hong Loan", "Google Drive")
    )
    // Standard "Artist - Title" and pure numeric "01 - Title" remain untouched
    assertEquals(
      "Khánh Ly" to "Diễm Xưa",
      AlbumDuplicateFinder.splitFilenameArtistAndTitle("Khánh Ly - Diễm Xưa", "Google Drive")
    )
    assertEquals(
      "Google Drive" to "Diễm Xưa",
      AlbumDuplicateFinder.splitFilenameArtistAndTitle("01 - Diễm Xưa", "Google Drive")
    )
  }

  @Test
  fun findDuplicatesInAlbum_avoidsFalsePositivesOnInvertedNamingAndDistinctArtists() {
    // Exact real-world case: inverted tracks already in DB (title = "Duong Hong Loan", artist = "02. Song")
    val invertedDistinct = listOf(
      track(id = "d1", title = "Duong Hong Loan", artist = "02. Co Ut Theo Chong", album = "Tuyển Tập DHL", mimeType = "audio/flac", fileSizeBytes = 32_000_000L),
      track(id = "d2", title = "Duong Hong Loan", artist = "02. Boi Bac", album = "Tuyển Tập DHL", mimeType = "audio/flac", fileSizeBytes = 35_600_000L),
      track(id = "d3", title = "Duong Hong Loan", artist = "09. Nhung Chieu Mua Yeu Dau", album = "Tuyển Tập DHL", mimeType = "audio/flac", fileSizeBytes = 31_000_000L),
      track(id = "d4", title = "Duong Hong Loan", artist = "01. Yeu Mot Minh", album = "Tuyển Tập DHL", mimeType = "audio/flac", fileSizeBytes = 29_000_000L),
      track(id = "d5", title = "Duong Hong Loan", artist = "02. Duyen Phan", album = "Tuyển Tập DHL", mimeType = "audio/flac", fileSizeBytes = 33_000_000L)
    )
    val cleanInvertedAlbum = AlbumGrouper.groupTracks(invertedDistinct).single()
    assertNull("Distinct inverted tracks must NOT be flagged as duplicates", AlbumDuplicateFinder.findDuplicatesInAlbum(cleanInvertedAlbum))

    // Adding a real MP3 duplicate of "02. Boi Bac" detects ONLY that 1 duplicate and keeps the FLAC
    val realMp3Dup = track(
      id = "d2_mp3",
      title = "Duong Hong Loan",
      artist = "02. Boi Bac",
      album = "Tuyển Tập DHL",
      mimeType = "audio/mpeg",
      fileSizeBytes = 8_000_000L
    )
    val withRealDupAlbum = AlbumGrouper.groupTracks(invertedDistinct + realMp3Dup).single()
    val report = AlbumDuplicateFinder.findDuplicatesInAlbum(withRealDupAlbum)
    assertNotNull(report)
    assertEquals(1, report!!.duplicateTrackCount)
    assertEquals("d2", report.groups.single().recommendedKeep.id)
    assertEquals(setOf("d2_mp3"), report.recommendedDeleteIds)

    // Compilation album: same song title sung by two different artists -> NOT duplicates
    val compilation = AlbumGrouper.groupTracks(
      listOf(
        track(id = "c1", title = "Duyên Phận", artist = "Như Quỳnh", album = "Bolero Tuyển Chọn"),
        track(id = "c2", title = "Duyên Phận", artist = "Dương Hồng Loan", album = "Bolero Tuyển Chọn")
      )
    ).single()
    assertNull("Same title by distinct singers must NOT be duplicates", AlbumDuplicateFinder.findDuplicatesInAlbum(compilation))

    // Wildly different durations (> 45s) with same title -> NOT duplicates (e.g. single vs medley)
    val diffDuration = AlbumGrouper.groupTracks(
      listOf(
        track(id = "m1", title = "Liên Khúc Buồn", artist = "Ca Sĩ A", album = "Album M", durationMs = 210_000L),
        track(id = "m2", title = "Liên Khúc Buồn", artist = "Ca Sĩ A", album = "Album M", durationMs = 540_000L)
      )
    ).single()
    assertNull("Tracks differing by >45s must NOT be duplicates", AlbumDuplicateFinder.findDuplicatesInAlbum(diffDuration))
  }
}
