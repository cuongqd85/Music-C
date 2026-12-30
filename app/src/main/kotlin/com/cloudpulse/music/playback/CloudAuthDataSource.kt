package com.cloudpulse.music.playback

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import com.cloudpulse.music.cloud.GoogleDriveConfig
import com.cloudpulse.music.cloud.GoogleDriveProvider
import com.cloudpulse.music.cloud.GoogleDriveStreamHelper
import com.cloudpulse.music.cloud.CloudStreamRequest
import com.cloudpulse.music.cloud.MegaCrypto
import com.cloudpulse.music.cloud.MegaFileKeySpec
import com.cloudpulse.music.cloud.MegaPublicProvider
import com.cloudpulse.music.cloud.MultiHostCloudProvider
import com.cloudpulse.music.cloud.MultiHostUriCodec
import com.cloudpulse.music.cloud.ShareLinkResolver
import com.cloudpulse.music.cloud.YouTubeProvider
import com.cloudpulse.music.cloud.YouTubeUriCodec
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Custom Media3 [DataSource] wrapping [DefaultDataSource] & [HttpDataSource].
 *
 * Supports dynamic cloud schemes with full HTTP Range (`206 Partial Content`) seeking:
 * - `gdrive://<accountId>/<fileId>` -> Google Drive OAuth Bearer + auto-refresh on 401
 * - `onedrive-share://<shareToken>[/<itemId>]` -> OneDrive Shares API fresh `@content.downloadUrl`
 * - `mediafire://<quickKey>` -> Live MediaFire download URL resolution
 * - `fshare://<fileCode>` -> Official Fshare VIP API session download link
 * - `mega://<fileId>/<fileKeyB64>[/<folderId>]` -> MEGA temp stream + real-time AES-128-CTR decryption
 *   at arbitrary HTTP Range byte offsets (`dataSpec.position`)!
 */
@UnstableApi
class CloudAuthDataSource(
  private val defaultDataSource: DataSource,
  private val httpDataSource: HttpDataSource,
  private val googleDriveProvider: GoogleDriveProvider,
  private val multiHostCloudProvider: MultiHostCloudProvider,
  private val megaPublicProvider: MegaPublicProvider,
  private val youTubeProvider: YouTubeProvider
) : DataSource {

  private var activeDataSource: DataSource? = null
  private var activeMegaSpec: MegaFileKeySpec? = null
  private var megaByteOffset: Long = 0L

  override fun addTransferListener(transferListener: TransferListener) {
    defaultDataSource.addTransferListener(transferListener)
    httpDataSource.addTransferListener(transferListener)
  }

  override fun open(dataSpec: DataSpec): Long {
    activeMegaSpec = null
    megaByteOffset = 0L

    val uriString = dataSpec.uri.toString()
    val scheme = dataSpec.uri.scheme?.lowercase().orEmpty()

    return when (scheme) {
      GoogleDriveConfig.GDRIVE_URI_SCHEME -> openGoogleDrive(dataSpec, uriString)
      MultiHostUriCodec.SCHEME_ONEDRIVE_SHARE -> openOneDriveShare(dataSpec, uriString)
      MultiHostUriCodec.SCHEME_MEDIAFIRE -> openMediaFire(dataSpec, uriString)
      MultiHostUriCodec.SCHEME_FSHARE -> openFshare(dataSpec, uriString)
      MultiHostUriCodec.SCHEME_MEGA -> openMega(dataSpec, uriString)
      YouTubeUriCodec.SCHEME_YOUTUBE -> openYouTube(dataSpec, uriString)
      "http", "https" -> {
        val publicDriveFileId = GoogleDriveStreamHelper.extractPublicDriveFileId(uriString)
        if (publicDriveFileId != null) {
          openPublicGoogleDrive(dataSpec, publicDriveFileId, uriString)
        } else {
          activeDataSource = defaultDataSource
          defaultDataSource.open(dataSpec)
        }
      }
      else -> {
        activeDataSource = defaultDataSource
        defaultDataSource.open(dataSpec)
      }
    }
  }

  private fun openPublicGoogleDrive(
    dataSpec: DataSpec,
    fileId: String,
    originalUrl: String,
    preferOAuth: Boolean = true
  ): Long {
    val now = System.currentTimeMillis()
    val cached = if (preferOAuth) {
      publicDriveStreamCache[fileId]?.takeIf { now - it.cachedAtMs < PUBLIC_CACHE_TTL_MS }
    } else {
      null
    }
    val resolved = cached?.request ?: runBlocking {
      googleDriveProvider.resolvePublicDriveStream(fileId, originalUrl, preferOAuth = preferOAuth)
    }.getOrElse { err ->
      throw IOException(err.message ?: "Không thể phát file Google Drive này.", err)
    }.also { req ->
      publicDriveStreamCache[fileId] = CachedStreamRequest(req, now)
    }

    activeDataSource = httpDataSource
    return try {
      val len = httpDataSource.open(buildAuthorizedDataSpec(dataSpec, resolved.url, resolved.headers))
      ensureNotHtmlResponse(fileId)
      len
    } catch (httpErr: HttpDataSource.InvalidResponseCodeException) {
      publicDriveStreamCache.remove(fileId)
      val usedOAuth = resolved.headers.containsKey("Authorization")
      runCatching { httpDataSource.close() }
      if (usedOAuth && httpErr.responseCode == 401) {
        val staleToken = resolved.headers["Authorization"]?.removePrefix("Bearer ")?.trim()
        val refreshedToken = runBlocking {
          googleDriveProvider.refreshAccessTokenAfterUnauthorized(GoogleDriveConfig.AUTO_ACCOUNT_ID, staleToken)
        }.getOrNull()
        if (!refreshedToken.isNullOrBlank()) {
          val retryHeaders = LinkedHashMap(resolved.headers).apply {
            put("Authorization", "Bearer $refreshedToken")
          }
          val retryResult = runCatching {
            val retryReq = CloudStreamRequest(resolved.url, retryHeaders)
            val len = httpDataSource.open(buildAuthorizedDataSpec(dataSpec, retryReq.url, retryReq.headers))
            ensureNotHtmlResponse(fileId)
            publicDriveStreamCache[fileId] = CachedStreamRequest(retryReq, System.currentTimeMillis())
            len
          }
          if (retryResult.isSuccess) return retryResult.getOrThrow()
          runCatching { httpDataSource.close() }
        }
      }
      if (usedOAuth && httpErr.responseCode in setOf(401, 403, 404)) {
        val apiDetailMsg = GoogleDriveStreamHelper.parseDriveApiErrorMessage(httpErr.responseCode, httpErr.responseBody)
        val isQuotaError = GoogleDriveStreamHelper.isDownloadQuotaExceeded(httpErr.responseCode, httpErr.responseBody)

        // Opt-in Level 2: if quota exceeded & user enabled Drive Quota Bypass, create a temp copy and stream it
        if (isQuotaError && googleDriveProvider.isQuotaBypassEnabled()) {
          val bypassReq = runBlocking {
            googleDriveProvider.resolveQuotaBypassStreamRequest(GoogleDriveConfig.AUTO_ACCOUNT_ID, fileId)
          }.getOrElse { err ->
            throw IOException(err.message ?: apiDetailMsg ?: "Không thể vượt giới hạn lượt tải Google Drive.", err)
          }
          publicDriveStreamCache[fileId] = CachedStreamRequest(bypassReq, System.currentTimeMillis())
          val len = httpDataSource.open(buildAuthorizedDataSpec(dataSpec, bypassReq.url, bypassReq.headers))
          ensureNotHtmlResponse(fileId)
          return len
        }

        // Fallback: retry public link directly when OAuth account cannot access this shared file
        val publicFallback = runBlocking {
          googleDriveProvider.resolvePublicDriveStream(fileId, originalUrl, preferOAuth = false)
        }.getOrElse { err ->
          throw IOException(apiDetailMsg ?: err.message ?: "Không thể phát file Google Drive công khai.", err)
        }
        publicDriveStreamCache[fileId] = CachedStreamRequest(publicFallback, System.currentTimeMillis())
        return try {
          val len = httpDataSource.open(buildAuthorizedDataSpec(dataSpec, publicFallback.url, publicFallback.headers))
          ensureNotHtmlResponse(fileId)
          len
        } catch (fallbackErr: HttpDataSource.InvalidResponseCodeException) {
          publicDriveStreamCache.remove(fileId)
          val fallbackDetail = GoogleDriveStreamHelper.parseDriveApiErrorMessage(
            fallbackErr.responseCode,
            fallbackErr.responseBody
          )
          throw IOException(apiDetailMsg ?: fallbackDetail ?: fallbackErr.message, fallbackErr)
        }
      } else {
        val detail = GoogleDriveStreamHelper.parseDriveApiErrorMessage(httpErr.responseCode, httpErr.responseBody)
        if (detail != null) {
          throw IOException(detail, httpErr)
        }
        throw httpErr
      }
    }
  }

  private fun ensureNotHtmlResponse(fileId: String) {
    val contentType = httpDataSource.responseHeaders.entries
      .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
      ?.value
      ?.firstOrNull()
    if (GoogleDriveStreamHelper.isHtmlContentType(contentType)) {
      publicDriveStreamCache.remove(fileId)
      runCatching { httpDataSource.close() }
      throw IOException(
        "Google Drive trả về trang HTML thay vì file nhạc (có thể do quá giới hạn tải công khai hoặc file riêng tư). Hãy Kết nối Google Drive trong Cài đặt."
      )
    }
  }

  private fun openGoogleDrive(dataSpec: DataSpec, uriString: String): Long {
    val (accountId, fileId) = GoogleDriveConfig.parseMediaUri(uriString)
      ?: throw IOException("URI Google Drive không hợp lệ: $uriString")

    val oauthResult = runBlocking {
      googleDriveProvider.resolveStreamRequest(accountId, fileId)
    }
    if (oauthResult.isFailure) {
      // Fallback gracefully to public HTML-aware Google Drive stream (e.g. Track pushed from Phone to TV before TV signs in Drive)
      val publicUrl = ShareLinkResolver.buildGoogleDriveDirectDownloadUrl(fileId)
      return openPublicGoogleDrive(dataSpec, fileId, publicUrl)
    }
    val streamRequest = oauthResult.getOrThrow()

    val initialSpec = buildAuthorizedDataSpec(dataSpec, streamRequest.url, streamRequest.headers)
    activeDataSource = httpDataSource

    return try {
      httpDataSource.open(initialSpec)
    } catch (httpErr: HttpDataSource.InvalidResponseCodeException) {
      runCatching { httpDataSource.close() }
      val publicUrl = ShareLinkResolver.buildGoogleDriveDirectDownloadUrl(fileId)

      if (httpErr.responseCode == 401) {
        val staleToken = streamRequest.headers["Authorization"]
          ?.removePrefix("Bearer ")
          ?.trim()

        val refreshedToken = runBlocking {
          googleDriveProvider.refreshAccessTokenAfterUnauthorized(accountId, staleToken)
        }.getOrNull()

        if (!refreshedToken.isNullOrBlank()) {
          val retryHeaders = LinkedHashMap(streamRequest.headers).apply {
            put("Authorization", "Bearer $refreshedToken")
          }
          val retrySpec = buildAuthorizedDataSpec(dataSpec, streamRequest.url, retryHeaders)
          val retryRes = runCatching { httpDataSource.open(retrySpec) }
          if (retryRes.isSuccess) return retryRes.getOrThrow()
          runCatching { httpDataSource.close() }
        }
        // If OAuth refresh failed or still unauthorized, fall back to public Google Drive direct stream
        return runCatching {
          openPublicGoogleDrive(dataSpec, fileId, publicUrl, preferOAuth = false)
        }.getOrElse {
          throw httpErr
        }
      }

      if (httpErr.responseCode in setOf(403, 404)) {
        val apiDetailMsg = GoogleDriveStreamHelper.parseDriveApiErrorMessage(httpErr.responseCode, httpErr.responseBody)
        val isQuotaError = GoogleDriveStreamHelper.isDownloadQuotaExceeded(httpErr.responseCode, httpErr.responseBody)

        // Opt-in Level 2: if quota exceeded & user enabled Drive Quota Bypass, create a temp copy and stream it
        if (isQuotaError && googleDriveProvider.isQuotaBypassEnabled()) {
          val bypassReq = runBlocking {
            googleDriveProvider.resolveQuotaBypassStreamRequest(accountId, fileId)
          }.getOrElse { err ->
            throw IOException(err.message ?: apiDetailMsg ?: "Không thể vượt giới hạn lượt tải Google Drive.", err)
          }
          return httpDataSource.open(buildAuthorizedDataSpec(dataSpec, bypassReq.url, bypassReq.headers))
        }

        // Shared Drive/public file returned 403/404 via API v3 -> fall back to public direct stream
        return runCatching {
          openPublicGoogleDrive(dataSpec, fileId, publicUrl, preferOAuth = false)
        }.getOrElse { fallbackErr ->
          val bestMsg = apiDetailMsg
            ?: fallbackErr.message?.takeIf { msg -> msg.any { it.code > 127 } }
          if (bestMsg != null) {
            throw IOException(bestMsg, fallbackErr)
          }
          throw httpErr
        }
      }

      val detail = GoogleDriveStreamHelper.parseDriveApiErrorMessage(httpErr.responseCode, httpErr.responseBody)
      if (detail != null) {
        throw IOException(detail, httpErr)
      }
      throw httpErr
    }
  }

  private fun openOneDriveShare(dataSpec: DataSpec, uriString: String): Long {
    val (token, itemId) = MultiHostUriCodec.parseOneDriveShareUri(uriString)
      ?: throw IOException("URI OneDrive không hợp lệ: $uriString")

    return openDynamicHttpWithRetry(dataSpec) { forceRefresh ->
      runBlocking {
        multiHostCloudProvider.resolveOneDriveStreamUrl(token, itemId, forceRefresh)
      }.getOrElse { err ->
        throw IOException(err.message ?: "Không lấy được link phát OneDrive", err)
      }
    }
  }

  private fun openMediaFire(dataSpec: DataSpec, uriString: String): Long {
    val quickKey = MultiHostUriCodec.parseMediaFireUri(uriString)
      ?: throw IOException("URI MediaFire không hợp lệ: $uriString")

    return openDynamicHttpWithRetry(dataSpec) { forceRefresh ->
      runBlocking {
        multiHostCloudProvider.resolveMediaFireDirectUrl(quickKey, forceRefresh)
      }.getOrElse { err ->
        throw IOException(err.message ?: "Không lấy được link phát MediaFire", err)
      }
    }
  }

  private fun openFshare(dataSpec: DataSpec, uriString: String): Long {
    val fileCode = MultiHostUriCodec.parseFshareUri(uriString)
      ?: throw IOException("URI Fshare không hợp lệ: $uriString")

    return openDynamicHttpWithRetry(dataSpec) { forceRefresh ->
      runBlocking {
        multiHostCloudProvider.resolveFshareVipStreamUrl(fileCode, forceRefresh)
      }.getOrElse { err ->
        throw IOException(err.message ?: "Không lấy được link phát Fshare VIP", err)
      }
    }
  }

  private fun openMega(dataSpec: DataSpec, uriString: String): Long {
    val parsed = MultiHostUriCodec.parseMegaUri(uriString)
      ?: throw IOException("URI MEGA không hợp lệ: $uriString")
    val keySpec = runCatching { MegaCrypto.unpackFileKeyFromBase64(parsed.fileKeyB64) }
      .getOrElse { err -> throw IOException("Khóa giải mã file MEGA không hợp lệ", err) }

    val bytesRemaining = openDynamicHttpWithRetry(dataSpec) { forceRefresh ->
      runBlocking {
        megaPublicProvider.resolveTempDownloadUrl(
          fileId = parsed.fileId,
          parentFolderId = parsed.parentFolderId,
          forceRefresh = forceRefresh
        )
      }.getOrElse { err ->
        throw IOException(err.message ?: "Không lấy được luồng tải từ MEGA", err)
      }
    }

    activeMegaSpec = keySpec
    megaByteOffset = dataSpec.position.coerceAtLeast(0L)
    return bytesRemaining
  }

  private fun openYouTube(dataSpec: DataSpec, uriString: String): Long {
    val videoId = YouTubeUriCodec.parseVideoId(uriString)
      ?: throw IOException("URI YouTube không hợp lệ: $uriString")
    val firstReq = runBlocking {
      youTubeProvider.resolveAudioStreamRequest(videoId, forceRefresh = false)
    }.getOrElse { err ->
      throw IOException(err.message ?: "Không lấy được luồng âm thanh YouTube.", err)
    }
    activeDataSource = httpDataSource
    return try {
      httpDataSource.open(buildAuthorizedDataSpec(dataSpec, firstReq.url, firstReq.headers))
    } catch (httpErr: HttpDataSource.InvalidResponseCodeException) {
      if (httpErr.responseCode !in setOf(401, 403, 404, 410)) {
        throw httpErr
      }
      runCatching { httpDataSource.close() }
      youTubeProvider.invalidateCache(videoId)
      val freshReq = runBlocking {
        youTubeProvider.resolveAudioStreamRequest(videoId, forceRefresh = true)
      }.getOrElse { err ->
        throw IOException(err.message ?: "Không làm mới được luồng âm thanh YouTube.", err)
      }
      httpDataSource.open(buildAuthorizedDataSpec(dataSpec, freshReq.url, freshReq.headers))
    }
  }

  private fun openDynamicHttpWithRetry(
    dataSpec: DataSpec,
    resolveUrl: (forceRefresh: Boolean) -> String
  ): Long {
    val firstUrl = resolveUrl(false)
    activeDataSource = httpDataSource
    return try {
      httpDataSource.open(buildAuthorizedDataSpec(dataSpec, firstUrl, emptyMap()))
    } catch (httpErr: HttpDataSource.InvalidResponseCodeException) {
      if (httpErr.responseCode !in setOf(401, 403, 404, 410)) {
        throw httpErr
      }
      runCatching { httpDataSource.close() }
      val freshUrl = resolveUrl(true)
      httpDataSource.open(buildAuthorizedDataSpec(dataSpec, freshUrl, emptyMap()))
    }
  }

  override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
    val source = activeDataSource ?: return -1
    val bytesRead = source.read(buffer, offset, length)
    val spec = activeMegaSpec
    if (bytesRead > 0 && spec != null) {
      MegaCrypto.decryptStreamSliceInPlace(
        buffer = buffer,
        offset = offset,
        length = bytesRead,
        streamByteOffset = megaByteOffset,
        spec = spec
      )
      megaByteOffset += bytesRead.toLong()
    }
    return bytesRead
  }

  override fun getUri(): Uri? = activeDataSource?.uri

  override fun getResponseHeaders(): Map<String, List<String>> =
    activeDataSource?.responseHeaders ?: emptyMap()

  override fun close() {
    try {
      activeDataSource?.close()
    } finally {
      activeDataSource = null
      activeMegaSpec = null
      megaByteOffset = 0L
    }
  }

  private fun buildAuthorizedDataSpec(
    original: DataSpec,
    targetUrl: String,
    authHeaders: Map<String, String>
  ): DataSpec {
    val mergedHeaders = LinkedHashMap<String, String>(original.httpRequestHeaders).apply {
      putAll(authHeaders)
    }
    return original.buildUpon()
      .setUri(Uri.parse(targetUrl))
      .setHttpRequestHeaders(mergedHeaders)
      .build()
  }

  private data class CachedStreamRequest(
    val request: CloudStreamRequest,
    val cachedAtMs: Long
  )

  companion object {
    private const val PUBLIC_CACHE_TTL_MS = 10L * 60L * 1000L
    private val publicDriveStreamCache = ConcurrentHashMap<String, CachedStreamRequest>()

    fun clearPublicDriveCache() {
      publicDriveStreamCache.clear()
    }
  }

  class Factory(
    private val context: Context,
    private val httpDataSourceFactory: HttpDataSource.Factory,
    private val googleDriveProvider: GoogleDriveProvider,
    private val multiHostCloudProvider: MultiHostCloudProvider,
    private val megaPublicProvider: MegaPublicProvider,
    private val youTubeProvider: YouTubeProvider
  ) : DataSource.Factory {
    private val defaultDataSourceFactory = DefaultDataSource.Factory(context, httpDataSourceFactory)

    override fun createDataSource(): DataSource = CloudAuthDataSource(
      defaultDataSource = defaultDataSourceFactory.createDataSource(),
      httpDataSource = httpDataSourceFactory.createDataSource(),
      googleDriveProvider = googleDriveProvider,
      multiHostCloudProvider = multiHostCloudProvider,
      megaPublicProvider = megaPublicProvider,
      youTubeProvider = youTubeProvider
    )
  }
}
