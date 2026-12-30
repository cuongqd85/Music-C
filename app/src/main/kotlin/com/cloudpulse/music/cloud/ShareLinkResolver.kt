package com.cloudpulse.music.cloud

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

enum class ShareLinkSource(val defaultArtist: String, val defaultAlbum: String) {
  GOOGLE_DRIVE_SHARE("Google Drive (Chia sẻ)", "Google Drive Share"),
  GOOGLE_DRIVE_FOLDER("Google Drive (Thư mục)", "Google Drive Folder"),
  ONEDRIVE_SHARE("OneDrive (Chia sẻ)", "OneDrive Share"),
  ONEDRIVE_FOLDER("OneDrive (Thư mục)", "OneDrive Folder"),
  DROPBOX_SHARE("Dropbox (Chia sẻ)", "Dropbox Share"),
  DROPBOX_FOLDER("Dropbox (Thư mục)", "Dropbox Folder"),
  MEDIAFIRE_FILE("MediaFire", "MediaFire"),
  MEDIAFIRE_FOLDER("MediaFire (Thư mục)", "MediaFire Folder"),
  MEGA_FILE("MEGA", "MEGA"),
  MEGA_FOLDER("MEGA (Thư mục)", "MEGA Folder"),
  FSHARE_FILE("Fshare", "Fshare"),
  FSHARE_FOLDER("Fshare (Thư mục)", "Fshare Folder"),
  YOUTUBE_VIDEO("YouTube", "YouTube"),
  YOUTUBE_PLAYLIST("YouTube (Playlist)", "YouTube Playlist"),
  DIRECT_URL("Link trực tiếp", "Direct Stream")
}

data class ResolvedShareLink(
  val originalUrl: String,
  val streamUrl: String,
  val source: ShareLinkSource,
  val remoteFileId: String? = null,
  val extraKey: String? = null,
  val suggestedTitle: String? = null
) {
  val isFolder: Boolean
    get() = source in setOf(
      ShareLinkSource.GOOGLE_DRIVE_FOLDER,
      ShareLinkSource.ONEDRIVE_FOLDER,
      ShareLinkSource.DROPBOX_FOLDER,
      ShareLinkSource.MEDIAFIRE_FOLDER,
      ShareLinkSource.MEGA_FOLDER,
      ShareLinkSource.FSHARE_FOLDER,
      ShareLinkSource.YOUTUBE_PLAYLIST
    )
}

data class PublicDriveFolderScan(
  val folderId: String,
  val folderName: String,
  val audioFiles: List<CloudItem>,
  val subFolders: List<CloudItem>,
  val cueFiles: List<CloudItem> = emptyList()
)

/**
 * Pure-Kotlin smart share link resolver supporting:
 * - Google Drive (file & recursive folder links)
 * - OneDrive (`1drv.ms`, `onedrive.live.com`, `*.sharepoint.com` — file & recursive folder)
 * - Dropbox (file `raw=1` preserving `rlkey`/`st`, and folder detection)
 * - MediaFire (file `/file/{quickKey}` & recursive folder `/folder/{folderKey}`)
 * - MEGA (`mega.nz/file/{id}#{key}`, `mega.nz/folder/{id}#{key}`, legacy `#!id!key` / `#F!id!key`)
 * - Fshare (`fshare.vn/file/{code}` & recursive folder `fshare.vn/folder/{code}`)
 * - Direct HTTP(S) audio URLs
 */
object ShareLinkResolver {
  private val DRIVE_FILE_D_REGEX = Regex("""/file(?:/u/\d+)?/d/([a-zA-Z0-9_-]{10,})""")
  private val DRIVE_FOLDER_REGEX = Regex("""/drive(?:/u/\d+|/mobile)?/folders/([a-zA-Z0-9_-]{10,})""")
  private val DRIVE_ID_REGEX = Regex("""^[a-zA-Z0-9_-]{10,}$""")

  private val MEDIAFIRE_FILE_REGEX = Regex("""/(?:file|file_premium|download)/([a-zA-Z0-9]{8,24})(?:/([^/?#]+))?""", RegexOption.IGNORE_CASE)
  private val MEDIAFIRE_FOLDER_REGEX = Regex("""/folder/([a-zA-Z0-9,_-]{8,32})""", RegexOption.IGNORE_CASE)

  private val MEGA_NEW_FILE_REGEX = Regex("""^/file/([a-zA-Z0-9_-]{6,16})$""")
  private val MEGA_NEW_FOLDER_REGEX = Regex("""^/folder/([a-zA-Z0-9_-]{6,16})$""")

  private val FSHARE_FILE_REGEX = Regex("""/file/([A-Za-z0-9]{8,20})""", RegexOption.IGNORE_CASE)
  private val FSHARE_FOLDER_REGEX = Regex("""/folder/([A-Za-z0-9]{8,20})""", RegexOption.IGNORE_CASE)

  private val YOUTUBE_VIDEO_ID_REGEX = Regex("""^[A-Za-z0-9_-]{11}$""")
  private val YOUTUBE_PATH_VIDEO_REGEX = Regex("""^/(?:shorts|live|embed|v)/([A-Za-z0-9_-]{11})(?:[/?#]|$)""")
  private val URL_IN_TEXT_REGEX = Regex("""https?://[^\s<>"'\]\)]+""", RegexOption.IGNORE_CASE)

  private val AUDIO_EXTENSIONS = setOf("mp3", "flac", "m4a", "ogg", "wav", "opus", "aac", "alac", "aiff", "aif", "ape", "mka", "weba", "amr", "wma")

  private val HTML_TITLE_REGEX = Regex("""<title>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
  private val FLIP_ENTRY_REGEX = Regex(
    """<div[^>]*class="[^"]*flip-entry[^"]*"[^>]*id="entry-([a-zA-Z0-9_-]{10,})"[^>]*>(.*?)</div>\s*</div>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
  )
  private val FLIP_ENTRY_TITLE_REGEX = Regex(
    """class="[^"]*flip-entry-title[^"]*"[^>]*>(.*?)<""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
  )
  private val FLIP_ANCHOR_REGEX = Regex(
    """<a[^>]*href="([^"]+)"[^>]*>.*?class="[^"]*flip-entry-title[^"]*"[^>]*>(.*?)<""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
  )

  fun resolve(rawUrl: String): Result<ResolvedShareLink> = runCatching {
    val cleanUrl = rawUrl.trim()
    require(cleanUrl.startsWith("http://", ignoreCase = true) || cleanUrl.startsWith("https://", ignoreCase = true)) {
      "Đường dẫn phải bắt đầu bằng http:// hoặc https://"
    }

    val uri = URI(cleanUrl)
    val host = uri.host?.lowercase().orEmpty()
    require(host.isNotBlank()) { "Đường dẫn không có tên miền hợp lệ" }

    when {
      isGoogleDriveHost(host) -> resolveGoogleDrive(cleanUrl, uri)
      isOneDriveHost(host) -> resolveOneDrive(cleanUrl, uri, host)
      isDropboxHost(host) -> resolveDropbox(cleanUrl, uri, host)
      isMediaFireHost(host) -> resolveMediaFire(cleanUrl, uri)
      isMegaHost(host) -> resolveMega(cleanUrl, uri)
      isFshareHost(host) -> resolveFshare(cleanUrl, uri)
      isYouTubeHost(host) -> resolveYouTube(cleanUrl, uri, host)
      else -> ResolvedShareLink(
        originalUrl = cleanUrl,
        streamUrl = cleanUrl,
        source = ShareLinkSource.DIRECT_URL,
        suggestedTitle = extractTitleFromPath(uri.rawPath)
      )
    }
  }

  fun buildGoogleDriveDirectDownloadUrl(fileId: String): String =
    "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t"

  fun buildGoogleDriveEmbeddedFolderUrl(folderId: String): String =
    "https://drive.google.com/embeddedfolderview?id=$folderId#list"

  /**
   * Parses HTML from `https://drive.google.com/embeddedfolderview?id={folderId}#list`
   * into discovered audio files and subfolders (pure Kotlin, JVM unit-testable).
   */
  fun parseEmbeddedFolderHtml(folderId: String, html: String): PublicDriveFolderScan {
    val rawTitle = HTML_TITLE_REGEX.find(html)?.groupValues?.getOrNull(1)?.let(::unescapeHtml)?.trim()
    val folderName = rawTitle
      ?.removeSuffix(" - Google Drive")
      ?.trim()
      ?.takeIf { it.isNotBlank() && !it.equals("Google Drive", ignoreCase = true) }
      ?: "Thư mục Google Drive"

    val audioFiles = LinkedHashMap<String, CloudItem>()
    val subFolders = LinkedHashMap<String, CloudItem>()
    val cueFiles = LinkedHashMap<String, CloudItem>()

    FLIP_ANCHOR_REGEX.findAll(html).forEach { match ->
      val href = unescapeHtml(match.groupValues[1])
      val rawName = unescapeHtml(match.groupValues[2]).trim()
      if (rawName.isBlank()) return@forEach

      val folderMatch = DRIVE_FOLDER_REGEX.find(href)?.groupValues?.getOrNull(1)
        ?: extractFolderIdFromQueryHref(href)
      if (!folderMatch.isNullOrBlank() && folderMatch != folderId) {
        subFolders.putIfAbsent(
          folderMatch,
          CloudItem(remoteId = folderMatch, name = rawName, isFolder = true, mimeType = GoogleDriveConfig.FOLDER_MIME_TYPE)
        )
        return@forEach
      }

      val fileMatch = DRIVE_FILE_D_REGEX.find(href)?.groupValues?.getOrNull(1)
        ?: extractFileIdFromQueryHref(href)
      if (!fileMatch.isNullOrBlank()) {
        if (GoogleDriveConfig.isCueFileName(rawName)) {
          cueFiles.putIfAbsent(
            fileMatch,
            CloudItem(remoteId = fileMatch, name = rawName, isFolder = false, mimeType = "application/x-cue")
          )
        } else if (GoogleDriveConfig.isSupportedDriveItem(rawName, null)) {
          audioFiles.putIfAbsent(
            fileMatch,
            CloudItem(remoteId = fileMatch, name = rawName, isFolder = false)
          )
        }
      }
    }

    if (audioFiles.isEmpty() && subFolders.isEmpty()) {
      FLIP_ENTRY_REGEX.findAll(html).forEach { match ->
        val entryId = match.groupValues[1]
        val inner = match.groupValues[2]
        val rawName = FLIP_ENTRY_TITLE_REGEX.find(inner)?.groupValues?.getOrNull(1)?.let(::unescapeHtml)?.trim()
          ?: return@forEach
        val looksLikeFolder = inner.contains("/folders/", ignoreCase = true) ||
          inner.contains("folderview", ignoreCase = true)
        if (looksLikeFolder) {
          if (entryId != folderId) {
            subFolders.putIfAbsent(
              entryId,
              CloudItem(remoteId = entryId, name = rawName, isFolder = true, mimeType = GoogleDriveConfig.FOLDER_MIME_TYPE)
            )
          }
        } else if (GoogleDriveConfig.isCueFileName(rawName)) {
          cueFiles.putIfAbsent(
            entryId,
            CloudItem(remoteId = entryId, name = rawName, isFolder = false, mimeType = "application/x-cue")
          )
        } else if (GoogleDriveConfig.isSupportedDriveItem(rawName, null)) {
          audioFiles.putIfAbsent(
            entryId,
            CloudItem(remoteId = entryId, name = rawName, isFolder = false)
          )
        }
      }
    }

    return PublicDriveFolderScan(
      folderId = folderId,
      folderName = folderName,
      audioFiles = audioFiles.values.toList(),
      subFolders = subFolders.values.toList(),
      cueFiles = cueFiles.values.toList()
    )
  }

  private fun extractFolderIdFromQueryHref(href: String): String? {
    if (!href.contains("folderview", ignoreCase = true) && !href.contains("embeddedfolderview", ignoreCase = true)) {
      return null
    }
    return runCatching {
      val q = URI(href).rawQuery
      parseQueryParams(q).firstOrNull { it.first.equals("id", ignoreCase = true) }?.second
        ?.takeIf { DRIVE_ID_REGEX.matches(it) }
    }.getOrNull()
  }

  private fun extractFileIdFromQueryHref(href: String): String? {
    if (!href.contains("/open?", ignoreCase = true) && !href.contains("/uc?", ignoreCase = true)) {
      return null
    }
    return runCatching {
      val q = URI(href).rawQuery
      parseQueryParams(q).firstOrNull { it.first.equals("id", ignoreCase = true) }?.second
        ?.takeIf { DRIVE_ID_REGEX.matches(it) }
    }.getOrNull()
  }

  private fun isGoogleDriveHost(host: String): Boolean =
    host == "drive.google.com" || host == "drive.usercontent.google.com"

  private fun isOneDriveHost(host: String): Boolean =
    host == "1drv.ms" ||
      host == "onedrive.live.com" ||
      host.endsWith(".onedrive.live.com") ||
      host.endsWith(".sharepoint.com")

  private fun isDropboxHost(host: String): Boolean =
    host == "dropbox.com" ||
      host.endsWith(".dropbox.com") ||
      host == "dl.dropboxusercontent.com"

  private fun isMediaFireHost(host: String): Boolean =
    host == "mediafire.com" || host.endsWith(".mediafire.com")

  private fun isMegaHost(host: String): Boolean =
    host == "mega.nz" || host == "www.mega.nz" || host == "mega.co.nz" || host == "www.mega.co.nz"

  private fun isFshareHost(host: String): Boolean =
    host == "fshare.vn" || host == "www.fshare.vn"

  private fun resolveGoogleDrive(originalUrl: String, uri: URI): ResolvedShareLink {
    val path = uri.rawPath.orEmpty()
    val queryParams = parseQueryParams(uri.rawQuery)

    val folderIdFromPath = DRIVE_FOLDER_REGEX.find(path)?.groupValues?.getOrNull(1)
    val isFolderQueryPath = path.contains("folderview", ignoreCase = true) ||
      path.contains("embeddedfolderview", ignoreCase = true)
    val idFromQuery = queryParams
      .firstOrNull { it.first.equals("id", ignoreCase = true) }
      ?.second
      ?.takeIf { DRIVE_ID_REGEX.matches(it) }

    val folderId = folderIdFromPath ?: if (isFolderQueryPath) idFromQuery else null
    if (!folderId.isNullOrBlank()) {
      return ResolvedShareLink(
        originalUrl = originalUrl,
        streamUrl = buildGoogleDriveEmbeddedFolderUrl(folderId),
        source = ShareLinkSource.GOOGLE_DRIVE_FOLDER,
        remoteFileId = folderId,
        suggestedTitle = "Thư mục Google Drive"
      )
    }

    val fileIdFromPath = DRIVE_FILE_D_REGEX.find(path)?.groupValues?.getOrNull(1)
    val fileId = fileIdFromPath ?: idFromQuery
    require(!fileId.isNullOrBlank()) {
      "Không tìm thấy File ID hoặc Folder ID trong liên kết Google Drive."
    }

    return ResolvedShareLink(
      originalUrl = originalUrl,
      streamUrl = buildGoogleDriveDirectDownloadUrl(fileId),
      source = ShareLinkSource.GOOGLE_DRIVE_SHARE,
      remoteFileId = fileId,
      suggestedTitle = "Google Drive (${fileId.take(8)})"
    )
  }

  private fun resolveOneDrive(originalUrl: String, uri: URI, host: String): ResolvedShareLink {
    val path = uri.rawPath.orEmpty().lowercase()
    val looksLikeFolder = path.startsWith("/f/") || path.contains("/:f:/")
    val shareToken = MultiHostUriCodec.encodeOneDriveShareToken(originalUrl)
    return ResolvedShareLink(
      originalUrl = originalUrl,
      streamUrl = originalUrl,
      source = if (looksLikeFolder) ShareLinkSource.ONEDRIVE_FOLDER else ShareLinkSource.ONEDRIVE_SHARE,
      remoteFileId = shareToken,
      suggestedTitle = extractTitleFromPath(uri.rawPath) ?: if (looksLikeFolder) "Thư mục OneDrive" else "OneDrive (${host})"
    )
  }

  private fun resolveDropbox(originalUrl: String, uri: URI, host: String): ResolvedShareLink {
    val path = uri.rawPath.orEmpty()
    val lowerPath = path.lowercase()
    val isFolderPath = lowerPath.startsWith("/scl/fo/") || lowerPath.startsWith("/sh/")
    if (isFolderPath) {
      return ResolvedShareLink(
        originalUrl = originalUrl,
        streamUrl = originalUrl,
        source = ShareLinkSource.DROPBOX_FOLDER,
        suggestedTitle = extractTitleFromPath(path) ?: "Thư mục Dropbox"
      )
    }

    val suggestedTitle = extractTitleFromPath(path)
    if (host == "dl.dropboxusercontent.com") {
      return ResolvedShareLink(
        originalUrl = originalUrl,
        streamUrl = originalUrl,
        source = ShareLinkSource.DROPBOX_SHARE,
        suggestedTitle = suggestedTitle
      )
    }

    val filteredParams = parseQueryParams(uri.rawQuery)
      .filterNot { (key, _) ->
        key.equals("dl", ignoreCase = true) || key.equals("raw", ignoreCase = true)
      }
      .toMutableList()
    filteredParams.add("raw" to "1")

    val rebuiltQuery = filteredParams.joinToString("&") { (k, v) ->
      if (v.isEmpty()) k else "$k=$v"
    }

    val scheme = uri.scheme ?: "https"
    val authority = uri.rawAuthority ?: host
    val streamUrl = "$scheme://$authority$path?$rebuiltQuery"

    return ResolvedShareLink(
      originalUrl = originalUrl,
      streamUrl = streamUrl,
      source = ShareLinkSource.DROPBOX_SHARE,
      suggestedTitle = suggestedTitle
    )
  }

  private fun resolveMediaFire(originalUrl: String, uri: URI): ResolvedShareLink {
    val path = uri.rawPath.orEmpty()
    val query = parseQueryParams(uri.rawQuery)

    val folderMatch = MEDIAFIRE_FOLDER_REGEX.find(path)?.groupValues?.getOrNull(1)
    if (!folderMatch.isNullOrBlank()) {
      return ResolvedShareLink(
        originalUrl = originalUrl,
        streamUrl = originalUrl,
        source = ShareLinkSource.MEDIAFIRE_FOLDER,
        remoteFileId = folderMatch,
        suggestedTitle = "Thư mục MediaFire"
      )
    }

    val fileMatch = MEDIAFIRE_FILE_REGEX.find(path)
    val quickKey = fileMatch?.groupValues?.getOrNull(1)
      ?: query.firstOrNull { it.second.isEmpty() && it.first.matches(Regex("[a-zA-Z0-9]{10,20}")) }?.first
    if (!quickKey.isNullOrBlank()) {
      val nameFromPath = fileMatch?.groupValues?.getOrNull(2)?.let { extractTitleFromPath("/$it") }
      return ResolvedShareLink(
        originalUrl = originalUrl,
        streamUrl = MultiHostUriCodec.buildMediaFireUri(quickKey),
        source = ShareLinkSource.MEDIAFIRE_FILE,
        remoteFileId = quickKey,
        suggestedTitle = nameFromPath ?: "MediaFire ($quickKey)"
      )
    }

    // Direct download*.mediafire.com link
    if (uri.host?.lowercase()?.startsWith("download") == true) {
      return ResolvedShareLink(
        originalUrl = originalUrl,
        streamUrl = originalUrl,
        source = ShareLinkSource.MEDIAFIRE_FILE,
        suggestedTitle = extractTitleFromPath(path) ?: "MediaFire"
      )
    }

    throw IllegalArgumentException("Liên kết MediaFire cần dạng mediafire.com/file/... hoặc mediafire.com/folder/...")
  }

  private fun resolveMega(originalUrl: String, uri: URI): ResolvedShareLink {
    val path = uri.rawPath.orEmpty().trimEnd('/')
    val fragment = uri.rawFragment.orEmpty().trim()

    // Modern format: https://mega.nz/folder/{id}#{key} or https://mega.nz/file/{id}#{key}
    MEGA_NEW_FOLDER_REGEX.find(path)?.groupValues?.getOrNull(1)?.let { folderId ->
      val key = fragment.substringBefore('/').substringBefore('?').trim()
      require(key.length >= 16) { "Liên kết thư mục MEGA bị thiếu khóa giải mã (#key) ở cuối đường dẫn." }
      return ResolvedShareLink(
        originalUrl = originalUrl,
        streamUrl = originalUrl,
        source = ShareLinkSource.MEGA_FOLDER,
        remoteFileId = folderId,
        extraKey = key,
        suggestedTitle = "Thư mục MEGA"
      )
    }

    MEGA_NEW_FILE_REGEX.find(path)?.groupValues?.getOrNull(1)?.let { fileId ->
      val key = fragment.substringBefore('/').substringBefore('?').trim()
      require(key.length >= 24) { "Liên kết file MEGA bị thiếu khóa giải mã (#key) ở cuối đường dẫn." }
      return ResolvedShareLink(
        originalUrl = originalUrl,
        streamUrl = MultiHostUriCodec.buildMegaUri(fileId = fileId, fileKeyB64 = key),
        source = ShareLinkSource.MEGA_FILE,
        remoteFileId = fileId,
        extraKey = key,
        suggestedTitle = "MEGA ($fileId)"
      )
    }

    // Legacy format: https://mega.nz/#F!{id}!{key} or https://mega.nz/#!{id}!{key}
    if (fragment.startsWith("F!")) {
      val parts = fragment.removePrefix("F!").split('!')
      val folderId = parts.getOrNull(0).orEmpty()
      val key = parts.getOrNull(1).orEmpty()
      require(folderId.isNotBlank() && key.length >= 16) { "Liên kết thư mục MEGA (#F!) không hợp lệ." }
      return ResolvedShareLink(
        originalUrl = originalUrl,
        streamUrl = originalUrl,
        source = ShareLinkSource.MEGA_FOLDER,
        remoteFileId = folderId,
        extraKey = key,
        suggestedTitle = "Thư mục MEGA"
      )
    }
    if (fragment.startsWith("!")) {
      val parts = fragment.removePrefix("!").split('!')
      val fileId = parts.getOrNull(0).orEmpty()
      val key = parts.getOrNull(1).orEmpty()
      require(fileId.isNotBlank() && key.length >= 24) { "Liên kết file MEGA (#!) không hợp lệ." }
      return ResolvedShareLink(
        originalUrl = originalUrl,
        streamUrl = MultiHostUriCodec.buildMegaUri(fileId = fileId, fileKeyB64 = key),
        source = ShareLinkSource.MEGA_FILE,
        remoteFileId = fileId,
        extraKey = key,
        suggestedTitle = "MEGA ($fileId)"
      )
    }

    throw IllegalArgumentException("Liên kết MEGA cần dạng mega.nz/file/{id}#{key} hoặc mega.nz/folder/{id}#{key}")
  }

  private fun resolveFshare(originalUrl: String, uri: URI): ResolvedShareLink {
    val path = uri.rawPath.orEmpty()
    FSHARE_FOLDER_REGEX.find(path)?.groupValues?.getOrNull(1)?.let { code ->
      return ResolvedShareLink(
        originalUrl = originalUrl,
        streamUrl = originalUrl,
        source = ShareLinkSource.FSHARE_FOLDER,
        remoteFileId = code,
        suggestedTitle = "Thư mục Fshare ($code)"
      )
    }
    FSHARE_FILE_REGEX.find(path)?.groupValues?.getOrNull(1)?.let { code ->
      return ResolvedShareLink(
        originalUrl = originalUrl,
        streamUrl = MultiHostUriCodec.buildFshareUri(code),
        source = ShareLinkSource.FSHARE_FILE,
        remoteFileId = code,
        suggestedTitle = "Fshare ($code)"
      )
    }
    throw IllegalArgumentException("Liên kết Fshare cần dạng fshare.vn/file/{mã} hoặc fshare.vn/folder/{mã}")
  }

  fun isYouTubeHost(host: String): Boolean {
    val h = host.lowercase()
    return h == "youtube.com" ||
      h.endsWith(".youtube.com") ||
      h == "youtu.be" ||
      h.endsWith(".youtu.be") ||
      h == "youtube-nocookie.com" ||
      h.endsWith(".youtube-nocookie.com")
  }

  /**
   * Extracts the first HTTP(S) URL from arbitrary shared text (e.g. from YouTube app Share sheet:
   * `"Tên bài hát https://youtu.be/dQw4w9WgXcQ?si=..."`).
   */
  fun extractFirstUrlFromSharedText(sharedText: String?): String? {
    if (sharedText.isNullOrBlank()) return null
    val match = URL_IN_TEXT_REGEX.find(sharedText.trim())?.value ?: return null
    return match.trimEnd('.', ',', ';', '!', '?', ')', ']', '"', '\'')
  }

  private fun resolveYouTube(originalUrl: String, uri: URI, host: String): ResolvedShareLink {
    val path = uri.rawPath.orEmpty()
    val query = parseQueryParams(uri.rawQuery)
    val queryVideoId = query.firstOrNull { it.first.equals("v", ignoreCase = true) }?.second?.trim()
    val queryListId = query.firstOrNull { it.first.equals("list", ignoreCase = true) }?.second?.trim()

    val isPlaylistPath = path.equals("/playlist", ignoreCase = true) ||
      path.startsWith("/playlist/", ignoreCase = true)

    // Explicit playlist link (youtube.com/playlist?list=... or music.youtube.com/playlist?list=...)
    if (isPlaylistPath || (queryVideoId.isNullOrBlank() && !queryListId.isNullOrBlank())) {
      require(!queryListId.isNullOrBlank()) { "Liên kết Playlist YouTube bị thiếu mã danh sách phát (list=...)." }
      val canonicalPlaylistUrl = "https://www.youtube.com/playlist?list=$queryListId"
      return ResolvedShareLink(
        originalUrl = canonicalPlaylistUrl,
        streamUrl = canonicalPlaylistUrl,
        source = ShareLinkSource.YOUTUBE_PLAYLIST,
        remoteFileId = queryListId,
        suggestedTitle = "Playlist YouTube"
      )
    }

    // Short link: https://youtu.be/<videoId>
    val videoId: String? = when {
      host == "youtu.be" || host.endsWith(".youtu.be") -> {
        path.trim('/').substringBefore('/').takeIf { YOUTUBE_VIDEO_ID_REGEX.matches(it) }
      }
      !queryVideoId.isNullOrBlank() && YOUTUBE_VIDEO_ID_REGEX.matches(queryVideoId) -> queryVideoId
      else -> YOUTUBE_PATH_VIDEO_REGEX.find(path)?.groupValues?.getOrNull(1)
    }

    require(!videoId.isNullOrBlank()) {
      "Không tìm thấy mã video YouTube hợp lệ. Hỗ trợ link youtube.com/watch?v=..., youtu.be/..., music.youtube.com hoặc youtube.com/playlist?list=..."
    }

    val canonicalVideoUrl = "https://www.youtube.com/watch?v=$videoId"
    return ResolvedShareLink(
      originalUrl = canonicalVideoUrl,
      streamUrl = YouTubeUriCodec.buildVideoUri(videoId),
      source = ShareLinkSource.YOUTUBE_VIDEO,
      remoteFileId = videoId,
      extraKey = queryListId?.takeIf { it.isNotBlank() },
      suggestedTitle = "YouTube ($videoId)"
    )
  }

  private fun parseQueryParams(rawQuery: String?): List<Pair<String, String>> {
    if (rawQuery.isNullOrBlank()) return emptyList()
    return rawQuery.split('&')
      .filter { it.isNotBlank() }
      .map { pair ->
        val idx = pair.indexOf('=')
        if (idx >= 0) {
          pair.substring(0, idx) to pair.substring(idx + 1)
        } else {
          pair to ""
        }
      }
  }

  private fun extractTitleFromPath(rawPath: String?): String? {
    if (rawPath.isNullOrBlank()) return null
    val lastSegment = rawPath.trimEnd('/').substringAfterLast('/')
    if (lastSegment.isBlank()) return null

    val decoded = runCatching {
      URLDecoder.decode(lastSegment, StandardCharsets.UTF_8.name())
    }.getOrDefault(lastSegment)

    val ext = decoded.substringAfterLast('.', "").lowercase()
    val base = if (ext in AUDIO_EXTENSIONS) {
      decoded.substringBeforeLast('.')
    } else {
      decoded.substringBeforeLast('.').ifBlank { decoded }
    }

    return base
      .replace('_', ' ')
      .replace('-', ' ')
      .replace(Regex("""\s+"""), " ")
      .trim()
      .takeIf { it.isNotBlank() && it.lowercase() !in setOf("view", "edit", "preview", "open", "uc", "download", "file", "folder") }
  }

  private fun unescapeHtml(input: String): String =
    input
      .replace("&amp;", "&")
      .replace("&lt;", "<")
      .replace("&gt;", ">")
      .replace("&quot;", "\"")
      .replace("&#39;", "'")
      .replace("&#x27;", "'")
      .replace("&apos;", "'")
}
