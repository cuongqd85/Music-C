package com.cloudpulse.music.data.artwork

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.cloudpulse.music.domain.lyrics.LyricsMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

data class ExtractedAudioMeta(
  val artworkUri: String? = null,
  val title: String? = null,
  val artist: String? = null,
  val album: String? = null,
  val durationMs: Long? = null
)

@Serializable
private data class ItunesSearchResponse(
  val results: List<ItunesTrackResult> = emptyList()
)

@Serializable
private data class ItunesTrackResult(
  val trackName: String? = null,
  val artistName: String? = null,
  val collectionName: String? = null,
  val artworkUrl100: String? = null,
  val trackTimeMillis: Long? = null
)

/**
 * Extracts embedded album cover art + ID3 tags from audio files or ExoPlayer metadata bytes,
 * and falls back to free iTunes Search API for high-resolution album covers (`600x600`).
 */
object ArtworkExtractor {
  private val json = Json { ignoreUnknownKeys = true }

  fun artworkDirectory(context: Context): File =
    File(context.applicationContext.filesDir, "artwork").apply { mkdirs() }

  /**
   * Saves raw embedded image bytes (from ExoPlayer `MediaMetadata.artworkData` or
   * `MediaMetadataRetriever.embeddedPicture`) into `filesDir/artwork/{trackId}.jpg`
   * and returns its `file://` URI string.
   */
  fun saveEmbeddedArtwork(context: Context, trackId: String, imageBytes: ByteArray?): String? {
    if (imageBytes == null || imageBytes.size < 64) return null
    return runCatching {
      val dir = artworkDirectory(context)
      val file = File(dir, "$trackId.jpg")
      FileOutputStream(file).use { out ->
        out.write(imageBytes)
        out.flush()
      }
      Uri.fromFile(file).toString()
    }.getOrNull()
  }

  /**
   * Extracts embedded artwork & ID3 tags from a local file path or `content://` URI.
   */
  fun extractFromLocalSource(
    context: Context,
    trackId: String,
    sourcePathOrUri: String
  ): ExtractedAudioMeta? {
    val retriever = MediaMetadataRetriever()
    return try {
      if (sourcePathOrUri.startsWith("content://", ignoreCase = true)) {
        retriever.setDataSource(context.applicationContext, Uri.parse(sourcePathOrUri))
      } else {
        val file = File(sourcePathOrUri.removePrefix("file://"))
        if (!file.exists()) return null
        retriever.setDataSource(file.absolutePath)
      }

      val picture = runCatching { retriever.embeddedPicture }.getOrNull()
      val artworkUri = saveEmbeddedArtwork(context, trackId, picture)
      val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()?.takeIf { it.isNotBlank() }
      val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()?.takeIf { it.isNotBlank() }
      val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim()?.takeIf { it.isNotBlank() }
      val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()

      ExtractedAudioMeta(
        artworkUri = artworkUri,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs
      )
    } catch (_: Exception) {
      null
    } finally {
      runCatching { retriever.release() }
    }
  }

  /**
   * Looks up high-resolution album artwork (`600x600`) via free iTunes Search API
   * when a track has a real (non-generic) title and no embedded cover art.
   */
  suspend fun fetchOnlineArtworkUrl(
    okHttpClient: OkHttpClient,
    title: String,
    artist: String = "",
    durationMs: Long = 0L
  ): String? = withContext(Dispatchers.IO) {
    if (LyricsMatcher.isGenericTrackTitle(title)) return@withContext null

    val cleanTitle = title
      .replace(Regex("""\s*[\[(](official|mv|music video|lyric video|audio|hq|hd|demo https)[^)\]]*[\])]""", RegexOption.IGNORE_CASE), "")
      .trim()
    if (cleanTitle.isBlank()) return@withContext null

    val cleanArtist = artist.trim().takeUnless {
      it.lowercase() in setOf(
        "unknown", "<unknown>", "unknown artist", "nghệ sĩ chưa rõ",
        "google drive", "google drive (chia sẻ)", "nguồn trực tuyến", "dropbox", "link trực tiếp"
      )
    }.orEmpty()

    val term = if (cleanArtist.isNotBlank()) "$cleanTitle $cleanArtist" else cleanTitle
    val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
      .addQueryParameter("term", term)
      .addQueryParameter("entity", "song")
      .addQueryParameter("limit", "6")
      .build()

    val request = Request.Builder()
      .url(url)
      .header("Accept", "application/json")
      .get()
      .build()

    runCatching {
      okHttpClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) return@use null
        val body = response.body?.string().orEmpty()
        if (body.isBlank()) return@use null
        val parsed = json.decodeFromString<ItunesSearchResponse>(body)
        val durationSec = if (durationMs >= 5_000L) (durationMs / 1000L).toInt() else null

        val best = parsed.results
          .filter { !it.artworkUrl100.isNullOrBlank() }
          .mapNotNull { candidate ->
            val score = LyricsMatcher.scoreCandidate(
              queryTitle = cleanTitle,
              queryArtist = cleanArtist,
              durationSec = durationSec,
              candidateTitle = candidate.trackName,
              candidateArtist = candidate.artistName,
              candidateDurationSec = candidate.trackTimeMillis?.let { it / 1000.0 },
              hasSyncedLyrics = false
            )
            if (score >= 50) score to candidate else null
          }
          .maxByOrNull { it.first }
          ?.second

        best?.artworkUrl100?.replace("100x100bb", "600x600bb")
      }
    }.getOrNull()
  }
}
