package com.cloudpulse.music.domain.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsMatcherTest {

  @Test
  fun isGenericTrackTitle_detectsUntaggedRipFilenamesAndAllowsRealTitles() {
    assertTrue(LyricsMatcher.isGenericTrackTitle("AudioTrack 02"))
    assertTrue(LyricsMatcher.isGenericTrackTitle("audiotrack02.mp3"))
    assertTrue(LyricsMatcher.isGenericTrackTitle("Track 01"))
    assertTrue(LyricsMatcher.isGenericTrackTitle("CD Track 5"))
    assertTrue(LyricsMatcher.isGenericTrackTitle("02"))
    assertTrue(LyricsMatcher.isGenericTrackTitle("Untitled"))
    assertTrue(LyricsMatcher.isGenericTrackTitle("   "))

    assertFalse(LyricsMatcher.isGenericTrackTitle("Rhythm of the Rain"))
    assertFalse(LyricsMatcher.isGenericTrackTitle("Lạc Trôi"))
    assertFalse(LyricsMatcher.isGenericTrackTitle("24K Magic"))
    assertFalse(LyricsMatcher.isGenericTrackTitle("02 - Rhythm of the Rain"))
  }

  @Test
  fun cleanTrackTitleForSearch_stripsTrackNumbersBitratesAndUnderscores() {
    assertEquals(
      "Rhythm of the Rain",
      LyricsMatcher.cleanTrackTitleForSearch("02_Rhythm_of_the_Rain [FLAC] (320kbps).flac")
    )
    assertEquals(
      "See You Again",
      LyricsMatcher.cleanTrackTitleForSearch("01. See You Again feat. Charlie Puth (Official Video).mp3")
    )
  }

  @Test
  fun scoreCandidate_acceptsMatchingSongAndRejectsUnrelatedOrWrongDurationResults() {
    val goodScore = LyricsMatcher.scoreCandidate(
      queryTitle = "Rhythm of the Rain",
      queryArtist = "The Cascades",
      durationSec = 152,
      candidateTitle = "Rhythm of the Rain",
      candidateArtist = "The Cascades",
      candidateDurationSec = 153.0,
      hasSyncedLyrics = true
    )
    assertTrue("Expected high score for exact match, got $goodScore", goodScore >= 200)

    val unrelatedLatinScore = LyricsMatcher.scoreCandidate(
      queryTitle = "Rhythm of the Rain",
      queryArtist = "",
      durationSec = 152,
      candidateTitle = "Ave Maria Gratia Plena",
      candidateArtist = "Choir",
      candidateDurationSec = 180.0,
      hasSyncedLyrics = true
    )
    assertEquals(-1, unrelatedLatinScore)

    val wrongDurationScore = LyricsMatcher.scoreCandidate(
      queryTitle = "Rhythm of the Rain",
      queryArtist = "The Cascades",
      durationSec = 152,
      candidateTitle = "Rhythm of the Rain",
      candidateArtist = "The Cascades",
      candidateDurationSec = 260.0,
      hasSyncedLyrics = true
    )
    assertEquals(-1, wrongDurationScore)
  }

  @Test
  fun scoreCandidate_normalizesVietnameseDiacriticsAccurately() {
    val score = LyricsMatcher.scoreCandidate(
      queryTitle = "Lac Troi",
      queryArtist = "Son Tung MTP",
      durationSec = 233,
      candidateTitle = "Lạc Trôi",
      candidateArtist = "Sơn Tùng M-TP",
      candidateDurationSec = 234.0,
      hasSyncedLyrics = true
    )
    assertTrue("Expected Vietnamese diacritic-insensitive match, got $score", score >= 160)
  }

  @Test
  fun aiSongRecognitionParser_parsesFencedJsonAndMasksApiKey() {
    val fenced = """
      ```json
      {
        "title": "Rhythm of the Rain",
        "artist": "The Cascades",
        "language": "English",
        "confidence": "high",
        "note": "Bản gốc năm 1962"
      }
      ```
    """.trimIndent()

    val parsed = AiSongRecognitionParser.parse(fenced).getOrThrow()
    assertEquals("Rhythm of the Rain", parsed.title)
    assertEquals("The Cascades", parsed.artist)
    assertEquals("English", parsed.language)
    assertTrue(parsed.isUsable)

    assertTrue(AiSongRecognitionParser.parse("""{"title":"","note":"Không tìm thấy"}""").isFailure)
    assertTrue(AiSongRecognitionParser.parse("invalid text").isFailure)

    assertNull(AiSongRecognitionParser.maskApiKey(""))
    assertEquals("AIza••••••9999", AiSongRecognitionParser.maskApiKey("AIzaSyABC123456789999"))
  }

  @Test
  fun extractTitleAndArtistCandidates_splitsCombinedFilenamesBothWays() {
    val noArtist = LyricsMatcher.extractTitleAndArtistCandidates(
      rawTitle = "01. Khánh Ly - Diễm Xưa [FLAC]",
      rawArtist = "Google Drive (chia sẻ)"
    )
    assertTrue(noArtist.contains("Khánh Ly" to "Diễm Xưa"))
    assertTrue(noArtist.contains("Diễm Xưa" to "Khánh Ly"))

    val knownArtist = LyricsMatcher.extractTitleAndArtistCandidates(
      rawTitle = "02. The Cascades - Rhythm of the Rain (Remastered)",
      rawArtist = "The Cascades"
    )
    assertEquals("Rhythm of the Rain" to "The Cascades", knownArtist.first())

    val variousRip = LyricsMatcher.extractTitleAndArtistCandidates(
      rawTitle = "Various_My Linh  Chi Toi.flac",
      rawArtist = "11"
    )
    assertEquals("My Linh Chi Toi", LyricsMatcher.cleanTrackTitleForSearch("Various_My Linh  Chi Toi.flac"))
    assertTrue(variousRip.contains("Chi Toi" to "My Linh"))
  }

  @Test
  fun lyricsLanguageHint_boostsMatchingScriptsAndPenalizesMismatches() {
    assertTrue(LyricsLanguageHint.VIETNAMESE.scoreCandidateLanguage("Diễm Xưa", "Mưa vẫn mưa bay trên tầng tháp cổ") > 0)
    assertTrue(LyricsLanguageHint.VIETNAMESE.scoreCandidateLanguage("月亮代表我的心", "你问我爱你有多深") < 0)

    assertTrue(LyricsLanguageHint.CHINESE.scoreCandidateLanguage("月亮代表我的心", "你问我爱你有多深") > 0)
    assertTrue(LyricsLanguageHint.CHINESE.scoreCandidateLanguage("Diễm Xưa", "Mưa vẫn mưa bay") < 0)

    assertTrue(LyricsLanguageHint.ENGLISH.scoreCandidateLanguage("Rhythm of the Rain", "Listen to the rhythm of the falling rain") > 0)
    assertTrue(LyricsLanguageHint.ENGLISH.scoreCandidateLanguage("月亮代表我的心", "你问我爱你有多深") < 0)
    assertEquals(0, LyricsLanguageHint.AUTO.scoreCandidateLanguage("Anything", "Lyrics"))
  }
}
