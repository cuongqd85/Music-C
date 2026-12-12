package com.cloudpulse.music.sync

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvPairingCryptoTest {

  private val json = Json { ignoreUnknownKeys = true }

  @Test
  fun generatedCodesExcludeAmbiguousCharactersAndMatchV2Format() {
    val forbidden = setOf('0', 'O', '1', 'I')
    val generated = mutableSetOf<String>()
    repeat(40) {
      val code = TvPairingCrypto.generatePairingCode()
      assertTrue(
        "Expected v2 XXXX-YYYY-ZZZZ format, got $code",
        code.matches(Regex("^[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}$"))
      )
      assertFalse("Code must not contain ambiguous chars: $code", code.any { it in forbidden })
      assertTrue(TvPairingCrypto.isValidPairingCode(code))
      val normalized = TvPairingCrypto.normalizeCode(code)
      assertEquals(TvPairingCrypto.FULL_CODE_LENGTH_V2, normalized.length)
      val sessionId = TvPairingCrypto.extractSessionId(code)
      assertEquals(6, sessionId.length)
      assertEquals(normalized.substring(0, 6), sessionId)
      generated += code
    }
    assertTrue("Expected high randomness across generated codes", generated.size >= 38)
  }

  @Test
  fun encryptAndDecryptRoundTripV2PreservesPayloadAndEnvelopeMetadata() {
    val code = TvPairingCrypto.generatePairingCode()
    val original = TvPairingPayload(
      refreshToken = "sb_refresh_token_secret_v2_abc123",
      email = "listener@example.com",
      syncPassphrase = "my-e2e-vault-passphrase",
      issuedAtEpochMs = 1_765_000_000_000L
    )

    val encrypted = TvPairingCrypto.encryptPayload(original, code)
    assertFalse("Plaintext refresh token must never appear in ciphertext", encrypted.contains(original.refreshToken))
    assertFalse("Plaintext passphrase must never appear in ciphertext", encrypted.contains(original.syncPassphrase!!))

    val envelope = json.decodeFromString<TvPairingEnvelope>(encrypted)
    assertEquals(2, envelope.v)
    assertEquals("PBKDF2-SHA256", envelope.kdf)
    assertEquals(TvPairingEnvelope.PBKDF2_ITERATIONS_V2, envelope.iter)

    // Also verify case-insensitive and dash-stripped code decryption
    val decrypted = TvPairingCrypto.decryptPayload(encrypted, code.replace("-", "").lowercase()).getOrThrow()
    assertEquals(original, decrypted)
  }

  @Test
  fun encryptAndDecryptRoundTripV1BackwardsCompatibility() {
    val v1Code = "H7K2-M9P4"
    assertTrue(TvPairingCrypto.isValidPairingCode(v1Code))
    assertEquals("H7K2-M9P4", TvPairingCrypto.formatDisplayCode("h7k2m9p4"))
    assertEquals("H7K2M9", TvPairingCrypto.extractSessionId(v1Code))

    val original = TvPairingPayload(
      refreshToken = "sb_refresh_token_secret_v1_xyz789",
      email = "legacy-tv@example.com",
      syncPassphrase = "legacy-e2e-passphrase",
      issuedAtEpochMs = 1_765_000_000_000L
    )

    val encrypted = TvPairingCrypto.encryptPayload(original, v1Code)
    assertFalse("Plaintext refresh token must never appear in ciphertext", encrypted.contains(original.refreshToken))
    assertFalse("Plaintext passphrase must never appear in ciphertext", encrypted.contains(original.syncPassphrase!!))

    val envelope = json.decodeFromString<TvPairingEnvelope>(encrypted)
    assertEquals(1, envelope.v)
    assertEquals("PBKDF2-SHA256", envelope.kdf)
    assertEquals(TvPairingEnvelope.PBKDF2_ITERATIONS_V1, envelope.iter)

    val decrypted = TvPairingCrypto.decryptPayload(encrypted, "h7k2 m9p4").getOrThrow()
    assertEquals(original, decrypted)
  }

  @Test
  fun decryptCrossVersionAndWrongCodeRejectedSafely() {
    val v1Code = "H7K2-M9P4"
    val v1WrongCode = "H7K2-M9P5"
    val v2Code = "H7K2-M9P4-Q3W8"
    val v2WrongCode = "H7K2-M9P4-Q3W9"
    assertNotEquals(v1Code, v1WrongCode)
    assertNotEquals(v2Code, v2WrongCode)

    val payload = TvPairingPayload(refreshToken = "refresh_xyz", email = "a@b.com")
    val encryptedV1 = TvPairingCrypto.encryptPayload(payload, v1Code)
    val encryptedV2 = TvPairingCrypto.encryptPayload(payload, v2Code)

    // Cross-version rejection: v2 envelope must reject v1 (8-char) code, and v1 envelope must reject v2 (12-char) code
    assertTrue(
      "v2 envelope must reject 8-char v1 code",
      TvPairingCrypto.decryptPayload(encryptedV2, v1Code).isFailure
    )
    assertTrue(
      "v1 envelope must reject 12-char v2 code",
      TvPairingCrypto.decryptPayload(encryptedV1, v2Code).isFailure
    )

    // Wrong code within same version must fail
    assertTrue(
      "v1 decryption with wrong code must fail",
      TvPairingCrypto.decryptPayload(encryptedV1, v1WrongCode).isFailure
    )
    assertTrue(
      "v2 decryption with wrong code must fail",
      TvPairingCrypto.decryptPayload(encryptedV2, v2WrongCode).isFailure
    )

    // Unsupported version & out-of-range iterations must fail
    val unsupportedVersionEnvelope = encryptedV2.replace("\"v\":2", "\"v\":3")
    assertTrue(
      "Unsupported envelope version v3 must fail",
      TvPairingCrypto.decryptPayload(unsupportedVersionEnvelope, v2Code).isFailure
    )
    val lowIterEnvelope = encryptedV2.replace("\"iter\":210000", "\"iter\":5000")
    assertTrue(
      "Envelope with iterations below 10_000 must fail",
      TvPairingCrypto.decryptPayload(lowIterEnvelope, v2Code).isFailure
    )
    val highIterEnvelope = encryptedV2.replace("\"iter\":210000", "\"iter\":900000")
    assertTrue(
      "Envelope with iterations above 600_000 must fail",
      TvPairingCrypto.decryptPayload(highIterEnvelope, v2Code).isFailure
    )
  }

  @Test
  fun parseDeepLinkPairingCodeHandlesStudioAndCompanionUrlsForV1AndV2() {
    val v2Code = "H7K2-M9P4-Q3W8"
    val v1Code = "H7K2-M9P4"

    val qrUrlV2 = TvPairingCrypto.buildQrPairingUrl(v2Code)
    assertEquals("https://cuongqd85.github.io/Music-C/studio.html?tvPair=H7K2-M9P4-Q3W8", qrUrlV2)
    val qrUrlV1 = TvPairingCrypto.buildQrPairingUrl(v1Code)
    assertEquals("https://cuongqd85.github.io/Music-C/studio.html?tvPair=H7K2-M9P4", qrUrlV1)

    // studio.html deep links (v2 + v1)
    assertEquals(v2Code, TvPairingCrypto.parseDeepLinkPairingCode(qrUrlV2))
    assertEquals(
      v2Code,
      TvPairingCrypto.parseDeepLinkPairingCode("https://cuongqd85.github.io/Music-C/studio.html?foo=1&tvpair=h7k2m9p4q3w8#pair")
    )
    assertEquals(v1Code, TvPairingCrypto.parseDeepLinkPairingCode(qrUrlV1))

    // legacy companion.html deep links (v2 + v1)
    assertEquals(
      v2Code,
      TvPairingCrypto.parseDeepLinkPairingCode("https://cuongqd85.github.io/Music-C/companion.html?tvPair=H7K2-M9P4-Q3W8")
    )
    assertEquals(
      v1Code,
      TvPairingCrypto.parseDeepLinkPairingCode("https://cuongqd85.github.io/Music-C/companion.html?tvPair=H7K2-M9P4")
    )
    assertEquals(
      v1Code,
      TvPairingCrypto.parseDeepLinkPairingCode("https://example.com/companion.html?foo=1&tvpair=h7k2m9p4#section")
    )

    // Direct code inputs (v2 + v1)
    assertEquals(v2Code, TvPairingCrypto.parseDeepLinkPairingCode("h7k2 m9p4 q3w8"))
    assertEquals(v1Code, TvPairingCrypto.parseDeepLinkPairingCode("h7k2 m9p4"))

    // Invalid inputs
    assertNull(TvPairingCrypto.parseDeepLinkPairingCode("https://cuongqd85.github.io/Music-C/studio.html?tvPair=INVALID"))
    assertNull(TvPairingCrypto.parseDeepLinkPairingCode("https://cuongqd85.github.io/Music-C/companion.html?tvPair=INVALID"))
    assertNull(TvPairingCrypto.parseDeepLinkPairingCode("H7K2-M9P4-Q3"))
    assertNull(TvPairingCrypto.parseDeepLinkPairingCode("0O1I-0O1I"))
    assertNull(TvPairingCrypto.parseDeepLinkPairingCode("0O1I-0O1I-0O1I"))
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
