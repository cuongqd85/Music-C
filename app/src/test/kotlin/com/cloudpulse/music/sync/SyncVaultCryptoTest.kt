package com.cloudpulse.music.sync

import com.cloudpulse.music.cloud.FshareVipCredentials
import com.cloudpulse.music.domain.lyrics.AiApiKeyEntry
import com.cloudpulse.music.domain.lyrics.AiProviderType
import com.cloudpulse.music.domain.lyrics.FingerprintConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncVaultCryptoTest {

  @Test
  fun encryptAndDecryptVault_roundTripsAllSecretsCleanly() {
    val bundle = SyncedSecretsBundle(
      aiKeys = listOf(
        AiApiKeyEntry(
          id = "k1",
          label = "Gemini PC",
          provider = AiProviderType.GEMINI,
          apiKey = "AIzaSyTestKey1234567890",
          model = "auto",
          baseUrl = AiProviderType.GEMINI.defaultBaseUrl,
          enabled = true
        ),
        AiApiKeyEntry(
          id = "k2",
          label = "Groq Whisper",
          provider = AiProviderType.GROQ,
          apiKey = "gsk_test_groq_key_9999",
          model = "auto",
          baseUrl = AiProviderType.GROQ.defaultBaseUrl,
          enabled = true
        )
      ),
      fingerprintConfig = FingerprintConfig(
        auddApiToken = "audd-token-xyz",
        acrHost = "identify-ap-southeast-1.acrcloud.com",
        acrAccessKey = "acr-key",
        acrAccessSecret = "acr-secret"
      ),
      fshareVip = FshareVipCredentials(
        email = "vip@example.com",
        password = "secret-password"
      ),
      updatedAtEpochMs = 1_750_000_000_000L
    )

    val encrypted = SyncVaultCrypto.encryptVault(bundle, "my-secret-pass")
    assertFalse(encrypted.contains("AIzaSyTestKey"))
    assertFalse(encrypted.contains("gsk_test_groq"))
    assertFalse(encrypted.contains("secret-password"))
    assertTrue(encrypted.contains("PBKDF2-SHA256"))

    val decrypted = SyncVaultCrypto.decryptVault(encrypted, "my-secret-pass").getOrThrow()
    assertEquals(2, decrypted.aiKeys.size)
    assertEquals("AIzaSyTestKey1234567890", decrypted.aiKeys[0].apiKey)
    assertEquals("audd-token-xyz", decrypted.fingerprintConfig.auddApiToken)
    assertEquals("vip@example.com", decrypted.fshareVip?.email)
    assertEquals(5, decrypted.totalSecretItems)
  }

  @Test
  fun decryptVault_withWrongPassphrase_failsCleanly() {
    val bundle = SyncedSecretsBundle(
      aiKeys = listOf(AiApiKeyEntry(apiKey = "AIza12345", provider = AiProviderType.GEMINI))
    )
    val encrypted = SyncVaultCrypto.encryptVault(bundle, "correct-pass")
    val bad = SyncVaultCrypto.decryptVault(encrypted, "wrong-pass")
    assertTrue(bad.isFailure)
    assertTrue(bad.exceptionOrNull()?.message.orEmpty().contains("Sai Mật khẩu", ignoreCase = true))
  }

  @Test
  fun mergeSecretsBundles_deduplicatesAndPreservesKeysFromBothDevices() {
    val phoneBundle = SyncedSecretsBundle(
      aiKeys = listOf(
        AiApiKeyEntry(id = "p1", label = "Phone Gemini", provider = AiProviderType.GEMINI, apiKey = "AIza_SHARED"),
        AiApiKeyEntry(id = "p2", label = "Phone Groq", provider = AiProviderType.GROQ, apiKey = "gsk_PHONE_ONLY")
      ),
      fingerprintConfig = FingerprintConfig(auddApiToken = "audd-phone"),
      fshareVip = null,
      updatedAtEpochMs = 1_000L
    )

    val pcBundle = SyncedSecretsBundle(
      aiKeys = listOf(
        AiApiKeyEntry(id = "c1", label = "PC Gemini Renamed", provider = AiProviderType.GEMINI, apiKey = "AIza_SHARED"),
        AiApiKeyEntry(id = "c2", label = "PC OpenRouter", provider = AiProviderType.OPENROUTER, apiKey = "sk-or-PC_ONLY")
      ),
      fingerprintConfig = FingerprintConfig(acrHost = "acr.example", acrAccessKey = "ak", acrAccessSecret = "as"),
      fshareVip = FshareVipCredentials(email = "pc@fshare.vn", password = "pw"),
      updatedAtEpochMs = 2_000L
    )

    val merged = SyncVaultCrypto.mergeSecretsBundles(phoneBundle, pcBundle)
    assertEquals(3, merged.aiKeys.size)
    assertEquals("PC Gemini Renamed", merged.aiKeys.first { it.apiKey == "AIza_SHARED" }.label)
    assertTrue(merged.aiKeys.any { it.apiKey == "gsk_PHONE_ONLY" })
    assertTrue(merged.aiKeys.any { it.apiKey == "sk-or-PC_ONLY" })
    assertEquals("audd-phone", merged.fingerprintConfig.auddApiToken)
    assertEquals("acr.example", merged.fingerprintConfig.acrHost)
    assertEquals("pc@fshare.vn", merged.fshareVip?.email)
  }
}
