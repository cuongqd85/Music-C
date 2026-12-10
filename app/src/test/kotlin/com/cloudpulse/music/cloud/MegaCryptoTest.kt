package com.cloudpulse.music.cloud

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class MegaCryptoTest {

  @Test
  fun unpackFileKey_xorHalvesAndExtractsNonce() {
    val raw32 = ByteArray(32) { i -> (i + 1).toByte() }
    val spec = MegaCrypto.unpackFileKey(raw32)

    assertEquals(16, spec.aesKey16.size)
    assertEquals(8, spec.nonce8.size)
    for (i in 0 until 16) {
      val expected = ((i + 1) xor (i + 17)).toByte()
      assertEquals(expected, spec.aesKey16[i])
    }
    assertArrayEquals(raw32.copyOfRange(16, 24), spec.nonce8)
  }

  @Test
  fun decryptStreamSliceInPlace_handlesAlignedAndUnalignedHttpRangeSeeks() {
    val raw32 = ByteArray(32) { i -> (0x20 + i * 3).toByte() }
    val spec = MegaCrypto.unpackFileKey(raw32)

    val plaintext = "CloudPulse-Music-C MEGA AES-128-CTR Streaming FLAC Payload 0123456789ABCDEF!@#$"
      .toByteArray(StandardCharsets.UTF_8)

    // Encrypt whole payload from byte offset 0 using AES-128-CTR
    val encCipher = Cipher.getInstance("AES/CTR/NoPadding")
    encCipher.init(
      Cipher.ENCRYPT_MODE,
      SecretKeySpec(spec.aesKey16, "AES"),
      IvParameterSpec(MegaCrypto.buildCtrIv(spec.nonce8, 0L))
    )
    val ciphertext = encCipher.doFinal(plaintext)

    // 1. Full aligned decrypt from offset 0
    val fullCopy = ciphertext.copyOf()
    MegaCrypto.decryptStreamSliceInPlace(fullCopy, 0, fullCopy.size, 0L, spec)
    assertArrayEquals(plaintext, fullCopy)

    // 2. Arbitrary UNALIGNED HTTP Range 206 seek starting at byte 37 (37 % 16 == 5)
    val seekStart = 37
    val sliceLen = 29
    val slice = ciphertext.copyOfRange(seekStart, seekStart + sliceLen)
    MegaCrypto.decryptStreamSliceInPlace(slice, 0, slice.size, seekStart.toLong(), spec)
    assertArrayEquals(plaintext.copyOfRange(seekStart, seekStart + sliceLen), slice)
  }

  @Test
  fun parseFolderNodesResponse_splitsSubfoldersIntoDistinctAlbumsAndFiltersAudio() {
    val folderMasterKey = ByteArray(16) { i -> (0xA0 + i).toByte() }
    val folderKeyB64 = MegaCrypto.base64UrlEncode(folderMasterKey)

    fun encryptEcb(plain: ByteArray): String {
      val c = Cipher.getInstance("AES/ECB/NoPadding")
      c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(folderMasterKey, "AES"))
      return MegaCrypto.base64UrlEncode(c.doFinal(plain))
    }

    fun encryptAttr(name: String, aesKey16: ByteArray): String {
      val raw = """MEGA{"n":"$name"}""".toByteArray(StandardCharsets.UTF_8)
      val paddedLen = ((raw.size + 15) / 16) * 16
      val padded = ByteArray(paddedLen)
      System.arraycopy(raw, 0, padded, 0, raw.size)
      val c = Cipher.getInstance("AES/CBC/NoPadding")
      c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey16, "AES"), IvParameterSpec(ByteArray(16)))
      return MegaCrypto.base64UrlEncode(c.doFinal(padded))
    }

    val rootKey = ByteArray(16) { i -> (i + 10).toByte() }
    val subKey = ByteArray(16) { i -> (i + 30).toByte() }
    val song1Key32 = ByteArray(32) { i -> (i + 50).toByte() }
    val song2Key32 = ByteArray(32) { i -> (i + 90).toByte() }
    val coverKey32 = ByteArray(32) { i -> (i + 120).toByte() }

    val responseJson = """
      [{
        "f": [
          {"h":"ROOT1","p":"","t":1,"a":"${encryptAttr("Tuyển Tập Nhạc", rootKey)}","k":"owner:${encryptEcb(rootKey)}"},
          {"h":"SUB01","p":"ROOT1","t":1,"a":"${encryptAttr("Album Acoustic", subKey)}","k":"owner:${encryptEcb(subKey)}"},
          {"h":"FIL01","p":"ROOT1","t":0,"s":12345678,"a":"${encryptAttr("01 - Intro.flac", MegaCrypto.unpackFileKey(song1Key32).aesKey16)}","k":"owner:${encryptEcb(song1Key32)}"},
          {"h":"FIL02","p":"SUB01","t":0,"s":8765432,"a":"${encryptAttr("Nắng Sớm.mp3", MegaCrypto.unpackFileKey(song2Key32).aesKey16)}","k":"owner:${encryptEcb(song2Key32)}"},
          {"h":"IMG01","p":"SUB01","t":0,"s":54321,"a":"${encryptAttr("cover.jpg", MegaCrypto.unpackFileKey(coverKey32).aesKey16)}","k":"owner:${encryptEcb(coverKey32)}"}
        ]
      }]
    """.trimIndent()

    val albums = MegaPublicProvider.parseFolderNodesResponse(
      rootFolderId = "ROOT1",
      folderKeyB64 = folderKeyB64,
      responseJson = responseJson
    )

    assertEquals(2, albums.size)
    val rootAlbum = albums.first { it.folderName == "Tuyển Tập Nhạc" }
    val subAlbum = albums.first { it.folderName == "Album Acoustic" }
    assertEquals(1, rootAlbum.audioItems.size)
    assertEquals("01 - Intro.flac", rootAlbum.audioItems.first().name)
    assertEquals(1, subAlbum.audioItems.size)
    assertEquals("Nắng Sớm.mp3", subAlbum.audioItems.first().name)
    assertTrue(subAlbum.audioItems.first().remoteId.startsWith("mega://FIL02/"))
    assertTrue(subAlbum.audioItems.first().remoteId.endsWith("/ROOT1"))
  }

  @Test
  fun multiHostUriCodec_roundTripsAllSchemes() {
    val odToken = MultiHostUriCodec.encodeOneDriveShareToken("https://1drv.ms/f/s!TestShare")
    assertTrue(odToken.startsWith("u!"))
    val odUri = MultiHostUriCodec.buildOneDriveShareUri(odToken, "ITEM123")
    val parsedOd = MultiHostUriCodec.parseOneDriveShareUri(odUri)
    assertNotNull(parsedOd)
    assertEquals(odToken, parsedOd?.first)
    assertEquals("ITEM123", parsedOd?.second)

    val mfUri = MultiHostUriCodec.buildMediaFireUri("abc12345def")
    assertEquals("abc12345def", MultiHostUriCodec.parseMediaFireUri(mfUri))

    val fsUri = MultiHostUriCodec.buildFshareUri("9XYZ1234ABCD")
    assertEquals("9XYZ1234ABCD", MultiHostUriCodec.parseFshareUri(fsUri))

    val megaUri = MultiHostUriCodec.buildMegaUri("NODE99", "KEY_B64_VALUE", "FOLDER77")
    val parsedMega = MultiHostUriCodec.parseMegaUri(megaUri)
    assertEquals(ParsedMegaUri("NODE99", "KEY_B64_VALUE", "FOLDER77"), parsedMega)
  }
}
