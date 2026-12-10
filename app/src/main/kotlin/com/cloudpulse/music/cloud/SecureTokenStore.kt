package com.cloudpulse.music.cloud

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
data class OAuthTokenSet(
  val accessToken: String,
  val refreshToken: String? = null,
  val expiresAtEpochMs: Long = 0L,
  val tokenType: String = "Bearer",
  val scope: String? = null
) {
  fun isExpiredOrExpiringSoon(
    nowEpochMs: Long = System.currentTimeMillis(),
    leewayMs: Long = 60_000L
  ): Boolean = expiresAtEpochMs <= nowEpochMs + leewayMs
}

/**
 * Local-only encrypted OAuth token store backed by Android Keystore (AES-256-GCM).
 * Plain-text tokens are never written to disk, Room DB, or synced to Supabase.
 */
class SecureTokenStore(context: Context) {

  private val appContext = context.applicationContext
  private val prefs: SharedPreferences =
    appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val json = Json { ignoreUnknownKeys = true }
  private val lock = Any()

  fun saveTokens(accountId: String, tokens: OAuthTokenSet) {
    synchronized(lock) {
      val plainBytes = json.encodeToString(tokens).toByteArray(StandardCharsets.UTF_8)
      val encryptedPayload = encrypt(plainBytes)
      prefs.edit().putString(tokenKey(accountId), encryptedPayload).apply()
    }
  }

  fun getTokens(accountId: String): OAuthTokenSet? {
    synchronized(lock) {
      val encoded = prefs.getString(tokenKey(accountId), null) ?: return null
      return runCatching {
        val plainBytes = decrypt(encoded)
        json.decodeFromString<OAuthTokenSet>(String(plainBytes, StandardCharsets.UTF_8))
      }.getOrElse {
        // Key invalidated or corrupted entry — remove safely instead of crashing.
        prefs.edit().remove(tokenKey(accountId)).apply()
        null
      }
    }
  }

  fun hasTokens(accountId: String): Boolean = getTokens(accountId) != null

  fun deleteTokens(accountId: String) {
    synchronized(lock) {
      prefs.edit().remove(tokenKey(accountId)).apply()
    }
  }

  fun saveSecret(secretKey: String, plainValue: String) {
    synchronized(lock) {
      val clean = plainValue.trim()
      if (clean.isEmpty()) {
        prefs.edit().remove(secretPrefKey(secretKey)).apply()
        return
      }
      val encrypted = encrypt(clean.toByteArray(StandardCharsets.UTF_8))
      prefs.edit().putString(secretPrefKey(secretKey), encrypted).apply()
    }
  }

  fun getSecret(secretKey: String): String? {
    synchronized(lock) {
      val encoded = prefs.getString(secretPrefKey(secretKey), null) ?: return null
      return runCatching {
        String(decrypt(encoded), StandardCharsets.UTF_8)
      }.getOrElse {
        prefs.edit().remove(secretPrefKey(secretKey)).apply()
        null
      }
    }
  }

  fun hasSecret(secretKey: String): Boolean = !getSecret(secretKey).isNullOrBlank()

  fun deleteSecret(secretKey: String) {
    synchronized(lock) {
      prefs.edit().remove(secretPrefKey(secretKey)).apply()
    }
  }

  private fun secretPrefKey(secretKey: String): String = "sec_$secretKey"

  private fun encrypt(plainBytes: ByteArray): String {
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
    val iv = cipher.iv
    val cipherBytes = cipher.doFinal(plainBytes)
    val combined = ByteArray(iv.size + cipherBytes.size)
    System.arraycopy(iv, 0, combined, 0, iv.size)
    System.arraycopy(cipherBytes, 0, combined, iv.size, cipherBytes.size)
    return Base64.encodeToString(combined, Base64.NO_WRAP)
  }

  private fun decrypt(encodedPayload: String): ByteArray {
    val combined = Base64.decode(encodedPayload, Base64.NO_WRAP)
    require(combined.size > GCM_IV_LENGTH_BYTES) { "Encrypted token payload is truncated" }
    val iv = combined.copyOfRange(0, GCM_IV_LENGTH_BYTES)
    val cipherBytes = combined.copyOfRange(GCM_IV_LENGTH_BYTES, combined.size)
    val cipher = Cipher.getInstance(TRANSFORMATION)
    val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
    cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), spec)
    return cipher.doFinal(cipherBytes)
  }

  private fun getOrCreateSecretKey(): SecretKey {
    val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
    if (existing != null) return existing

    val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
    val spec = KeyGenParameterSpec.Builder(
      KEY_ALIAS,
      KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
    )
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
      .setKeySize(256)
      .setRandomizedEncryptionRequired(true)
      .build()
    keyGenerator.init(spec)
    return keyGenerator.generateKey()
  }

  private fun tokenKey(accountId: String): String = "tok_$accountId"

  companion object {
    const val PREFS_NAME = "cloudpulse_secure_tokens_v1"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "cloudpulse_oauth_aes256_gcm_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_IV_LENGTH_BYTES = 12
    private const val GCM_TAG_LENGTH_BITS = 128
  }
}
