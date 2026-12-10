package com.cloudpulse.music.cloud

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

data class MegaFileKeySpec(
  val aesKey16: ByteArray,
  val nonce8: ByteArray
)

data class ParsedMegaUri(
  val fileId: String,
  val fileKeyB64: String,
  val parentFolderId: String? = null
)

/**
 * Pure-Kotlin URI builders & parsers for dynamic multi-host stream URIs resolved at playback time
 * by [com.cloudpulse.music.playback.CloudAuthDataSource] and [com.cloudpulse.music.download.OfflineDownloadWorker].
 */
object MultiHostUriCodec {
  const val SCHEME_ONEDRIVE_SHARE = "onedrive-share"
  const val SCHEME_MEDIAFIRE = "mediafire"
  const val SCHEME_MEGA = "mega"
  const val SCHEME_FSHARE = "fshare"

  fun encodeOneDriveShareToken(shareUrl: String): String {
    val b64 = Base64.getUrlEncoder().withoutPadding()
      .encodeToString(shareUrl.trim().toByteArray(StandardCharsets.UTF_8))
    return "u!$b64"
  }

  fun buildOneDriveShareUri(shareToken: String, itemId: String? = null): String =
    if (itemId.isNullOrBlank()) "$SCHEME_ONEDRIVE_SHARE://$shareToken"
    else "$SCHEME_ONEDRIVE_SHARE://$shareToken/$itemId"

  fun parseOneDriveShareUri(uri: String): Pair<String, String?>? {
    if (!uri.startsWith("$SCHEME_ONEDRIVE_SHARE://", ignoreCase = true)) return null
    val rest = uri.substring("$SCHEME_ONEDRIVE_SHARE://".length).substringBefore('?')
    if (rest.isBlank()) return null
    val slash = rest.indexOf('/')
    return if (slash > 0) {
      rest.substring(0, slash) to rest.substring(slash + 1).takeIf { it.isNotBlank() }
    } else {
      rest to null
    }
  }

  fun buildMediaFireUri(quickKey: String): String = "$SCHEME_MEDIAFIRE://$quickKey"

  fun parseMediaFireUri(uri: String): String? {
    if (!uri.startsWith("$SCHEME_MEDIAFIRE://", ignoreCase = true)) return null
    return uri.substring("$SCHEME_MEDIAFIRE://".length).substringBefore('/').substringBefore('?').takeIf { it.isNotBlank() }
  }

  fun buildFshareUri(fileCode: String): String = "$SCHEME_FSHARE://$fileCode"

  fun parseFshareUri(uri: String): String? {
    if (!uri.startsWith("$SCHEME_FSHARE://", ignoreCase = true)) return null
    return uri.substring("$SCHEME_FSHARE://".length).substringBefore('/').substringBefore('?').takeIf { it.isNotBlank() }
  }

  fun buildMegaUri(fileId: String, fileKeyB64: String, parentFolderId: String? = null): String =
    if (parentFolderId.isNullOrBlank()) "$SCHEME_MEGA://$fileId/$fileKeyB64"
    else "$SCHEME_MEGA://$fileId/$fileKeyB64/$parentFolderId"

  fun parseMegaUri(uri: String): ParsedMegaUri? {
    if (!uri.startsWith("$SCHEME_MEGA://", ignoreCase = true)) return null
    val parts = uri.substring("$SCHEME_MEGA://".length).substringBefore('?').split('/')
    val fileId = parts.getOrNull(0)?.trim().orEmpty()
    val fileKey = parts.getOrNull(1)?.trim().orEmpty()
    val folderId = parts.getOrNull(2)?.trim()?.takeIf { it.isNotBlank() }
    if (fileId.isBlank() || fileKey.isBlank()) return null
    return ParsedMegaUri(fileId = fileId, fileKeyB64 = fileKey, parentFolderId = folderId)
  }
}

/**
 * Pure-Kotlin implementation of MEGA's official client-side cryptography:
 * - Base64url decoding (standard MEGA link format)
 * - 256-bit file key unpacking -> 128-bit AES key + 64-bit CTR nonce
 * - AES-128-ECB folder node key decryption
 * - AES-128-CBC attribute (`MEGA{"n":"..."}`) decryption
 * - Random-access AES-128-CTR decryption supporting arbitrary HTTP Range (206) byte offsets!
 */
object MegaCrypto {

  fun base64UrlDecode(input: String): ByteArray {
    val clean = input.trim().replace('-', '+').replace('_', '/')
    val padded = when (clean.length % 4) {
      2 -> "$clean=="
      3 -> "$clean="
      else -> clean
    }
    return Base64.getDecoder().decode(padded)
  }

  fun base64UrlEncode(bytes: ByteArray): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

  /**
   * Unpacks a 32-byte (256-bit) MEGA file key into `(aesKey16, nonce8)`.
   */
  fun unpackFileKey(keyBytes32: ByteArray): MegaFileKeySpec {
    require(keyBytes32.size >= 32) { "Khóa file MEGA phải có đủ 32 byte." }
    val aesKey = ByteArray(16)
    for (i in 0 until 16) {
      aesKey[i] = (keyBytes32[i].toInt() xor keyBytes32[i + 16].toInt()).toByte()
    }
    val nonce = keyBytes32.copyOfRange(16, 24)
    return MegaFileKeySpec(aesKey16 = aesKey, nonce8 = nonce)
  }

  fun unpackFileKeyFromBase64(keyB64: String): MegaFileKeySpec =
    unpackFileKey(base64UrlDecode(keyB64))

  /**
   * Decrypts a MEGA folder child node key (`encryptedNodeKey`) using the 16-byte folder master key.
   */
  fun decryptNodeKeyEcb(encryptedKeyBytes: ByteArray, folderKey16: ByteArray): ByteArray {
    require(folderKey16.size == 16) { "Khóa thư mục MEGA phải đủ 16 byte." }
    val cipher = Cipher.getInstance("AES/ECB/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(folderKey16, "AES"))
    val alignedLen = (encryptedKeyBytes.size / 16) * 16
    return cipher.doFinal(encryptedKeyBytes, 0, alignedLen)
  }

  /**
   * Decrypts a MEGA node's `a` attribute (`MEGA{"n":"Song.flac"}`) using AES-128-CBC with zero IV.
   * Returns the raw JSON string (starting with `{`) or `null` if invalid.
   */
  fun decryptAttributeJson(attrB64: String, aesKey16: ByteArray): String? = runCatching {
    val encBytes = base64UrlDecode(attrB64)
    if (encBytes.size < 16 || encBytes.size % 16 != 0) return null
    val cipher = Cipher.getInstance("AES/CBC/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(aesKey16, "AES"), IvParameterSpec(ByteArray(16)))
    val plain = String(cipher.doFinal(encBytes), StandardCharsets.UTF_8).trimEnd('\u0000')
    if (!plain.startsWith("MEGA")) return null
    plain.removePrefix("MEGA").trim()
  }.getOrNull()

  /**
   * Builds the 16-byte AES-CTR IV for a MEGA file at exact [blockIndex] (`byteOffset / 16`).
   * Format: `[nonce8 (8 bytes)] + [big-endian 64-bit blockIndex (8 bytes)]`.
   */
  fun buildCtrIv(nonce8: ByteArray, blockIndex: Long): ByteArray {
    val iv = ByteArray(16)
    System.arraycopy(nonce8, 0, iv, 0, 8)
    ByteBuffer.wrap(iv, 8, 8).order(ByteOrder.BIG_ENDIAN).putLong(blockIndex)
    return iv
  }

  /**
   * Decrypts [length] bytes of [buffer] starting at [offset] in-place, given the stream's
   * exact starting byte offset [streamByteOffset] in the MEGA file (handles unaligned seeks cleanly!).
   */
  fun decryptStreamSliceInPlace(
    buffer: ByteArray,
    offset: Int,
    length: Int,
    streamByteOffset: Long,
    spec: MegaFileKeySpec
  ) {
    if (length <= 0) return
    val blockIndex = streamByteOffset / 16L
    val skipInFirstBlock = (streamByteOffset % 16L).toInt()
    val iv = buildCtrIv(spec.nonce8, blockIndex)
    val cipher = Cipher.getInstance("AES/CTR/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(spec.aesKey16, "AES"), IvParameterSpec(iv))

    if (skipInFirstBlock == 0) {
      cipher.update(buffer, offset, length, buffer, offset)
    } else {
      // Advance keystream by `skipInFirstBlock` dummy bytes so arbitrary unaligned HTTP Range seeks match bit-for-bit!
      val temp = ByteArray(skipInFirstBlock + length)
      System.arraycopy(buffer, offset, temp, skipInFirstBlock, length)
      val out = cipher.doFinal(temp)
      System.arraycopy(out, skipInFirstBlock, buffer, offset, length)
    }
  }
}
