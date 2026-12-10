package com.cloudpulse.music.domain.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFingerprintTest {

  @Test
  fun acrCloudSigner_producesDeterministicBase64HmacSha1() {
    val str = AudioFingerprintCodec.buildAcrStringToSign(
      accessKey = "test_key",
      timestampSec = 1_700_000_000L
    )
    assertEquals("POST\n/v1/identify\ntest_key\naudio\n1\n1700000000", str)
    val sig1 = AudioFingerprintCodec.signAcrCloudHmacSha1(str, "test_secret")
    val sig2 = AudioFingerprintCodec.signAcrCloudHmacSha1(str, "test_secret")
    assertEquals(sig1, sig2)
    assertTrue(sig1.length >= 24)
  }

  @Test
  fun parseAudDResponse_handlesMatchNoMatchAndError() {
    val hit = AudioFingerprintCodec.parseAudDResponse(
      """{"status":"success","result":{"title":"Diễm Xưa","artist":"Khánh Ly","album":"Tình Khúc Trịnh Công Sơn"}}"""
    ).getOrThrow()
    assertNotNull(hit)
    assertEquals("Diễm Xưa", hit!!.title)
    assertEquals("Khánh Ly", hit.artist)

    val miss = AudioFingerprintCodec.parseAudDResponse("""{"status":"success","result":null}""").getOrThrow()
    assertNull(miss)

    val err = AudioFingerprintCodec.parseAudDResponse(
      """{"status":"error","error":{"error_message":"API token invalid"}}"""
    )
    assertTrue(err.isFailure)
  }

  @Test
  fun parseAcrCloudResponse_handlesMatchNoResultAndError() {
    val hit = AudioFingerprintCodec.parseAcrCloudResponse(
      """{"status":{"code":0,"msg":"Success"},"metadata":{"music":[{"title":"Rhythm of the Rain","artists":[{"name":"The Cascades"}]}]}}"""
    ).getOrThrow()
    assertNotNull(hit)
    assertEquals("Rhythm of the Rain", hit!!.title)
    assertEquals("The Cascades", hit.artist)

    val miss = AudioFingerprintCodec.parseAcrCloudResponse(
      """{"status":{"code":1001,"msg":"No result"}}"""
    ).getOrThrow()
    assertNull(miss)

    val err = AudioFingerprintCodec.parseAcrCloudResponse(
      """{"status":{"code":3001,"msg":"Missing/Invalid Access Key"}}"""
    )
    assertTrue(err.isFailure)
  }
}
