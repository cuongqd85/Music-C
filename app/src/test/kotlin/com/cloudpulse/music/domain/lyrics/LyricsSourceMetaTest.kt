package com.cloudpulse.music.domain.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsSourceMetaTest {

  @Test
  fun encodeDecode_roundTripsMatchedTitleAndArtistAndDetectsDiff() {
    val encoded = LyricsSourceMeta.encode("lrclib", "Rhythm of the Rain", "The Cascades")
    val decoded = LyricsSourceMeta.decode(encoded)

    assertEquals("lrclib", decoded.origin)
    assertEquals("LRCLIB", decoded.displayOrigin)
    assertEquals("Rhythm of the Rain", decoded.matchedTitle)
    assertEquals("The Cascades", decoded.matchedArtist)
    assertTrue(decoded.hasMatchedTitle)

    // Differs from generic or mismatched filename
    assertTrue(decoded.differsFrom("AudioTrack 02", "Unknown Artist"))
    assertTrue(decoded.differsFrom("Rhythm of the Rain", "Google Drive (chia sẻ)"))
    // Matches once renamed (case- and accent-insensitive)
    assertFalse(decoded.differsFrom("rhythm of the rain", "the cascades"))
  }

  @Test
  fun decode_fallsBackToLrcTiAndArTagsForLegacyOrManualLyrics() {
    val lrc = """
      [ti:Diễm Xưa]
      [ar:Khánh Ly]
      [00:10.00]Mưa vẫn mưa bay trên tầng tháp cổ
    """.trimIndent()
    val decoded = LyricsSourceMeta.decode("manual", lrc)
    assertEquals("Tự nhập", decoded.displayOrigin)
    assertEquals("Diễm Xưa", decoded.matchedTitle)
    assertEquals("Khánh Ly", decoded.matchedArtist)
    assertTrue(decoded.differsFrom("Track 01", "Unknown Artist"))

    val plain = LyricsSourceMeta.decode("lrclib", null)
    assertNull(plain.matchedTitle)
    assertFalse(plain.differsFrom("Track 01", "Unknown Artist"))
  }
}
