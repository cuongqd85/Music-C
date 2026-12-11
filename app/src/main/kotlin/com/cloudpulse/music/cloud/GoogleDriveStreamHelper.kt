package com.cloudpulse.music.cloud

import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

sealed class DriveHtmlInspection {
  data class ConfirmationUrl(val url: String) : DriveHtmlInspection()
  data class ErrorMessage(val message: String) : DriveHtmlInspection()
}

/**
 * Pure-Kotlin helper for resolving public Google Drive download streams, parsing large-file
 * HTML virus-scan confirmation forms (`uuid` + `confirm=t`), detecting quota/permission HTML
 * interstitials, and translating cryptic Media3/ExoPlayer errors into clear Vietnamese.
 */
object GoogleDriveStreamHelper {
  private val DRIVE_FILE_D_REGEX = Regex("""/file(?:/u/\d+)?/d/([a-zA-Z0-9_-]{10,})""")
  private val DRIVE_ID_REGEX = Regex("""^[a-zA-Z0-9_-]{10,}$""")
  private val FORM_TAG_REGEX = Regex(
    """<form[^>]*id=["']download-form["'][^>]*action=["']([^"']+)["'][^>]*>(.*?)</form>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
  )
  private val FORM_ACTION_ALT_REGEX = Regex(
    """<form[^>]*action=["']([^"']*drive\.usercontent\.google\.com/download[^"']*)["'][^>]*>(.*?)</form>""",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
  )
  private val HIDDEN_INPUT_REGEX = Regex(
    """<input[^>]*type=["']hidden["'][^>]*>""",
    RegexOption.IGNORE_CASE
  )
  private val ATTR_NAME_REGEX = Regex("""name=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
  private val ATTR_VALUE_REGEX = Regex("""value=["']([^"']*)["']""", RegexOption.IGNORE_CASE)
  private val CONFIRM_TOKEN_REGEX = Regex("""[?&]confirm=([0-9A-Za-z_-]+)""")
  private val UUID_TOKEN_REGEX = Regex("""[?&]uuid=([0-9A-Za-z_-]+)""")

  fun extractPublicDriveFileId(rawUrl: String?): String? {
    val clean = rawUrl?.trim().orEmpty()
    if (!clean.startsWith("http://", ignoreCase = true) && !clean.startsWith("https://", ignoreCase = true)) {
      return null
    }
    val uri = runCatching { URI(clean) }.getOrNull() ?: return null
    val host = uri.host?.lowercase().orEmpty()
    if (host != "drive.usercontent.google.com" && host != "drive.google.com" && host != "docs.google.com") {
      return null
    }
    val path = uri.rawPath.orEmpty()
    if (path.contains("/folders/", ignoreCase = true) || path.contains("folderview", ignoreCase = true)) {
      return null
    }

    DRIVE_FILE_D_REGEX.find(path)?.groupValues?.getOrNull(1)?.let { return it }

    val query = uri.rawQuery.orEmpty()
    for (pair in query.split('&')) {
      val idx = pair.indexOf('=')
      if (idx <= 0) continue
      val key = pair.substring(0, idx)
      if (key.equals("id", ignoreCase = true)) {
        val value = pair.substring(idx + 1).trim()
        if (DRIVE_ID_REGEX.matches(value)) return value
      }
    }
    return null
  }

  fun isHtmlContentType(contentType: String?): Boolean {
    val lower = contentType?.trim()?.lowercase().orEmpty()
    return lower.startsWith("text/html") || lower.startsWith("application/xhtml")
  }

  fun inspectHtmlResponse(fileId: String, html: String): DriveHtmlInspection {
    val formMatch = FORM_TAG_REGEX.find(html) ?: FORM_ACTION_ALT_REGEX.find(html)
    if (formMatch != null) {
      val rawAction = unescapeHtml(formMatch.groupValues[1]).trim()
      val formBody = formMatch.groupValues[2]
      val params = LinkedHashMap<String, String>()
      HIDDEN_INPUT_REGEX.findAll(formBody).forEach { inputMatch ->
        val tag = inputMatch.value
        val name = ATTR_NAME_REGEX.find(tag)?.groupValues?.getOrNull(1)?.let(::unescapeHtml)?.trim()
        val value = ATTR_VALUE_REGEX.find(tag)?.groupValues?.getOrNull(1)?.let(::unescapeHtml)?.trim().orEmpty()
        if (!name.isNullOrBlank()) {
          params[name] = value
        }
      }
      if (params.isNotEmpty()) {
        params.putIfAbsent("id", fileId)
        params.putIfAbsent("export", "download")
        params.putIfAbsent("confirm", "t")
        val baseAction = rawAction.substringBefore('?').ifBlank { "https://drive.usercontent.google.com/download" }
        val query = params.entries.joinToString("&") { (k, v) ->
          "${urlEncode(k)}=${urlEncode(v)}"
        }
        return DriveHtmlInspection.ConfirmationUrl("$baseAction?$query")
      }
    }

    // Secondary confirmation pattern (older Google Drive virus-scan interstitial with confirm + optional uuid)
    val confirmToken = CONFIRM_TOKEN_REGEX.find(html)?.groupValues?.getOrNull(1)
    val uuidToken = UUID_TOKEN_REGEX.find(html)?.groupValues?.getOrNull(1)
    if (!uuidToken.isNullOrBlank()) {
      val effectiveConfirm = confirmToken?.takeIf { it.isNotBlank() } ?: "t"
      return DriveHtmlInspection.ConfirmationUrl(
        "https://drive.usercontent.google.com/download?id=${urlEncode(fileId)}&export=download&confirm=${urlEncode(effectiveConfirm)}&uuid=${urlEncode(uuidToken)}"
      )
    }

    val lower = html.lowercase()
    return when {
      lower.contains("too many users have viewed or downloaded") ||
        lower.contains("download quota exceeded") ||
        lower.contains("quota exceeded") ||
        lower.contains("vượt quá giới hạn") -> {
        DriveHtmlInspection.ErrorMessage(
          "File Google Drive tạm hết lượt tải công khai. Hãy kết nối Google Drive trong Cài đặt hoặc thử lại sau."
        )
      }

      lower.contains("accounts.google.com/servicelogin") ||
        lower.contains("you need access") ||
        lower.contains("request access") ||
        lower.contains("access denied") ||
        lower.contains("sign in to continue") -> {
        DriveHtmlInspection.ErrorMessage(
          "File Google Drive này ở chế độ riêng tư. Hãy bật chia sẻ công khai hoặc Kết nối Google Drive trong Cài đặt."
        )
      }

      lower.contains("file you have requested does not exist") ||
        lower.contains("page not found") ||
        lower.contains("error 404") -> {
        DriveHtmlInspection.ErrorMessage("File nhạc này không còn tồn tại trên Google Drive.")
      }

      else -> {
        DriveHtmlInspection.ErrorMessage(
          "Google Drive trả về trang web thay vì file nhạc (file quá lớn/giới hạn tải hoặc riêng tư). Hãy Kết nối Google Drive trong Cài đặt để phát trực tiếp."
        )
      }
    }
  }

  /**
   * Checks whether a Google Drive HTTP 403 error body indicates `downloadQuotaExceeded`.
   */
  fun isDownloadQuotaExceeded(responseCode: Int, responseBody: ByteArray?): Boolean {
    if (responseCode != 403 && responseCode != 429) return false
    val body = responseBody?.toString(StandardCharsets.UTF_8)?.lowercase().orEmpty()
    return body.contains("downloadquotaexceeded") ||
      body.contains("download quota for this file has been exceeded") ||
      body.contains("too many users have viewed or downloaded")
  }

  /**
   * Parses Google Drive API v3 JSON error responses into accurate, actionable Vietnamese messages
   * so users distinguish `downloadQuotaExceeded` vs `cannotDownloadFile` vs real auth/401 errors.
   */
  fun parseDriveApiErrorMessage(responseCode: Int, responseBody: ByteArray?): String? {
    val body = responseBody?.toString(StandardCharsets.UTF_8)?.lowercase().orEmpty()
    return when {
      isDownloadQuotaExceeded(responseCode, responseBody) -> {
        "File Google Drive tạm vượt giới hạn lượt tải 24h (downloadQuotaExceeded). Gợi ý: Tạo bản sao về Drive cá nhân, tải Offline, hoặc bật \"Vượt giới hạn lượt tải Drive\" trong Cài đặt."
      }
      body.contains("cannotdownloadfile") || body.contains("only the owner can download") -> {
        "Chủ thư mục Google Drive đã tắt quyền tải xuống cho file này (chỉ cho xem/nghe preview trên Google Drive)."
      }
      body.contains("ratelimitexceeded") || body.contains("userratelimitexceeded") || responseCode == 429 -> {
        "Google Drive tạm giới hạn tần suất truy cập (HTTP $responseCode). Vui lòng thử lại sau ít phút."
      }
      responseCode == 401 || body.contains("autherror") || body.contains("invalid credentials") -> {
        "Phiên đăng nhập Google Drive đã hết hạn (HTTP 401). Hãy vào tab Nguồn Cloud để kết nối lại Google Drive."
      }
      body.contains("insufficientpermissions") || body.contains("accessnotconfigured") -> {
        "Tài khoản Google Drive chưa đủ quyền truy cập file này (HTTP 403). Hãy kiểm tra quyền chia sẻ hoặc đăng nhập đúng Gmail trong Nguồn Cloud."
      }
      else -> null
    }
  }

  /**
   * Translates raw Media3 / ExoPlayer technical error strings into concise, actionable Vietnamese messages.
   */
  fun translatePlaybackError(rawMessage: String?, errorCodeName: String? = null): String {
    val clean = rawMessage?.trim().orEmpty()
    // Preserve clear Vietnamese error messages already thrown by our providers/DataSources
    if (clean.isNotBlank() && clean.any { it.code > 127 }) {
      return clean
    }

    val combined = "$clean ${errorCodeName.orEmpty()}".lowercase()
    return when {
      combined.contains("none of the available extractors") ||
        combined.contains("unrecognizedinputformatexception") ||
        combined.contains("sniff failures") ||
        combined.contains("parsing_container_unsupported") -> {
        "Không đọc được file nhạc (định dạng WMA/AIFF/APE chưa hỗ trợ, hoặc Google Drive bị chặn tải công khai — hãy thử Kết nối Google Drive trong Cài đặt)."
      }

      combined.contains("response code: 403") ||
        combined.contains("response code: 401") ||
        combined.contains("http 401") ||
        combined.contains("http 403") -> {
        "Không có quyền phát file nhạc này (HTTP 401/403). Hãy kiểm tra quyền chia sẻ hoặc kết nối lại Google Drive."
      }

      combined.contains("response code: 404") || combined.contains("http 404") -> {
        "Không tìm thấy file nhạc trên Cloud (HTTP 404). Hãy bấm Quét lại nguồn."
      }

      combined.contains("response code: 429") || combined.contains("too many requests") -> {
        "Máy chủ Cloud tạm giới hạn truy cập (HTTP 429). Vui lòng đợi ít phút rồi thử lại."
      }

      combined.contains("unable to resolve host") ||
        combined.contains("unknownhostexception") ||
        combined.contains("connectexception") ||
        combined.contains("sockettimeoutexception") ||
        combined.contains("io_network_connection") -> {
        "Lỗi kết nối mạng tới máy chủ Cloud. Vui lòng kiểm tra Wi-Fi/Internet."
      }

      clean.isNotBlank() -> "Không thể phát bài hát này ($clean)"
      !errorCodeName.isNullOrBlank() -> "Không thể phát bài hát này ($errorCodeName)"
      else -> "Không thể phát bài hát này. Vui lòng thử bài khác."
    }
  }

  private fun urlEncode(value: String): String =
    URLEncoder.encode(value, StandardCharsets.UTF_8.name())

  private fun unescapeHtml(input: String): String =
    input
      .replace("&amp;", "&")
      .replace("&lt;", "<")
      .replace("&gt;", ">")
      .replace("&quot;", "\"")
      .replace("&#39;", "'")
      .replace("&#x27;", "'")
}
