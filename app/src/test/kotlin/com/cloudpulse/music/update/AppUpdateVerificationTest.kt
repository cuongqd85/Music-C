package com.cloudpulse.music.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppUpdateVerificationTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @Test
  fun isNewerRelease_comparesVersionCodeAndRequiresApkUrl() {
    val newer = AppReleaseInfo(
      versionCode = 3,
      versionName = "0.3.0-alpha",
      apkUrl = "https://example.supabase.co/storage/v1/object/public/app-releases/v3.apk",
      changelog = "Added offline cache"
    )
    val same = newer.copy(versionCode = 2)
    val older = newer.copy(versionCode = 1)
    val blankUrl = newer.copy(apkUrl = "   ")

    assertTrue(UpdateVerificationHelper.isNewerRelease(currentVersionCode = 2, remote = newer))
    assertFalse(UpdateVerificationHelper.isNewerRelease(currentVersionCode = 2, remote = same))
    assertFalse(UpdateVerificationHelper.isNewerRelease(currentVersionCode = 2, remote = older))
    assertFalse(UpdateVerificationHelper.isNewerRelease(currentVersionCode = 2, remote = blankUrl))
    assertFalse(UpdateVerificationHelper.isNewerRelease(currentVersionCode = 2, remote = null))
  }

  @Test
  fun computeSha256Hex_matchesKnownVectorsForBytesAndFile() {
    val emptyHash = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
    val helloHash = "b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9"

    assertEquals(emptyHash, UpdateVerificationHelper.computeSha256Hex(ByteArray(0)))
    assertEquals(helloHash, UpdateVerificationHelper.computeSha256Hex("hello world".toByteArray()))

    val file = tempFolder.newFile("sample.apk")
    file.writeBytes("hello world".toByteArray())
    assertEquals(helloHash, UpdateVerificationHelper.computeSha256Hex(file))
  }

  @Test
  fun verifySha256_validatesCaseInsensitivelyAndAllowsOptionalChecksum() {
    val expectedLower = "b94d27b9934d3e08a52e52d7da7dabfac484efe37a5380ee9088f7ace2efcde9"
    val expectedUpper = expectedLower.uppercase()

    assertTrue(UpdateVerificationHelper.verifySha256(expectedLower, expectedLower))
    assertTrue(UpdateVerificationHelper.verifySha256(expectedLower, "  $expectedUpper  "))
    assertFalse(UpdateVerificationHelper.verifySha256(expectedLower, "0000000000000000000000000000000000000000000000000000000000000000"))

    // Optional checksum (null or blank) passes verification
    assertTrue(UpdateVerificationHelper.verifySha256(expectedLower, null))
    assertTrue(UpdateVerificationHelper.verifySha256(expectedLower, "   "))
  }

  @Test
  fun formatDownloadProgress_formatsPercentAndMegabytesWithoutFormatCrash() {
    assertEquals(
      "45% (12.5 / 28.0 MB)",
      UpdateVerificationHelper.formatDownloadProgress(
        progressPercent = 45,
        downloadedBytes = (12.5 * 1024 * 1024).toLong(),
        totalBytes = (28.0 * 1024 * 1024).toLong()
      )
    )
    assertEquals(
      "Đang tải... 5.0 MB",
      UpdateVerificationHelper.formatDownloadProgress(
        progressPercent = 0,
        downloadedBytes = 5L * 1024L * 1024L,
        totalBytes = -1L
      )
    )
  }
}
