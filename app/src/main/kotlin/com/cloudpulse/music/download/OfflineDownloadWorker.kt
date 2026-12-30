package com.cloudpulse.music.download

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.cloudpulse.music.CloudPulseApplication
import com.cloudpulse.music.cloud.MegaCrypto
import com.cloudpulse.music.cloud.MegaFileKeySpec
import com.cloudpulse.music.cloud.MegaPublicProvider
import com.cloudpulse.music.cloud.MultiHostCloudProvider
import com.cloudpulse.music.cloud.MultiHostUriCodec
import com.cloudpulse.music.cloud.YouTubeProvider
import com.cloudpulse.music.cloud.YouTubeUriCodec
import com.cloudpulse.music.data.artwork.ArtworkExtractor
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.lyrics.LyricsMatcher
import com.cloudpulse.music.domain.model.CloudProviderType
import com.cloudpulse.music.domain.model.DownloadState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * WorkManager [CoroutineWorker] that downloads a cloud/direct track into
 * `filesDir/offline/{trackId}.{ext}`, updates Room DB `download_state` and `local_file_path`,
 * and automatically refreshes Google Drive OAuth tokens on HTTP 401.
 */
class OfflineDownloadWorker(
  appContext: Context,
  workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

  override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
    val trackId = inputData.getString(KEY_TRACK_ID)?.takeIf { it.isNotBlank() }
      ?: return@withContext Result.failure()

    val app = applicationContext as? CloudPulseApplication
      ?: return@withContext Result.failure()
    val container = app.appContainer
    val trackDao = container.database.trackDao()
    val okHttpClient = container.okHttpClient
    val googleDriveProvider = container.googleDriveProvider
    val multiHostCloudProvider = container.multiHostCloudProvider
    val megaPublicProvider = container.megaPublicProvider
    val youTubeProvider = container.youTubeProvider

    val track = trackDao.getById(trackId) ?: return@withContext Result.failure()
    if (track.provider == CloudProviderType.LOCAL.dbValue) {
      return@withContext Result.success()
    }

    // Already downloaded and file still exists on disk
    val existingPath = track.localFilePath
    if (
      track.downloadState == DownloadState.DOWNLOADED.name &&
      !existingPath.isNullOrBlank() &&
      File(existingPath).exists() &&
      File(existingPath).length() > 0L
    ) {
      return@withContext Result.success()
    }

    // Shared-disc CUE check: if a sibling track already finished downloading the full-disc file, reuse it!
    if (track.isCueTrack) {
      val siblingFile = trackDao.getActiveByProviderAndRemoteFileId(track.provider, track.remoteFileId)
        .firstNotNullOfOrNull { s ->
          s.localFilePath?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() && it.length() > 0L }
        }
      if (siblingFile != null) {
        trackDao.markDownloadedByRemoteFile(
          provider = track.provider,
          remoteFileId = track.remoteFileId,
          localFilePath = siblingFile.absolutePath,
          fileSizeBytes = siblingFile.length()
        )
        return@withContext Result.success()
      }
    }

    val storageKey = OfflineDownloadManager.computeOfflineStorageKey(track)
    val offlineDir = OfflineDownloadManager.offlineDirectory(applicationContext).apply { mkdirs() }
    if (track.isCueTrack) {
      trackDao.updateDownloadStateByRemoteFile(track.provider, track.remoteFileId, DownloadState.DOWNLOADING.name)
    } else {
      trackDao.updateDownloadState(track.id, DownloadState.DOWNLOADING.name)
    }

    var tempFile: File? = null
    try {
      val resolvedDownload = executeAuthorizedRequest(
        track = track,
        okHttpClient = okHttpClient,
        googleDriveProvider = googleDriveProvider,
        multiHostCloudProvider = multiHostCloudProvider,
        megaPublicProvider = megaPublicProvider,
        youTubeProvider = youTubeProvider
      )
      val megaSpec = resolvedDownload.megaKeySpec
      resolvedDownload.response.use { res ->
        if (!res.isSuccessful) {
          throw IOException("Máy chủ trả về lỗi HTTP ${res.code}")
        }

        val contentType = res.header("Content-Type")
        if (contentType != null && contentType.startsWith("text/html", ignoreCase = true)) {
          throw IOException("Liên kết trả về trang HTML thay vì file âm thanh (kiểm tra quyền chia sẻ).")
        }

        val body = res.body ?: throw IOException("Phản hồi tải về rỗng.")
        val extension = resolveAudioExtension(
          mimeType = track.mimeType ?: contentType,
          url = res.request.url.toString(),
          fallbackTitle = track.title
        )

        // Clean any older cached files for this storageKey
        offlineDir.listFiles { file -> file.name.startsWith("$storageKey.") }?.forEach { it.delete() }

        val targetFile = File(offlineDir, "$storageKey.$extension")
        val partFile = File(offlineDir, "$storageKey.$extension.part")
        tempFile = partFile

        body.byteStream().use { input ->
          FileOutputStream(partFile).use { output ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var downloadedOffset = 0L
            while (true) {
              if (isStopped) {
                throw IOException("Tác vụ tải offline đã bị hủy.")
              }
              val read = input.read(buffer)
              if (read == -1) break
              if (megaSpec != null) {
                MegaCrypto.decryptStreamSliceInPlace(
                  buffer = buffer,
                  offset = 0,
                  length = read,
                  streamByteOffset = downloadedOffset,
                  spec = megaSpec
                )
              }
              output.write(buffer, 0, read)
              downloadedOffset += read.toLong()
            }
            output.flush()
          }
        }

        if (partFile.length() <= 0L) {
          throw IOException("File tải xuống rỗng (0 byte).")
        }

        if (targetFile.exists()) targetFile.delete()
        if (!partFile.renameTo(targetFile)) {
          partFile.copyTo(targetFile, overwrite = true)
          partFile.delete()
        }
        tempFile = null

        if (track.isCueTrack) {
          trackDao.markDownloadedByRemoteFile(
            provider = track.provider,
            remoteFileId = track.remoteFileId,
            localFilePath = targetFile.absolutePath,
            fileSizeBytes = targetFile.length()
          )
        } else {
          trackDao.markDownloaded(
            trackId = track.id,
            localFilePath = targetFile.absolutePath,
            fileSizeBytes = targetFile.length()
          )
        }

        // Extract embedded album cover art (& real ID3 title/artist for non-CUE single tracks)
        val extracted = ArtworkExtractor.extractFromLocalSource(
          context = applicationContext,
          trackId = storageKey,
          sourcePathOrUri = targetFile.absolutePath
        )
        if (extracted != null) {
          if (!extracted.artworkUri.isNullOrBlank()) {
            if (track.isCueTrack) {
              trackDao.getActiveByProviderAndRemoteFileId(track.provider, track.remoteFileId).forEach { sibling ->
                if (sibling.artworkUrl.isNullOrBlank()) {
                  trackDao.updateArtworkUrl(sibling.id, extracted.artworkUri)
                }
              }
            } else {
              trackDao.updateArtworkUrl(track.id, extracted.artworkUri)
            }
          }
          if (
            !track.isCueTrack &&
            LyricsMatcher.isGenericTrackTitle(track.title) &&
            !extracted.title.isNullOrBlank() &&
            !LyricsMatcher.isGenericTrackTitle(extracted.title)
          ) {
            trackDao.updateTitleAndArtist(
              trackId = track.id,
              title = extracted.title,
              artist = extracted.artist ?: track.artist
            )
          }
        }
        Result.success()
      }
    } catch (e: Exception) {
      tempFile?.delete()
      val nextState = when {
        isStopped -> DownloadState.NOT_DOWNLOADED.name
        runAttemptCount < MAX_RETRIES && e is IOException -> DownloadState.QUEUED.name
        else -> DownloadState.FAILED.name
      }
      if (track.isCueTrack) {
        trackDao.updateDownloadStateByRemoteFile(track.provider, track.remoteFileId, nextState)
      } else {
        trackDao.updateDownloadState(track.id, nextState)
      }
      if (!isStopped && runAttemptCount < MAX_RETRIES && e is IOException) {
        Result.retry()
      } else {
        Result.failure()
      }
    }
  }

  private data class ResolvedDownloadResponse(
    val response: Response,
    val megaKeySpec: MegaFileKeySpec? = null
  )

  private suspend fun executeAuthorizedRequest(
    track: TrackEntity,
    okHttpClient: okhttp3.OkHttpClient,
    googleDriveProvider: com.cloudpulse.music.cloud.GoogleDriveProvider,
    multiHostCloudProvider: MultiHostCloudProvider,
    megaPublicProvider: MegaPublicProvider,
    youTubeProvider: YouTubeProvider
  ): ResolvedDownloadResponse {
    val accountId = track.cloudAccountId
    val isAuthGoogleDrive =
      track.provider == CloudProviderType.GOOGLE_DRIVE.dbValue &&
        !track.remoteFileId.startsWith("http://", ignoreCase = true) &&
        !track.remoteFileId.startsWith("https://", ignoreCase = true)

    if (isAuthGoogleDrive) {
      val effectiveAccountId = accountId?.takeIf { it.isNotBlank() }
        ?: com.cloudpulse.music.cloud.GoogleDriveConfig.AUTO_ACCOUNT_ID
      val streamReq = googleDriveProvider.resolveStreamRequest(effectiveAccountId, track.remoteFileId).getOrThrow()

      fun buildDriveRequest(headers: Map<String, String>): Request =
        Request.Builder()
          .url(streamReq.url)
          .header("User-Agent", USER_AGENT)
          .apply { headers.forEach { (k, v) -> header(k, v) } }
          .get()
          .build()

      val firstResponse = okHttpClient.newCall(buildDriveRequest(streamReq.headers)).execute()
      if (firstResponse.code != 401) {
        return ResolvedDownloadResponse(firstResponse)
      }

      firstResponse.close()
      val staleToken = streamReq.headers["Authorization"]?.removePrefix("Bearer ")?.trim()
      val freshToken = googleDriveProvider
        .refreshAccessTokenAfterUnauthorized(effectiveAccountId, staleToken)
        .getOrThrow()

      val retryHeaders = LinkedHashMap(streamReq.headers).apply {
        put("Authorization", "Bearer $freshToken")
      }
      return ResolvedDownloadResponse(okHttpClient.newCall(buildDriveRequest(retryHeaders)).execute())
    }

    val remote = track.remoteFileId
    if (YouTubeUriCodec.isYouTubeUri(remote)) {
      val videoId = YouTubeUriCodec.parseVideoId(remote)
        ?: throw IOException("URI YouTube không hợp lệ.")
      val streamReq = youTubeProvider.resolveAudioStreamRequest(videoId, forceRefresh = true).getOrThrow()
      val req = Request.Builder()
        .url(streamReq.url)
        .header("User-Agent", USER_AGENT)
        .apply { streamReq.headers.forEach { (k, v) -> header(k, v) } }
        .get()
        .build()
      return ResolvedDownloadResponse(okHttpClient.newCall(req).execute())
    }

    MultiHostUriCodec.parseMegaUri(remote)?.let { parsedMega ->
      val keySpec = MegaCrypto.unpackFileKeyFromBase64(parsedMega.fileKeyB64)
      val directUrl = megaPublicProvider.resolveTempDownloadUrl(
        fileId = parsedMega.fileId,
        parentFolderId = parsedMega.parentFolderId,
        forceRefresh = true
      ).getOrThrow()
      val req = Request.Builder().url(directUrl).header("User-Agent", USER_AGENT).get().build()
      return ResolvedDownloadResponse(okHttpClient.newCall(req).execute(), megaKeySpec = keySpec)
    }

    val resolvedUrl = when {
      remote.startsWith("${MultiHostUriCodec.SCHEME_ONEDRIVE_SHARE}://", ignoreCase = true) -> {
        val (token, itemId) = MultiHostUriCodec.parseOneDriveShareUri(remote)
          ?: throw IOException("URI OneDrive không hợp lệ.")
        multiHostCloudProvider.resolveOneDriveStreamUrl(token, itemId, forceRefresh = true).getOrThrow()
      }
      remote.startsWith("${MultiHostUriCodec.SCHEME_MEDIAFIRE}://", ignoreCase = true) -> {
        val quickKey = MultiHostUriCodec.parseMediaFireUri(remote)
          ?: throw IOException("URI MediaFire không hợp lệ.")
        multiHostCloudProvider.resolveMediaFireDirectUrl(quickKey, forceRefresh = true).getOrThrow()
      }
      remote.startsWith("${MultiHostUriCodec.SCHEME_FSHARE}://", ignoreCase = true) -> {
        val code = MultiHostUriCodec.parseFshareUri(remote)
          ?: throw IOException("URI Fshare không hợp lệ.")
        multiHostCloudProvider.resolveFshareVipStreamUrl(code, forceRefresh = true).getOrThrow()
      }
      else -> remote
    }

    val request = Request.Builder()
      .url(resolvedUrl)
      .header("User-Agent", USER_AGENT)
      .get()
      .build()
    return ResolvedDownloadResponse(okHttpClient.newCall(request).execute())
  }

  companion object {
    const val KEY_TRACK_ID = "track_id"
    private const val MAX_RETRIES = 2
    private const val USER_AGENT = "CloudPulseMusic/0.3 (Android)"
    private const val DEFAULT_BUFFER_SIZE = 16 * 1024

    internal fun resolveAudioExtension(
      mimeType: String?,
      url: String,
      fallbackTitle: String
    ): String {
      val cleanMime = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
      when (cleanMime) {
        "audio/flac", "audio/x-flac" -> return "flac"
        "audio/mp4", "audio/m4a", "audio/x-m4a" -> return "m4a"
        "audio/ogg", "application/ogg" -> return "ogg"
        "audio/webm", "video/webm" -> return "webm"
        "audio/opus" -> return "opus"
        "audio/wav", "audio/x-wav", "audio/wave" -> return "wav"
        "audio/aac", "audio/aacp" -> return "aac"
        "audio/mpeg", "audio/mp3" -> return "mp3"
        "audio/x-ape", "audio/ape" -> return "ape"
      }

      val supported = setOf("mp3", "flac", "m4a", "ogg", "webm", "wav", "opus", "aac", "ape")
      val urlPath = url.substringBefore('?').substringBefore('#')
      val urlExt = urlPath.substringAfterLast('.', "").lowercase()
      if (urlExt in supported) return urlExt

      val titleExt = fallbackTitle.substringAfterLast('.', "").lowercase()
      if (titleExt in supported) return titleExt

      return "mp3"
    }
  }
}
