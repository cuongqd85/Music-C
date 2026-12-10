package com.cloudpulse.music.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvPairingCryptoTest {

  @Test
  fun generatedCodesExcludeAmbiguousCharactersAndMatchFormat() {
    val forbidden = setOf('0', 'O', '1', 'I')
    val generated = mutableSetOf<String>()
    repeat(40) {
      val code = TvPairingCrypto.generatePairingCode()
      assertTrue("Expected XXXX-YYYY format, got $code", code.matches(Regex("^[A-Z2-9]{4}-[A-Z2-9]{4}$")))
      assertFalse("Code must not contain ambiguous chars: $code", code.any { it in forbidden })
      assertTrue(TvPairingCrypto.isValidPairingCode(code))
      val sessionId = TvPairingCrypto.extractSessionId(code)
      assertEquals(6, sessionId.length)
      assertEquals(TvPairingCrypto.normalizeCode(code).substring(0, 6), sessionId)
      generated += code
    }
    assertTrue("Expected high randomness across generated codes", generated.size >= 38)
  }

  @Test
  fun encryptAndDecryptRoundTripPreservesPayload() {
    val code = TvPairingCrypto.generatePairingCode()
    val original = TvPairingPayload(
      refreshToken = "sb_refresh_token_secret_abc123",
      email = "listener@example.com",
      syncPassphrase = "my-e2e-vault-passphrase",
      issuedAtEpochMs = 1_765_000_000_000L
    )

    val encrypted = TvPairingCrypto.encryptPayload(original, code)
    assertFalse("Plaintext refresh token must never appear in ciphertext", encrypted.contains(original.refreshToken))
    assertFalse("Plaintext passphrase must never appear in ciphertext", encrypted.contains(original.syncPassphrase!!))

    // Also verify case-insensitive and dash-stripped code decryption
    val decrypted = TvPairingCrypto.decryptPayload(encrypted, code.replace("-", "").lowercase()).getOrThrow()
    assertEquals(original, decrypted)
  }

  @Test
  fun decryptWithWrongCodeFailsSafely() {
    val code = "H7K2-M9P4"
    val wrongCode = "H7K2-M9P5"
    assertNotEquals(code, wrongCode)

    val encrypted = TvPairingCrypto.encryptPayload(
      payload = TvPairingPayload(refreshToken = "refresh_xyz", email = "a@b.com"),
      pairingCode = code
    )

    val result = TvPairingCrypto.decryptPayload(encrypted, wrongCode)
    assertTrue("Decryption with wrong code must fail", result.isFailure)
  }

  @Test
  fun parseDeepLinkPairingCodeHandlesQrUrlsAndDirectCodes() {
    val code = "H7K2-M9P4"
    val qrUrl = TvPairingCrypto.buildQrPairingUrl(code)
    assertEquals("https://cuongqd85.github.io/Music-C/companion.html?tvPair=H7K2-M9P4", qrUrl)

    assertEquals(code, TvPairingCrypto.parseDeepLinkPairingCode(qrUrl))
    assertEquals(code, TvPairingCrypto.parseDeepLinkPairingCode("https://example.com/companion.html?foo=1&tvpair=h7k2m9p4#section"))
    assertEquals(code, TvPairingCrypto.parseDeepLinkPairingCode("h7k2 m9p4"))
    assertNull(TvPairingCrypto.parseDeepLinkPairingCode("https://cuongqd85.github.io/Music-C/companion.html?tvPair=INVALID"))
    assertNull(TvPairingCrypto.parseDeepLinkPairingCode("0O1I-0O1I"))
    assertNull(TvPairingCrypto.parseDeepLinkPairingCode(""))
  }

  @Test
  fun encryptAndDecryptRoundTripPreservesGoogleDriveLongLivedSession() {
    val code = TvPairingCrypto.generatePairingCode()
    val driveTransfer = TvDriveSessionTransfer(
      accountId = "gdrive_pkce_user_1",
      accountLabel = "Google Drive (user@gmail.com)",
      accountEmail = "user@gmail.com",
      providerAccountId = "109876543210",
      accessToken = "ya29.a0AfH6SMC_secret_access_token_value",
      refreshToken = "1//0g_secret_permanent_refresh_token_value",
      expiresAtEpochMs = 1_765_003_600_000L,
      tokenType = "Bearer",
      scope = "https://www.googleapis.com/auth/drive.readonly"
    )
    assertTrue(driveTransfer.isLongLived)

    val original = TvPairingPayload(
      refreshToken = "sb_refresh_token_secret_abc123",
      email = "listener@example.com",
      syncPassphrase = "vault-passphrase-123",
      googleDriveSession = driveTransfer,
      issuedAtEpochMs = 1_765_000_000_000L
    )

    val encrypted = TvPairingCrypto.encryptPayload(original, code)
    assertTrue("Encrypted payload must fit inside Supabase RPC 8192-char limit", encrypted.length < 4096)
    assertFalse("Plaintext Drive accessToken must never appear in ciphertext", encrypted.contains(driveTransfer.accessToken))
    assertFalse("Plaintext Drive refreshToken must never appear in ciphertext", encrypted.contains(driveTransfer.refreshToken!!))
    assertFalse("Plaintext Drive email must never appear in ciphertext", encrypted.contains(driveTransfer.accountEmail!!))

    val decrypted = TvPairingCrypto.decryptPayload(encrypted, code).getOrThrow()
    assertEquals(original, decrypted)
    assertTrue(decrypted.googleDriveSession!!.isLongLived)
  }

  @Test
  fun googleDriveSessionTransferWithoutRefreshTokenMarksTemporary() {
    val code = "H7K2-M9P4"
    val tempTransfer = TvDriveSessionTransfer(
      accountId = "gdrive_gms_user_2",
      accountLabel = "Google Drive (GMS)",
      accountEmail = "gms@gmail.com",
      accessToken = "ya29.temp_1h_gms_token",
      refreshToken = null,
      expiresAtEpochMs = 1_765_003_600_000L
    )
    assertFalse(tempTransfer.isLongLived)

    val original = TvPairingPayload(
      refreshToken = "sb_refresh_2",
      email = "gms@gmail.com",
      googleDriveSession = tempTransfer,
      issuedAtEpochMs = 1_765_000_000_000L
    )

    val encrypted = TvPairingCrypto.encryptPayload(original, code)
    val decrypted = TvPairingCrypto.decryptPayload(encrypted, code).getOrThrow()
    assertEquals(original, decrypted)
    assertFalse(decrypted.googleDriveSession!!.isLongLived)
  }
}
