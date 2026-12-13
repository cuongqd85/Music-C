package com.cloudpulse.music.cloud

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class FshareVipCredentials(
  val email: String,
  val password: String,
  val appKey: String = MultiHostCloudProvider.DEFAULT_FSHARE_APP_KEY,
  val userAgent: String = MultiHostCloudProvider.DEFAULT_FSHARE_USER_AGENT
)

sealed class OneDriveShareInspection {
  data class SingleFile(val item: CloudItem) : OneDriveShareInspection()
  data class FolderAlbums(val albums: List<ScannedFolderAlbum>) : OneDriveShareInspection()
}

/**
 * Multi-host cloud connector powering:
 * 1. **OneDrive** (`1drv.ms`, `onedrive.live.com`, `*.sharepoint.com`) via official OneDrive Shares API v1.0
 *    (supports single file + recursive multi-folder Albums + live `@content.downloadUrl` refresh).
 * 2. **MediaFire** via official MediaFire API 1.5 (`folder/get_info.php`, `folder/get_content.php`, `file/get_info.php`)
 *    + live download URL resolution (strictly stops if CAPTCHA/anti-bot verification appears).
 * 3. **Fshare** via public folder listing API v3 + official Fshare VIP API (`/api/user/login` & `/api/session/download`)
 *    with AES-256-GCM encrypted credential storage in [SecureTokenStore].
 */
class MultiHostCloudProvider(
  private val okHttpClient: OkHttpClient,
  private val tokenStore: SecureTokenStore
) {
  private val json = Json { ignoreUnknownKeys = true }
  private val oneDriveUrlCache = ConcurrentHashMap<String, CachedUrl>()
  private val mediaFireUrlCache = ConcurrentHashMap<String, CachedUrl>()
  private val fshareUrlCache = ConcurrentHashMap<String, CachedUrl>()

  private val fshareAuthMutex = Mutex()
  @Volatile private var fshareSession: FshareSession? = null

  private data class CachedUrl(
    val url: String,
    val expiresAtEpochMs: Long
  )

  private data class FshareSession(
    val email: String,
    val token: String,
    val sessionId: String,
    val obtainedAtEpochMs: Long
  )

  // ============================================================================================
  // 1. ONEDRIVE (Shares API v1.0 — Public Files & Recursive Multi-Folder Albums)
  // ============================================================================================

  suspend fun inspectOneDriveShare(shareUrl: String): Result<OneDriveShareInspection> =
    withContext(Dispatchers.IO) {
      runCatching {
        val (effectiveToken, rootJson) = fetchOneDriveShareRoot(shareUrl)
        val rootObj = json.parseToJsonElement(rootJson).jsonObject
        val rootId = rootObj["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val rootName = rootObj["name"]?.jsonPrimitive?.contentOrNull?.trim()
          ?.takeIf { it.isNotBlank() } ?: "OneDrive"

        val isFolder = rootObj["folder"] != null
        if (!isFolder) {
          val sizeBytes = rootObj["size"]?.jsonPrimitive?.longOrNull ?: 0L
          val mimeType = rootObj["file"]?.jsonObject?.get("mimeType")?.jsonPrimitive?.contentOrNull
            ?: MegaPublicProvider.guessAudioMimeFromName(rootName)
          return@runCatching OneDriveShareInspection.SingleFile(
            CloudItem(
              remoteId = MultiHostUriCodec.buildOneDriveShareUri(effectiveToken, rootId.ifBlank { null }),
              name = rootName,
              isFolder = false,
              mimeType = mimeType,
              sizeBytes = sizeBytes
            )
          )
        }

        val albums = mutableListOf<ScannedFolderAlbum>()
        val visited = mutableSetOf<String>()
        var totalTracks = 0

        fun collectFolder(
          folderId: String,
          folderName: String,
          folderPath: String,
          initialChildrenJson: List<JsonObject>?,
          depth: Int
        ) {
          if (depth > MAX_SCAN_DEPTH || totalTracks >= MAX_SCAN_TRACKS) return
          if (!visited.add(folderId)) return

          val children = initialChildrenJson ?: fetchOneDriveChildren(effectiveToken, folderId)
          val audioItems = mutableListOf<CloudItem>()
          val cueItems = mutableListOf<CloudItem>()
          val subFolders = mutableListOf<Pair<String, String>>()

          for (child in children) {
            val childId = child["id"]?.jsonPrimitive?.contentOrNull ?: continue
            val childName = child["name"]?.jsonPrimitive?.contentOrNull?.trim() ?: continue
            if (child["folder"] != null) {
              subFolders += childId to childName
            } else {
              val childMime = child["file"]?.jsonObject?.get("mimeType")?.jsonPrimitive?.contentOrNull
              if (GoogleDriveConfig.isCueFileName(childName)) {
                val childSize = child["size"]?.jsonPrimitive?.longOrNull ?: 0L
                cueItems += CloudItem(
                  remoteId = MultiHostUriCodec.buildOneDriveShareUri(effectiveToken, childId),
                  name = childName,
                  isFolder = false,
                  mimeType = childMime ?: "application/x-cue",
                  sizeBytes = childSize,
                  path = "$folderPath / $childName"
                )
              } else if (GoogleDriveConfig.isSupportedDriveItem(childName, childMime)) {
                val childSize = child["size"]?.jsonPrimitive?.longOrNull ?: 0L
                audioItems += CloudItem(
                  remoteId = MultiHostUriCodec.buildOneDriveShareUri(effectiveToken, childId),
                  name = childName,
                  isFolder = false,
                  mimeType = childMime ?: MegaPublicProvider.guessAudioMimeFromName(childName),
                  sizeBytes = childSize,
                  path = "$folderPath / $childName"
                )
              }
            }
          }

          if (audioItems.isNotEmpty()) {
            val remaining = (MAX_SCAN_TRACKS - totalTracks).coerceAtLeast(0)
            val accepted = audioItems.sortedBy { it.name.lowercase() }.take(remaining)
            totalTracks += accepted.size
            albums += ScannedFolderAlbum(
              folderId = "onedrive:$effectiveToken:$folderId",
              folderName = folderName,
              folderPath = folderPath,
              audioItems = accepted,
              cueItems = cueItems
            )
          }

          for ((subId, subName) in subFolders.sortedBy { it.second.lowercase() }) {
            if (totalTracks >= MAX_SCAN_TRACKS) break
            collectFolder(
              folderId = subId,
              folderName = subName,
              folderPath = "$folderPath / $subName",
              initialChildrenJson = null,
              depth = depth + 1
            )
          }
        }

        val initialChildren = rootObj["children"]?.jsonArray?.mapNotNull { runCatching { it.jsonObject }.getOrNull() }
        collectFolder(
          folderId = rootId.ifBlank { "root" },
          folderName = rootName,
          folderPath = "OneDrive / $rootName",
          initialChildrenJson = initialChildren,
          depth = 0
        )

        OneDriveShareInspection.FolderAlbums(albums)
      }
    }

  suspend fun resolveOneDriveStreamUrl(
    shareToken: String,
    itemId: String?,
    forceRefresh: Boolean = false
  ): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val cacheKey = "$shareToken:${itemId.orEmpty()}"
      val now = System.currentTimeMillis()
      if (!forceRefresh) {
        oneDriveUrlCache[cacheKey]?.let { cached ->
          if (cached.expiresAtEpochMs > now) return@runCatching cached.url
        }
      }

      val endpoint = if (itemId.isNullOrBlank() || itemId == "root") {
        "https://api.onedrive.com/v1.0/shares/$shareToken/driveItem"
      } else {
        "https://api.onedrive.com/v1.0/shares/$shareToken/items/$itemId"
      }
      val body = executeGetString(
        url = endpoint,
        headers = mapOf("Prefer" to "redeemSharingLinkIfNecessary")
      )
      val obj = json.parseToJsonElement(body).jsonObject
      val directUrl = extractOneDriveDownloadUrl(obj)
        ?: throw IOException("OneDrive không trả về liên kết phát trực tiếp (kiểm tra quyền chia sẻ công khai).")

      oneDriveUrlCache[cacheKey] = CachedUrl(directUrl, now + ONEDRIVE_URL_TTL_MS)
      directUrl
    }
  }

  private fun fetchOneDriveShareRoot(shareUrl: String): Pair<String, String> {
    val firstToken = MultiHostUriCodec.encodeOneDriveShareToken(shareUrl)
    val firstAttempt = runCatching {
      executeGetString(
        url = "https://api.onedrive.com/v1.0/shares/$firstToken/driveItem?\$expand=children",
        headers = mapOf("Prefer" to "redeemSharingLinkIfNecessary")
      )
    }
    if (firstAttempt.isSuccess) return firstToken to firstAttempt.getOrThrow()

    // Fallback for short links (e.g. 1drv.ms): resolve redirect URL and retry Shares API
    val expandedUrl = resolveRedirectFinalUrl(shareUrl)
    if (expandedUrl != null && expandedUrl != shareUrl) {
      val secondToken = MultiHostUriCodec.encodeOneDriveShareToken(expandedUrl)
      val secondBody = executeGetString(
        url = "https://api.onedrive.com/v1.0/shares/$secondToken/driveItem?\$expand=children",
        headers = mapOf("Prefer" to "redeemSharingLinkIfNecessary")
      )
      return secondToken to secondBody
    }

    throw IOException(
      "Không thể đọc liên kết OneDrive công khai (${firstAttempt.exceptionOrNull()?.message}). " +
        "Hãy bật chia sẻ 'Bất kỳ ai có liên kết đều có thể xem'."
    )
  }

  private fun fetchOneDriveChildren(shareToken: String, folderId: String): List<JsonObject> {
    val results = mutableListOf<JsonObject>()
    var nextUrl: String? = "https://api.onedrive.com/v1.0/shares/$shareToken/items/$folderId/children?\$top=200"
    var pages = 0
    while (nextUrl != null && pages < 5) {
      val body = executeGetString(
        url = nextUrl,
        headers = mapOf("Prefer" to "redeemSharingLinkIfNecessary")
      )
      val obj = json.parseToJsonElement(body).jsonObject
      obj["value"]?.jsonArray?.forEach { elem ->
        runCatching { elem.jsonObject }.getOrNull()?.let { results += it }
      }
      nextUrl = obj["@odata.nextLink"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("http") }
      pages++
    }
    return results
  }

  private fun resolveRedirectFinalUrl(url: String): String? = runCatching {
    val req = Request.Builder()
      .url(url)
      .header("User-Agent", BROWSER_USER_AGENT)
      .get()
      .build()
    okHttpClient.newCall(req).execute().use { res ->
      res.request.url.toString()
    }
  }.getOrNull()

  // ============================================================================================
  // 2. MEDIAFIRE (Official API 1.5 Recursive Folder Scan + Live Download URL)
  // ============================================================================================

  suspend fun resolveMediaFireFileInfo(quickKey: String): Result<CloudItem> =
    withContext(Dispatchers.IO) {
      runCatching {
        val body = executeGetString(
          "https://www.mediafire.com/api/1.5/file/get_info.php?quick_key=$quickKey&response_format=json"
        )
        val obj = json.parseToJsonElement(body).jsonObject
        val fileInfo = obj["response"]?.jsonObject?.get("file_info")?.jsonObject
          ?: throw IOException("Không tìm thấy thông tin file MediaFire ($quickKey).")
        val filename = fileInfo["filename"]?.jsonPrimitive?.contentOrNull?.trim()
          ?.takeIf { it.isNotBlank() } ?: "MediaFire_$quickKey.mp3"
        val sizeBytes = fileInfo["size"]?.jsonPrimitive?.longOrNull ?: 0L
        val mimeType = fileInfo["mimetype"]?.jsonPrimitive?.contentOrNull
          ?: MegaPublicProvider.guessAudioMimeFromName(filename)
        CloudItem(
          remoteId = MultiHostUriCodec.buildMediaFireUri(quickKey),
          name = filename,
          isFolder = false,
          mimeType = mimeType,
          sizeBytes = sizeBytes
        )
      }
    }

  suspend fun scanMediaFireFolderAlbums(rootFolderKey: String): Result<List<ScannedFolderAlbum>> =
    withContext(Dispatchers.IO) {
      runCatching {
        val albums = mutableListOf<ScannedFolderAlbum>()
        val visited = mutableSetOf<String>()
        var totalTracks = 0

        fun fetchFolderName(folderKey: String): String {
          val infoJson = runCatching {
            executeGetString(
              "https://www.mediafire.com/api/1.5/folder/get_info.php?folder_key=$folderKey&response_format=json"
            )
          }.getOrNull() ?: return "Thư mục MediaFire"
          return parseMediaFireFolderName(infoJson) ?: "Thư mục MediaFire"
        }

        fun collectFolder(folderKey: String, folderName: String, folderPath: String, depth: Int) {
          if (depth > MAX_SCAN_DEPTH || totalTracks >= MAX_SCAN_TRACKS) return
          if (!visited.add(folderKey)) return

          // 1. Collect audio & .cue files across chunks
          val audioItems = mutableListOf<CloudItem>()
          val cueItems = mutableListOf<CloudItem>()
          var chunk = 1
          while (chunk <= 5) {
            val filesJson = executeGetString(
              "https://www.mediafire.com/api/1.5/folder/get_content.php?folder_key=$folderKey&content_type=files&chunk=$chunk&response_format=json"
            )
            val parsed = parseMediaFireFilesChunk(filesJson, folderPath)
            audioItems += parsed.items
            cueItems += parsed.cueItems
            if (!parsed.hasMoreChunks) break
            chunk++
          }

          if (audioItems.isNotEmpty()) {
            val remaining = (MAX_SCAN_TRACKS - totalTracks).coerceAtLeast(0)
            val accepted = audioItems.sortedBy { it.name.lowercase() }.take(remaining)
            totalTracks += accepted.size
            albums += ScannedFolderAlbum(
              folderId = "mediafire:$folderKey",
              folderName = folderName,
              folderPath = folderPath,
              audioItems = accepted,
              cueItems = cueItems
            )
          }

          // 2. Collect subfolders recursively
          val subFolders = mutableListOf<Pair<String, String>>()
          var subChunk = 1
          while (subChunk <= 3) {
            val subJson = runCatching {
              executeGetString(
                "https://www.mediafire.com/api/1.5/folder/get_content.php?folder_key=$folderKey&content_type=folders&chunk=$subChunk&response_format=json"
              )
            }.getOrNull() ?: break
            val parsedSubs = parseMediaFireSubfoldersChunk(subJson)
            subFolders += parsedSubs.first
            if (!parsedSubs.second) break
            subChunk++
          }

          for ((subKey, subName) in subFolders.sortedBy { it.second.lowercase() }) {
            if (totalTracks >= MAX_SCAN_TRACKS) break
            collectFolder(
              folderKey = subKey,
              folderName = subName,
              folderPath = "$folderPath / $subName",
              depth = depth + 1
            )
          }
        }

        val rootName = fetchFolderName(rootFolderKey)
        collectFolder(
          folderKey = rootFolderKey,
          folderName = rootName,
          folderPath = "MediaFire / $rootName",
          depth = 0
        )
        albums
      }
    }

  suspend fun resolveMediaFireDirectUrl(
    quickKey: String,
    forceRefresh: Boolean = false
  ): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val now = System.currentTimeMillis()
      if (!forceRefresh) {
        mediaFireUrlCache[quickKey]?.let { cached ->
          if (cached.expiresAtEpochMs > now) return@runCatching cached.url
        }
      }

      val html = executeGetString(
        url = "https://www.mediafire.com/file/$quickKey",
        headers = mapOf(
          "User-Agent" to BROWSER_USER_AGENT,
          "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        )
      )
      val directUrl = extractMediaFireDirectUrl(html).getOrThrow()
      mediaFireUrlCache[quickKey] = CachedUrl(directUrl, now + MEDIAFIRE_URL_TTL_MS)
      directUrl
    }
  }

  // ============================================================================================
  // 3. FSHARE (Public Folder Listing v3 + Official VIP Account API)
  // ============================================================================================

  fun saveFshareCredentials(creds: FshareVipCredentials) {
    val normalized = creds.copy(
      email = creds.email.trim(),
      password = creds.password,
      appKey = creds.appKey.trim().ifBlank { DEFAULT_FSHARE_APP_KEY },
      userAgent = creds.userAgent.trim().ifBlank { DEFAULT_FSHARE_USER_AGENT }
    )
    tokenStore.saveSecret(SECRET_KEY_FSHARE_VIP, json.encodeToString(normalized))
    fshareSession = null
    fshareUrlCache.clear()
  }

  fun getFshareCredentials(): FshareVipCredentials? {
    val raw = tokenStore.getSecret(SECRET_KEY_FSHARE_VIP) ?: return null
    return runCatching { json.decodeFromString<FshareVipCredentials>(raw) }.getOrNull()
  }

  fun hasFshareCredentials(): Boolean = getFshareCredentials()?.let {
    it.email.isNotBlank() && it.password.isNotBlank()
  } == true

  fun clearFshareCredentials() {
    tokenStore.deleteSecret(SECRET_KEY_FSHARE_VIP)
    fshareSession = null
    fshareUrlCache.clear()
  }

  suspend fun testFshareVipLogin(credentialsOverride: FshareVipCredentials? = null): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        val creds = credentialsOverride ?: getFshareCredentials()
          ?: throw IllegalStateException("Chưa nhập thông tin tài khoản Fshare VIP.")
        val session = loginFshareVipInternal(creds)
        fshareSession = session
        "Đăng nhập Fshare thành công (${session.email}). Sẵn sàng phát nhạc tốc độ cao!"
      }
    }

  suspend fun scanFshareFolderAlbums(rootFolderCode: String): Result<List<ScannedFolderAlbum>> =
    withContext(Dispatchers.IO) {
      runCatching {
        val albums = mutableListOf<ScannedFolderAlbum>()
        val visited = mutableSetOf<String>()
        var totalTracks = 0

        fun collectFolder(folderCode: String, folderName: String, folderPath: String, depth: Int) {
          if (depth > MAX_SCAN_DEPTH || totalTracks >= MAX_SCAN_TRACKS) return
          if (!visited.add(folderCode)) return

          val audioItems = mutableListOf<CloudItem>()
          val cueItems = mutableListOf<CloudItem>()
          val subFolders = mutableListOf<Pair<String, String>>()

          var page = 1
          while (page <= 5) {
            val body = executeGetString(
              url = "https://www.fshare.vn/api/v3/files/folder?linkcode=$folderCode&sort=type,name&page=$page&per-page=100",
              headers = mapOf(
                "User-Agent" to BROWSER_USER_AGENT,
                "Accept" to "application/json"
              )
            )
            val parsed = parseFshareFolderPage(body, folderPath)
            audioItems += parsed.audioItems
            cueItems += parsed.cueItems
            subFolders += parsed.subFolders
            if (!parsed.hasMorePages) break
            page++
          }

          if (audioItems.isNotEmpty()) {
            val remaining = (MAX_SCAN_TRACKS - totalTracks).coerceAtLeast(0)
            val accepted = audioItems.sortedBy { it.name.lowercase() }.take(remaining)
            totalTracks += accepted.size
            albums += ScannedFolderAlbum(
              folderId = "fshare:$folderCode",
              folderName = folderName,
              folderPath = folderPath,
              audioItems = accepted,
              cueItems = cueItems
            )
          }

          for ((subCode, subName) in subFolders.sortedBy { it.second.lowercase() }) {
            if (totalTracks >= MAX_SCAN_TRACKS) break
            collectFolder(
              folderCode = subCode,
              folderName = subName,
              folderPath = "$folderPath / $subName",
              depth = depth + 1
            )
          }
        }

        val rootName = fetchFsharePageTitle("https://www.fshare.vn/folder/$rootFolderCode")
          ?: "Thư mục Fshare ($rootFolderCode)"
        collectFolder(
          folderCode = rootFolderCode,
          folderName = rootName,
          folderPath = "Fshare / $rootName",
          depth = 0
        )
        albums
      }
    }

  suspend fun resolveFshareFileTitle(fileCode: String): String? = withContext(Dispatchers.IO) {
    fetchFsharePageTitle("https://www.fshare.vn/file/$fileCode")
  }

  suspend fun resolveFshareVipStreamUrl(
    fileCode: String,
    forceRefresh: Boolean = false
  ): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val now = System.currentTimeMillis()
      if (!forceRefresh) {
        fshareUrlCache[fileCode]?.let { cached ->
          if (cached.expiresAtEpochMs > now) return@runCatching cached.url
        }
      }

      val creds = getFshareCredentials()
        ?: throw IOException(
          "Để phát hoặc tải nhạc trực tiếp từ Fshare, hãy đăng nhập tài khoản Fshare VIP của bạn trong tab Nguồn Cloud -> Tài khoản Fshare VIP."
        )

      val session = ensureFshareSession(creds, forceRelogin = false)
      val firstResult = requestFshareDownloadLocation(creds, session, fileCode)
      val directUrl = if (firstResult.isSuccess) {
        firstResult.getOrThrow()
      } else {
        // Session expired (HTTP 201/401) -> re-login once and retry
        val refreshed = ensureFshareSession(creds, forceRelogin = true)
        requestFshareDownloadLocation(creds, refreshed, fileCode).getOrThrow()
      }

      fshareUrlCache[fileCode] = CachedUrl(directUrl, now + FSHARE_URL_TTL_MS)
      directUrl
    }
  }

  /**
   * Downloads a small sidecar file (such as `.cue`, capped at [maxBytes]) from OneDrive,
   * MediaFire, or Fshare (when VIP credentials are configured).
   */
  suspend fun downloadSmallFileBytes(
    remoteUri: String,
    maxBytes: Int = 256 * 1024
  ): ByteArray? = withContext(Dispatchers.IO) {
    runCatching {
      val directUrl = when {
        remoteUri.startsWith("${MultiHostUriCodec.SCHEME_ONEDRIVE_SHARE}://", ignoreCase = true) -> {
          val (token, itemId) = MultiHostUriCodec.parseOneDriveShareUri(remoteUri) ?: return@runCatching null
          resolveOneDriveStreamUrl(token, itemId).getOrNull()
        }
        remoteUri.startsWith("${MultiHostUriCodec.SCHEME_MEDIAFIRE}://", ignoreCase = true) -> {
          val quickKey = MultiHostUriCodec.parseMediaFireUri(remoteUri) ?: return@runCatching null
          resolveMediaFireDirectUrl(quickKey).getOrNull()
        }
        remoteUri.startsWith("${MultiHostUriCodec.SCHEME_FSHARE}://", ignoreCase = true) -> {
          if (!hasFshareCredentials()) return@runCatching null
          val code = MultiHostUriCodec.parseFshareUri(remoteUri) ?: return@runCatching null
          resolveFshareVipStreamUrl(code).getOrNull()
        }
        remoteUri.startsWith("http://", ignoreCase = true) || remoteUri.startsWith("https://", ignoreCase = true) -> remoteUri
        else -> null
      } ?: return@runCatching null

      fun buildRequest(withRange: Boolean): Request {
        val b = Request.Builder()
          .url(directUrl)
          .header("User-Agent", USER_AGENT)
          .get()
        if (withRange) {
          b.header("Range", "bytes=0-${(maxBytes - 1).coerceAtLeast(0)}")
        }
        return b.build()
      }

      fun readBoundedBytes(res: okhttp3.Response): ByteArray? {
        if (!res.isSuccessful) return null
        val ct = res.header("Content-Type").orEmpty()
        if (ct.startsWith("text/html", ignoreCase = true)) return null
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

  private suspend fun ensureFshareSession(
    creds: FshareVipCredentials,
    forceRelogin: Boolean
  ): FshareSession = fshareAuthMutex.withLock {
    val existing = fshareSession
    val now = System.currentTimeMillis()
    if (
      !forceRelogin &&
      existing != null &&
      existing.email.equals(creds.email, ignoreCase = true) &&
      now - existing.obtainedAtEpochMs < FSHARE_SESSION_TTL_MS
    ) {
      return@withLock existing
    }
    val fresh = loginFshareVipInternal(creds)
    fshareSession = fresh
    fresh
  }

  private fun loginFshareVipInternal(creds: FshareVipCredentials): FshareSession {
    val payload = buildJsonObject {
      put("user_email", creds.email)
      put("password", creds.password)
      put("app_key", creds.appKey.ifBlank { DEFAULT_FSHARE_APP_KEY })
    }.toString()

    val req = Request.Builder()
      .url("https://api.fshare.vn/api/user/login")
      .header("User-Agent", creds.userAgent.ifBlank { DEFAULT_FSHARE_USER_AGENT })
      .header("Accept", "application/json")
      .post(payload.toRequestBody(JSON_MEDIA_TYPE))
      .build()

    okHttpClient.newCall(req).execute().use { res ->
      val body = res.body?.string().orEmpty()
      val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
      val code = obj?.get("code")?.jsonPrimitive?.intOrNull
      val msg = obj?.get("msg")?.jsonPrimitive?.contentOrNull
      if (res.code == 403 || code == 403) {
        throw IOException("Fshare từ chối App Key / User-Agent (${msg ?: "HTTP 403"}). Bạn có thể nhập App Key Fshare cá nhân trong cài đặt Fshare VIP.")
      }
      if (!res.isSuccessful || (code != null && code != 200)) {
        throw IOException("Đăng nhập Fshare thất bại (${msg ?: "HTTP ${res.code}"}). Kiểm tra email và mật khẩu.")
      }
      val token = obj?.get("token")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: throw IOException("Fshare không trả về token phiên đăng nhập.")
      val sessionId = obj["session_id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        ?: throw IOException("Fshare không trả về session_id.")
      return FshareSession(
        email = creds.email,
        token = token,
        sessionId = sessionId,
        obtainedAtEpochMs = System.currentTimeMillis()
      )
    }
  }

  private fun requestFshareDownloadLocation(
    creds: FshareVipCredentials,
    session: FshareSession,
    fileCode: String
  ): Result<String> = runCatching {
    val payload = buildJsonObject {
      put("url", "https://www.fshare.vn/file/$fileCode")
      put("password", "")
      put("token", session.token)
      put("zipflag", 0)
    }.toString()

    val req = Request.Builder()
      .url("https://api.fshare.vn/api/session/download")
      .header("User-Agent", creds.userAgent.ifBlank { DEFAULT_FSHARE_USER_AGENT })
      .header("Accept", "application/json")
      .header("Cookie", "session_id=${session.sessionId}")
      .post(payload.toRequestBody(JSON_MEDIA_TYPE))
      .build()

    okHttpClient.newCall(req).execute().use { res ->
      val body = res.body?.string().orEmpty()
      val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
      val location = obj?.get("location")?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("http") }
      if (res.isSuccessful && !location.isNullOrBlank()) {
        return@runCatching location
      }
      val msg = obj?.get("msg")?.jsonPrimitive?.contentOrNull
      val code = obj?.get("code")?.jsonPrimitive?.intOrNull ?: res.code
      throw IOException("Fshare VIP không lấy được link tải (mã $code${if (!msg.isNullOrBlank()) ": $msg" else ""}). Kiểm tra tài khoản còn hạn VIP hoặc link còn tồn tại.")
    }
  }

  private fun fetchFsharePageTitle(url: String): String? = runCatching {
    val html = executeGetString(url, mapOf("User-Agent" to BROWSER_USER_AGENT))
    HTML_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1)
      ?.replace("&amp;", "&")
      ?.replace("&#39;", "'")
      ?.replace("&quot;", "\"")
      ?.replace(Regex("""\s*[-|]\s*Fshare.*$""", RegexOption.IGNORE_CASE), "")
      ?.replace(Regex("""^Fshare\s*[-|:]\s*""", RegexOption.IGNORE_CASE), "")
      ?.trim()
      ?.takeIf { it.isNotBlank() && !it.equals("Fshare", ignoreCase = true) }
  }.getOrNull()

  private fun executeGetString(url: String, headers: Map<String, String> = emptyMap()): String {
    val reqBuilder = Request.Builder()
      .url(url)
      .header("User-Agent", USER_AGENT)
      .get()
    headers.forEach { (k, v) -> reqBuilder.header(k, v) }
    okHttpClient.newCall(reqBuilder.build()).execute().use { res ->
      val body = res.body?.string().orEmpty()
      if (!res.isSuccessful) {
        throw IOException("HTTP ${res.code} khi truy cập ${res.request.url.host}")
      }
      return body
    }
  }

  companion object {
    const val SECRET_KEY_FSHARE_VIP = "fshare_vip_credentials_v1"
    const val DEFAULT_FSHARE_APP_KEY = "dMnqMMMeMpNctkG342970096"
    const val DEFAULT_FSHARE_USER_AGENT = "MusicC-Fshare-1.2"
    private const val USER_AGENT = "Music-C/1.2 (Android)"
    private const val BROWSER_USER_AGENT =
      "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    private const val MAX_SCAN_DEPTH = 3
    private const val MAX_SCAN_TRACKS = 300
    private const val ONEDRIVE_URL_TTL_MS = 25 * 60 * 1000L
    private const val MEDIAFIRE_URL_TTL_MS = 20 * 60 * 1000L
    private const val FSHARE_URL_TTL_MS = 15 * 60 * 1000L
    private const val FSHARE_SESSION_TTL_MS = 45 * 60 * 1000L

    private val HTML_TITLE_REGEX = Regex("""<title>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val MEDIAFIRE_BTN_REGEX_1 = Regex(
      """id=["']downloadButton["'][^>]*href=["'](https?://[^"']+)["']""",
      setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val MEDIAFIRE_BTN_REGEX_2 = Regex(
      """href=["'](https?://download\d*\.mediafire\.com/[^"']+)["']""",
      RegexOption.IGNORE_CASE
    )
    private val MEDIAFIRE_SCRAMBLED_REGEX = Regex(
      """data-scrambled-url=["']([A-Za-z0-9+/=_-]+)["']""",
      RegexOption.IGNORE_CASE
    )

    private val parserJson = Json { ignoreUnknownKeys = true }

    internal data class ParsedMediaFireFilesChunk(
      val items: List<CloudItem>,
      val hasMoreChunks: Boolean,
      val cueItems: List<CloudItem> = emptyList()
    )

    internal data class ParsedFshareFolderPage(
      val audioItems: List<CloudItem>,
      val subFolders: List<Pair<String, String>>,
      val hasMorePages: Boolean,
      val cueItems: List<CloudItem> = emptyList()
    )

    internal fun extractOneDriveDownloadUrl(obj: JsonObject): String? {
      val direct = obj["@content.downloadUrl"]?.jsonPrimitive?.contentOrNull
        ?: obj["@microsoft.graph.downloadUrl"]?.jsonPrimitive?.contentOrNull
      return direct?.takeIf { it.startsWith("http", ignoreCase = true) }
    }

    internal fun parseMediaFireFolderName(infoJson: String): String? = runCatching {
      val root = parserJson.parseToJsonElement(infoJson).jsonObject
      root["response"]?.jsonObject
        ?.get("folder_info")?.jsonObject
        ?.get("name")?.jsonPrimitive?.contentOrNull
        ?.trim()
        ?.takeIf { it.isNotBlank() }
    }.getOrNull()

    internal fun parseMediaFireFilesChunk(filesJson: String, folderPath: String): ParsedMediaFireFilesChunk {
      val root = parserJson.parseToJsonElement(filesJson).jsonObject
      val content = root["response"]?.jsonObject?.get("folder_content")?.jsonObject
        ?: return ParsedMediaFireFilesChunk(emptyList(), false)
      val moreChunks = content["more_chunks"]?.jsonPrimitive?.contentOrNull.equals("yes", ignoreCase = true)
      val files = content["files"]?.jsonArray.orEmpty()

      val items = mutableListOf<CloudItem>()
      val cueItems = mutableListOf<CloudItem>()
      for (elem in files) {
        val f = runCatching { elem.jsonObject }.getOrNull() ?: continue
        val quickKey = f["quickkey"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: continue
        val filename = f["filename"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: continue
        val mime = f["mimetype"]?.jsonPrimitive?.contentOrNull
        val sizeBytes = f["size"]?.jsonPrimitive?.longOrNull ?: 0L
        if (GoogleDriveConfig.isCueFileName(filename)) {
          cueItems += CloudItem(
            remoteId = MultiHostUriCodec.buildMediaFireUri(quickKey),
            name = filename,
            isFolder = false,
            mimeType = mime ?: "application/x-cue",
            sizeBytes = sizeBytes,
            path = "$folderPath / $filename"
          )
        } else if (GoogleDriveConfig.isSupportedDriveItem(filename, mime)) {
          items += CloudItem(
            remoteId = MultiHostUriCodec.buildMediaFireUri(quickKey),
            name = filename,
            isFolder = false,
            mimeType = mime ?: MegaPublicProvider.guessAudioMimeFromName(filename),
            sizeBytes = sizeBytes,
            path = "$folderPath / $filename"
          )
        }
      }
      return ParsedMediaFireFilesChunk(items = items, hasMoreChunks = moreChunks, cueItems = cueItems)
    }

    internal fun parseMediaFireSubfoldersChunk(subJson: String): Pair<List<Pair<String, String>>, Boolean> {
      val root = parserJson.parseToJsonElement(subJson).jsonObject
      val content = root["response"]?.jsonObject?.get("folder_content")?.jsonObject
        ?: return emptyList<Pair<String, String>>() to false
      val moreChunks = content["more_chunks"]?.jsonPrimitive?.contentOrNull.equals("yes", ignoreCase = true)
      val folders = content["folders"]?.jsonArray.orEmpty().mapNotNull { elem ->
        val f = runCatching { elem.jsonObject }.getOrNull() ?: return@mapNotNull null
        val key = f["folderkey"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val name = f["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        key to name
      }
      return folders to moreChunks
    }

    internal fun extractMediaFireDirectUrl(html: String): Result<String> = runCatching {
      val direct = MEDIAFIRE_BTN_REGEX_1.find(html)?.groupValues?.getOrNull(1)
        ?: MEDIAFIRE_BTN_REGEX_2.find(html)?.groupValues?.getOrNull(1)
      if (!direct.isNullOrBlank() && direct.startsWith("http", ignoreCase = true)) {
        return@runCatching direct.replace("&amp;", "&")
      }

      // Some MediaFire pages encode the plain link in data-scrambled-url (standard base64)
      MEDIAFIRE_SCRAMBLED_REGEX.find(html)?.groupValues?.getOrNull(1)?.let { b64 ->
        val decoded = runCatching {
          String(MegaCrypto.base64UrlDecode(b64), Charsets.UTF_8)
        }.getOrNull()
        if (!decoded.isNullOrBlank() && decoded.startsWith("http", ignoreCase = true)) {
          return@runCatching decoded
        }
      }

      val lower = html.lowercase()
      if (
        lower.contains("cf-turnstile") ||
        lower.contains("g-recaptcha") ||
        lower.contains("hcaptcha") ||
        lower.contains("captcha")
      ) {
        throw IOException(
          "MediaFire đang yêu cầu xác minh người dùng (CAPTCHA) cho liên kết này. Hãy mở link trên trình duyệt hoặc dùng Google Drive / OneDrive / MEGA."
        )
      }

      throw IOException("Không tìm thấy liên kết tải trực tiếp từ trang MediaFire (file có thể đã bị xóa hoặc đặt mật khẩu).")
    }

    internal fun parseFshareFolderPage(bodyJson: String, folderPath: String): ParsedFshareFolderPage {
      val root = parserJson.parseToJsonElement(bodyJson).jsonObject
      val itemsArr = root["items"]?.jsonArray ?: return ParsedFshareFolderPage(emptyList(), emptyList(), false)
      val audioItems = mutableListOf<CloudItem>()
      val cueItems = mutableListOf<CloudItem>()
      val subFolders = mutableListOf<Pair<String, String>>()

      for (elem in itemsArr) {
        val obj = runCatching { elem.jsonObject }.getOrNull() ?: continue
        val linkcode = obj["linkcode"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: continue
        val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() } ?: continue
        val type = obj["type"]?.jsonPrimitive?.intOrNull ?: 1
        if (type == 0) {
          subFolders += linkcode to name
        } else {
          val mime = obj["mimetype"]?.jsonPrimitive?.contentOrNull
          val sizeBytes = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L
          if (GoogleDriveConfig.isCueFileName(name)) {
            cueItems += CloudItem(
              remoteId = MultiHostUriCodec.buildFshareUri(linkcode),
              name = name,
              isFolder = false,
              mimeType = mime ?: "application/x-cue",
              sizeBytes = sizeBytes,
              path = "$folderPath / $name"
            )
          } else if (GoogleDriveConfig.isSupportedDriveItem(name, mime)) {
            audioItems += CloudItem(
              remoteId = MultiHostUriCodec.buildFshareUri(linkcode),
              name = name,
              isFolder = false,
              mimeType = mime ?: MegaPublicProvider.guessAudioMimeFromName(name),
              sizeBytes = sizeBytes,
              path = "$folderPath / $name"
            )
          }
        }
      }

      val meta = root["_meta"]?.jsonObject
      val currentPage = meta?.get("currentPage")?.jsonPrimitive?.intOrNull ?: 1
      val pageCount = meta?.get("pageCount")?.jsonPrimitive?.intOrNull ?: 1
      return ParsedFshareFolderPage(
        audioItems = audioItems,
        subFolders = subFolders,
        hasMorePages = currentPage < pageCount,
        cueItems = cueItems
      )
    }
  }
}
