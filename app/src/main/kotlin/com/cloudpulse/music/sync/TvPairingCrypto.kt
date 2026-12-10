package com.cloudpulse.music.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Google Drive OAuth session bundled strictly inside the AES-256-GCM encrypted [TvPairingPayload]
 * so Android TVs (where Google blocks native `drive.readonly` WebView login with `Error 400`)
 * can stream private & high-traffic Google Drive music directly via Drive API v3 without quota limits.
 */
@Serializable
data class TvDriveSessionTransfer(
  val accountId: String,
  val accountLabel: String,
  val accountEmail: String? = null,
  val providerAccountId: String? = null,
  val accessToken: String,
  val refreshToken: String? = null,
  val expiresAtEpochMs: Long = 0L,
  val tokenType: String = "Bearer",
  val scope: String? = null
) {
  val isLongLived: Boolean
    get() = !refreshToken.isNullOrBlank()
}

/**
 * Sensitive auth payload transferred strictly End-to-End Encrypted (PBKDF2-SHA256 + AES-256-GCM)
 * from an authenticated Phone or Web Companion to an Android TV during pairing.
 * Never stored in plaintext on Supabase.
 */
@Serializable
data class TvPairingPayload(
  val refreshToken: String,
  val email: String? = null,
  val syncPassphrase: String? = null,
  val googleDriveSession: TvDriveSessionTransfer? = null,
  val issuedAtEpochMs: Long = 0L
)

@Serializable
data class TvPairingEnvelope(
  val v: Int = 1,
  val kdf: String = "PBKDF2-SHA256",
  val iter: Int = PBKDF2_ITERATIONS,
  val salt: String,
  val iv: String,
  val ct: String
) {
  companion object {
    const val PBKDF2_ITERATIONS = 100_000
  }
}

/**
 * Pure-Kotlin E2E cryptography & code helper for Android TV pairing.
 *
 * Design:
 * - Generates an 8-character human-friendly code `XXXX-YYYY` from a 32-character unambiguous alphabet
 *   (excludes confusing `0`, `O`, `1`, `I`) providing 40 bits of entropy.
 * - Only the 6-character prefix (`extractSessionId`) is sent to `public.tv_pairing_sessions.code`
 *   as the temporary lookup key (5-minute TTL).
 * - The full 8-character code + domain salt derives the 256-bit AES-GCM key via PBKDF2-SHA256
 *   (100,000 iterations), 100% bit-compatible with Web Crypto API in `companion.html`.
 */
object TvPairingCrypto {
  const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
  const val FULL_CODE_LENGTH = 8
  const val SESSION_ID_LENGTH = 6
  const val KEY_DOMAIN_SUFFIX = ":music-c-tv-pair-v1"
  const val DEFAULT_COMPANION_BASE_URL = "https://cuongqd85.github.io/Music-C/companion.html"

  private const val SALT_BYTES = 16
  private const val IV_BYTES = 12
  private const val KEY_BITS = 256
  private const val GCM_TAG_BITS = 128

  private val secureRandom = SecureRandom()
  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  /**
   * Generates a fresh 8-character pairing code formatted as `XXXX-YYYY`
   * using only unambiguous uppercase characters (`ABCDEFGHJKLMNPQRSTUVWXYZ23456789`).
   */
  fun generatePairingCode(): String {
    val chars = CharArray(FULL_CODE_LENGTH) {
      CODE_ALPHABET[secureRandom.nextInt(CODE_ALPHABET.length)]
    }
    return formatDisplayCode(String(chars))
  }

  /**
   * Normalizes user input (strips spaces, hyphens, uppercases) and validates all characters.
   */
  fun normalizeCode(rawInput: String): String {
    return rawInput
      .trim()
      .uppercase()
      .filter { it in CODE_ALPHABET }
  }

  fun isValidPairingCode(rawInput: String): Boolean {
    val clean = normalizeCode(rawInput)
    return clean.length == FULL_CODE_LENGTH
  }

  fun formatDisplayCode(rawInput: String): String {
    val clean = normalizeCode(rawInput)
    return if (clean.length == FULL_CODE_LENGTH) {
      "${clean.substring(0, 4)}-${clean.substring(4, 8)}"
    } else {
      clean
    }
  }

  /**
   * Returns the 6-character database lookup key stored in `public.tv_pairing_sessions.code`.
   * Keeping the remaining characters client-side ensures the database never holds the full encryption secret.
   */
  fun extractSessionId(rawInput: String): String {
    val clean = normalizeCode(rawInput)
    require(clean.length >= SESSION_ID_LENGTH) {
      "Mã ghép đôi TV không hợp lệ (cần dạng XXXX-YYYY)."
    }
    return clean.substring(0, SESSION_ID_LENGTH)
  }

  fun buildQrPairingUrl(
    pairingCode: String,
    companionBaseUrl: String = DEFAULT_COMPANION_BASE_URL
  ): String {
    val formatted = formatDisplayCode(pairingCode)
    require(isValidPairingCode(formatted)) { "Mã ghép đôi TV không hợp lệ." }
    val cleanBase = companionBaseUrl.trim().substringBefore('?')
    return "$cleanBase?tvPair=$formatted"
  }

  /**
   * Extracts and validates a `tvPair` pairing code from a scanned QR URL or raw query string
   * (e.g. `https://cuongqd85.github.io/Music-C/companion.html?tvPair=H7K2-M9P4`).
   */
  fun parseDeepLinkPairingCode(rawUrlOrCode: String?): String? {
    val trimmed = rawUrlOrCode?.trim().orEmpty()
    if (trimmed.isBlank()) return null

    // Direct code input (e.g. "H7K2-M9P4" or "H7K2M9P4")
    if (!trimmed.contains("tvPair=", ignoreCase = true) && !trimmed.contains("://")) {
      return formatDisplayCode(trimmed).takeIf { isValidPairingCode(it) }
    }

    val queryPart = trimmed.substringAfter('?', "").substringBefore('#')
    if (queryPart.isBlank()) return null

    for (pair in queryPart.split('&')) {
      val idx = pair.indexOf('=')
      if (idx <= 0) continue
      val key = pair.substring(0, idx).trim()
      if (key.equals("tvPair", ignoreCase = true)) {
        val rawVal = runCatching {
          URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8.name())
        }.getOrDefault(pair.substring(idx + 1))
        val formatted = formatDisplayCode(rawVal)
        return formatted.takeIf { isValidPairingCode(it) }
      }
    }
    return null
  }

  fun encryptPayload(payload: TvPairingPayload, pairingCode: String): String {
    val cleanCode = normalizeCode(pairingCode)
    require(cleanCode.length == FULL_CODE_LENGTH) {
      "Mã ghép đôi TV phải gồm đúng 8 ký tự hợp lệ (dạng XXXX-YYYY)."
    }
    require(payload.refreshToken.isNotBlank()) {
      "Phiên đăng nhập không hợp lệ (thiếu refresh token)."
    }

    val salt = ByteArray(SALT_BYTES).also(secureRandom::nextBytes)
    val iv = ByteArray(IV_BYTES).also(secureRandom::nextBytes)
    val key = deriveAesKey(cleanCode, salt, TvPairingEnvelope.PBKDF2_ITERATIONS)

    val plainBytes = json.encodeToString(payload).toByteArray(StandardCharsets.UTF_8)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
    val ciphertext = cipher.doFinal(plainBytes)

    val envelope = TvPairingEnvelope(
      v = 1,
      kdf = "PBKDF2-SHA256",
      iter = TvPairingEnvelope.PBKDF2_ITERATIONS,
      salt = Base64.getEncoder().encodeToString(salt),
      iv = Base64.getEncoder().encodeToString(iv),
      ct = Base64.getEncoder().encodeToString(ciphertext)
    )
    return json.encodeToString(envelope)
  }

  fun decryptPayload(envelopeJson: String, pairingCode: String): Result<TvPairingPayload> = runCatching {
    val cleanCode = normalizeCode(pairingCode)
    require(cleanCode.length == FULL_CODE_LENGTH) {
      "Mã ghép đôi TV không hợp lệ."
    }
    val envelope = json.decodeFromString<TvPairingEnvelope>(envelopeJson.trim())
    require(envelope.v == 1) { "Phiên bản gói ghép đôi v${envelope.v} không được hỗ trợ." }

    val salt = Base64.getDecoder().decode(envelope.salt)
    val iv = Base64.getDecoder().decode(envelope.iv)
    val ct = Base64.getDecoder().decode(envelope.ct)
    val iterations = envelope.iter.coerceIn(10_000, 600_000)

    val key = deriveAesKey(cleanCode, salt, iterations)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
    val plainBytes = try {
      cipher.doFinal(ct)
    } catch (e: Exception) {
      throw IllegalArgumentException("Không thể giải mã phiên ghép đôi TV (sai mã xác nhận hoặc gói hỏng).", e)
    }
    json.decodeFromString<TvPairingPayload>(String(plainBytes, StandardCharsets.UTF_8))
  }

  private fun deriveAesKey(normalizedCode: String, salt: ByteArray, iterations: Int): SecretKeySpec {
    val secretInput = "$normalizedCode$KEY_DOMAIN_SUFFIX"
    val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
    val spec = PBEKeySpec(secretInput.toCharArray(), salt, iterations, KEY_BITS)
    val bytes = factory.generateSecret(spec).encoded
    spec.clearPassword()
    return SecretKeySpec(bytes, "AES")
  }
}
