package com.cloudpulse.music.sync

import com.cloudpulse.music.BuildConfig
import com.cloudpulse.music.cloud.GoogleDriveProvider
import com.cloudpulse.music.playback.CloudAuthDataSource
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

@Serializable
data class TvPairingCreateRpcRequest(
  @SerialName("p_code") val code: String,
  @SerialName("p_ttl_seconds") val ttlSeconds: Int = 300
)

@Serializable
data class TvPairingCreateRpcResponse(
  val ok: Boolean = false,
  val code: String? = null,
  val status: String? = null,
  val reason: String? = null,
  @SerialName("expires_at") val expiresAt: String? = null
)

@Serializable
data class TvPairingApproveRpcRequest(
  @SerialName("p_code") val code: String,
  @SerialName("p_encrypted_payload") val encryptedPayload: String
)

@Serializable
data class TvPairingApproveRpcResponse(
  val ok: Boolean = false,
  val status: String? = null,
  val reason: String? = null
)

@Serializable
data class TvPairingPollRpcRequest(
  @SerialName("p_code") val code: String
)

@Serializable
data class TvPairingPollRpcResponse(
  val status: String = "not_found",
  @SerialName("encrypted_payload") val encryptedPayload: String? = null,
  @SerialName("expires_at") val expiresAt: String? = null
)

data class ActiveTvPairingSession(
  val displayCode: String,
  val sessionId: String,
  val qrUrl: String,
  val expiresAtEpochMs: Long
)

sealed interface TvPairingPollResult {
  data object Pending : TvPairingPollResult
  data object Expired : TvPairingPollResult
  data object Consumed : TvPairingPollResult
  data class Approved(val payload: TvPairingPayload) : TvPairingPollResult
}

/**
 * Coordinates E2E-encrypted Android TV <-> Phone / Web Companion pairing via Supabase RPCs.
 *
 * - TV side: [createSession] -> display code + QR -> loop [pollSession] every 2.5s -> [importPairedSession]
 * - Phone side: [approvePairingCode] encrypts current refreshToken (+ optional E2E vault passphrase)
 *   and calls `approve_tv_pairing_session` as the authenticated user.
 */
class TvPairingManager(
  private val supabaseClient: SupabaseClient?,
  private val okHttpClient: OkHttpClient,
  private val cloudSyncManager: CloudSyncManager,
  private val googleDriveProvider: GoogleDriveProvider? = null
) {
  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  private val baseUrl: String
    get() = BuildConfig.SUPABASE_URL.trim().trimEnd('/')

  private val publishableKey: String
    get() = BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim()

  val isConfigured: Boolean
    get() = supabaseClient != null && baseUrl.isNotBlank() && publishableKey.isNotBlank()

  fun resolveCompanionBaseUrl(): String {
    val repo = BuildConfig.GITHUB_RELEASES_REPO.trim()
    val parts = repo.split("/")
    return if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
      "https://${parts[0].lowercase()}.github.io/${parts[1]}/studio.html"
    } else {
      TvPairingCrypto.DEFAULT_COMPANION_BASE_URL
    }
  }

  /**
   * Called on Android TV: creates a 5-minute ephemeral pairing session in Supabase.
   */
  suspend fun createSession(ttlSeconds: Int = DEFAULT_TTL_SECONDS): Result<ActiveTvPairingSession> =
    withContext(Dispatchers.IO) {
      runCatching {
        require(isConfigured) { "Chưa cấu hình Supabase để ghép đôi TV." }
        repeat(3) {
          val displayCode = TvPairingCrypto.generatePairingCode()
          val sessionId = TvPairingCrypto.extractSessionId(displayCode)
          val body = json.encodeToString(TvPairingCreateRpcRequest(code = sessionId, ttlSeconds = ttlSeconds))
          val raw = postRpc("create_tv_pairing_session", body, accessToken = null)
          val resp = json.decodeFromString<TvPairingCreateRpcResponse>(raw)
          if (resp.ok) {
            val expiresAtMs = resp.expiresAt?.let(SyncConflictResolver::isoToEpochMs)
              ?: (System.currentTimeMillis() + ttlSeconds * 1000L)
            return@runCatching ActiveTvPairingSession(
              displayCode = displayCode,
              sessionId = sessionId,
              qrUrl = TvPairingCrypto.buildQrPairingUrl(displayCode, resolveCompanionBaseUrl()),
              expiresAtEpochMs = expiresAtMs
            )
          }
        }
        throw IOException("Không tạo được mã ghép đôi TV mới. Vui lòng thử lại.")
      }
    }

  /**
   * Called on Android TV every ~2.5s: polls session status and decrypts payload on approval.
   */
  suspend fun pollSession(session: ActiveTvPairingSession): Result<TvPairingPollResult> =
    withContext(Dispatchers.IO) {
      runCatching {
        require(isConfigured) { "Chưa cấu hình Supabase." }
        val body = json.encodeToString(TvPairingPollRpcRequest(code = session.sessionId))
        val raw = postRpc("poll_tv_pairing_session", body, accessToken = null)
        val resp = json.decodeFromString<TvPairingPollRpcResponse>(raw)
        when (resp.status) {
          "pending" -> TvPairingPollResult.Pending
          "expired", "not_found" -> TvPairingPollResult.Expired
          "consumed" -> TvPairingPollResult.Consumed
          "approved" -> {
            val encrypted = resp.encryptedPayload?.takeIf { it.isNotBlank() }
              ?: throw IOException("Phiên ghép đôi được duyệt nhưng không có dữ liệu mã hóa.")
            val payload = TvPairingCrypto.decryptPayload(encrypted, session.displayCode).getOrThrow()
            TvPairingPollResult.Approved(payload)
          }
          else -> TvPairingPollResult.Expired
        }
      }
    }

  /**
   * Called on Android TV once [pollSession] returns [TvPairingPollResult.Approved]:
   * exchanges the encrypted refreshToken for a live Supabase session, saves optional E2E passphrase,
   * and imports optional E2E-transferred Google Drive OAuth session (bypassing Android TV WebView block!).
   */
  suspend fun importPairedSession(payload: TvPairingPayload): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
      val client = supabaseClient
        ?: throw IllegalStateException("Chưa cấu hình Supabase.")
      // If TV is already signed into the same account, still refresh/import safely without failing Drive transfer
      val refreshed = runCatching { client.auth.refreshSession(payload.refreshToken) }.getOrNull()
      if (refreshed != null) {
        client.auth.importSession(refreshed)
      } else if (client.auth.currentUserOrNull() == null) {
        throw IllegalStateException("Không thể kích hoạt phiên đăng nhập Supabase trên TV. Hãy tạo mã mới và thử lại.")
      }
      payload.syncPassphrase?.trim()?.takeIf { it.length >= 4 }?.let { pass ->
        cloudSyncManager.saveSyncPassphrase(pass)
      }
      payload.googleDriveSession?.let { driveTransfer ->
        googleDriveProvider?.importTransferredSession(driveTransfer)?.getOrThrow()
        CloudAuthDataSource.clearPublicDriveCache()
      }
      Unit
    }
  }

  /**
   * Called on an authenticated Phone: encrypts the user's Supabase session (+ optional E2E passphrase
   * + optional Google Drive OAuth session) using the 12-char v2 (or legacy 8-char v1) code shown on TV
   * and approves pairing via RPC.
   */
  suspend fun approvePairingCode(
    rawCodeOrUrl: String,
    includeSyncPassphrase: Boolean,
    includeGoogleDriveSession: Boolean = true
  ): Result<Boolean> = withContext(Dispatchers.IO) {
    runCatching {
      val client = supabaseClient
        ?: throw IllegalStateException("Chưa cấu hình Supabase.")
      val currentSession = client.auth.currentSessionOrNull()
        ?: throw IllegalStateException("Bạn cần đăng nhập tài khoản Music-C trước khi liên kết TV.")

      val formattedCode = TvPairingCrypto.parseDeepLinkPairingCode(rawCodeOrUrl)
        ?: throw IllegalArgumentException("Mã ghép đôi TV chưa đúng định dạng (12 ký tự dạng XXXX-YYYY-ZZZZ hoặc 8 ký tự XXXX-YYYY).")
      val sessionId = TvPairingCrypto.extractSessionId(formattedCode)

      val refreshToken = currentSession.refreshToken.takeIf { it.isNotBlank() }
        ?: throw IllegalStateException("Phiên đăng nhập thiếu refresh token. Hãy đăng xuất rồi đăng nhập lại.")
      val email = currentSession.user?.email
      val passphrase = if (includeSyncPassphrase) {
        cloudSyncManager.getCurrentSyncPassphrase()
      } else {
        null
      }
      val driveTransfer = if (includeGoogleDriveSession) {
        googleDriveProvider?.exportSessionForTvTransfer()
      } else {
        null
      }

      val payload = TvPairingPayload(
        refreshToken = refreshToken,
        email = email,
        syncPassphrase = passphrase,
        googleDriveSession = driveTransfer,
        issuedAtEpochMs = System.currentTimeMillis()
      )
      val encrypted = TvPairingCrypto.encryptPayload(payload, formattedCode)
      val body = json.encodeToString(
        TvPairingApproveRpcRequest(code = sessionId, encryptedPayload = encrypted)
      )

      val raw = postRpc("approve_tv_pairing_session", body, accessToken = currentSession.accessToken)
      val resp = json.decodeFromString<TvPairingApproveRpcResponse>(raw)
      if (!resp.ok) {
        val message = when (resp.reason) {
          "not_found_or_expired" -> "Mã ghép đôi không tồn tại, đã hết hạn (5 phút) hoặc đã được dùng. Hãy tạo mã mới trên TV."
          "invalid_code" -> "Mã ghép đôi không hợp lệ."
          else -> "Không thể liên kết TV (${resp.reason ?: "unknown"})."
        }
        throw IllegalStateException(message)
      }
      driveTransfer != null
    }
  }

  private fun postRpc(functionName: String, bodyJson: String, accessToken: String?): String {
    val reqBuilder = Request.Builder()
      .url("$baseUrl/rest/v1/rpc/$functionName")
      .header("apikey", publishableKey)
      .header("Accept", "application/json")
      .header("Content-Type", "application/json")
      .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))

    if (!accessToken.isNullOrBlank()) {
      reqBuilder.header("Authorization", "Bearer $accessToken")
    } else if (!publishableKey.startsWith("sb_publishable_")) {
      reqBuilder.header("Authorization", "Bearer $publishableKey")
    }

    okHttpClient.newCall(reqBuilder.build()).execute().use { response ->
      val text = response.body?.string().orEmpty()
      if (!response.isSuccessful) {
        throw IOException("Lỗi máy chủ ghép đôi (HTTP ${response.code}): ${text.take(160)}")
      }
      return text
    }
  }

  companion object {
    const val DEFAULT_TTL_SECONDS = 300
    const val POLL_INTERVAL_MS = 2_500L
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
  }
}
