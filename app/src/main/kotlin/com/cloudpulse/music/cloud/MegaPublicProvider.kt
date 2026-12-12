package com.cloudpulse.music.cloud

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Public MEGA.nz provider using official MEGA JSON-RPC API (`https://g.api.mega.co.nz/cs`)
 * combined with [MegaCrypto] client-side AES-128-ECB/CBC/CTR decryption.
 *
 * - Supports single public file links (`mega.nz/file/{id}#{key}` and legacy `#!id!key`)
 * - Supports recursive multi-folder links (`mega.nz/folder/{id}#{key}` and legacy `#F!id!key`):
 *   every subfolder containing audio files automatically becomes its own [ScannedFolderAlbum].
 * - Resolves temporary stream URLs (`g`) with short in-memory caching for smooth HTTP Range 206 seeking.
 */
class MegaPublicProvider(
  private val okHttpClient: OkHttpClient
) {
  private val seq = AtomicInteger(1)
  private val tempUrlCache = ConcurrentHashMap<String, CachedTempUrl>()

  private data class CachedTempUrl(
    val url: String,
    val expiresAtEpochMs: Long
  )

  suspend fun resolveSingleFile(fileId: String, fileKeyB64: String): Result<CloudItem> =
    withContext(Dispatchers.IO) {
      runCatching {
        val spec = MegaCrypto.unpackFileKeyFromBase64(fileKeyB64)
        val payload = """[{"a":"g","p":"$fileId"}]"""
        val responseBody = postMegaRpc(payload, folderNodeId = null)
        val root = parseFirstResponseObject(responseBody)
        val sizeBytes = root["s"]?.jsonPrimitive?.longOrNull ?: 0L
        val attrB64 = root["at"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val fileName = parseMegaNodeName(attrB64, spec.aesKey16) ?: "MEGA_$fileId.mp3"
        CloudItem(
          remoteId = MultiHostUriCodec.buildMegaUri(fileId = fileId, fileKeyB64 = fileKeyB64),
          name = fileName,
          isFolder = false,
          mimeType = guessAudioMimeFromName(fileName),
          sizeBytes = sizeBytes
        )
      }
    }

  suspend fun scanPublicFolderAlbums(
    folderId: String,
    folderKeyB64: String
  ): Result<List<ScannedFolderAlbum>> = withContext(Dispatchers.IO) {
    runCatching {
      val payload = """[{"a":"f","c":1,"r":1}]"""
      val responseBody = postMegaRpc(payload, folderNodeId = folderId)
      parseFolderNodesResponse(
        rootFolderId = folderId,
        folderKeyB64 = folderKeyB64,
        responseJson = responseBody
      )
    }
  }

  suspend fun resolveTempDownloadUrl(
    fileId: String,
    parentFolderId: String? = null,
    forceRefresh: Boolean = false
  ): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val cacheKey = "${parentFolderId.orEmpty()}:$fileId"
      val now = System.currentTimeMillis()
      if (!forceRefresh) {
        tempUrlCache[cacheKey]?.let { cached ->
          if (cached.expiresAtEpochMs > now) return@runCatching cached.url
        }
      }

      val payload = if (parentFolderId.isNullOrBlank()) {
        """[{"a":"g","g":1,"p":"$fileId"}]"""
      } else {
        """[{"a":"g","g":1,"n":"$fileId"}]"""
      }
      val responseBody = postMegaRpc(payload, folderNodeId = parentFolderId)
      val obj = parseFirstResponseObject(responseBody)
      val downloadUrl = obj["g"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("http") }
        ?: throw IOException("MEGA không trả về liên kết tải nhạc (có thể file đã bị xóa hoặc vượt giới hạn băng thông).")

      tempUrlCache[cacheKey] = CachedTempUrl(
        url = downloadUrl,
        expiresAtEpochMs = now + TEMP_URL_TTL_MS
      )
      downloadUrl
    }
  }

  fun invalidateTempUrl(fileId: String, parentFolderId: String? = null) {
    tempUrlCache.remove("${parentFolderId.orEmpty()}:$fileId")
  }

  /**
   * Downloads and decrypts a small sidecar file (such as `.cue`, capped at [maxBytes])
   * from a public MEGA URI (`mega://<fileId>/<fileKeyB64>[/<folderId>]`).
   */
  suspend fun downloadSmallDecryptedFileBytes(
    megaUri: String,
    maxBytes: Int = 256 * 1024
  ): ByteArray? = withContext(Dispatchers.IO) {
    runCatching {
      val parsed = MultiHostUriCodec.parseMegaUri(megaUri) ?: return@runCatching null
      val keySpec = MegaCrypto.unpackFileKeyFromBase64(parsed.fileKeyB64)
      val directUrl = resolveTempDownloadUrl(
        fileId = parsed.fileId,
        parentFolderId = parsed.parentFolderId
      ).getOrNull() ?: return@runCatching null

      val req = Request.Builder()
        .url(directUrl)
        .header("User-Agent", USER_AGENT)
        .get()
        .build()
      okHttpClient.newCall(req).execute().use { res ->
        if (!res.isSuccessful) return@use null
        val stream = res.body?.byteStream() ?: return@use null
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
          val read = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
          if (read <= 0) break
          MegaCrypto.decryptStreamSliceInPlace(
            buffer = buf,
            offset = 0,
            length = read,
            streamByteOffset = total.toLong(),
            spec = keySpec
          )
          out.write(buf, 0, read)
          total += read
        }
        out.toByteArray().takeIf { it.isNotEmpty() }
      }
    }.getOrNull()
  }

  private fun postMegaRpc(jsonPayload: String, folderNodeId: String?): String {
    val urlBuilder = StringBuilder(MEGA_API_ENDPOINT)
      .append("?id=")
      .append(seq.getAndIncrement())
    if (!folderNodeId.isNullOrBlank()) {
      urlBuilder.append("&n=").append(folderNodeId)
    }
    val req = Request.Builder()
      .url(urlBuilder.toString())
      .header("User-Agent", USER_AGENT)
      .post(jsonPayload.toRequestBody(JSON_MEDIA_TYPE))
      .build()

    okHttpClient.newCall(req).execute().use { res ->
      val body = res.body?.string().orEmpty()
      if (res.code == 509) {
        throw IOException("MEGA báo vượt giới hạn băng thông miễn phí (HTTP 509). Hãy thử lại sau hoặc tải offline dần.")
      }
      if (!res.isSuccessful) {
        throw IOException("MEGA API trả về lỗi HTTP ${res.code}")
      }
      return body
    }
  }

  companion object {
    private const val MEGA_API_ENDPOINT = "https://g.api.mega.co.nz/cs"
    private const val USER_AGENT = "Music-C/1.2 (Android)"
    private const val TEMP_URL_TTL_MS = 10 * 60 * 1000L
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val json = Json { ignoreUnknownKeys = true }

    private data class DecryptedMegaFolder(
      val handle: String,
      val parentHandle: String?,
      val name: String
    )

    private data class DecryptedMegaFile(
      val handle: String,
      val parentHandle: String,
      val name: String,
      val sizeBytes: Long,
      val fileKeyB64: String
    )

    internal fun parseFirstResponseObject(responseJson: String): JsonObject {
      val trimmed = responseJson.trim()
      // Sometimes MEGA returns a bare negative error integer like "-9"
      trimmed.toIntOrNull()?.let { code ->
        if (code < 0) throw IOException(describeMegaError(code))
      }
      val arr = runCatching { json.parseToJsonElement(trimmed).jsonArray }
        .getOrElse { throw IOException("Phản hồi MEGA không hợp lệ.") }
      val first = arr.firstOrNull() ?: throw IOException("Phản hồi MEGA rỗng.")
      if (first is JsonPrimitive) {
        val errCode = first.intOrNull
        if (errCode != null && errCode < 0) {
          throw IOException(describeMegaError(errCode))
        }
      }
      return first.jsonObject
    }

    internal fun parseMegaNodeName(attrB64: String, aesKey16: ByteArray): String? {
      if (attrB64.isBlank()) return null
      val attrJsonStr = MegaCrypto.decryptAttributeJson(attrB64, aesKey16) ?: return null
      return runCatching {
        json.parseToJsonElement(attrJsonStr).jsonObject["n"]?.jsonPrimitive?.contentOrNull?.trim()
      }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    /**
     * Pure-Kotlin parser turning MEGA's `{"a":"f","c":1,"r":1}` JSON tree into
     * one [ScannedFolderAlbum] per subfolder that contains supported audio files.
     */
    internal fun parseFolderNodesResponse(
      rootFolderId: String,
      folderKeyB64: String,
      responseJson: String
    ): List<ScannedFolderAlbum> {
      val folderKeyBytes = MegaCrypto.base64UrlDecode(folderKeyB64)
      require(folderKeyBytes.size >= 16) { "Khóa thư mục MEGA không hợp lệ (cần ít nhất 16 byte)." }
      val folderKey16 = folderKeyBytes.copyOfRange(0, 16)

      val firstObj = parseFirstResponseObject(responseJson)
      val nodes: JsonArray = firstObj["f"]?.jsonArray
        ?: throw IOException("Thư mục MEGA trống hoặc không có quyền truy cập công khai.")

      val folders = LinkedHashMap<String, DecryptedMegaFolder>()
      val files = mutableListOf<DecryptedMegaFile>()

      for (element in nodes) {
        val node = element.jsonObject
        val handle = node["h"]?.jsonPrimitive?.contentOrNull ?: continue
        val parent = node["p"]?.jsonPrimitive?.contentOrNull
        val type = node["t"]?.jsonPrimitive?.intOrNull ?: continue
        val attrB64 = node["a"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val keyField = node["k"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val sizeBytes = node["s"]?.jsonPrimitive?.longOrNull ?: 0L

        val encKeyB64 = extractEncryptedNodeKey(keyField) ?: continue
        val encKeyBytes = runCatching { MegaCrypto.base64UrlDecode(encKeyB64) }.getOrNull() ?: continue
        if (encKeyBytes.size < 16) continue

        val decryptedKey = runCatching {
          MegaCrypto.decryptNodeKeyEcb(encKeyBytes, folderKey16)
        }.getOrNull() ?: continue

        when (type) {
          1 -> {
            val folderAes16 = decryptedKey.copyOfRange(0, 16)
            val name = parseMegaNodeName(attrB64, folderAes16) ?: "Thư mục MEGA"
            folders[handle] = DecryptedMegaFolder(
              handle = handle,
              parentHandle = parent,
              name = name
            )
          }
          0 -> {
            if (decryptedKey.size < 32) continue
            val spec = runCatching { MegaCrypto.unpackFileKey(decryptedKey) }.getOrNull() ?: continue
            val name = parseMegaNodeName(attrB64, spec.aesKey16) ?: continue
            if (!GoogleDriveConfig.isSupportedDriveItem(name, null) && !GoogleDriveConfig.isCueFileName(name)) continue
            files += DecryptedMegaFile(
              handle = handle,
              parentHandle = parent.orEmpty(),
              name = name,
              sizeBytes = sizeBytes,
              fileKeyB64 = MegaCrypto.base64UrlEncode(decryptedKey.copyOfRange(0, 32))
            )
          }
        }
      }

      if (files.isEmpty()) return emptyList()

      fun buildFolderPath(folderHandle: String): String {
        val segments = ArrayDeque<String>()
        var cursor: String? = folderHandle
        var guard = 0
        while (cursor != null && guard < 12) {
          val folder = folders[cursor] ?: break
          segments.addFirst(folder.name)
          cursor = folder.parentHandle
          guard++
        }
        return if (segments.isEmpty()) "MEGA" else "MEGA / ${segments.joinToString(" / ")}"
      }

      val groupedByParent = files.groupBy { it.parentHandle }
      return groupedByParent.entries.mapNotNull { (parentHandle, folderFiles) ->
        val audioFiles = folderFiles.filterNot { GoogleDriveConfig.isCueFileName(it.name) }
        val cueFiles = folderFiles.filter { GoogleDriveConfig.isCueFileName(it.name) }
        if (audioFiles.isEmpty()) return@mapNotNull null
        val folderName = folders[parentHandle]?.name
          ?: folders.values.firstOrNull()?.name
          ?: "Thư mục MEGA"
        val folderPath = buildFolderPath(parentHandle)
        val sortedItems = audioFiles
          .sortedBy { it.name.lowercase() }
          .map { file ->
            CloudItem(
              remoteId = MultiHostUriCodec.buildMegaUri(
                fileId = file.handle,
                fileKeyB64 = file.fileKeyB64,
                parentFolderId = rootFolderId
              ),
              name = file.name,
              isFolder = false,
              mimeType = guessAudioMimeFromName(file.name),
              sizeBytes = file.sizeBytes,
              path = "$folderPath / ${file.name}"
            )
          }
        val sortedCues = cueFiles
          .sortedBy { it.name.lowercase() }
          .map { file ->
            CloudItem(
              remoteId = MultiHostUriCodec.buildMegaUri(
                fileId = file.handle,
                fileKeyB64 = file.fileKeyB64,
                parentFolderId = rootFolderId
              ),
              name = file.name,
              isFolder = false,
              mimeType = "application/x-cue",
              sizeBytes = file.sizeBytes,
              path = "$folderPath / ${file.name}"
            )
          }
        ScannedFolderAlbum(
          folderId = "mega:$rootFolderId:${parentHandle.ifBlank { rootFolderId }}",
          folderName = folderName,
          folderPath = folderPath,
          audioItems = sortedItems,
          cueItems = sortedCues
        )
      }.sortedBy { it.folderPath.lowercase() }
    }

    private fun extractEncryptedNodeKey(keyField: String): String? {
      if (keyField.isBlank()) return null
      // Format is usually "<ownerHandle>:<base64urlKey>" (occasionally multiple separated by '/')
      val entries = keyField.split('/')
      for (entry in entries) {
        val colon = entry.indexOf(':')
        if (colon >= 0 && colon < entry.lastIndex) {
          val candidate = entry.substring(colon + 1).trim()
          if (candidate.isNotBlank()) return candidate
        }
      }
      return null
    }

    internal fun describeMegaError(code: Int): String = when (code) {
      -3 -> "MEGA đang bận tạm thời (EAGAIN). Vui lòng thử lại sau vài giây."
      -4 -> "Gửi quá nhiều yêu cầu tới MEGA (ERATELIMIT). Hãy chờ một lát."
      -6 -> "Quá nhiều lượt truy cập tới link MEGA này."
      -9 -> "File hoặc thư mục MEGA không tồn tại (ENOENT)."
      -11 -> "Không có quyền truy cập file/thư mục MEGA (EACCESS)."
      -16 -> "Liên kết MEGA đã bị khóa hoặc gỡ bỏ."
      -18 -> "MEGA tạm hết dung lượng phiên tải."
      else -> "MEGA trả về mã lỗi $code."
    }

    internal fun guessAudioMimeFromName(name: String): String? = when (name.substringAfterLast('.', "").lowercase()) {
      "mp3" -> "audio/mpeg"
      "flac" -> "audio/flac"
      "ape" -> "audio/x-ape"
      "m4a", "alac" -> "audio/mp4"
      "aac" -> "audio/aac"
      "ogg", "oga" -> "audio/ogg"
      "opus" -> "audio/opus"
      "wav" -> "audio/wav"
      "aiff", "aif" -> "audio/aiff"
      "wma" -> "audio/x-ms-wma"
      else -> null
    }
  }
}
