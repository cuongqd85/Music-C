package com.cloudpulse.music.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubReleaseParserTest {

  @Test
  fun parseGitHubReleaseJson_extractsApkSha256AndVersionCode() {
    val sampleSha = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"
    val json = """
      {
        "id": 998877,
        "tag_name": "v1.4.0",
        "name": "Music-C v1.4.0",
        "draft": false,
        "published_at": "2026-12-10T06:00:00Z",
        "body": "## Có gì mới\n- Hỗ trợ GitHub Releases OTA\n- Quét lại thư mục\n\nversionCode: 27\nSHA256: $sampleSha",
        "assets": [
          {
            "name": "checksums.txt",
            "browser_download_url": "https://github.com/user/music-c/releases/download/v1.4.0/checksums.txt"
          },
          {
            "name": "Music-C-v1.4.0.apk",
            "browser_download_url": "https://github.com/user/music-c/releases/download/v1.4.0/Music-C-v1.4.0.apk"
          }
        ]
      }
    """.trimIndent()

    val release = UpdateVerificationHelper.parseGitHubReleaseJson(json)
    assertNotNull(release)
    assertEquals("1.4.0", release?.versionName)
    assertEquals(27, release?.versionCode)
    assertEquals(
      "https://github.com/user/music-c/releases/download/v1.4.0/Music-C-v1.4.0.apk",
      release?.apkUrl
    )
    assertEquals(sampleSha, release?.sha256)
    assertTrue(release?.changelog.orEmpty().contains("GitHub Releases OTA"))
  }

  @Test
  fun parseGitHubReleaseJson_ignoresDraftOrMissingApk() {
    val draftJson = """
      {
        "id": 1,
        "tag_name": "v1.5.0",
        "draft": true,
        "assets": [{"name": "app.apk", "browser_download_url": "https://example.com/app.apk"}]
      }
    """.trimIndent()
    assertNull(UpdateVerificationHelper.parseGitHubReleaseJson(draftJson))

    val noApkJson = """
      {
        "id": 2,
        "tag_name": "v1.5.0",
        "draft": false,
        "assets": [{"name": "notes.txt", "browser_download_url": "https://example.com/notes.txt"}]
      }
    """.trimIndent()
    assertNull(UpdateVerificationHelper.parseGitHubReleaseJson(noApkJson))
  }

  @Test
  fun compareSemanticVersions_andIsNewerRelease_workWithAndWithoutVersionCode() {
    assertTrue(UpdateVerificationHelper.compareSemanticVersions("1.4.0", "1.3.1") > 0)
    assertTrue(UpdateVerificationHelper.compareSemanticVersions("1.10.0", "1.2.9") > 0)
    assertTrue(UpdateVerificationHelper.compareSemanticVersions("1.4.0", "1.4.0-beta") > 0)
    assertEquals(0, UpdateVerificationHelper.compareSemanticVersions("v1.4.0", "1.4.0"))

    // Without versionCode in GitHub body (versionCode == 0), falls back to semantic version comparison
    val semverOnly = AppReleaseInfo(
      versionCode = 0,
      versionName = "1.4.0",
      apkUrl = "https://github.com/user/music-c/releases/download/v1.4.0/Music-C.apk"
    )
    assertTrue(UpdateVerificationHelper.isNewerRelease(26, "1.3.1", semverOnly))
    assertFalse(UpdateVerificationHelper.isNewerRelease(27, "1.4.0", semverOnly))

    // With explicit versionCode > 0, prefers versionCode
    val withCode = semverOnly.copy(versionCode = 28)
    assertTrue(UpdateVerificationHelper.isNewerRelease(27, "1.4.0", withCode))
    assertFalse(UpdateVerificationHelper.isNewerRelease(28, "1.4.0", withCode))
  }
}
