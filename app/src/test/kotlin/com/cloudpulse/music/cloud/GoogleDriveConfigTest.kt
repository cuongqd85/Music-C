package com.cloudpulse.music.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleDriveConfigTest {

  @Test
  fun clientId_computesReverseRedirectSchemeAndUri() {
    val clientId = "907521549005-abc123def456.apps.googleusercontent.com"
    assertTrue(GoogleDriveConfig.isValidClientId(clientId))
    assertFalse(GoogleDriveConfig.isValidClientId(""))
    assertFalse(GoogleDriveConfig.isValidClientId("invalid-client-id"))

    assertEquals(
      "com.googleusercontent.apps.907521549005-abc123def456",
      GoogleDriveConfig.computeRedirectScheme(clientId)
    )
    assertEquals(
      "com.googleusercontent.apps.907521549005-abc123def456:/oauth2redirect",
      GoogleDriveConfig.computeRedirectUri(clientId)
    )
    assertTrue(GoogleDriveConfig.OAUTH_PROMPT.contains("select_account"))
    assertTrue(GoogleDriveConfig.OAUTH_PROMPT.contains("consent"))
  }

  @Test
  fun mediaUri_buildsAndParsesGdriveSchemeSafely() {
    val uri = GoogleDriveConfig.buildMediaUri("acc-123", "file-xyz-987")
    assertEquals("gdrive://acc-123/file-xyz-987", uri)
    assertEquals("acc-123" to "file-xyz-987", GoogleDriveConfig.parseMediaUri(uri))
    assertNull(GoogleDriveConfig.parseMediaUri("https://example.com/song.mp3"))
    assertNull(GoogleDriveConfig.parseMediaUri("gdrive://only-account"))
  }

  @Test
  fun supportedDriveItems_acceptsFoldersAndAudioFormatsOnly() {
    assertTrue(GoogleDriveConfig.isSupportedDriveItem("Lossless", GoogleDriveConfig.FOLDER_MIME_TYPE))
    assertTrue(GoogleDriveConfig.isSupportedDriveItem("song.mp3", "audio/mpeg"))
    assertTrue(GoogleDriveConfig.isSupportedDriveItem("album.flac", "application/octet-stream"))
    assertTrue(GoogleDriveConfig.isSupportedDriveItem("voice.opus", "application/octet-stream"))
    assertTrue(GoogleDriveConfig.isSupportedDriveItem("track.m4a", null))
    assertTrue(GoogleDriveConfig.isSupportedDriveItem("track.wav", null))
    assertTrue(GoogleDriveConfig.isSupportedDriveItem("track.aac", null))
    assertTrue(GoogleDriveConfig.isSupportedDriveItem("track.ogg", "application/ogg"))

    assertFalse(GoogleDriveConfig.isSupportedDriveItem("cover.jpg", "image/jpeg"))
    assertFalse(GoogleDriveConfig.isSupportedDriveItem("notes.pdf", "application/pdf"))
  }

  @Test
  fun pkce_computesRfc7636S256ChallengeCorrectly() {
    // Official RFC 7636 Appendix B test vector
    val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
    val expectedChallenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
    assertEquals(expectedChallenge, GoogleDriveConfig.generateCodeChallenge(verifier))

    val generated = GoogleDriveConfig.generateCodeVerifier()
    assertTrue(generated.length in 43..128)
  }

  @Test
  fun tokenSet_detectsExpiryWithLeeway() {
    val now = 1_000_000L
    val fresh = OAuthTokenSet(accessToken = "abc", expiresAtEpochMs = now + 300_000L)
    val expiringSoon = OAuthTokenSet(accessToken = "abc", expiresAtEpochMs = now + 30_000L)
    val expired = OAuthTokenSet(accessToken = "abc", expiresAtEpochMs = now - 5_000L)

    assertFalse(fresh.isExpiredOrExpiringSoon(nowEpochMs = now))
    assertTrue(expiringSoon.isExpiredOrExpiringSoon(nowEpochMs = now))
    assertTrue(expired.isExpiredOrExpiringSoon(nowEpochMs = now))
  }
}
