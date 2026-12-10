package com.cloudpulse.music.domain.lyrics

import com.cloudpulse.music.cloud.SecureTokenStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@Serializable
data class FingerprintConfig(
  val auddApiToken: String = "",
  val acrHost: String = "",
  val acrAccessKey: String = "",
  val acrAccessSecret: String = ""
) {
  val hasAudD: Boolean get() = auddApiToken.trim().isNotBlank()
  val hasAcrCloud: Boolean
    get() = acrHost.trim().isNotBlank() &&
      acrAccessKey.trim().isNotBlank() &&
      acrAccessSecret.trim().isNotBlank()
  val isConfigured: Boolean get() = hasAudD || hasAcrCloud
}

/**
 * Pure-Kotlin helpers for ACRCloud HMAC-SHA1 request signing and AudD/ACRCloud JSON parsing
 * (100% unit-testable on JVM).
 */
object AudioFingerprintCodec {
  private val json = Json { ignoreUnknownKeys = true; isLenient = true }

  fun buildAcrStringToSign(
    accessKey: String,
    timestampSec: Long,
    httpMethod: String = "POST",
    httpUri: String = "/v1/identify",
    dataType: String = "audio",
    signatureVersion: String = "1"
  ): String = listOf(httpMethod, httpUri, accessKey, dataType, signatureVersion, timestampSec.toString())
    .joinToString("\n")

  fun signAcrCloudHmacSha1(stringToSign: String, accessSecret: String): String {
    val mac = Mac.getInstance("HmacSHA1")
    mac.init(SecretKeySpec(accessSecret.toByteArray(Charsets.UTF_8), "HmacSHA1"))
    val digest = mac.doFinal(stringToSign.toByteArray(Charsets.UTF_8))
    return Base64.getEncoder().encodeToString(digest)
  }

  fun parseAudDResponse(rawBody: String): Result<AiSongIdentification?> = runCatching {
    val parsed = json.decodeFromString<AudDApiResponse>(rawBody)
    if (parsed.status.equals("error", ignoreCase = true)) {
      val msg = parsed.error?.errorMessage ?: "AudD trả về lỗi"
      throw IOException("AudD: $msg")
    }
    val item = parsed.result ?: return@runCatching null
    val title = item.title?.trim().orEmpty()
    if (title.isBlank()) return@runCatching null
    AiSongIdentification(
      title = title,
      artist = item.artist?.trim().orEmpty(),
      language = "",
      heardLyrics = "",
      confidence = "high",
      note = "Nhận diện sóng âm (AudD Fingerprint)"
    )
  }

  fun parseAcrCloudResponse(rawBody: String): Result<AiSongIdentification?> = runCatching {
    val parsed = json.decodeFromString<AcrCloudApiResponse>(rawBody)
    val code = parsed.status?.code ?: -1
    if (code == 1001) return@runCatching null // No result found
    if (code != 0) {
      throw IOException("ACRCloud (${code}): ${parsed.status?.msg ?: "Lỗi nhận diện"}")
    }
    val music = parsed.metadata?.music?.firstOrNull() ?: return@runCatching null
    val title = music.title?.trim().orEmpty()
    if (title.isBlank()) return@runCatching null
    val artist = music.artists.mapNotNull { it.name?.trim()?.takeIf(String::isNotBlank) }.joinToString(", ")
    AiSongIdentification(
      title = title,
      artist = artist,
      language = "",
      heardLyrics = "",
      confidence = "high",
      note = "Nhận diện sóng âm (ACRCloud Fingerprint)"
    )
  }
}

@Serializable
private data class AudDApiResponse(
  val status: String = "",
  val result: AudDResult? = null,
  val error: AudDError? = null
)

@Serializable
private data class AudDResult(
  val title: String? = null,
  val artist: String? = null,
  val album: String? = null
)

@Serializable
private data class AudDError(
  @SerialName("error_message") val errorMessage: String? = null
)

@Serializable
private data class AcrCloudApiResponse(
  val status: AcrStatus? = null,
  val metadata: AcrMetadata? = null
)

@Serializable
private data class AcrStatus(
  val code: Int = -1,
  val msg: String? = null
)

@Serializable
private data class AcrMetadata(
  val music: List<AcrMusicItem> = emptyList()
)

@Serializable
private data class AcrMusicItem(
  val title: String? = null,
  val artists: List<AcrArtist> = emptyList()
)

@Serializable
private data class AcrArtist(
  val name: String? = null
)

/**
 * Shazam-style acoustic audio fingerprinting service supporting BOTH **AudD** and **ACRCloud**.
 * Recognizes songs with ~99% accuracy from a single 8–10 second audio clip in ~1–2 seconds
 * with ZERO LLM tokens. Credentials are stored encrypted via AES-256-GCM in [SecureTokenStore].
 */
class AudioFingerprintService(
  private val secureTokenStore: SecureTokenStore,
  okHttpClient: OkHttpClient
) {
  private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
  private val fpHttpClient: OkHttpClient = okHttpClient.newBuilder()
    .connectTimeout(10, TimeUnit.SECONDS)
    .writeTimeout(20, TimeUnit.SECONDS)
    .readTimeout(20, TimeUnit.SECONDS)
    .callTimeout(25, TimeUnit.SECONDS)
    .build()

  fun getConfig(): FingerprintConfig {
    val raw = secureTokenStore.getSecret(SECRET_FINGERPRINT_CONFIG) ?: return FingerprintConfig()
    return runCatching { json.decodeFromString<FingerprintConfig>(raw) }.getOrDefault(FingerprintConfig())
  }

  fun isConfigured(): Boolean = getConfig().isConfigured

  fun getStatusSummary(): String {
    val cfg = getConfig()
    val providers = buildList {
      if (cfg.hasAcrCloud) add("ACRCloud")
      if (cfg.hasAudD) add("AudD")
    }
    return if (providers.isEmpty()) "Chưa cấu hình • Tùy chọn (nhận diện sóng âm kiểu Shazam)"
    else "Đã bật (AES-256): ${providers.joinToString(" + ")}"
  }

  fun saveConfig(config: FingerprintConfig) {
    val clean = FingerprintConfig(
      auddApiToken = config.auddApiToken.trim(),
      acrHost = config.acrHost.trim().removePrefix("https://").removePrefix("http://").trimEnd('/'),
      acrAccessKey = config.acrAccessKey.trim(),
      acrAccessSecret = config.acrAccessSecret.trim()
    )
    if (!clean.isConfigured) {
      secureTokenStore.deleteSecret(SECRET_FINGERPRINT_CONFIG)
    } else {
      secureTokenStore.saveSecret(SECRET_FINGERPRINT_CONFIG, json.encodeToString(clean))
    }
  }

  fun clearConfig() {
    secureTokenStore.deleteSecret(SECRET_FINGERPRINT_CONFIG)
  }

  /**
   * Attempts acoustic fingerprint identification using configured providers (ACRCloud -> AudD).
   * Returns `Result.success(null)` if no match found (so caller can seamlessly fall back to Gemini AI).
   */
  suspend fun identify(
    audioBytes: ByteArray,
    mimeType: String
  ): Result<AiSongIdentification?> = withContext(Dispatchers.IO) {
    runCatching {
      val cfg = getConfig()
      if (!cfg.isConfigured) return@runCatching null
      require(audioBytes.size >= 4_000) { "Đoạn âm thanh quá ngắn." }

      val errors = mutableListOf<String>()

      if (cfg.hasAcrCloud) {
        val acrAttempt = runCatching { callAcrCloud(cfg, audioBytes, mimeType) }
        if (acrAttempt.isSuccess) {
          acrAttempt.getOrNull()?.let { return@runCatching it }
        } else {
          errors.add(acrAttempt.exceptionOrNull()?.localizedMessage ?: "Lỗi ACRCloud")
        }
      }

      if (cfg.hasAudD) {
        val auddAttempt = runCatching { callAudD(cfg.auddApiToken, audioBytes, mimeType) }
        if (auddAttempt.isSuccess) {
          auddAttempt.getOrNull()?.let { return@runCatching it }
        } else {
          errors.add(auddAttempt.exceptionOrNull()?.localizedMessage ?: "Lỗi AudD")
        }
      }

      if (errors.isNotEmpty()) {
        throw IOException(errors.joinToString(" • "))
      }
      null
    }
  }

  private fun callAudD(token: String, audioBytes: ByteArray, mimeType: String): AiSongIdentification? {
    val ext = if (mimeType.contains("mp3") || mimeType.contains("mpeg")) "mp3" else "wav"
    val body = MultipartBody.Builder()
      .setType(MultipartBody.FORM)
      .addFormDataPart("api_token", token)
      .addFormDataPart("file", "clip.$ext", audioBytes.toRequestBody(mimeType.toMediaType()))
      .build()

    val request = Request.Builder()
      .url("https://api.audd.io/")
      .post(body)
      .build()

    fpHttpClient.newCall(request).execute().use { response ->
      val str = response.body?.string().orEmpty()
      if (!response.isSuccessful) {
        throw IOException("AudD lỗi HTTP ${response.code}")
      }
      return AudioFingerprintCodec.parseAudDResponse(str).getOrThrow()
    }
  }

  private fun callAcrCloud(cfg: FingerprintConfig, audioBytes: ByteArray, mimeType: String): AiSongIdentification? {
    val timestamp = System.currentTimeMillis() / 1000L
    val stringToSign = AudioFingerprintCodec.buildAcrStringToSign(
      accessKey = cfg.acrAccessKey,
      timestampSec = timestamp
    )
    val signature = AudioFingerprintCodec.signAcrCloudHmacSha1(stringToSign, cfg.acrAccessSecret)
    val ext = if (mimeType.contains("mp3") || mimeType.contains("mpeg")) "mp3" else "wav"

    val body = MultipartBody.Builder()
      .setType(MultipartBody.FORM)
      .addFormDataPart("sample", "clip.$ext", audioBytes.toRequestBody(mimeType.toMediaType()))
      .addFormDataPart("sample_bytes", audioBytes.size.toString())
      .addFormDataPart("access_key", cfg.acrAccessKey)
      .addFormDataPart("data_type", "audio")
      .addFormDataPart("signature_version", "1")
      .addFormDataPart("signature", signature)
      .addFormDataPart("timestamp", timestamp.toString())
      .build()

    val request = Request.Builder()
      .url("https://${cfg.acrHost}/v1/identify")
      .post(body)
      .build()

    fpHttpClient.newCall(request).execute().use { response ->
      val str = response.body?.string().orEmpty()
      if (!response.isSuccessful) {
        throw IOException("ACRCloud lỗi HTTP ${response.code}")
      }
      return AudioFingerprintCodec.parseAcrCloudResponse(str).getOrThrow()
    }
  }

  companion object {
    private const val SECRET_FINGERPRINT_CONFIG = "audio_fingerprint_config_v1"
  }
}
