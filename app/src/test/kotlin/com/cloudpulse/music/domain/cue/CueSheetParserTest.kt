package com.cloudpulse.music.domain.cue

import com.cloudpulse.music.cloud.CloudItem
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.model.AlbumTrackOrder
import com.cloudpulse.music.domain.model.CloudProviderType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class CueSheetParserTest {

  private val vietnameseMultiTrackCue = """
    REM GENRE "Nhạc Trữ Tình"
    REM DATE 1974
    PERFORMER "Khánh Ly"
    TITLE "Sơn Ca 7 - Tình Khúc Trịnh Công Sơn"
    FILE "Khanh Ly - Son Ca 7.flac" WAVE
      TRACK 01 AUDIO
        TITLE "Diễm Xưa"
        PERFORMER "Khánh Ly"
        INDEX 00 00:00:00
        INDEX 01 00:00:32
      TRACK 02 AUDIO
        TITLE "Hạ Trắng"
        PERFORMER "Khánh Ly"
        INDEX 00 04:12:00
        INDEX 01 04:14:38
      TRACK 03 AUDIO
        TITLE "Biển Nhớ"
        INDEX 01 09:05:15
      TRACK 04 AUDIO
        TITLE "Ướt Mi"
        PERFORMER "Khánh Ly & Lệ Thu"
        INDEX 01 14:30:00
  """.trimIndent()

  @Test
  fun cueTimeToMs_converts75FramesPerSecondWithMillisecondPrecision() {
    assertEquals(0L, CueSheetParser.cueTimeToMs(0, 0, 0))
    assertEquals(427L, CueSheetParser.cueTimeToMs(0, 0, 32)) // 32/75 = 0.42667s -> 427 ms
    assertEquals(1000L, CueSheetParser.cueTimeToMs(0, 1, 0))
    assertEquals(62_400L, CueSheetParser.cueTimeToMs(1, 2, 30)) // 62.400s exact
    assertEquals(254_507L, CueSheetParser.cueTimeToMs(4, 14, 38)) // 254s + 38/75s = 254506.67ms -> 254507 ms
    // Long CD (> 60 minutes)
    assertEquals(4_335_507L, CueSheetParser.cueTimeToMs(72, 15, 38))
  }

  @Test
  fun parse_vietnameseUtf8MultiTrackWithIndex00And01AndLastTrackDuration() {
    val totalDiscDurationMs = 1_110_000L // 18:30.000
    val sheet = CueSheetParser.parse(vietnameseMultiTrackCue, totalAudioDurationMs = totalDiscDurationMs).getOrThrow()

    assertEquals("Sơn Ca 7 - Tình Khúc Trịnh Công Sơn", sheet.albumTitle)
    assertEquals("Khánh Ly", sheet.albumPerformer)
    assertEquals("Nhạc Trữ Tình", sheet.genre)
    assertEquals("1974", sheet.date)
    assertEquals(listOf("Khanh Ly - Son Ca 7.flac"), sheet.files)
    assertEquals(4, sheet.tracks.size)

    // Track 1: INDEX 00 = 0ms, INDEX 01 = 427ms, ends at Track 2 INDEX 01 = 254_507ms
    val t1 = sheet.tracks[0]
    assertEquals(1, t1.trackNumber)
    assertEquals("Diễm Xưa", t1.title)
    assertEquals("Khánh Ly", t1.performer)
    assertEquals(0L, t1.pregapStartMs)
    assertEquals(427L, t1.startMs)
    assertEquals(254_507L, t1.endMs)
    assertEquals(254_080L, t1.durationMs)

    // Track 2: INDEX 00 = 252_000ms, INDEX 01 = 254_507ms, ends at Track 3 INDEX 01 = 545_200ms
    val t2 = sheet.tracks[1]
    assertEquals(2, t2.trackNumber)
    assertEquals("Hạ Trắng", t2.title)
    assertEquals(252_000L, t2.pregapStartMs)
    assertEquals(254_507L, t2.startMs)
    assertEquals(545_200L, t2.endMs)
    assertEquals(545_200L - 254_507L, t2.durationMs)

    // Track 3: inherits album PERFORMER when track PERFORMER omitted
    val t3 = sheet.tracks[2]
    assertEquals("Biển Nhớ", t3.title)
    assertEquals("Khánh Ly", t3.performer)
    assertEquals(545_200L, t3.startMs)
    assertEquals(870_000L, t3.endMs)
    assertEquals(870_000L - 545_200L, t3.durationMs)

    // Track 4 (last track): duration calculated from totalDiscDurationMs - startMs
    val t4 = sheet.tracks[3]
    assertEquals(4, t4.trackNumber)
    assertEquals("Ướt Mi", t4.title)
    assertEquals("Khánh Ly & Lệ Thu", t4.performer)
    assertEquals(870_000L, t4.startMs)
    assertEquals(1_110_000L, t4.endMs)
    assertEquals(240_000L, t4.durationMs)
  }

  @Test
  fun parse_lastTrackWithoutKnownTotalDuration_hasNullEndMsAndCanResolveLater() {
    val sheet = CueSheetParser.parse(vietnameseMultiTrackCue, totalAudioDurationMs = null).getOrThrow()
    val last = sheet.tracks.last()
    assertEquals(870_000L, last.startMs)
    assertNull(last.endMs)
    assertEquals(0L, last.durationMs)

    val resolved = sheet.withResolvedAudioDuration(totalAudioDurationMs = 1_140_000L)
    val resolvedLast = resolved.tracks.last()
    assertEquals(1_140_000L, resolvedLast.endMs)
    assertEquals(270_000L, resolvedLast.durationMs)
  }

  @Test
  fun decodeCueBytes_supportsUtf8BomUtf16LeBeAndWindows1252Fallback() {
    // 1. UTF-8 with BOM
    val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
      vietnameseMultiTrackCue.toByteArray(Charsets.UTF_8)
    val parsedBom = CueSheetParser.parse(utf8Bom).getOrThrow()
    assertEquals("Diễm Xưa", parsedBom.tracks[0].title)
    assertEquals("Ướt Mi", parsedBom.tracks[3].title)

    // 2. UTF-16 LE with BOM
    val utf16Le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
      vietnameseMultiTrackCue.toByteArray(Charsets.UTF_16LE)
    assertEquals("Hạ Trắng", CueSheetParser.parse(utf16Le).getOrThrow().tracks[1].title)

    // 3. UTF-16 BE with BOM
    val utf16Be = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) +
      vietnameseMultiTrackCue.toByteArray(Charsets.UTF_16BE)
    assertEquals("Biển Nhớ", CueSheetParser.parse(utf16Be).getOrThrow().tracks[2].title)

    // 4. Legacy Windows-1252 (invalid UTF-8 bytes like 0xE9 = 'é', 0x93/0x94 smart quotes)
    val cp1252Text = """
      PERFORMER "Céline Dion"
      TITLE "D'eux — Édition Spéciale"
      FILE "Celine.ape" WAVE
        TRACK 01 AUDIO
          TITLE "Pour que tu m'aimes encore"
          INDEX 01 00:00:00
    """.trimIndent()
    val cp1252Bytes = cp1252Text.toByteArray(Charset.forName("windows-1252"))
    val parsedWin = CueSheetParser.parse(cp1252Bytes).getOrThrow()
    assertEquals("Céline Dion", parsedWin.albumPerformer)
    assertEquals("D'eux — Édition Spéciale", parsedWin.albumTitle)
    assertEquals("Pour que tu m'aimes encore", parsedWin.tracks[0].title)
  }

  @Test
  fun parse_skipsNonAudioTracksAndSupportsMultiFileCue() {
    val multiFileCue = """
      TITLE "Mixed Mode Disc"
      FILE "data.bin" BINARY
        TRACK 01 MODE1/2352
          INDEX 01 00:00:00
      FILE "side_a.wav" WAVE
        TRACK 02 AUDIO
          TITLE "Opening"
          INDEX 01 00:00:00
        TRACK 03 AUDIO
          TITLE "Second"
          INDEX 01 03:00:00
      FILE "side_b.wav" WAVE
        TRACK 04 AUDIO
          TITLE "Side B Opener"
          INDEX 01 00:00:00
    """.trimIndent()

    val sheet = CueSheetParser.parse(multiFileCue).getOrThrow()
    assertEquals(3, sheet.tracks.size)
    assertEquals(2, sheet.tracks[0].trackNumber)
    assertEquals(180_000L, sheet.tracks[0].endMs)
    // Track 3 is the last track of side_a.wav -> endMs must be null (NOT Side B's 00:00:00!)
    assertEquals(3, sheet.tracks[1].trackNumber)
    assertNull(sheet.tracks[1].endMs)
    // Track 4 starts at 0 on side_b.wav
    assertEquals(4, sheet.tracks[2].trackNumber)
    assertEquals("side_b.wav", sheet.tracks[2].fileName)
    assertEquals(0L, sheet.tracks[2].startMs)
  }

  @Test
  fun cueMatcherAndExpander_matchesWavCueToFlacOrApeAndPreservesOrder() {
    // EAC classic case: .cue references "CDImage.wav", folder actually contains "CDImage.ape" + bonus single
    val eacCue = """
      PERFORMER "Trịnh Công Sơn"
      TITLE "Tuyển Tập Lossless"
      FILE "CDImage.wav" WAVE
        TRACK 01 AUDIO
          TITLE "Như Cánh Vạc Bay"
          INDEX 01 00:00:00
        TRACK 02 AUDIO
          TITLE "Cát Bụi"
          INDEX 01 05:10:00
    """.trimIndent()
    val parsedCue = ParsedCueEntry("CDImage.cue", CueSheetParser.parse(eacCue).getOrThrow())

    val audioItems = listOf(
      CloudItem(remoteId = "file_disc", name = "CDImage.ape", isFolder = false, mimeType = "audio/x-ape", sizeBytes = 320_000_000L),
      CloudItem(remoteId = "file_bonus", name = "Bonus Track.flac", isFolder = false, mimeType = "audio/flac", sizeBytes = 25_000_000L)
    )

    val expanded = CueAlbumExpander.expandCloudFolder(
      audioItems = audioItems,
      parsedCues = listOf(parsedCue),
      defaultAlbumName = "Folder Name",
      fallbackArtist = "Google Drive"
    ) { item ->
      TrackEntity(
        id = "reg_${item.remoteId}",
        provider = CloudProviderType.GOOGLE_DRIVE.dbValue,
        remoteFileId = item.remoteId,
        title = item.name,
        artist = "Google Drive",
        album = "Folder Name",
        fileSizeBytes = item.sizeBytes,
        mimeType = item.mimeType
      )
    }

    assertEquals(3, expanded.size)
    val cueTracks = expanded.filter { it.isCueTrack }
    assertEquals(2, cueTracks.size)
    assertEquals("Như Cánh Vạc Bay", cueTracks[0].title)
    assertEquals(0L, cueTracks[0].cueStartMs)
    assertEquals(310_000L, cueTracks[0].cueEndMs)
    assertEquals(1, cueTracks[0].cueTrackNumber)
    assertEquals("file_disc", cueTracks[0].remoteFileId)

    assertEquals("Cát Bụi", cueTracks[1].title)
    assertEquals(310_000L, cueTracks[1].cueStartMs)
    assertNull(cueTracks[1].cueEndMs)
    assertEquals(2, cueTracks[1].cueTrackNumber)
    assertEquals("file_disc", cueTracks[1].remoteFileId)

    // Unmatched bonus track stays intact
    val regular = expanded.single { !it.isCueTrack }
    assertEquals("file_bonus", regular.remoteFileId)

    // AlbumTrackOrder keeps CUE tracks strictly ordered by cueTrackNumber even when titles are alphabetical reversed ("Như..." before "Cát...")
    val sorted = AlbumTrackOrder.sortTracks(cueTracks.reversed())
    assertEquals(listOf("Như Cánh Vạc Bay", "Cát Bụi"), sorted.map { it.title })
    assertTrue(cueTracks[0].id != cueTracks[1].id)
  }
}
