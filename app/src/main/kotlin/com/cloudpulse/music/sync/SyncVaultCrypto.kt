package com.cloudpulse.music.sync

import com.cloudpulse.music.cloud.FshareVipCredentials
import com.cloudpulse.music.domain.lyrics.AiApiKeyEntry
import com.cloudpulse.music.domain.lyrics.FingerprintConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Payload encrypted client-side (E2E) before syncing to `public.user_settings.encrypted_secrets_vault`.
 * Contains user-supplied API keys & Fshare VIP credentials so adding them once on PC or phone
 * syncs effortlessly across all user devices without ever exposing plaintext secrets on the server.
 */
@Serializable
data class SyncedSecretsBundle(
  val aiKeys: List<AiApiKeyEntry> = emptyList(),
  val fingerprintConfig: FingerprintConfig = FingerprintConfig(),
  val fshareVip: FshareVipCredentials? = null,
  val updatedAtEpochMs: Long = 0L
) {
  val totalSecretItems: Int
    get() = aiKeys.size +
      (if (fingerprintConfig.hasAudD) 1 else 0) +
      (if (fingerprintConfig.hasAcrCloud) 1 else 0) +
      (if (fshareVip != null && fshareVip.email.isNotBlank()) 1 else 0)

  val isEmpty: Boolean get() = totalSecretItems == 0
}

@Serializable
data class EncryptedVaultEnvelope(
  val v: Int = 1,
  val kdf: String = "PBKDF2-SHA256",
  val iter: Int = PBKDF2_ITERATIONS,
  val salt: String,
  val iv: String,
  val ct: String
) {
  companion object {
    const val PBKDF2_ITERATIONS = 120_000
  }
}

/**
 * Pure-Kotlin End-to-End Encryption (E2E) helper using `PBKDF2WithHmacSHA256` + `AES-256-GCM`.
 * Wire format is 100% bit-compatible with the browser Web Crypto API used by `web-companion/index.html`.
 */
object SyncVaultCrypto {
  private const val SALT_BYTES = 16
  private const val IV_BYTES = 12
  private const val KEY_BITS = 256
  private const val GCM_TAG_BITS = 128

  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  fun encryptVault(bundle: SyncedSecretsBundle, passphrase: String): String {
    val cleanPass = passphrase.trim()
    require(cleanPass.length >= 4) { "Mật khẩu đồng bộ khóa (Sync Passphrase) cần ít nhất 4 ký tự." }

    val random = SecureRandom()
    val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
    val iv = ByteArray(IV_BYTES).also(random::nextBytes)
    val secretKey = deriveAesKey(cleanPass, salt, EncryptedVaultEnvelope.PBKDF2_ITERATIONS)

    val plaintext = json.encodeToString(bundle).toByteArray(StandardCharsets.UTF_8)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
    val ciphertext = cipher.doFinal(plaintext)

    val envelope = EncryptedVaultEnvelope(
      v = 1,
      kdf = "PBKDF2-SHA256",
      iter = EncryptedVaultEnvelope.PBKDF2_ITERATIONS,
      salt = Base64.getEncoder().encodeToString(salt),
      iv = Base64.getEncoder().encodeToString(iv),
      ct = Base64.getEncoder().encodeToString(ciphertext)
    )
    return json.encodeToString(envelope)
  }

  fun decryptVault(envelopeJson: String, passphrase: String): Result<SyncedSecretsBundle> = runCatching {
    val cleanPass = passphrase.trim()
    require(cleanPass.isNotBlank()) { "Vui lòng nhập Mật khẩu đồng bộ khóa (Sync Passphrase)." }

    val envelope = json.decodeFromString<EncryptedVaultEnvelope>(envelopeJson.trim())
    require(envelope.v == 1) { "Phiên bản kho mã hóa v${envelope.v} chưa được hỗ trợ." }

    val salt = Base64.getDecoder().decode(envelope.salt)
    val iv = Base64.getDecoder().decode(envelope.iv)
    val ct = Base64.getDecoder().decode(envelope.ct)
    val iterations = envelope.iter.coerceIn(10_000, 600_000)

    val secretKey = deriveAesKey(cleanPass, salt, iterations)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
    val plainBytes = try {
      cipher.doFinal(ct)
    } catch (e: Exception) {
      throw IllegalArgumentException(
        "Sai Mật khẩu đồng bộ khóa (Sync Passphrase) nên không thể giải mã API Keys từ đám mây.",
        e
      )
    }
    json.decodeFromString<SyncedSecretsBundle>(String(plainBytes, StandardCharsets.UTF_8))
  }

  /**
   * Smart non-destructive 2-way merge between local and remote secret bundles:
   * - Merges AI API keys deduplicated by `(provider, apiKey)`, preserving keys added on either PC or phone.
   * - Merges Fingerprint (AudD / ACRCloud) & Fshare VIP fields preferring the newer bundle when both are set,
   *   and filling blank fields from the other side.
   */
  fun mergeSecretsBundles(
    local: SyncedSecretsBundle,
    remote: SyncedSecretsBundle
  ): SyncedSecretsBundle {
    val remoteIsNewer = remote.updatedAtEpochMs >= local.updatedAtEpochMs
    val primary = if (remoteIsNewer) remote else local
    val secondary = if (remoteIsNewer) local else remote

    val mergedKeys = LinkedHashMap<String, AiApiKeyEntry>()
    secondary.aiKeys.forEach { entry ->
      val dedupKey = "${entry.provider.name}:${entry.apiKey.trim()}"
      if (entry.apiKey.isNotBlank()) mergedKeys[dedupKey] = entry
    }
    primary.aiKeys.forEach { entry ->
      val dedupKey = "${entry.provider.name}:${entry.apiKey.trim()}"
      if (entry.apiKey.isNotBlank()) mergedKeys[dedupKey] = entry
    }

    val mergedFp = FingerprintConfig(
      auddApiToken = primary.fingerprintConfig.auddApiToken.ifBlank { secondary.fingerprintConfig.auddApiToken },
      acrHost = primary.fingerprintConfig.acrHost.ifBlank { secondary.fingerprintConfig.acrHost },
      acrAccessKey = primary.fingerprintConfig.acrAccessKey.ifBlank { secondary.fingerprintConfig.acrAccessKey },
      acrAccessSecret = primary.fingerprintConfig.acrAccessSecret.ifBlank { secondary.fingerprintConfig.acrAccessSecret }
    )

    val mergedFshare = when {
      primary.fshareVip != null && primary.fshareVip.email.isNotBlank() -> primary.fshareVip
      secondary.fshareVip != null && secondary.fshareVip.email.isNotBlank() -> secondary.fshareVip
      else -> null
    }

    return SyncedSecretsBundle(
      aiKeys = mergedKeys.values.toList(),
      fingerprintConfig = mergedFp,
      fshareVip = mergedFshare,
      updatedAtEpochMs = maxOf(local.updatedAtEpochMs, remote.updatedAtEpochMs, System.currentTimeMillis())
    )
  }

  private fun deriveAesKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
    val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
    val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_BITS)
    val bytes = factory.generateSecret(spec).encoded
    spec.clearPassword()
    return SecretKeySpec(bytes, "AES")
  }
}
