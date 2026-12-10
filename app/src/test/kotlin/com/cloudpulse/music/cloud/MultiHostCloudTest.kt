package com.cloudpulse.music.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiHostCloudTest {

  @Test
  fun shareLinkResolver_detectsOneDriveMediaFireMegaFshareAndDropboxFolder() {
    val oneDrive = ShareLinkResolver.resolve("https://1drv.ms/f/s!AExampleFolderToken").getOrThrow()
    assertEquals(ShareLinkSource.ONEDRIVE_FOLDER, oneDrive.source)
    assertTrue(oneDrive.isFolder)
    assertTrue(oneDrive.remoteFileId?.startsWith("u!") == true)

    val sharePoint = ShareLinkResolver.resolve("https://contoso-my.sharepoint.com/:u:/g/personal/abc/E123").getOrThrow()
    assertEquals(ShareLinkSource.ONEDRIVE_SHARE, sharePoint.source)

    val dropboxFolder = ShareLinkResolver.resolve("https://www.dropbox.com/scl/fo/abc123/h?rlkey=xyz&dl=0").getOrThrow()
    assertEquals(ShareLinkSource.DROPBOX_FOLDER, dropboxFolder.source)
    assertTrue(dropboxFolder.isFolder)

    val mfFile = ShareLinkResolver.resolve("https://www.mediafire.com/file/qk1234567890/Song_Demo.flac/file").getOrThrow()
    assertEquals(ShareLinkSource.MEDIAFIRE_FILE, mfFile.source)
    assertEquals("qk1234567890", mfFile.remoteFileId)
    assertEquals("mediafire://qk1234567890", mfFile.streamUrl)
    assertEquals("Song Demo", mfFile.suggestedTitle)

    val mfFolder = ShareLinkResolver.resolve("https://www.mediafire.com/folder/fld987654321/My_Albums").getOrThrow()
    assertEquals(ShareLinkSource.MEDIAFIRE_FOLDER, mfFolder.source)
    assertTrue(mfFolder.isFolder)
    assertEquals("fld987654321", mfFolder.remoteFileId)

    val megaFile = ShareLinkResolver.resolve("https://mega.nz/file/AbCd1234#0123456789abcdef0123456789abcdef").getOrThrow()
    assertEquals(ShareLinkSource.MEGA_FILE, megaFile.source)
    assertEquals("AbCd1234", megaFile.remoteFileId)
    assertEquals("0123456789abcdef0123456789abcdef", megaFile.extraKey)
    assertTrue(megaFile.streamUrl.startsWith("mega://AbCd1234/"))

    val megaFolderLegacy = ShareLinkResolver.resolve("https://mega.nz/#F!Fold5678!MasterKey123456789012").getOrThrow()
    assertEquals(ShareLinkSource.MEGA_FOLDER, megaFolderLegacy.source)
    assertTrue(megaFolderLegacy.isFolder)
    assertEquals("Fold5678", megaFolderLegacy.remoteFileId)
    assertEquals("MasterKey123456789012", megaFolderLegacy.extraKey)

    val fshareFile = ShareLinkResolver.resolve("https://www.fshare.vn/file/ABC123456789").getOrThrow()
    assertEquals(ShareLinkSource.FSHARE_FILE, fshareFile.source)
    assertEquals("fshare://ABC123456789", fshareFile.streamUrl)

    val fshareFolder = ShareLinkResolver.resolve("https://www.fshare.vn/folder/FLD987654321").getOrThrow()
    assertEquals(ShareLinkSource.FSHARE_FOLDER, fshareFolder.source)
    assertTrue(fshareFolder.isFolder)
    assertEquals("FLD987654321", fshareFolder.remoteFileId)
  }

  @Test
  fun mediaFireParser_extractsDownloadUrlAndDetectsCaptchaCleanly() {
    val validHtml = """
      <html><body>
        <a class="input popsok" aria-label="Download file" id="downloadButton" href="https://download2345.mediafire.com/xyz/abc123/Track_01.flac">Download</a>
      </body></html>
    """.trimIndent()
    val extracted = MultiHostCloudProvider.extractMediaFireDirectUrl(validHtml).getOrThrow()
    assertEquals("https://download2345.mediafire.com/xyz/abc123/Track_01.flac", extracted)

    val captchaHtml = """
      <html><body><div class="cf-turnstile">Please verify you are human</div></body></html>
    """.trimIndent()
    val blocked = MultiHostCloudProvider.extractMediaFireDirectUrl(captchaHtml)
    assertTrue(blocked.isFailure)
    assertTrue(blocked.exceptionOrNull()?.message.orEmpty().contains("CAPTCHA", ignoreCase = true))
  }

  @Test
  fun mediaFireFolderParser_filtersAudioFilesAndReadsSubfolders() {
    val filesJson = """
      {
        "response": {
          "folder_content": {
            "more_chunks": "no",
            "files": [
              {"quickkey":"qk01","filename":"01 - Bolero.flac","size":"25000000","mimetype":"audio/flac"},
              {"quickkey":"qk02","filename":"readme.txt","size":"120","mimetype":"text/plain"}
            ]
          }
        }
      }
    """.trimIndent()
    val parsedFiles = MultiHostCloudProvider.parseMediaFireFilesChunk(filesJson, "MediaFire / Nhạc Vàng")
    assertFalse(parsedFiles.hasMoreChunks)
    assertEquals(1, parsedFiles.items.size)
    assertEquals("mediafire://qk01", parsedFiles.items.first().remoteId)
    assertEquals(25_000_000L, parsedFiles.items.first().sizeBytes)

    val subJson = """
      {
        "response": {
          "folder_content": {
            "more_chunks": "no",
            "folders": [
              {"folderkey":"sub99","name":"CD 2"}
            ]
          }
        }
      }
    """.trimIndent()
    val (subs, hasMore) = MultiHostCloudProvider.parseMediaFireSubfoldersChunk(subJson)
    assertFalse(hasMore)
    assertEquals(listOf("sub99" to "CD 2"), subs)
  }

  @Test
  fun fshareFolderParser_splitsAudioAndSubfoldersWithPagination() {
    val bodyJson = """
      {
        "items": [
          {"linkcode":"SUBCODE1","name":"Vol 2 - Lossless","type":0},
          {"linkcode":"FILECODE1","name":"Lệ Quyên - Sầu Tím Thiệp Hồng.flac","type":1,"size":31000000,"mimetype":"audio/flac"},
          {"linkcode":"IMGCODE1","name":"folder.jpg","type":1,"size":50000,"mimetype":"image/jpeg"}
        ],
        "_meta": {"currentPage": 1, "pageCount": 2}
      }
    """.trimIndent()
    val parsed = MultiHostCloudProvider.parseFshareFolderPage(bodyJson, "Fshare / Bolero")
    assertTrue(parsed.hasMorePages)
    assertEquals(1, parsed.subFolders.size)
    assertEquals("SUBCODE1" to "Vol 2 - Lossless", parsed.subFolders.first())
    assertEquals(1, parsed.audioItems.size)
    assertEquals("fshare://FILECODE1", parsed.audioItems.first().remoteId)
    assertEquals(31_000_000L, parsed.audioItems.first().sizeBytes)
  }
}
