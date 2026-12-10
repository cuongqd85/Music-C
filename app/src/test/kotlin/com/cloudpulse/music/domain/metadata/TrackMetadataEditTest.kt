package com.cloudpulse.music.domain.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackMetadataEditTest {

  private fun valid(edit: TrackMetadataEdit): NormalizedTrackMetadata {
    val result = TrackMetadataValidator.validate(edit)
    assertTrue("Expected Valid but got $result", result is MetadataValidationResult.Valid)
    return (result as MetadataValidationResult.Valid).metadata
  }

  @Test
  fun validate_rejectsBlankTitle() {
    val result = TrackMetadataValidator.validate(TrackMetadataEdit(title = "   ", artist = "A", album = "B"))
    assertTrue(result is MetadataValidationResult.Invalid)
    assertTrue((result as MetadataValidationResult.Invalid).errors.containsKey(MetadataField.TITLE))
  }

  @Test
  fun validate_rejectsOverlongTitle() {
    val result = TrackMetadataValidator.validate(
      TrackMetadataEdit(title = "x".repeat(TrackMetadataValidator.MAX_TITLE_LENGTH + 1), artist = "", album = "")
    )
    assertTrue(result is MetadataValidationResult.Invalid)
  }

  @Test
  fun validate_trimsCollapsesWhitespace_andAppliesDefaults() {
    val meta = valid(
      TrackMetadataEdit(
        title = "  Rhythm   of  the Rain ",
        artist = "   ",
        album = "",
        genre = "  ",
        artworkUrl = ""
      )
    )
    assertEquals("Rhythm of the Rain", meta.title)
    assertEquals(TrackMetadataValidator.DEFAULT_ARTIST, meta.artist)
    assertEquals(TrackMetadataValidator.DEFAULT_ALBUM, meta.album)
    assertNull(meta.genre)
    assertNull(meta.artworkUrl)
  }

  @Test
  fun validate_keepsProvidedFields() {
    val meta = valid(
      TrackMetadataEdit(
        title = "Rhythm of the Rain",
        artist = "The Cascades",
        album = "Golden Oldies",
        genre = "Pop",
        artworkUrl = "https://is1-ssl.mzstatic.com/image/art.jpg"
      )
    )
    assertEquals("The Cascades", meta.artist)
    assertEquals("Golden Oldies", meta.album)
    assertEquals("Pop", meta.genre)
    assertEquals("https://is1-ssl.mzstatic.com/image/art.jpg", meta.artworkUrl)
  }

  @Test
  fun normalizeArtworkUrl_normalizesCommonForms() {
    assertNull(TrackMetadataValidator.normalizeArtworkUrl("   ").getOrThrow())
    assertEquals(
      "https://cdn.example.com/a.jpg",
      TrackMetadataValidator.normalizeArtworkUrl("//cdn.example.com/a.jpg").getOrThrow()
    )
    assertEquals(
      "https://www.example.com/cover.png",
      TrackMetadataValidator.normalizeArtworkUrl("www.example.com/cover.png").getOrThrow()
    )
    assertEquals(
      "https://is1-ssl.mzstatic.com/x.jpg",
      TrackMetadataValidator.normalizeArtworkUrl("http://is1-ssl.mzstatic.com/x.jpg").getOrThrow()
    )
    assertEquals(
      "http://myserver.local.net/x.jpg",
      TrackMetadataValidator.normalizeArtworkUrl("http://myserver.local.net/x.jpg").getOrThrow()
    )
    assertEquals(
      "content://media/external/images/1",
      TrackMetadataValidator.normalizeArtworkUrl("content://media/external/images/1").getOrThrow()
    )
  }

  @Test
  fun normalizeArtworkUrl_rejectsInvalidValues() {
    assertTrue(TrackMetadataValidator.normalizeArtworkUrl("ftp://example.com/a.jpg").isFailure)
    assertTrue(TrackMetadataValidator.normalizeArtworkUrl("javascript://alert(1)").isFailure)
    assertTrue(TrackMetadataValidator.normalizeArtworkUrl("not a url").isFailure)
    assertTrue(TrackMetadataValidator.normalizeArtworkUrl("cover").isFailure)
    assertTrue(TrackMetadataValidator.normalizeArtworkUrl("https://localhost/a.jpg").isFailure)

    val invalid = TrackMetadataValidator.validate(
      TrackMetadataEdit(title = "Song", artist = "", album = "", artworkUrl = "ftp://x.com/a.jpg")
    )
    assertTrue(invalid is MetadataValidationResult.Invalid)
    assertTrue((invalid as MetadataValidationResult.Invalid).errors.containsKey(MetadataField.ARTWORK_URL))
  }
}
