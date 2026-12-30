package com.cloudpulse.music.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.cloudpulse.music.cloud.GoogleDriveProvider
import com.cloudpulse.music.cloud.MultiHostCloudProvider
import com.cloudpulse.music.cloud.MultiHostUriCodec
import com.cloudpulse.music.cloud.YouTubeProvider
import com.cloudpulse.music.cloud.YouTubeUriCodec
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.model.CloudProviderType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

data class ExtractedAudioSnippet(
  val bytes: ByteArray,
  val mimeType: String,
  val startPositionMs: Long,
  val sampledPositionsMs: List<Long>,
  val durationMs: Long
)

/**
 * Extracts a smart 2-window audio collage (2 × 8s = 16s, ~500 KB WAV 16 kHz mono / ~280 KB MP3,
 * only ~512 Gemini audio tokens) from well-spaced sections of the song (e.g. current position + chorus,
 * or fresh positions on retry) while skipping near-silent windows.
 */
class AudioSnippetExtractor(
  private val appContext: Context,
  private val googleDriveProvider: GoogleDriveProvider,
  private val multiHostCloudProvider: MultiHostCloudProvider? = null,
  private val youTubeProvider: YouTubeProvider? = null
) {

  /**
   * Extracts a single UNBROKEN continuous clip (~9s) required by acoustic fingerprinting engines
   * (AudD / ACRCloud), which match contiguous time-frequency constellations.
   */
  suspend fun extractContinuousFingerprintClip(
    track: TrackEntity,
    currentPositionMs: Long,
    durationMs: Long,
    attemptIndex: Int = 0,
    clipDurationMs: Long = 9_000L
  ): Result<ExtractedAudioSnippet> = withContext(Dispatchers.IO) {
    runCatching {
      val effectiveDuration = durationMs.takeIf { it > 0L } ?: track.durationMs
      val starts = WavEncoder.chooseMultiWindowStartsMs(
        currentPositionMs = currentPositionMs,
        durationMs = effectiveDuration,
        attemptIndex = attemptIndex,
        windowMs = clipDurationMs
      )
      val chosenStart = starts.firstOrNull() ?: 0L
      val cueBaseOffsetMs = (track.cueStartMs ?: 0L).coerceAtLeast(0L)
      val absoluteStartMs = cueBaseOffsetMs + chosenStart

      val extractor = MediaExtractor()
      try {
        configureDataSource(extractor, track)
        var audioTrackIndex = -1
        var audioFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
          val format = extractor.getTrackFormat(i)
          if (format.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/", ignoreCase = true)) {
            audioTrackIndex = i
            audioFormat = format
            break
          }
        }
        if (audioTrackIndex < 0 || audioFormat == null) {
          throw IOException("Không tìm thấy luồng âm thanh trong file này.")
        }
        extractor.selectTrack(audioTrackIndex)
        val mime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
        val startUs = absoluteStartMs * 1_000L

        if (mime == MediaFormat.MIMETYPE_AUDIO_MPEG) {
          extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
          val mp3 = readRawPackets(extractor, startUs, clipDurationMs * 1_000L, 220 * 1024)
          if (mp3.size >= MIN_VALID_AUDIO_BYTES) {
            return@runCatching ExtractedAudioSnippet(
              bytes = mp3,
              mimeType = "audio/mp3",
              startPositionMs = chosenStart,
              sampledPositionsMs = listOf(chosenStart),
              durationMs = clipDurationMs
            )
          }
        }

        val pcm = decodeWindowToMono16kPcm(
          extractor = extractor,
          format = audioFormat,
          mime = mime,
          startUs = startUs,
          durationUs = clipDurationMs * 1_000L,
          maxPcmBytes = WavEncoder.SPEECH_COMPACT_SAMPLE_RATE_HZ * 2 * 10
        )
        val wav = WavEncoder.wrapMono16kPcmAsWav(pcm, WavEncoder.SPEECH_COMPACT_SAMPLE_RATE_HZ)
        if (wav.size <= 44 + 4_000) {
          throw IOException("Không trích xuất được đoạn nhạc để nhận diện sóng âm.")
        }
        ExtractedAudioSnippet(
          bytes = wav,
          mimeType = "audio/wav",
          startPositionMs = chosenStart,
          sampledPositionsMs = listOf(chosenStart),
          durationMs = clipDurationMs
        )
      } finally {
        runCatching { extractor.release() }
      }
    }
  }

  suspend fun extractSnippet(
    track: TrackEntity,
    currentPositionMs: Long,
    durationMs: Long,
    attemptIndex: Int = 0,
    windowDurationMs: Long = WavEncoder.MULTI_WINDOW_CLIP_MS
  ): Result<ExtractedAudioSnippet> = withContext(Dispatchers.IO) {
    runCatching {
      val effectiveDuration = durationMs.takeIf { it > 0L } ?: track.durationMs
      val isLocalOrOffline = track.provider == CloudProviderType.LOCAL.dbValue ||
        (!track.localFilePath.isNullOrBlank() && File(track.localFilePath).exists())

      // For remote Google Drive streams (e.g. 40 MB FLAC over 4G/5G), seeking twice deep into the file
      // stalls download; extract 1 crisp 9s segment quickly instead. Local/offline files use full 2-window collage.
      val effectiveWindowMs = if (isLocalOrOffline) windowDurationMs else 9_000L
      val windowStarts = if (isLocalOrOffline) {
        WavEncoder.chooseMultiWindowStartsMs(
          currentPositionMs = currentPositionMs,
          durationMs = effectiveDuration,
          attemptIndex = attemptIndex,
          windowMs = effectiveWindowMs
        )
      } else {
        val remoteStart = when (attemptIndex.coerceAtLeast(0) % 3) {
          0 -> if (currentPositionMs >= 12_000L) (currentPositionMs - 2_000L).coerceAtLeast(0L) else 20_000L
          1 -> 45_000L
          else -> 75_000L
        }
        val clamped = if (effectiveDuration > effectiveWindowMs) {
          remoteStart.coerceIn(0L, effectiveDuration - effectiveWindowMs)
        } else {
          0L
        }
        listOf(clamped)
      }

      val extractor = MediaExtractor()
      try {
        configureDataSource(extractor, track)

        var audioTrackIndex = -1
        var audioFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
          val format = extractor.getTrackFormat(i)
          val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
          if (mime.startsWith("audio/", ignoreCase = true)) {
            audioTrackIndex = i
            audioFormat = format
            break
          }
        }
        if (audioTrackIndex < 0 || audioFormat == null) {
          throw IOException("Không tìm thấy luồng âm thanh trong file này.")
        }

        extractor.selectTrack(audioTrackIndex)
        val mime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty().lowercase()

        // Fast path for MP3: concatenate raw compressed frames from each window (~0.3s, ~240-360 KB)
        val cueBaseOffsetMs = (track.cueStartMs ?: 0L).coerceAtLeast(0L)
        if (mime == MediaFormat.MIMETYPE_AUDIO_MPEG) {
          val mp3Out = ByteArrayOutputStream()
          val perWindowMax = MAX_MP3_COLLAGE_BYTES / windowStarts.size.coerceAtLeast(1)
          for (startMs in windowStarts) {
            val absStartUs = (cueBaseOffsetMs + startMs) * 1_000L
            extractor.seekTo(absStartUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            val chunk = readRawPackets(extractor, absStartUs, effectiveWindowMs * 1_000L, perWindowMax)
            if (chunk.isNotEmpty()) mp3Out.write(chunk)
          }
          val mp3Bytes = mp3Out.toByteArray()
          if (mp3Bytes.size >= MIN_VALID_AUDIO_BYTES) {
            return@runCatching ExtractedAudioSnippet(
              bytes = mp3Bytes,
              mimeType = "audio/mp3",
              startPositionMs = windowStarts.first(),
              sampledPositionsMs = windowStarts,
              durationMs = effectiveWindowMs * windowStarts.size
            )
          }
        }

        // Universal path: decode each window via MediaCodec -> 12 kHz mono PCM -> WAV
        val combinedPcm = ByteArrayOutputStream()
        val actualStarts = mutableListOf<Long>()
        val perWindowPcmCap = WavEncoder.MAX_PCM_BYTES_COLLAGE / windowStarts.size.coerceAtLeast(1)
        val silenceGapBytes = ByteArray(WavEncoder.SPEECH_COMPACT_SAMPLE_RATE_HZ / 2) // 0.25s silence separator between windows

        for (rawStartMs in windowStarts) {
          var startMs = rawStartMs
          var windowPcm = decodeWindowToMono16kPcm(
            extractor = extractor,
            format = audioFormat,
            mime = mime,
            startUs = (cueBaseOffsetMs + startMs) * 1_000L,
            durationUs = effectiveWindowMs * 1_000L,
            maxPcmBytes = perWindowPcmCap
          )
          // If this window is almost silent (intro/outro silence), nudge +10s once
          if (windowPcm.size >= 4_000 && WavEncoder.computeRmsLevel(windowPcm) < SILENCE_RMS_THRESHOLD) {
            val shifted = startMs + 10_000L
            if (effectiveDuration <= 0L || shifted + effectiveWindowMs <= effectiveDuration) {
              val retryPcm = decodeWindowToMono16kPcm(
                extractor = extractor,
                format = audioFormat,
                mime = mime,
                startUs = (cueBaseOffsetMs + shifted) * 1_000L,
                durationUs = effectiveWindowMs * 1_000L,
                maxPcmBytes = perWindowPcmCap
              )
              if (retryPcm.size >= 4_000) {
                startMs = shifted
                windowPcm = retryPcm
              }
            }
          }
          if (windowPcm.isNotEmpty()) {
            if (combinedPcm.size() > 0) combinedPcm.write(silenceGapBytes)
            combinedPcm.write(windowPcm)
            actualStarts.add(startMs)
          }
        }

        val wavBytes = WavEncoder.wrapMono16kPcmAsWav(
          monoPcm = combinedPcm.toByteArray(),
          sampleRateHz = WavEncoder.SPEECH_COMPACT_SAMPLE_RATE_HZ
        )
        if (wavBytes.size <= 44 + 4_000) {
          throw IOException("Không trích xuất được đủ dữ liệu âm thanh. Hãy tua tới đoạn có lời hát rồi thử lại.")
        }
        ExtractedAudioSnippet(
          bytes = wavBytes,
          mimeType = "audio/wav",
          startPositionMs = actualStarts.firstOrNull() ?: windowStarts.first(),
          sampledPositionsMs = actualStarts.ifEmpty { windowStarts },
          durationMs = effectiveWindowMs * actualStarts.size.coerceAtLeast(1)
        )
      } finally {
        runCatching { extractor.release() }
      }
    }
  }

  private suspend fun configureDataSource(extractor: MediaExtractor, track: TrackEntity) {
    val localPath = track.localFilePath
    if (!localPath.isNullOrBlank() && File(localPath).exists()) {
      extractor.setDataSource(localPath)
      return
    }
    if (track.provider == CloudProviderType.LOCAL.dbValue) {
      val uri = Uri.parse(track.remoteFileId)
      if (uri.scheme.equals("content", ignoreCase = true) || uri.scheme.equals("file", ignoreCase = true)) {
        extractor.setDataSource(appContext, uri, null)
      } else {
        extractor.setDataSource(track.remoteFileId)
      }
      return
    }
    val accountId = track.cloudAccountId
    val isRawDriveId = track.provider == CloudProviderType.GOOGLE_DRIVE.dbValue &&
      !track.remoteFileId.startsWith("http://", ignoreCase = true) &&
      !track.remoteFileId.startsWith("https://", ignoreCase = true)
    if (isRawDriveId) {
      val effectiveAcc = accountId?.takeIf { it.isNotBlank() }
        ?: com.cloudpulse.music.cloud.GoogleDriveConfig.AUTO_ACCOUNT_ID
      val streamReq = googleDriveProvider.resolveStreamRequest(effectiveAcc, track.remoteFileId).getOrThrow()
      extractor.setDataSource(streamReq.url, streamReq.headers)
      return
    }
    val remote = track.remoteFileId
    if (YouTubeUriCodec.isYouTubeUri(remote)) {
      val videoId = YouTubeUriCodec.parseVideoId(remote)
        ?: throw IOException("URI YouTube không hợp lệ.")
      val streamReq = youTubeProvider?.resolveAudioStreamRequest(videoId)?.getOrThrow()
        ?: throw IOException("Chưa khởi tạo kết nối YouTube.")
      extractor.setDataSource(streamReq.url, streamReq.headers)
      return
    }
    val resolvedHttpUrl = when {
      remote.startsWith("${MultiHostUriCodec.SCHEME_MEGA}://", ignoreCase = true) -> {
        throw IOException("Bài nhạc từ MEGA được mã hóa đầu cuối khi phát trực tuyến — hãy tải Offline bài này trước khi dùng AI nghe nhận diện.")
      }
      remote.startsWith("${MultiHostUriCodec.SCHEME_ONEDRIVE_SHARE}://", ignoreCase = true) -> {
        val (token, itemId) = MultiHostUriCodec.parseOneDriveShareUri(remote)
          ?: throw IOException("URI OneDrive không hợp lệ.")
        multiHostCloudProvider?.resolveOneDriveStreamUrl(token, itemId)?.getOrThrow()
          ?: throw IOException("Chưa khởi tạo kết nối OneDrive.")
      }
      remote.startsWith("${MultiHostUriCodec.SCHEME_MEDIAFIRE}://", ignoreCase = true) -> {
        val quickKey = MultiHostUriCodec.parseMediaFireUri(remote)
          ?: throw IOException("URI MediaFire không hợp lệ.")
        multiHostCloudProvider?.resolveMediaFireDirectUrl(quickKey)?.getOrThrow()
          ?: throw IOException("Chưa khởi tạo kết nối MediaFire.")
      }
      remote.startsWith("${MultiHostUriCodec.SCHEME_FSHARE}://", ignoreCase = true) -> {
        val code = MultiHostUriCodec.parseFshareUri(remote)
          ?: throw IOException("URI Fshare không hợp lệ.")
        multiHostCloudProvider?.resolveFshareVipStreamUrl(code)?.getOrThrow()
          ?: throw IOException("Chưa khởi tạo kết nối Fshare VIP.")
      }
      else -> remote
    }
    extractor.setDataSource(
      resolvedHttpUrl,
      mapOf("User-Agent" to "Music-C/1.2 (Android)")
    )
  }

  private fun readRawPackets(
    extractor: MediaExtractor,
    startUs: Long,
    durationUs: Long,
    maxBytes: Int
  ): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteBuffer.allocate(64 * 1024)
    val endUs = startUs + durationUs
    while (out.size() < maxBytes) {
      buffer.clear()
      val size = extractor.readSampleData(buffer, 0)
      if (size < 0) break
      val sampleTime = extractor.sampleTime
      val chunk = ByteArray(size)
      buffer.get(chunk)
      out.write(chunk)
      extractor.advance()
      if (sampleTime >= endUs) break
    }
    return out.toByteArray()
  }

  private fun decodeWindowToMono16kPcm(
    extractor: MediaExtractor,
    format: MediaFormat,
    mime: String,
    startUs: Long,
    durationUs: Long,
    maxPcmBytes: Int
  ): ByteArray {
    extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
    val codec = MediaCodec.createDecoderByType(mime)
    val pcmOut = ByteArrayOutputStream()
    var sampleRate = format.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 44_100)
    var channelCount = format.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 2)

    try {
      codec.configure(format, null, null, 0)
      codec.start()

      val bufferInfo = MediaCodec.BufferInfo()
      val endUs = startUs + durationUs
      var inputDone = false
      var outputDone = false
      var idleIterations = 0

      while (!outputDone && pcmOut.size() < maxPcmBytes && idleIterations < 100) {
        var didWork = false

        if (!inputDone) {
          val inIndex = codec.dequeueInputBuffer(10_000L)
          if (inIndex >= 0) {
            val inputBuffer = codec.getInputBuffer(inIndex)
            if (inputBuffer != null) {
              inputBuffer.clear()
              val sampleSize = extractor.readSampleData(inputBuffer, 0)
              val sampleTime = extractor.sampleTime
              if (sampleSize < 0 || sampleTime > endUs) {
                codec.queueInputBuffer(inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                inputDone = true
              } else {
                codec.queueInputBuffer(inIndex, 0, sampleSize, sampleTime.coerceAtLeast(0L), 0)
                extractor.advance()
              }
              didWork = true
            }
          }
        }

        val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
        when {
          outIndex >= 0 -> {
            didWork = true
            val outBuffer = codec.getOutputBuffer(outIndex)
            if (outBuffer != null && bufferInfo.size > 0) {
              outBuffer.position(bufferInfo.offset)
              outBuffer.limit(bufferInfo.offset + bufferInfo.size)
              val rawPcm = ByteArray(bufferInfo.size)
              outBuffer.get(rawPcm)
              val resampled = WavEncoder.resamplePcm16ToMono16k(
                pcmBytes = rawPcm,
                length = rawPcm.size,
                sourceSampleRateHz = sampleRate,
                sourceChannels = channelCount,
                targetSampleRateHz = WavEncoder.SPEECH_COMPACT_SAMPLE_RATE_HZ
              )
              val remainingCap = maxPcmBytes - pcmOut.size()
              if (remainingCap > 0 && resampled.isNotEmpty()) {
                pcmOut.write(resampled, 0, resampled.size.coerceAtMost(remainingCap))
              }
            }
            codec.releaseOutputBuffer(outIndex, false)
            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
              outputDone = true
            }
          }
          outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
            didWork = true
            val outFmt = codec.outputFormat
            sampleRate = outFmt.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
            channelCount = outFmt.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, channelCount)
          }
        }

        idleIterations = if (didWork) 0 else idleIterations + 1
      }
    } finally {
      runCatching { codec.stop() }
      runCatching { codec.release() }
    }

    return pcmOut.toByteArray()
  }

  private fun MediaFormat.getIntegerOrDefault(key: String, defaultValue: Int): Int =
    if (containsKey(key)) runCatching { getInteger(key) }.getOrDefault(defaultValue) else defaultValue

  companion object {
    private const val MAX_MP3_COLLAGE_BYTES = 260 * 1024
    private const val MIN_VALID_AUDIO_BYTES = 8 * 1024
    private const val SILENCE_RMS_THRESHOLD = 0.012
  }
}
