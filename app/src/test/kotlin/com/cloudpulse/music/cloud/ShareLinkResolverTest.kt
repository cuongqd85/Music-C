package com.cloudpulse.music.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareLinkResolverTest {

  @Test
  fun resolve_googleDriveFileViewUrl_convertsToDirectDownload() {
    val fileId = "1aBcDeFgHiJkLmNoPqRsTuVwXyZ012345"
    val result = ShareLinkResolver.resolve(
      "https://drive.google.com/file/d/$fileId/view?usp=sharing"
    ).getOrThrow()

    assertEquals(ShareLinkSource.GOOGLE_DRIVE_SHARE, result.source)
    assertEquals(fileId, result.remoteFileId)
    assertEquals(
      "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t",
      result.streamUrl
    )
  }

  @Test
  fun resolve_googleDriveMultiAccountAndOpenAndUcUrls_convertsToDirectDownload() {
    val fileId = "9zYxWvUtSrQpOnMlKjIhGfEdCbA67890"
    val expected = "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t"

    val variants = listOf(
      "https://drive.google.com/file/u/0/d/$fileId/preview",
      "https://drive.google.com/open?id=$fileId",
      "https://drive.google.com/uc?id=$fileId&export=download",
      "https://drive.google.com/uc?export=download&id=$fileId",
      "https://drive.usercontent.google.com/download?id=$fileId"
    )

    variants.forEach { url ->
      val resolved = ShareLinkResolver.resolve(url).getOrThrow()
      assertEquals("Failed for $url", ShareLinkSource.GOOGLE_DRIVE_SHARE, resolved.source)
      assertEquals("Failed for $url", expected, resolved.streamUrl)
      assertEquals("Failed for $url", fileId, resolved.remoteFileId)
    }
  }

  @Test
  fun resolve_googleDriveFolderLinks_detectsFolderIdAndSource() {
    val folderId = "1aBcDeFgHiJkLmNoPqRsTuVwXyZ012345"
    val variants = listOf(
      "https://drive.google.com/drive/folders/$folderId",
      "https://drive.google.com/drive/folders/$folderId?usp=sharing",
      "https://drive.google.com/drive/u/0/folders/$folderId?usp=drive_link",
      "https://drive.google.com/drive/mobile/folders/$folderId",
      "https://drive.google.com/embeddedfolderview?id=$folderId#list",
      "https://drive.google.com/folderview?id=$folderId"
    )

    variants.forEach { url ->
      val resolved = ShareLinkResolver.resolve(url).getOrThrow()
      assertEquals("Failed for $url", ShareLinkSource.GOOGLE_DRIVE_FOLDER, resolved.source)
      assertTrue("Failed isFolder for $url", resolved.isFolder)
      assertEquals("Failed folderId for $url", folderId, resolved.remoteFileId)
    }
  }

  @Test
  fun parseEmbeddedFolderHtml_extractsAudioFilesAndSubfoldersAndUnescapesEntities() {
    val html = """
      <html>
        <head><title>Nhạc Chill &amp; Jazz - Google Drive</title></head>
        <body>
          <div class="flip-entry" id="entry-1FileAudio00001">
            <a href="https://drive.google.com/file/d/1FileAudio00001/view?usp=drive_web">
              <div class="flip-entry-title">Miles Davis - Blue &amp; Green.flac</div>
            </a>
          </div>
          <div class="flip-entry" id="entry-1FileImage00002">
            <a href="https://drive.google.com/file/d/1FileImage00002/view?usp=drive_web">
              <div class="flip-entry-title">cover.jpg</div>
            </a>
          </div>
          <div class="flip-entry" id="entry-1SubFolder00003">
            <a href="https://drive.google.com/drive/folders/1SubFolder00003?usp=drive_web">
              <div class="flip-entry-title">Album 2</div>
            </a>
          </div>
          <div class="flip-entry" id="entry-1FileAudio00004">
            <a href="https://drive.google.com/file/d/1FileAudio00004/view?usp=drive_web">
              <div class="flip-entry-title">Nujabes&#39;s Beat.mp3</div>
            </a>
          </div>
        </body>
      </html>
    """.trimIndent()

    val scan = ShareLinkResolver.parseEmbeddedFolderHtml("rootFolderId1234", html)
    assertEquals("Nhạc Chill & Jazz", scan.folderName)
    assertEquals(2, scan.audioFiles.size)
    assertEquals("1FileAudio00001", scan.audioFiles[0].remoteId)
    assertEquals("Miles Davis - Blue & Green.flac", scan.audioFiles[0].name)
    assertEquals("1FileAudio00004", scan.audioFiles[1].remoteId)
    assertEquals("Nujabes's Beat.mp3", scan.audioFiles[1].name)
    assertEquals(1, scan.subFolders.size)
    assertEquals("1SubFolder00003", scan.subFolders[0].remoteId)
    assertEquals("Album 2", scan.subFolders[0].name)
  }

  @Test
  fun resolve_dropboxLegacyLinkWithDlZero_replacesWithRawOne() {
    val result = ShareLinkResolver.resolve(
      "https://www.dropbox.com/s/abcdef12345/Chill_Vibes.mp3?dl=0"
    ).getOrThrow()

    assertEquals(ShareLinkSource.DROPBOX_SHARE, result.source)
    assertEquals("https://www.dropbox.com/s/abcdef12345/Chill_Vibes.mp3?raw=1", result.streamUrl)
    assertEquals("Chill Vibes", result.suggestedTitle)
  }

  @Test
  fun resolve_dropboxModernSclLink_preservesRlkeyAndStAndSetsRawOne() {
    val result = ShareLinkResolver.resolve(
      "https://www.dropbox.com/scl/fi/xyz987/Jazz%20Night.flac?rlkey=secret123&st=tok456&dl=0"
    ).getOrThrow()

    assertEquals(ShareLinkSource.DROPBOX_SHARE, result.source)
    assertEquals(
      "https://www.dropbox.com/scl/fi/xyz987/Jazz%20Night.flac?rlkey=secret123&st=tok456&raw=1",
      result.streamUrl
    )
    assertEquals("Jazz Night", result.suggestedTitle)
  }

  @Test
  fun resolve_dropboxLinkWithoutParams_appendsRawOne() {
    val result = ShareLinkResolver.resolve(
      "https://dropbox.com/s/abcdef12345/Lo-Fi-Beats.m4a"
    ).getOrThrow()

    assertEquals(ShareLinkSource.DROPBOX_SHARE, result.source)
    assertEquals("https://dropbox.com/s/abcdef12345/Lo-Fi-Beats.m4a?raw=1", result.streamUrl)
    assertEquals("Lo Fi Beats", result.suggestedTitle)
  }

  @Test
  fun resolve_directHttpsAudioUrl_keepsUrlAndInfersTitle() {
    val url = "https://cdn.example.com/music/Symphony_No_9.flac"
    val result = ShareLinkResolver.resolve("  $url  ").getOrThrow()

    assertEquals(ShareLinkSource.DIRECT_URL, result.source)
    assertEquals(url, result.streamUrl)
    assertEquals("Symphony No 9", result.suggestedTitle)
  }

  @Test
  fun resolve_invalidSchemeOrBlank_returnsFailure() {
    assertTrue(ShareLinkResolver.resolve("").isFailure)
    assertTrue(ShareLinkResolver.resolve("ftp://example.com/song.mp3").isFailure)
    assertTrue(ShareLinkResolver.resolve("not-a-url").isFailure)
  }
}
