package com.cloudpulse.music.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleDriveStreamHelperTest {

  @Test
  fun extractsPublicDriveFileIdsAndIgnoresFoldersOrOtherHosts() {
    assertEquals(
      "1abcDEF_234567890",
      GoogleDriveStreamHelper.extractPublicDriveFileId(
        "https://drive.usercontent.google.com/download?id=1abcDEF_234567890&export=download&confirm=t"
      )
    )
    assertEquals(
      "1abcDEF_234567890",
      GoogleDriveStreamHelper.extractPublicDriveFileId(
        "https://drive.google.com/file/d/1abcDEF_234567890/view?usp=sharing"
      )
    )
    assertNull(
      GoogleDriveStreamHelper.extractPublicDriveFileId(
        "https://drive.google.com/drive/folders/1gmSkgO8wwcMzXzljcW5ZVmljXI-1uj-s"
      )
    )
    assertNull(GoogleDriveStreamHelper.extractPublicDriveFileId("https://example.com/song.mp3"))
  }

  @Test
  fun parsesGoogleDriveHtmlVirusScanConfirmationFormWithUuid() {
    val html = """
      <!DOCTYPE html>
      <html><body>
        <form id="download-form" action="https://drive.usercontent.google.com/download" method="get">
          <input type="hidden" name="id" value="1abcDEF_234567890">
          <input type="hidden" name="export" value="download">
          <input type="hidden" name="confirm" value="t">
          <input type="hidden" name="uuid" value="9f8e7d6c-5b4a-3210-abcd-1234567890ef">
        </form>
      </body></html>
    """.trimIndent()

    val result = GoogleDriveStreamHelper.inspectHtmlResponse("1abcDEF_234567890", html)
    assertTrue(result is DriveHtmlInspection.ConfirmationUrl)
    val url = (result as DriveHtmlInspection.ConfirmationUrl).url
    assertTrue(url.startsWith("https://drive.usercontent.google.com/download?"))
    assertTrue(url.contains("id=1abcDEF_234567890"))
    assertTrue(url.contains("confirm=t"))
    assertTrue(url.contains("uuid=9f8e7d6c-5b4a-3210-abcd-1234567890ef"))
  }

  @Test
  fun detectsQuotaExceededAndPrivateLoginHtmlInterstitials() {
    val quotaHtml = "<html><body>Sorry, you can't view or download this file at this time. Too many users have viewed or downloaded this file recently.</body></html>"
    val quotaRes = GoogleDriveStreamHelper.inspectHtmlResponse("file1234567890", quotaHtml)
    assertTrue(quotaRes is DriveHtmlInspection.ErrorMessage)
    assertTrue((quotaRes as DriveHtmlInspection.ErrorMessage).message.contains("hết lượt tải", ignoreCase = true))

    val loginHtml = "<html><body>Redirecting to https://accounts.google.com/ServiceLogin</body></html>"
    val loginRes = GoogleDriveStreamHelper.inspectHtmlResponse("file1234567890", loginHtml)
    assertTrue(loginRes is DriveHtmlInspection.ErrorMessage)
    assertTrue((loginRes as DriveHtmlInspection.ErrorMessage).message.contains("riêng tư", ignoreCase = true))
  }

  @Test
  fun translatesCrypticExoPlayerExtractorErrorToReadableVietnamese() {
    val raw = "None of the available extractors (b, c, d, n) could read the stream. sniff failures: [NoDeclaredBrand]"
    val translated = GoogleDriveStreamHelper.translatePlaybackError(raw, "ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED")
    assertTrue(translated.contains("Không đọc được file nhạc"))
    assertFalse(translated.contains("None of the available extractors"))

    val alreadyVietnamese = "File nhạc không còn tồn tại trên Google Drive (HTTP 404)."
    assertEquals(alreadyVietnamese, GoogleDriveStreamHelper.translatePlaybackError(alreadyVietnamese))
  }
}
