package com.cloudpulse.music.cloud

import android.accounts.Account
import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import com.cloudpulse.music.BuildConfig
import com.cloudpulse.music.data.local.CloudAccountEntity
import com.cloudpulse.music.data.repository.LibraryRepository
import com.cloudpulse.music.domain.model.CloudProviderType
import com.cloudpulse.music.domain.model.SyncState
import com.cloudpulse.music.sync.TvDriveSessionTransfer
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.UUID

/**
 * Pure-Kotlin OAuth 2.0 PKCE & Google Drive filtering utilities (unit-testable on JVM).
 */
object GoogleDriveConfig {
  const val AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
  const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
  const val DRIVE_FILES_ENDPOINT = "https://www.googleapis.com/drive/v3/files"
  const val DRIVE_ABOUT_ENDPOINT = "https://www.googleapis.com/drive/v3/about"
  const val DRIVE_SCOPE_READONLY = "https://www.googleapis.com/auth/drive.readonly"
  const val DRIVE_SCOPE_FULL = "https://www.googleapis.com/auth/drive"
  const val OAUTH_PROMPT = "select_account consent"
  const val FOLDER_MIME_TYPE = "application/vnd.google-apps.folder"
  const val GDRIVE_URI_SCHEME = "gdrive"
  const val AUTO_ACCOUNT_ID = "__auto__"

  val SUPPORTED_AUDIO_EXTENSIONS = setOf(
    "mp3", "flac", "m4a", "alac", "ogg", "wav", "opus", "aac", "ape", "mka", "weba", "amr", "ac3", "dts"
  )

  fun isCueFileName(name: String?): Boolean =
    name?.trim()?.endsWith(".cue", ignoreCase = true) == true

  fun isValidClientId(clientId: String): Boolean =
    clientId.trim().endsWith(".apps.googleusercontent.com") &&
      clientId.trim().removeSuffix(".apps.googleusercontent.com").isNotBlank()

  fun computeRedirectScheme(clientId: String): String {
    val clean = clientId.trim()
    val prefix = clean.removeSuffix(".apps.googleusercontent.com")
    return "com.googleusercontent.apps.$prefix"
  }

  fun computeRedirectUri(clientId: String): String =
    "${computeRedirectScheme(clientId)}:/oauth2redirect"

  fun buildMediaUri(accountId: String, remoteFileId: String): String =
    "$GDRIVE_URI_SCHEME://$accountId/$remoteFileId"

  fun parseMediaUri(uriString: String): Pair<String, String>? {
    if (!uriString.startsWith("$GDRIVE_URI_SCHEME://", ignoreCase = true)) return null
    val remainder = uriString.substring("$GDRIVE_URI_SCHEME://".length)
    val slashIndex = remainder.indexOf('/')
    if (slashIndex <= 0 || slashIndex >= remainder.lastIndex) return null
    val accountId = remainder.substring(0, slashIndex)
    val fileId = remainder.substring(slashIndex + 1).substringBefore('?')
    if (accountId.isBlank() || fileId.isBlank()) return null
    return accountId to fileId
  }

  fun isSupportedDriveItem(name: String, mimeType: String?): Boolean {
    if (mimeType == FOLDER_MIME_TYPE) return true
    if (mimeType?.startsWith("audio/", ignoreCase = true) == true) return true
    if (mimeType.equals("application/ogg", ignoreCase = true)) return true
    val ext = name.substringAfterLast('.', "").lowercase()
    return ext in SUPPORTED_AUDIO_EXTENSIONS
  }

  fun generateCodeVerifier(): String {
    val bytes = ByteArray(48)
    SecureRandom().nextBytes(bytes)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
  }

  fun generateCodeChallenge(codeVerifier: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
      .digest(codeVerifier.toByteArray(Charsets.US_ASCII))
    return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
  }

  fun generateState(): String {
    val bytes = ByteArray(24)
    SecureRandom().nextBytes(bytes)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
  }
}

sealed class NativeDriveAuthOutcome {
  data class NeedsConsent(val intentSender: IntentSender) : NativeDriveAuthOutcome()
  data class Authorized(val account: CloudAccountEntity) : NativeDriveAuthOutcome()
}

/**
 * Google Drive implementation of [CloudProvider] using native Google Identity Services
 * ([Identity.getAuthorizationClient]) with silent token refresh and Chrome Custom Tabs PKCE fallback,
 * plus Google Drive API v3.
 */
class GoogleDriveProvider(
  context: Context,
  private val okHttpClient: OkHttpClient,
  private val tokenStore: SecureTokenStore,
  private val libraryRepository: LibraryRepository,
  private val clientId: String = BuildConfig.GOOGLE_OAUTH_CLIENT_ID.trim()
) : CloudProvider {

  override val type: CloudProviderType = CloudProviderType.GOOGLE_DRIVE

  private val appContext = context.applicationContext
  private val pendingPrefs = appContext.getSharedPreferences(PENDING_OAUTH_PREFS, Context.MODE_PRIVATE)
  private val refreshMutex = Mutex()
  private val json = Json { ignoreUnknownKeys = true }

  private val _pendingRedirectUri = MutableStateFlow<Uri?>(null)
  val pendingRedirectUri: StateFlow<Uri?> = _pendingRedirectUri.asStateFlow()

  val isConfigured: Boolean
    get() = GoogleDriveConfig.isValidClientId(clientId)

  val redirectScheme: String?
    get() = if (isConfigured) GoogleDriveConfig.computeRedirectScheme(clientId) else null

  val redirectUri: String?
    get() = if (isConfigured) GoogleDriveConfig.computeRedirectUri(clientId) else null

  fun onOAuthRedirect(uri: Uri): Boolean {
    val expectedScheme = redirectScheme ?: return false
    if (!uri.scheme.equals(expectedScheme, ignoreCase = true)) return false
    _pendingRedirectUri.value = uri
    return true
  }

  fun clearPendingRedirect() {
    _pendingRedirectUri.value = null
  }

  fun isPlayServicesAvailable(): Boolean = runCatching {
    GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(appContext) == ConnectionResult.SUCCESS
  }.getOrDefault(false)

  /**
   * Builds Android's native Google Account Chooser intent (API 23+, requires zero runtime permissions).
   * Allows switching accounts after logout or adding a 2nd/3rd Google Drive account instead of
   * silently reusing the last authorized account cached by Google Play Services.
   */
  fun buildGoogleAccountPickerIntent(): Intent =
    AccountManager.newChooseAccountIntent(
      /* selectedAccount = */ null,
      /* allowableAccounts = */ null,
      /* allowableAccountTypes = */ arrayOf("com.google"),
      /* descriptionOverrideText = */ "Chọn tài khoản Google Drive để kết nối với Music-C",
      /* addAccountAuthTokenType = */ null,
      /* addAccountRequiredFeatures = */ null,
      /* addAccountOptions = */ null
    )

  /**
   * Starts native Google Identity Services authorization for Google Drive (`drive.readonly`).
   * Pass [accountEmail] from [buildGoogleAccountPickerIntent] so users can freely switch or
   * connect multiple Google Drive accounts.
   */
  suspend fun requestNativeGoogleSignIn(
    accountEmail: String? = null
  ): Result<NativeDriveAuthOutcome> = withContext(Dispatchers.IO) {
    runCatching {
      if (!isPlayServicesAvailable()) {
        throw IllegalStateException("Thiết bị không có Google Play Services.")
      }
      val reqScope = activeDriveScope()
      val reqBuilder = AuthorizationRequest.Builder()
        .setRequestedScopes(listOf(Scope(reqScope)))
      accountEmail?.trim()?.takeIf { it.isNotBlank() }?.let { email ->
        reqBuilder.setAccount(Account(email, "com.google"))
      }
      val result = Tasks.await(Identity.getAuthorizationClient(appContext).authorize(reqBuilder.build()))
      val pending = result.pendingIntent
      if (result.hasResolution() && pending != null) {
        NativeDriveAuthOutcome.NeedsConsent(pending.intentSender)
      } else {
        val token = result.accessToken?.takeIf { it.isNotBlank() }
          ?: throw IllegalStateException("Google không trả về access token. Hãy thử kết nối lại.")
        val account = persistSignedInAccount(
          accessToken = token,
          refreshToken = null,
          expiresInSec = GMS_TOKEN_LIFETIME_SEC,
          tokenType = TOKEN_TYPE_GMS_NATIVE,
          scope = reqScope
        )
        NativeDriveAuthOutcome.Authorized(account)
      }
    }.recoverCatching { err ->
      throw mapGoogleAuthException(err)
    }
  }

  /**
   * Completes the native Google consent popup result returned from `StartIntentSenderForResult`.
   */
  suspend fun completeNativeAuthorizationResult(data: Intent?): Result<CloudAccountEntity> = withContext(Dispatchers.IO) {
    runCatching {
      val authResult = Identity.getAuthorizationClient(appContext).getAuthorizationResultFromIntent(data)
      val token = authResult.accessToken?.takeIf { it.isNotBlank() }
        ?: throw IllegalStateException("Không nhận được quyền truy cập Google Drive từ Google.")
      persistSignedInAccount(
        accessToken = token,
        refreshToken = null,
        expiresInSec = GMS_TOKEN_LIFETIME_SEC,
        tokenType = TOKEN_TYPE_GMS_NATIVE,
        scope = activeDriveScope()
      )
    }.recoverCatching { err ->
      throw mapGoogleAuthException(err)
    }
  }

  private fun mapGoogleAuthException(err: Throwable): Throwable {
    val apiEx = (err as? ApiException) ?: (err.cause as? ApiException)
    return when (apiEx?.statusCode) {
      CommonStatusCodes.DEVELOPER_ERROR -> IllegalStateException(
        "Lỗi cấu hình Google Cloud (DEVELOPER_ERROR): Kiểm tra lại Android OAuth Client " +
          "có đúng Package com.cloudpulse.music và SHA-1 khớp máy build, đồng thời đã thêm email vào Test users."
      )
      CommonStatusCodes.CANCELED -> IllegalStateException("Bạn đã hủy đăng nhập Google Drive.")
      CommonStatusCodes.NETWORK_ERROR -> IllegalStateException("Lỗi mạng khi kết nối Google. Vui lòng kiểm tra kết nối Internet.")
      CommonStatusCodes.SIGN_IN_REQUIRED -> IllegalStateException("Vui lòng đăng nhập tài khoản Google trên điện thoại trước.")
      else -> err
    }
  }

  /**
   * Launches Google OAuth 2.0 PKCE consent flow via Chrome Custom Tabs.
   * Returns a friendly error message if `GOOGLE_OAUTH_CLIENT_ID` is not configured.
   */
  fun launchOAuthSignIn(activityContext: Context): Result<Unit> = runCatching {
    if (!isConfigured) {
      throw IllegalStateException(
        "Chưa cấu hình GOOGLE_OAUTH_CLIENT_ID trong local.properties. " +
          "Hãy tạo Android OAuth Client ID trên Google Cloud Console (xem docs/OAUTH_SETUP_GUIDE.md) rồi biên dịch lại app."
      )
    }

    val verifier = GoogleDriveConfig.generateCodeVerifier()
    val challenge = GoogleDriveConfig.generateCodeChallenge(verifier)
    val state = GoogleDriveConfig.generateState()
    val callbackUri = requireNotNull(redirectUri)

    pendingPrefs.edit()
      .putString(KEY_PENDING_STATE, state)
      .putString(KEY_PENDING_VERIFIER, verifier)
      .apply()

    val authUrl = GoogleDriveConfig.AUTH_ENDPOINT.toHttpUrl().newBuilder()
      .addQueryParameter("client_id", clientId)
      .addQueryParameter("redirect_uri", callbackUri)
      .addQueryParameter("response_type", "code")
      .addQueryParameter("scope", activeDriveScope())
      .addQueryParameter("code_challenge", challenge)
      .addQueryParameter("code_challenge_method", "S256")
      .addQueryParameter("state", state)
      .addQueryParameter("prompt", GoogleDriveConfig.OAUTH_PROMPT)
      .build()
      .toString()

    val parsedUri = Uri.parse(authUrl)
    runCatching {
      CustomTabsIntent.Builder()
        .setShowTitle(true)
        .build()
        .launchUrl(activityContext, parsedUri)
    }.getOrElse {
      val fallbackIntent = Intent(Intent.ACTION_VIEW, parsedUri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      activityContext.startActivity(fallbackIntent)
    }
  }

  /**
   * Exchanges OAuth authorization code for tokens, fetches Google Drive profile metadata,
   * encrypts tokens into [SecureTokenStore], and persists account metadata in Room DB.
   */
  suspend fun completeOAuthSignIn(callbackUri: Uri): Result<CloudAccountEntity> = withContext(Dispatchers.IO) {
    runCatching {
      if (!isConfigured) {
        throw IllegalStateException("Chưa cấu hình GOOGLE_OAUTH_CLIENT_ID.")
      }

      val oauthError = callbackUri.getQueryParameter("error")
      if (!oauthError.isNullOrBlank()) {
        val desc = callbackUri.getQueryParameter("error_description")
        throw IllegalStateException(
          if (oauthError == "access_denied") "Bạn đã hủy đăng nhập Google Drive."
          else "Đăng nhập Google Drive thất bại: ${desc ?: oauthError}"
        )
      }

      val code = callbackUri.getQueryParameter("code")
        ?: throw IllegalStateException("Không nhận được mã xác thực OAuth từ Google.")
      val returnedState = callbackUri.getQueryParameter("state")
      val expectedState = pendingPrefs.getString(KEY_PENDING_STATE, null)
      val codeVerifier = pendingPrefs.getString(KEY_PENDING_VERIFIER, null)

      pendingPrefs.edit().clear().apply()

      if (expectedState.isNullOrBlank() || codeVerifier.isNullOrBlank() || returnedState != expectedState) {
        throw IllegalStateException("Phiên xác thực OAuth không hợp lệ hoặc đã hết hạn. Vui lòng thử đăng nhập lại.")
      }

      val tokenResponse = exchangeAuthorizationCode(
        code = code,
        codeVerifier = codeVerifier,
        redirectUri = requireNotNull(redirectUri)
      )

      persistSignedInAccount(
        accessToken = tokenResponse.accessToken,
        refreshToken = tokenResponse.refreshToken,
        expiresInSec = tokenResponse.expiresInSec,
        tokenType = tokenResponse.tokenType ?: "Bearer",
        scope = tokenResponse.scope
      )
    }
  }

  private suspend fun persistSignedInAccount(
    accessToken: String,
    refreshToken: String?,
    expiresInSec: Long,
    tokenType: String,
    scope: String?
  ): CloudAccountEntity {
    val expiresAt = System.currentTimeMillis() + (expiresInSec.coerceAtLeast(60L) * 1000L)
    val userInfo = fetchDriveUser(accessToken)
    val providerAccountId = userInfo.permissionId?.takeIf { it.isNotBlank() }
      ?: userInfo.emailAddress?.takeIf { it.isNotBlank() }
      ?: UUID.randomUUID().toString()

    val existingAccount = libraryRepository.findCloudAccountByProviderId(
      CloudProviderType.GOOGLE_DRIVE,
      providerAccountId
    )
    val accountId = existingAccount?.id
      ?: UUID.nameUUIDFromBytes("gdrive:$providerAccountId".toByteArray()).toString()

    val previousRefresh = tokenStore.getTokens(accountId)?.refreshToken
    val tokenSet = OAuthTokenSet(
      accessToken = accessToken,
      refreshToken = refreshToken ?: previousRefresh,
      expiresAtEpochMs = expiresAt,
      tokenType = tokenType,
      scope = scope
    )
    tokenStore.saveTokens(accountId, tokenSet)

    val label = userInfo.displayName?.takeIf { it.isNotBlank() }
      ?: userInfo.emailAddress?.takeIf { it.isNotBlank() }
      ?: "Google Drive"

    val accountEntity = CloudAccountEntity(
      id = accountId,
      provider = CloudProviderType.GOOGLE_DRIVE.dbValue,
      accountLabel = label,
      providerAccountId = providerAccountId,
      accountEmail = userInfo.emailAddress,
      updatedAtEpochMs = System.currentTimeMillis(),
      deletedAtEpochMs = null,
      syncState = SyncState.DIRTY.name
    )
    libraryRepository.upsertCloudAccount(accountEntity)
    libraryRepository.rebindOrphanedGoogleDriveItems(accountEntity.id)
    return accountEntity
  }

  override suspend fun listFolder(
    accountId: String,
    folderId: String?,
    pageToken: String?
  ): Result<CloudFolderPage> = withContext(Dispatchers.IO) {
    runCatching {
      val safeParent = (folderId?.takeIf { it.isNotBlank() } ?: "root").replace("'", "\\'")
      val query = "'$safeParent' in parents and trashed = false and (" +
        "mimeType = '${GoogleDriveConfig.FOLDER_MIME_TYPE}' " +
        "or mimeType contains 'audio/' " +
        "or mimeType = 'application/ogg' " +
        "or mimeType = 'application/octet-stream' " +
        "or name contains '.cue'" +
        ")"

      val url = GoogleDriveConfig.DRIVE_FILES_ENDPOINT.toHttpUrl().newBuilder()
        .addQueryParameter("q", query)
        .addQueryParameter("fields", "nextPageToken,files(id,name,mimeType,size,modifiedTime,thumbnailLink)")
        .addQueryParameter("orderBy", "folder,name_natural")
        .addQueryParameter("pageSize", "100")
        .addQueryParameter("supportsAllDrives", "true")
        .addQueryParameter("includeItemsFromAllDrives", "true")
        .apply {
          if (!pageToken.isNullOrBlank()) {
            addQueryParameter("pageToken", pageToken)
          }
        }
        .build()
        .toString()

      val responseBody = executeAuthorizedGet(accountId, url)
      val parsed = json.decodeFromString<DriveFileListResponse>(responseBody)

      val items = parsed.files
        .filter { GoogleDriveConfig.isSupportedDriveItem(it.name, it.mimeType) || GoogleDriveConfig.isCueFileName(it.name) }
        .map { file ->
          CloudItem(
            remoteId = file.id,
            name = file.name,
            isFolder = file.mimeType == GoogleDriveConfig.FOLDER_MIME_TYPE,
            mimeType = file.mimeType,
            sizeBytes = file.size?.toLongOrNull() ?: 0L,
            modifiedAtEpochMs = file.modifiedTime?.let { ts ->
              runCatching { Instant.parse(ts).toEpochMilli() }.getOrNull()
            },
            thumbnailUrl = file.thumbnailLink
          )
        }

      CloudFolderPage(
        items = items,
        nextPageToken = parsed.nextPageToken
      )
    }
  }

  /**
   * Fetches the display name of a specific Google Drive folder (including shared folders).
   */
  suspend fun getFolderName(accountId: String, folderId: String): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val url = "${GoogleDriveConfig.DRIVE_FILES_ENDPOINT}/$folderId".toHttpUrl().newBuilder()
        .addQueryParameter("fields", "id,name,mimeType")
        .addQueryParameter("supportsAllDrives", "true")
        .build()
        .toString()
      val body = executeAuthorizedGet(accountId, url)
      val file = json.decodeFromString<DriveFileDto>(body)
      file.name.takeIf { it.isNotBlank() } ?: "Thư mục Google Drive"
    }
  }

  /**
   * Walks a Google Drive folder tree recursively so EVERY folder directly containing audio files
   * becomes its own [ScannedFolderAlbum] (1 folder with audio = 1 Album).
   */
  suspend fun listFolderAlbumsRecursive(
    accountId: String,
    rootFolderId: String?,
    rootFolderName: String,
    rootPath: String = "Google Drive / $rootFolderName",
    maxDepth: Int = 4,
    maxFolders: Int = 50,
    maxTotalFiles: Int = 1000
  ): Result<List<ScannedFolderAlbum>> = withContext(Dispatchers.IO) {
    runCatching {
      data class FolderNode(
        val id: String?,
        val name: String,
        val path: String,
        val depth: Int
      )

      val queue = ArrayDeque<FolderNode>()
      val visitedIds = HashSet<String>()
      val discoveredAlbums = mutableListOf<ScannedFolderAlbum>()
      var totalFilesCollected = 0
      var foldersVisited = 0

      queue.addLast(FolderNode(rootFolderId, rootFolderName.ifBlank { "Google Drive" }, rootPath, 0))

      while (queue.isNotEmpty() && foldersVisited < maxFolders && totalFilesCollected < maxTotalFiles) {
        val node = queue.removeFirst()
        val visitKey = node.id ?: "root"
        if (!visitedIds.add(visitKey)) continue
        foldersVisited++

        val directAudio = LinkedHashMap<String, CloudItem>()
        val directCue = LinkedHashMap<String, CloudItem>()
        val childFolders = mutableListOf<CloudItem>()
        var nextToken: String? = null

        do {
          val page = listFolder(accountId, node.id, nextToken).getOrThrow()
          for (item in page.items) {
            if (item.isFolder) {
              childFolders += item
            } else if (GoogleDriveConfig.isCueFileName(item.name)) {
              directCue.putIfAbsent(item.remoteId, item)
            } else if (totalFilesCollected + directAudio.size < maxTotalFiles) {
              directAudio.putIfAbsent(item.remoteId, item)
            }
          }
          nextToken = if (totalFilesCollected + directAudio.size < maxTotalFiles) page.nextPageToken else null
        } while (!nextToken.isNullOrBlank())

        if (directAudio.isNotEmpty()) {
          totalFilesCollected += directAudio.size
          discoveredAlbums += ScannedFolderAlbum(
            folderId = node.id ?: "root",
            folderName = node.name,
            folderPath = node.path,
            audioItems = directAudio.values.toList(),
            cueItems = directCue.values.toList()
          )
        }

        if (node.depth < maxDepth) {
          for (sub in childFolders) {
            if (visitedIds.size + queue.size >= maxFolders) break
            queue.addLast(
              FolderNode(
                id = sub.remoteId,
                name = sub.name.ifBlank { "Album" },
                path = "${node.path} / ${sub.name}",
                depth = node.depth + 1
              )
            )
          }
        }
      }

      discoveredAlbums
    }
  }

  /**
   * Walks all pages of a Google Drive folder (and optionally immediate subfolders)
   * to collect every audio file for saving a folder source into Room DB.
   */
  suspend fun listAllAudioInFolder(
    accountId: String,
    folderId: String?,
    includeSubfolders: Boolean = false,
    maxFiles: Int = 500
  ): Result<List<CloudItem>> = listFolderAlbumsRecursive(
    accountId = accountId,
    rootFolderId = folderId,
    rootFolderName = "Google Drive",
    maxDepth = if (includeSubfolders) 2 else 0,
    maxTotalFiles = maxFiles
  ).map { albums -> albums.flatMap { it.audioItems } }

  /**
   * Scans a publicly shared Google Drive folder tree recursively without requiring OAuth login.
   * Each folder containing audio files becomes its own [ScannedFolderAlbum].
   */
  suspend fun scanPublicSharedFolderAlbums(
    rootFolderId: String,
    maxDepth: Int = 4,
    maxFolders: Int = 50,
    maxTotalFiles: Int = 1000
  ): Result<List<ScannedFolderAlbum>> = withContext(Dispatchers.IO) {
    runCatching {
      fun fetchEmbeddedHtml(targetId: String): String {
        val url = ShareLinkResolver.buildGoogleDriveEmbeddedFolderUrl(targetId)
        val request = Request.Builder()
          .url(url)
          .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) CloudPulseMusic/0.5")
          .get()
          .build()

        okHttpClient.newCall(request).execute().use { response ->
          val finalHost = response.request.url.host.lowercase()
          if (finalHost.contains("accounts.google.com") || response.code == 401 || response.code == 403) {
            throw IOException(
              "Thư mục này chưa bật chia sẻ công khai (\"Bất kỳ ai có liên kết\"). " +
                "Hãy bật chia sẻ công khai hoặc đăng nhập Google Drive trong tab Nguồn Cloud."
            )
          }
          if (!response.isSuccessful) {
            throw IOException("Không thể mở thư mục Google Drive công khai (HTTP ${response.code}).")
          }
          val body = response.body?.string().orEmpty()
          if (body.contains("accounts.google.com/ServiceLogin", ignoreCase = true)) {
            throw IOException(
              "Thư mục này yêu cầu quyền truy cập riêng tư. " +
                "Hãy bật chia sẻ công khai hoặc đăng nhập Google Drive trong tab Nguồn Cloud."
            )
          }
          return body
        }
      }

      data class PublicFolderNode(
        val folderId: String,
        val fallbackName: String?,
        val parentPath: String,
        val depth: Int
      )

      val queue = ArrayDeque<PublicFolderNode>()
      val visitedIds = HashSet<String>()
      val discoveredAlbums = mutableListOf<ScannedFolderAlbum>()
      var totalFiles = 0
      var foldersVisited = 0

      queue.addLast(PublicFolderNode(rootFolderId, null, "Google Drive (Chia sẻ)", 0))

      while (queue.isNotEmpty() && foldersVisited < maxFolders && totalFiles < maxTotalFiles) {
        val node = queue.removeFirst()
        if (!visitedIds.add(node.folderId)) continue
        foldersVisited++

        val scanResult = if (node.depth == 0) {
          ShareLinkResolver.parseEmbeddedFolderHtml(node.folderId, fetchEmbeddedHtml(node.folderId))
        } else {
          runCatching {
            ShareLinkResolver.parseEmbeddedFolderHtml(node.folderId, fetchEmbeddedHtml(node.folderId))
          }.getOrNull() ?: continue
        }

        val resolvedName = node.fallbackName?.takeIf { it.isNotBlank() }
          ?: scanResult.folderName.ifBlank { "Thư mục Google Drive" }
        val currentPath = "${node.parentPath} / $resolvedName"

        val uniqueAudio = LinkedHashMap<String, CloudItem>()
        for (item in scanResult.audioFiles) {
          if (totalFiles + uniqueAudio.size >= maxTotalFiles) break
          uniqueAudio.putIfAbsent(item.remoteId, item)
        }
        val uniqueCue = LinkedHashMap<String, CloudItem>()
        for (cue in scanResult.cueFiles) {
          uniqueCue.putIfAbsent(cue.remoteId, cue)
        }

        if (uniqueAudio.isNotEmpty()) {
          totalFiles += uniqueAudio.size
          discoveredAlbums += ScannedFolderAlbum(
            folderId = node.folderId,
            folderName = resolvedName,
            folderPath = currentPath,
            audioItems = uniqueAudio.values.toList(),
            cueItems = uniqueCue.values.toList()
          )
        }

        if (node.depth < maxDepth) {
          for (sub in scanResult.subFolders) {
            if (visitedIds.size + queue.size >= maxFolders) break
            queue.addLast(
              PublicFolderNode(
                folderId = sub.remoteId,
                fallbackName = sub.name,
                parentPath = currentPath,
                depth = node.depth + 1
              )
            )
          }
        }
      }

      discoveredAlbums
    }
  }

  /**
   * Legacy single-scan helper kept for compatibility.
   */
  suspend fun scanPublicSharedFolder(
    folderId: String,
    includeSubfolders: Boolean = true,
    maxFiles: Int = 300
  ): Result<PublicDriveFolderScan> = scanPublicSharedFolderAlbums(
    rootFolderId = folderId,
    maxDepth = if (includeSubfolders) 2 else 0,
    maxTotalFiles = maxFiles
  ).map { albums ->
    PublicDriveFolderScan(
      folderId = folderId,
      folderName = albums.firstOrNull()?.folderName ?: "Thư mục Google Drive",
      audioFiles = albums.flatMap { it.audioItems },
      subFolders = emptyList()
    )
  }

  private suspend fun resolveEffectiveAccountId(requestedAccountId: String): String? {
    val clean = requestedAccountId.trim()
    if (clean.isNotBlank() && clean != GoogleDriveConfig.AUTO_ACCOUNT_ID && tokenStore.hasTokens(clean)) {
      return clean
    }
    val activeDriveAccounts = libraryRepository.getActiveCloudAccounts(CloudProviderType.GOOGLE_DRIVE)
    return activeDriveAccounts.firstOrNull { tokenStore.hasTokens(it.id) }?.id
  }

  suspend fun hasAnySignedInDriveAccount(): Boolean =
    resolveEffectiveAccountId(GoogleDriveConfig.AUTO_ACCOUNT_ID) != null

  /**
   * Downloads a small text/metadata sidecar file (such as `.cue`, capped at [maxBytes])
   * from Google Drive using OAuth if [accountId] is provided or via public direct stream otherwise.
   */
  suspend fun downloadSmallFileBytes(
    fileId: String,
    accountId: String? = null,
    maxBytes: Int = 256 * 1024
  ): ByteArray? = withContext(Dispatchers.IO) {
    runCatching {
      val streamReq = if (!accountId.isNullOrBlank()) {
        resolveStreamRequest(accountId, fileId).getOrNull()
      } else {
        resolvePublicDriveStream(
          fileId = fileId,
          originalUrl = ShareLinkResolver.buildGoogleDriveDirectDownloadUrl(fileId),
          preferOAuth = true
        ).getOrNull()
      } ?: return@runCatching null

      fun buildRequest(withRange: Boolean): Request {
        val b = Request.Builder()
          .url(streamReq.url)
          .header("User-Agent", PUBLIC_STREAM_USER_AGENT)
          .get()
        if (withRange) {
          b.header("Range", "bytes=0-${(maxBytes - 1).coerceAtLeast(0)}")
        }
        streamReq.headers.forEach { (k, v) -> b.header(k, v) }
        return b.build()
      }

      fun readBoundedBytes(res: okhttp3.Response): ByteArray? {
        if (!res.isSuccessful) return null
        if (GoogleDriveStreamHelper.isHtmlContentType(res.header("Content-Type"))) return null
        val stream = res.body?.byteStream() ?: return null
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
          val read = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
          if (read <= 0) break
          out.write(buf, 0, read)
          total += read
        }
        return out.toByteArray().takeIf { it.isNotEmpty() }
      }

      val firstCode: Int
      val firstBytes = okHttpClient.newCall(buildRequest(withRange = true)).execute().use { res ->
        firstCode = res.code
        readBoundedBytes(res)
      }
      if (firstBytes != null) return@runCatching firstBytes
      if (firstCode == 416 || firstCode == 400 || firstCode == 501) {
        okHttpClient.newCall(buildRequest(withRange = false)).execute().use { res ->
          return@runCatching readBoundedBytes(res)
        }
      }
      null
    }.getOrNull()
  }

  /**
   * Resolves a publicly shared Google Drive file URL (`drive.usercontent.google.com/download?id=...`):
   * 1. If the device has a signed-in Google Drive OAuth account and [preferOAuth] is true, returns the
   *    official Drive API v3 `?alt=media` Bearer stream (zero HTML interstitials / quota issues).
   * 2. Otherwise probes the public URL with an in-memory cookie jar; if Google Drive returns an HTML
   *    virus-scan confirmation form (`uuid` + `confirm`), extracts all hidden inputs and returns the
   *    resolved direct download URL + cookies, or throws a clear Vietnamese error on quota/login pages.
   */
  suspend fun resolvePublicDriveStream(
    fileId: String,
    originalUrl: String,
    preferOAuth: Boolean = true
  ): Result<CloudStreamRequest> = withContext(Dispatchers.IO) {
    runCatching {
      if (preferOAuth) {
        val oauthAccountId = resolveEffectiveAccountId(GoogleDriveConfig.AUTO_ACCOUNT_ID)
        if (oauthAccountId != null) {
          val oauthReq = resolveStreamRequest(oauthAccountId, fileId).getOrNull()
          if (oauthReq != null) return@runCatching oauthReq
        }
      }

      val candidates = linkedSetOf(
        "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t",
        originalUrl,
        "https://drive.google.com/uc?export=download&confirm=t&id=$fileId"
      ).filter { it.isNotBlank() }

      var lastError: IOException? = null
      for (candidateUrl in candidates) {
        val probeReq = Request.Builder()
          .url(candidateUrl)
          .header("User-Agent", PUBLIC_STREAM_USER_AGENT)
          .header("Range", "bytes=0-63")
          .get()
          .build()

        val result = runCatching {
          okHttpClient.newCall(probeReq).execute().use { resp ->
            val contentType = resp.header("Content-Type")
            val allCookies = generateSequence(resp) { it.priorResponse }
              .flatMap { it.headers("Set-Cookie").asSequence() }
              .mapNotNull { it.substringBefore(';').trim().takeIf(String::isNotBlank) }
              .distinct()
              .toList()
            val cookieHeader = allCookies.takeIf { it.isNotEmpty() }?.joinToString("; ")
            val baseHeaders = buildMap {
              put("User-Agent", PUBLIC_STREAM_USER_AGENT)
              if (!cookieHeader.isNullOrBlank()) put("Cookie", cookieHeader)
            }

            if (resp.code == 401 || resp.code == 403) {
              throw IOException(
                "File Google Drive này yêu cầu quyền truy cập riêng tư (HTTP ${resp.code}). Hãy Kết nối Google Drive trong Cài đặt."
              )
            }
            if (resp.code == 404) {
              throw IOException("File nhạc không còn tồn tại trên Google Drive (HTTP 404).")
            }
            if (resp.code == 429) {
              throw IOException("Google Drive tạm giới hạn lượt tải (HTTP 429). Hãy Kết nối Google Drive trong Cài đặt hoặc thử lại sau.")
            }

            if (resp.isSuccessful && !GoogleDriveStreamHelper.isHtmlContentType(contentType)) {
              return@use CloudStreamRequest(
                url = resp.request.url.toString(),
                headers = baseHeaders
              )
            }

            // Google Drive returned an HTML confirmation or error page -> inspect & extract real URL
            val htmlBytes = resp.body?.source()?.let { source ->
              source.request(128L * 1024L)
              source.buffer.clone().readUtf8(minOf(source.buffer.size, 128L * 1024L))
            }.orEmpty()

            when (val inspection = GoogleDriveStreamHelper.inspectHtmlResponse(fileId, htmlBytes)) {
              is DriveHtmlInspection.ConfirmationUrl -> {
                CloudStreamRequest(
                  url = inspection.url,
                  headers = baseHeaders
                )
              }
              is DriveHtmlInspection.ErrorMessage -> {
                throw IOException(inspection.message)
              }
            }
          }
        }
        if (result.isSuccess) {
          return@runCatching result.getOrThrow()
        }
        lastError = (result.exceptionOrNull() as? IOException)
          ?: IOException(result.exceptionOrNull()?.message ?: "Không thể phát file Google Drive này.", result.exceptionOrNull())
      }
      throw lastError ?: IOException("Không thể phát file Google Drive này.")
    }
  }

  override suspend fun resolveStreamRequest(
    accountId: String,
    remoteFileId: String
  ): Result<CloudStreamRequest> = withContext(Dispatchers.IO) {
    runCatching {
      val effectiveAccountId = resolveEffectiveAccountId(accountId)
        ?: throw IllegalStateException(
          "Bài nhạc Google Drive riêng tư này cần đăng nhập lại tài khoản Google Drive (tab Nguồn Cloud -> Đăng nhập Google Drive)."
        )
      val accessToken = getValidAccessToken(effectiveAccountId)
      val url = "${GoogleDriveConfig.DRIVE_FILES_ENDPOINT}/$remoteFileId?alt=media&supportsAllDrives=true&acknowledgeAbuse=true"
      CloudStreamRequest(
        url = url,
        headers = mapOf("Authorization" to "Bearer $accessToken")
      )
    }
  }

  private val driveFlagPrefs by lazy {
    appContext.getSharedPreferences("cloudpulse_drive_flags", Context.MODE_PRIVATE)
  }

  private val tempCopyLock = Any()
  private val tempCopyIds = LinkedHashMap<String, String>()

  fun isQuotaBypassEnabled(): Boolean =
    driveFlagPrefs.getBoolean("drive_quota_bypass_enabled", false)

  fun setQuotaBypassEnabled(enabled: Boolean) {
    driveFlagPrefs.edit().putBoolean("drive_quota_bypass_enabled", enabled).apply()
  }

  fun activeDriveScope(): String =
    if (isQuotaBypassEnabled()) GoogleDriveConfig.DRIVE_SCOPE_FULL
    else GoogleDriveConfig.DRIVE_SCOPE_READONLY

  fun hasWriteScopeForQuotaBypass(accountId: String): Boolean {
    val tokens = tokenStore.getTokens(accountId) ?: return false
    val scopeStr = tokens.scope.orEmpty()
    return scopeStr.split(Regex("\\s+")).any { it == GoogleDriveConfig.DRIVE_SCOPE_FULL }
  }

  /**
   * Opt-in Level 2 workaround for `downloadQuotaExceeded`:
   * Creates a temporary copy of [remoteFileId] in the user's own Google Drive to obtain a fresh
   * quota-free file ID, keeps at most 2 temp copies (auto-deleting older ones), and returns a
   * direct Drive API v3 stream request for the copy.
   */
  suspend fun resolveQuotaBypassStreamRequest(
    accountId: String,
    remoteFileId: String
  ): Result<CloudStreamRequest> = withContext(Dispatchers.IO) {
    runCatching {
      val effectiveAccountId = resolveEffectiveAccountId(accountId)
        ?: throw IllegalStateException(
          "Cần kết nối Google Drive trong tab Nguồn Cloud để dùng tính năng vượt giới hạn lượt tải."
        )
      if (!hasWriteScopeForQuotaBypass(effectiveAccountId)) {
        throw IllegalStateException(
          "Tính năng vượt giới hạn lượt tải cần quyền ghi Google Drive — hãy vào tab Nguồn Cloud, ngắt kết nối và Đăng nhập lại Google Drive."
        )
      }
      val accessToken = getValidAccessToken(effectiveAccountId)
      val existingCopyId = synchronized(tempCopyLock) { tempCopyIds[remoteFileId] }
      val copyId = existingCopyId ?: run {
        val copyBody = """{"name":"music_c_temp_${remoteFileId.take(16)}"}"""
          .toRequestBody("application/json; charset=utf-8".toMediaType())
        val copyReq = Request.Builder()
          .url("${GoogleDriveConfig.DRIVE_FILES_ENDPOINT}/$remoteFileId/copy?supportsAllDrives=true&fields=id")
          .header("Authorization", "Bearer $accessToken")
          .post(copyBody)
          .build()

        val createdId = okHttpClient.newCall(copyReq).execute().use { resp ->
          val respText = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            val detail = GoogleDriveStreamHelper.parseDriveApiErrorMessage(resp.code, respText.toByteArray())
            throw IOException(
              detail ?: "Không thể tạo bản sao tạm vượt lượt tải (HTTP ${resp.code}). Hãy kiểm tra dung lượng Drive hoặc đăng nhập lại Google Drive."
            )
          }
          Regex(""""id"\s*:\s*"([^"]+)"""").find(respText)?.groupValues?.getOrNull(1)
            ?: throw IOException("Google Drive không trả về mã file bản sao tạm.")
        }

        val evictedIds = synchronized(tempCopyLock) {
          tempCopyIds[remoteFileId] = createdId
          val toEvict = mutableListOf<String>()
          while (tempCopyIds.size > 2) {
            val oldestKey = tempCopyIds.entries.first().key
            tempCopyIds.remove(oldestKey)?.let { toEvict += it }
          }
          toEvict
        }
        evictedIds.forEach { oldId ->
          runCatching {
            val delReq = Request.Builder()
              .url("${GoogleDriveConfig.DRIVE_FILES_ENDPOINT}/$oldId")
              .header("Authorization", "Bearer $accessToken")
              .delete()
              .build()
            okHttpClient.newCall(delReq).execute().close()
          }
        }
        createdId
      }

      val url = "${GoogleDriveConfig.DRIVE_FILES_ENDPOINT}/$copyId?alt=media&supportsAllDrives=true&acknowledgeAbuse=true"
      CloudStreamRequest(
        url = url,
        headers = mapOf("Authorization" to "Bearer $accessToken")
      )
    }
  }

  data class DriveCopyProgress(
    val processed: Int,
    val total: Int,
    val succeeded: Int,
    val failed: Int,
    val currentFileName: String
  ) {
    val percent: Int
      get() = if (total <= 0) 0 else ((processed * 100) / total).coerceIn(0, 100)
  }

  data class PersonalDriveCopyResult(
    val accountId: String,
    val folderId: String,
    val folderName: String,
    val folderPath: String,
    val copiedItems: List<CloudItem>,
    val failedCount: Int,
    val firstErrorMessage: String? = null
  )

  private fun escapeJsonString(raw: String): String =
    raw.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ")

  private fun findOrCreateDriveFolderSync(
    accessToken: String,
    folderName: String,
    parentFolderId: String? = null
  ): String {
    val cleanName = folderName.trim().ifBlank { "Music-C Album" }
    val escapedQueryName = cleanName.replace("\\", "\\\\").replace("'", "\\'")
    val parentClause = if (!parentFolderId.isNullOrBlank()) " and '$parentFolderId' in parents" else " and 'root' in parents"
    val query = "name = '$escapedQueryName' and mimeType = '${GoogleDriveConfig.FOLDER_MIME_TYPE}' and trashed = false$parentClause"

    val searchUrl = GoogleDriveConfig.DRIVE_FILES_ENDPOINT.toHttpUrl().newBuilder()
      .addQueryParameter("q", query)
      .addQueryParameter("fields", "files(id,name)")
      .addQueryParameter("pageSize", "1")
      .build()
    val searchReq = Request.Builder()
      .url(searchUrl)
      .header("Authorization", "Bearer $accessToken")
      .get()
      .build()
    okHttpClient.newCall(searchReq).execute().use { resp ->
      if (resp.code == 401) {
        throw IOException("HTTP_401_UNAUTHORIZED")
      }
      if (resp.isSuccessful) {
        val body = resp.body?.string().orEmpty()
        val existingId = Regex(""""id"\s*:\s*"([^"]+)"""").find(body)?.groupValues?.getOrNull(1)
        if (!existingId.isNullOrBlank()) return existingId
      }
    }

    val parentsJson = if (!parentFolderId.isNullOrBlank()) ""","parents":["${escapeJsonString(parentFolderId)}"]""" else ""
    val createJson = """{"name":"${escapeJsonString(cleanName)}","mimeType":"${GoogleDriveConfig.FOLDER_MIME_TYPE}"$parentsJson}"""
    val createReq = Request.Builder()
      .url("${GoogleDriveConfig.DRIVE_FILES_ENDPOINT}?fields=id")
      .header("Authorization", "Bearer $accessToken")
      .post(createJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
      .build()
    return okHttpClient.newCall(createReq).execute().use { resp ->
      val respText = resp.body?.string().orEmpty()
      if (resp.code == 401) {
        throw IOException("HTTP_401_UNAUTHORIZED")
      }
      if (!resp.isSuccessful) {
        val detail = GoogleDriveStreamHelper.parseDriveApiErrorMessage(resp.code, respText.toByteArray())
        throw IOException(detail ?: "Không thể tạo thư mục \"$cleanName\" trên Google Drive cá nhân (HTTP ${resp.code}).")
      }
      Regex(""""id"\s*:\s*"([^"]+)"""").find(respText)?.groupValues?.getOrNull(1)
        ?: throw IOException("Google Drive không trả về ID thư mục mới.")
    }
  }

  /**
   * Server-side copies a list of Google Drive audio files `(remoteFileId, displayFileName)` into
   * either a user-chosen [destinationParentFolderId] or `Music-C Personal/<targetFolderName>` on
   * the user's own Google Drive (zero phone download/upload bandwidth!). Automatically refreshes
   * expired access tokens on HTTP 401.
   */
  suspend fun copyFilesToPersonalDrive(
    targetFolderName: String,
    sourceFiles: List<Pair<String, String>>,
    destinationParentFolderId: String? = null,
    destinationParentPath: String? = null,
    onProgress: suspend (DriveCopyProgress) -> Unit = {}
  ): Result<PersonalDriveCopyResult> = withContext(Dispatchers.IO) {
    runCatching {
      val effectiveAccountId = resolveEffectiveAccountId(GoogleDriveConfig.AUTO_ACCOUNT_ID)
        ?: throw IllegalStateException(
          "Hãy đăng nhập Google Drive cá nhân trong tab Nguồn Cloud trước khi sao chép."
        )
      if (!hasWriteScopeForQuotaBypass(effectiveAccountId)) {
        throw IllegalStateException(
          "Tính năng chép về Drive cá nhân cần quyền ghi Google Drive — hãy bật \"Vượt giới hạn lượt tải Google Drive\" trong Cài đặt, sau đó vào Nguồn Cloud ngắt kết nối và Đăng nhập lại Google Drive."
        )
      }
      if (sourceFiles.isEmpty()) {
        throw IllegalStateException("Không tìm thấy file Google Drive hợp lệ để sao chép.")
      }

      var accessToken = getValidAccessToken(effectiveAccountId)
      val cleanAlbumName = targetFolderName.trim().ifBlank { "Album Sao Chép" }

      suspend fun resolveDestinationAlbumFolder(): Pair<String, String> {
        return try {
          if (!destinationParentFolderId.isNullOrBlank()) {
            val albumId = findOrCreateDriveFolderSync(accessToken, cleanAlbumName, parentFolderId = destinationParentFolderId)
            val basePath = destinationParentPath?.trim()?.takeIf { it.isNotBlank() } ?: "Google Drive"
            albumId to "$basePath / $cleanAlbumName"
          } else {
            val rootFolderId = findOrCreateDriveFolderSync(accessToken, "Music-C Personal", parentFolderId = null)
            val albumId = findOrCreateDriveFolderSync(accessToken, cleanAlbumName, parentFolderId = rootFolderId)
            albumId to "Google Drive / Music-C Personal / $cleanAlbumName"
          }
        } catch (e: IOException) {
          if (e.message == "HTTP_401_UNAUTHORIZED") {
            accessToken = refreshAccessTokenAfterUnauthorized(effectiveAccountId, accessToken).getOrThrow()
            if (!destinationParentFolderId.isNullOrBlank()) {
              val albumId = findOrCreateDriveFolderSync(accessToken, cleanAlbumName, parentFolderId = destinationParentFolderId)
              val basePath = destinationParentPath?.trim()?.takeIf { it.isNotBlank() } ?: "Google Drive"
              albumId to "$basePath / $cleanAlbumName"
            } else {
              val rootFolderId = findOrCreateDriveFolderSync(accessToken, "Music-C Personal", parentFolderId = null)
              val albumId = findOrCreateDriveFolderSync(accessToken, cleanAlbumName, parentFolderId = rootFolderId)
              albumId to "Google Drive / Music-C Personal / $cleanAlbumName"
            }
          } else {
            throw e
          }
        }
      }

      val (albumFolderId, albumFolderPath) = resolveDestinationAlbumFolder()

      val copiedItems = mutableListOf<CloudItem>()
      var failedCount = 0
      var firstError: String? = null

      sourceFiles.forEachIndexed { idx, (fileId, fileName) ->
        onProgress(
          DriveCopyProgress(
            processed = idx,
            total = sourceFiles.size,
            succeeded = copiedItems.size,
            failed = failedCount,
            currentFileName = fileName
          )
        )

        suspend fun executeCopyOnce(): CloudItem {
          val payload = """{"name":"${escapeJsonString(fileName)}","parents":["${escapeJsonString(albumFolderId)}"]}"""
          val req = Request.Builder()
            .url("${GoogleDriveConfig.DRIVE_FILES_ENDPOINT}/$fileId/copy?supportsAllDrives=true&fields=id,name,mimeType,size")
            .header("Authorization", "Bearer $accessToken")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

          return okHttpClient.newCall(req).execute().use { resp ->
            val respText = resp.body?.string().orEmpty()
            if (resp.code == 401) {
              throw IOException("HTTP_401_UNAUTHORIZED")
            }
            if (!resp.isSuccessful) {
              val detail = GoogleDriveStreamHelper.parseDriveApiErrorMessage(resp.code, respText.toByteArray())
              throw IOException(detail ?: "HTTP ${resp.code}")
            }
            val parsed = json.decodeFromString<DriveFileDto>(respText)
            CloudItem(
              remoteId = parsed.id,
              name = parsed.name.ifBlank { fileName },
              mimeType = parsed.mimeType,
              sizeBytes = parsed.size?.toLongOrNull() ?: 0L,
              isFolder = false
            )
          }
        }

        runCatching {
          try {
            executeCopyOnce()
          } catch (e: IOException) {
            if (e.message == "HTTP_401_UNAUTHORIZED") {
              accessToken = refreshAccessTokenAfterUnauthorized(effectiveAccountId, accessToken).getOrThrow()
              executeCopyOnce()
            } else {
              throw e
            }
          }
        }.onSuccess { item ->
          copiedItems += item
        }.onFailure { err ->
          failedCount++
          if (firstError == null) {
            firstError = err.localizedMessage ?: err.message
          }
        }

        onProgress(
          DriveCopyProgress(
            processed = idx + 1,
            total = sourceFiles.size,
            succeeded = copiedItems.size,
            failed = failedCount,
            currentFileName = fileName
          )
        )
      }

      if (copiedItems.isEmpty()) {
        throw IOException(
          firstError ?: "Không thể sao chép bài nào về Drive cá nhân (chủ kho có thể đã khóa quyền sao chép)."
        )
      }

      PersonalDriveCopyResult(
        accountId = effectiveAccountId,
        folderId = albumFolderId,
        folderName = cleanAlbumName,
        folderPath = albumFolderPath,
        copiedItems = copiedItems,
        failedCount = failedCount,
        firstErrorMessage = firstError
      )
    }
  }

  override suspend fun refreshAccessToken(accountId: String): Result<String> {
    val effectiveId = resolveEffectiveAccountId(accountId) ?: accountId
    return refreshAccessTokenInternal(effectiveId, staleAccessToken = null)
  }

  suspend fun refreshAccessTokenAfterUnauthorized(
    accountId: String,
    staleAccessToken: String?
  ): Result<String> {
    val effectiveId = resolveEffectiveAccountId(accountId) ?: accountId
    return refreshAccessTokenInternal(effectiveId, staleAccessToken = staleAccessToken)
  }

  fun hasValidStoredSession(accountId: String): Boolean = tokenStore.hasTokens(accountId)

  fun hasLongLivedRefreshToken(accountIds: List<String>): Boolean =
    accountIds.any { id -> !tokenStore.getTokens(id)?.refreshToken.isNullOrBlank() }

  /**
   * Exports the best connected Google Drive session on Phone (preferring a long-lived PKCE OAuth
   * `refresh_token`, or refreshing a fresh GMS access token if only Native sign-in is active)
   * for strictly E2E-encrypted transfer to Android TV.
   */
  suspend fun exportSessionForTvTransfer(): TvDriveSessionTransfer? = withContext(Dispatchers.IO) {
    val accounts = libraryRepository.getActiveCloudAccounts(CloudProviderType.GOOGLE_DRIVE)
      .filter { tokenStore.hasTokens(it.id) }
    if (accounts.isEmpty()) return@withContext null

    // Prefer an account with a permanent OAuth PKCE refresh_token so TV never expires
    val chosenAccount = accounts.firstOrNull { !tokenStore.getTokens(it.id)?.refreshToken.isNullOrBlank() }
      ?: accounts.first()

    // Ensure token is fresh before exporting to TV
    runCatching { getValidAccessToken(chosenAccount.id) }
    val tokenSet = tokenStore.getTokens(chosenAccount.id) ?: return@withContext null

    TvDriveSessionTransfer(
      accountId = chosenAccount.id,
      accountLabel = chosenAccount.accountLabel,
      accountEmail = chosenAccount.accountEmail,
      providerAccountId = chosenAccount.providerAccountId,
      accessToken = tokenSet.accessToken,
      refreshToken = tokenSet.refreshToken,
      expiresAtEpochMs = tokenSet.expiresAtEpochMs,
      tokenType = tokenSet.tokenType,
      scope = tokenSet.scope
    )
  }

  /**
   * Imports an E2E-decrypted Google Drive session received on Android TV from Phone,
   * storing tokens strictly in local Android Keystore (`SecureTokenStore`) and binding Drive tracks.
   */
  suspend fun importTransferredSession(transfer: TvDriveSessionTransfer): Result<CloudAccountEntity> =
    withContext(Dispatchers.IO) {
      runCatching {
        require(transfer.accessToken.isNotBlank()) { "Phiên Google Drive chuyển sang TV không hợp lệ." }
        val existingByProviderId = transfer.providerAccountId
          ?.takeIf { it.isNotBlank() }
          ?.let { libraryRepository.findCloudAccountByProviderId(CloudProviderType.GOOGLE_DRIVE, it) }
        val accountId = existingByProviderId?.id
          ?: transfer.accountId.takeIf { it.isNotBlank() }
          ?: UUID.randomUUID().toString()

        val effectiveTokenType = if (!transfer.refreshToken.isNullOrBlank()) {
          "Bearer"
        } else {
          TOKEN_TYPE_TRANSFERRED_TEMP
        }
        val tokenSet = OAuthTokenSet(
          accessToken = transfer.accessToken,
          refreshToken = transfer.refreshToken?.takeIf { it.isNotBlank() },
          expiresAtEpochMs = transfer.expiresAtEpochMs.takeIf { it > 0L }
            ?: (System.currentTimeMillis() + GMS_TOKEN_LIFETIME_SEC * 1000L),
          tokenType = effectiveTokenType,
          scope = transfer.scope ?: GoogleDriveConfig.DRIVE_SCOPE_READONLY
        )
        tokenStore.saveTokens(accountId, tokenSet)

        val entity = CloudAccountEntity(
          id = accountId,
          provider = CloudProviderType.GOOGLE_DRIVE.dbValue,
          accountLabel = transfer.accountLabel.ifBlank { transfer.accountEmail ?: "Google Drive" },
          providerAccountId = transfer.providerAccountId,
          accountEmail = transfer.accountEmail,
          updatedAtEpochMs = System.currentTimeMillis(),
          deletedAtEpochMs = null,
          syncState = SyncState.SYNCED.name
        )
        libraryRepository.upsertCloudAccount(entity)
        libraryRepository.rebindOrphanedGoogleDriveItems(entity.id)
        entity
      }
    }

  suspend fun disconnectAccount(accountId: String) {
    tokenStore.deleteTokens(accountId)
    libraryRepository.removeCloudAccount(accountId)
  }

  private suspend fun getValidAccessToken(accountId: String): String {
    val current = tokenStore.getTokens(accountId)
      ?: throw IllegalStateException("Phiên Google Drive đã hết hạn. Vui lòng đăng nhập lại tài khoản.")
    if (!current.isExpiredOrExpiringSoon()) {
      return current.accessToken
    }
    return refreshAccessTokenInternal(accountId, staleAccessToken = current.accessToken).getOrThrow()
  }

  /**
   * Thread-safe token refresh guarded by [refreshMutex] so concurrent Media3/UI calls
   * never trigger duplicate OAuth token refresh races.
   */
  private suspend fun refreshAccessTokenInternal(
    accountId: String,
    staleAccessToken: String?
  ): Result<String> = withContext(Dispatchers.IO) {
    refreshMutex.withLock {
      runCatching {
        val current = tokenStore.getTokens(accountId)
          ?: throw IllegalStateException("Không tìm thấy token Google Drive. Vui lòng đăng nhập lại.")

        // Double-check inside mutex: another coroutine may have already refreshed the token.
        if (
          !current.isExpiredOrExpiringSoon() &&
          (staleAccessToken == null || current.accessToken != staleAccessToken)
        ) {
          return@runCatching current.accessToken
        }

        // Temporary transferred GMS token (no refresh_token) cannot refresh silently on TV
        if (current.tokenType == TOKEN_TYPE_TRANSFERRED_TEMP && current.refreshToken.isNullOrBlank()) {
          throw IllegalStateException(
            "Phiên Google Drive tạm (1 giờ) trên TV đã hết hạn. Hãy dùng điện thoại đăng nhập Google Drive (Chrome - Dài hạn) rồi bấm Liên kết lại TV!"
          )
        }

        // Native Google Play Services silent token refresh (no refresh_token needed)
        if (current.tokenType == TOKEN_TYPE_GMS_NATIVE || current.refreshToken.isNullOrBlank()) {
          if (!isPlayServicesAvailable()) {
            throw IllegalStateException("Phiên Google Drive đã hết hạn. Vui lòng đăng nhập lại tài khoản.")
          }
          val storedEmail = libraryRepository.getCloudAccountById(accountId)?.accountEmail
          val storedScope = current.scope?.takeIf { it.isNotBlank() } ?: activeDriveScope()
          val reqBuilder = AuthorizationRequest.Builder()
            .setRequestedScopes(listOf(Scope(storedScope)))
          if (!storedEmail.isNullOrBlank()) {
            reqBuilder.setAccount(Account(storedEmail, "com.google"))
          }
          val authResult = Tasks.await(
            Identity.getAuthorizationClient(appContext).authorize(reqBuilder.build())
          )
          val freshToken = if (!authResult.hasResolution()) authResult.accessToken else null
          if (freshToken.isNullOrBlank()) {
            throw IllegalStateException("Phiên Google Drive cần xác nhận lại quyền truy cập. Vui lòng bấm Kết nối Google Drive trong tab Nguồn Cloud.")
          }
          val updated = current.copy(
            accessToken = freshToken,
            expiresAtEpochMs = System.currentTimeMillis() + GMS_TOKEN_LIFETIME_SEC * 1000L,
            tokenType = TOKEN_TYPE_GMS_NATIVE
          )
          tokenStore.saveTokens(accountId, updated)
          return@runCatching freshToken
        }

        if (!isConfigured) {
          throw IllegalStateException("Chưa cấu hình GOOGLE_OAUTH_CLIENT_ID.")
        }

        val refreshToken = current.refreshToken.takeIf { it.isNotBlank() }
          ?: throw IllegalStateException("Tài khoản Google Drive thiếu refresh token. Vui lòng đăng nhập lại.")

        val form = FormBody.Builder()
          .add("grant_type", "refresh_token")
          .add("client_id", clientId)
          .add("refresh_token", refreshToken)
          .build()

        val request = Request.Builder()
          .url(GoogleDriveConfig.TOKEN_ENDPOINT)
          .post(form)
          .build()

        okHttpClient.newCall(request).execute().use { response ->
          val body = response.body?.string().orEmpty()
          if (!response.isSuccessful) {
            throw IOException("Gia hạn token Google Drive thất bại (HTTP ${response.code}): $body")
          }
          val parsed = json.decodeFromString<GoogleTokenResponse>(body)
          val updated = OAuthTokenSet(
            accessToken = parsed.accessToken,
            refreshToken = parsed.refreshToken ?: refreshToken,
            expiresAtEpochMs = System.currentTimeMillis() + (parsed.expiresInSec.coerceAtLeast(60L) * 1000L),
            tokenType = parsed.tokenType ?: current.tokenType,
            scope = parsed.scope ?: current.scope
          )
          tokenStore.saveTokens(accountId, updated)
          updated.accessToken
        }
      }
    }
  }

  private suspend fun executeAuthorizedGet(accountId: String, url: String): String {
    var token = getValidAccessToken(accountId)
    repeat(2) { attempt ->
      val request = Request.Builder()
        .url(url)
        .header("Authorization", "Bearer $token")
        .get()
        .build()

      okHttpClient.newCall(request).execute().use { response ->
        val body = response.body?.string().orEmpty()
        if (response.code == 401 && attempt == 0) {
          token = refreshAccessTokenAfterUnauthorized(accountId, staleAccessToken = token).getOrThrow()
        } else if (!response.isSuccessful) {
          throw IOException("Google Drive API lỗi HTTP ${response.code}: ${body.take(200)}")
        } else {
          return body
        }
      }
    }
    throw IOException("Không thể xác thực với Google Drive API sau khi gia hạn token.")
  }

  private fun exchangeAuthorizationCode(
    code: String,
    codeVerifier: String,
    redirectUri: String
  ): GoogleTokenResponse {
    val form = FormBody.Builder()
      .add("grant_type", "authorization_code")
      .add("client_id", clientId)
      .add("code", code)
      .add("code_verifier", codeVerifier)
      .add("redirect_uri", redirectUri)
      .build()

    val request = Request.Builder()
      .url(GoogleDriveConfig.TOKEN_ENDPOINT)
      .post(form)
      .build()

    okHttpClient.newCall(request).execute().use { response ->
      val body = response.body?.string().orEmpty()
      if (!response.isSuccessful) {
        throw IOException("Đổi mã OAuth Google thất bại (HTTP ${response.code}): $body")
      }
      return json.decodeFromString(body)
    }
  }

  private fun fetchDriveUser(accessToken: String): DriveUserDto {
    val url = GoogleDriveConfig.DRIVE_ABOUT_ENDPOINT.toHttpUrl().newBuilder()
      .addQueryParameter("fields", "user(displayName,emailAddress,permissionId)")
      .build()

    val request = Request.Builder()
      .url(url)
      .header("Authorization", "Bearer $accessToken")
      .get()
      .build()

    return okHttpClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) {
        DriveUserDto(displayName = "Google Drive", emailAddress = null, permissionId = null)
      } else {
        val body = response.body?.string().orEmpty()
        runCatching {
          json.decodeFromString<DriveAboutResponse>(body).user
        }.getOrNull() ?: DriveUserDto(displayName = "Google Drive", emailAddress = null, permissionId = null)
      }
    }
  }

  @Serializable
  private data class GoogleTokenResponse(
    @SerialName("access_token") val accessToken: String,
    @SerialName("expires_in") val expiresInSec: Long = 3600L,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("token_type") val tokenType: String? = null,
    val scope: String? = null
  )

  @Serializable
  private data class DriveAboutResponse(
    val user: DriveUserDto? = null
  )

  @Serializable
  private data class DriveUserDto(
    val displayName: String? = null,
    val emailAddress: String? = null,
    val permissionId: String? = null
  )

  @Serializable
  private data class DriveFileListResponse(
    val nextPageToken: String? = null,
    val files: List<DriveFileDto> = emptyList()
  )

  @Serializable
  private data class DriveFileDto(
    val id: String,
    val name: String,
    val mimeType: String? = null,
    val size: String? = null,
    val modifiedTime: String? = null,
    val thumbnailLink: String? = null
  )

  companion object {
    private const val PENDING_OAUTH_PREFS = "cloudpulse_oauth_pending"
    private const val KEY_PENDING_STATE = "pending_state"
    private const val KEY_PENDING_VERIFIER = "pending_verifier"
    private const val TOKEN_TYPE_GMS_NATIVE = "GMS_NATIVE"
    private const val TOKEN_TYPE_TRANSFERRED_TEMP = "TRANSFERRED_TEMP"
    private const val GMS_TOKEN_LIFETIME_SEC = 50L * 60L
    private const val PUBLIC_STREAM_USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
  }
}
