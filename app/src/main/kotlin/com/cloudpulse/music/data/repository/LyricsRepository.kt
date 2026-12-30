package com.cloudpulse.music.data.repository

import com.cloudpulse.music.BuildConfig
import com.cloudpulse.music.cloud.YouTubeCaptionLyrics
import com.cloudpulse.music.data.local.TrackLyricsDao
import com.cloudpulse.music.data.local.TrackLyricsEntity
import com.cloudpulse.music.domain.lyrics.EmbeddedLyricsReader
import com.cloudpulse.music.domain.lyrics.LrcParser
import com.cloudpulse.music.domain.lyrics.LyricsLanguageHint
import com.cloudpulse.music.domain.lyrics.LyricsMatcher
import com.cloudpulse.music.domain.lyrics.LyricsSourceMeta
import com.cloudpulse.music.domain.lyrics.ParsedLyrics
import com.cloudpulse.music.sync.LyricsSyncCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

@Serializable
private data class LrcLibResponse(
  val id: Long? = null,
  val trackName: String? = null,
  val artistName: String? = null,
  val albumName: String? = null,
  val duration: Double? = null,
  val instrumental: Boolean = false,
  val plainLyrics: String? = null,
  val syncedLyrics: String? = null
)

data class LyricsSearchCandidate(
  val id: Long,
  val trackName: String,
  val artistName: String,
  val albumName: String,
  val durationSec: Int,
  val syncedLyrics: String?,
  val plainLyrics: String?
) {
  val hasSyncedLyrics: Boolean
    get() = !syncedLyrics.isNullOrBlank()
}

sealed class AutoLyricsResult {
  data class Found(val entity: TrackLyricsEntity) : AutoLyricsResult()
  data class GenericTitleSkipped(val currentTitle: String) : AutoLyricsResult()
  data object NotFound : AutoLyricsResult()
}

/**
 * Manages lyrics retrieval & persistence:
 * 1. Local Room DB cache (`track_lyrics`)
 * 2. Smart auto-lookup via LRCLIB API (`/api/get` with relevance-scored `/api/search` fallback)
 *    that rejects generic filenames (`AudioTrack 02`) and unrelated language mismatches
 * 3. Interactive search by user-typed song name & manual `.lrc` / plain lyrics editing
 */
class LyricsRepository(
  private val trackLyricsDao: TrackLyricsDao,
  private val okHttpClient: OkHttpClient,
  private val cloudLyricsLookup: (suspend (trackId: String) -> TrackLyricsEntity?)? = null,
  private val youTubeCaptionsLookup: (suspend (trackId: String) -> YouTubeCaptionLyrics?)? = null
) {
  private val json = Json { ignoreUnknownKeys = true }

  fun observeLyrics(trackId: String): Flow<TrackLyricsEntity?> =
    trackLyricsDao.observeByTrackId(trackId)

  suspend fun getCachedLyrics(trackId: String): TrackLyricsEntity? = withContext(Dispatchers.IO) {
    trackLyricsDao.getByTrackId(trackId)
  }

  /**
   * Resolves lyrics following cache -> LRCLIB `/api/get` -> relevance-scored LRCLIB `/api/search`.
   */
  suspend fun fetchLyrics(
    trackId: String,
    title: String,
    artist: String,
    album: String,
    durationMs: Long,
    forceRemoteRefresh: Boolean = false,
    localFilePath: String? = null,
    remoteHeaderUrl: String? = null,
    remoteHeaders: Map<String, String> = emptyMap(),
    originOverride: String? = null,
    allowOverrideStudioLocked: Boolean = false,
    isCueTrack: Boolean = false,
    cueTrackNumber: Int = 0
  ): Result<AutoLyricsResult> = withContext(Dispatchers.IO) {
    runCatching {
      val cached = trackLyricsDao.getByTrackId(trackId)
      val usableCached = cached?.takeIf { !it.syncedLrc.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }

      // Hard-lock guard: never let automatic LRCLIB / embedded lookup overwrite `studio_locked` lyrics
      if (usableCached != null && LyricsSyncCodec.isStudioLocked(usableCached.source) && !allowOverrideStudioLocked) {
        return@runCatching AutoLyricsResult.Found(usableCached)
      }

      if (!forceRemoteRefresh) {
        if (usableCached != null) {
          return@runCatching AutoLyricsResult.Found(usableCached)
        }

        // Stage -1 (Cross-device Cloud Sync): check curated / studio_locked lyrics before hitting LRCLIB!
        val cloudSynced = runCatching { cloudLyricsLookup?.invoke(trackId) }.getOrNull()
        if (cloudSynced != null && (!cloudSynced.syncedLrc.isNullOrBlank() || !cloudSynced.plainLyrics.isNullOrBlank())) {
          return@runCatching AutoLyricsResult.Found(cloudSynced)
        }
      }

      // Stage 0 (0 token, 100% exact): check local sidecar .lrc & embedded FLAC/MP3 lyrics tags
      // For CUE virtual tracks, ONLY match a track-specific sidecar .lrc (never the full-disc file's tags)
      val embedded = if (isCueTrack) {
        EmbeddedLyricsReader.readSidecarLrcForCueTrack(
          audioFilePath = localFilePath,
          trackNumber = cueTrackNumber,
          trackTitle = title
        )
      } else {
        EmbeddedLyricsReader.readFromLocalFile(localFilePath)
          ?: peekRemoteEmbeddedLyrics(remoteHeaderUrl, remoteHeaders)
      }
      if (embedded != null) {
        val parsed = LrcParser.parse(embedded.rawText)
        val entity = TrackLyricsEntity(
          trackId = trackId,
          syncedLrc = if (parsed.isSynced) embedded.rawText else null,
          plainLyrics = parsed.plainText.ifBlank { embedded.rawText },
          source = LyricsSourceMeta.encode(
            origin = embedded.sourceTag,
            matchedTitle = null,
            matchedArtist = null
          ),
          updatedAtEpochMs = System.currentTimeMillis()
        )
        trackLyricsDao.upsert(entity)
        return@runCatching AutoLyricsResult.Found(entity)
      }

      // Stage 0.5 (YouTube Priority): check YouTube timed captions FIRST before LRCLIB,
      // unless this call is an explicit AI/fingerprint title-override lookup.
      if (originOverride != SOURCE_AI_FINGERPRINT && youTubeCaptionsLookup != null) {
        val ytCaption = runCatching { youTubeCaptionsLookup.invoke(trackId) }.getOrNull()
        if (ytCaption != null && ytCaption.syncedLrc.isNotBlank()) {
          val parsedYt = LrcParser.parse(ytCaption.syncedLrc)
          val ytOrigin = if (ytCaption.isAutoGenerated) SOURCE_YOUTUBE_CAPTIONS_AUTO else SOURCE_YOUTUBE_CAPTIONS
          val entity = TrackLyricsEntity(
            trackId = trackId,
            syncedLrc = if (parsedYt.isSynced) ytCaption.syncedLrc else null,
            plainLyrics = parsedYt.plainText.ifBlank { ytCaption.syncedLrc },
            source = LyricsSourceMeta.encode(
              origin = ytOrigin,
              matchedTitle = title.trim().takeIf { it.isNotBlank() },
              matchedArtist = artist.trim().takeIf { it.isNotBlank() }
            ),
            updatedAtEpochMs = System.currentTimeMillis()
          )
          trackLyricsDao.upsert(entity)
          return@runCatching AutoLyricsResult.Found(entity)
        }
      }

      val cleanTitle = cleanQueryField(title)
      if (cleanTitle.isBlank() || LyricsMatcher.isGenericTrackTitle(cleanTitle)) {
        return@runCatching AutoLyricsResult.GenericTitleSkipped(title)
      }

      val cleanArtist = sanitizeArtistOrAlbum(artist)
      val cleanAlbum = sanitizeArtistOrAlbum(album)
      val durationSec = if (durationMs >= 5_000L) (durationMs / 1000L).toInt() else null

      // Stage 1 (0 token): try smart local Title/Artist split candidates on LRCLIB
      val queryPairs = LyricsMatcher.extractTitleAndArtistCandidates(title, cleanArtist)
        .ifEmpty { listOf(cleanTitle to cleanArtist) }

      var remoteMatch: LrcLibResponse? = null
      for ((candTitle, candArtist) in queryPairs) {
        remoteMatch = fetchExactFromLrcLib(candTitle, candArtist, cleanAlbum, durationSec)
          ?: searchBestMatchFromLrcLib(candTitle, candArtist, durationSec)
        if (remoteMatch != null) break
      }

      if (remoteMatch == null) {
        return@runCatching AutoLyricsResult.NotFound
      }

      val entity = saveLrcLibRecord(trackId, remoteMatch, originOverride) ?: return@runCatching AutoLyricsResult.NotFound
      AutoLyricsResult.Found(entity)
    }
  }

  /**
   * Interactive search on LRCLIB using a user-supplied song name and optional artist.
   * Returns ranked results so the user can pick the exact language/version.
   */
  suspend fun searchCandidates(
    queryTitle: String,
    queryArtist: String = "",
    durationMs: Long = 0L,
    languageHint: LyricsLanguageHint = LyricsLanguageHint.AUTO
  ): Result<List<LyricsSearchCandidate>> = withContext(Dispatchers.IO) {
    runCatching {
      val cleanTitle = queryTitle.trim()
      require(cleanTitle.isNotBlank()) { "Vui lòng nhập tên bài hát cần tìm lời." }

      val cleanArtist = queryArtist.trim()
      val durationSec = if (durationMs >= 5_000L) (durationMs / 1000L).toInt() else null

      val urlBuilder = "$LRCLIB_BASE_URL/search".toHttpUrl().newBuilder()
      if (cleanArtist.isNotBlank()) {
        urlBuilder
          .addQueryParameter("track_name", cleanTitle)
          .addQueryParameter("artist_name", cleanArtist)
      } else {
        urlBuilder.addQueryParameter("q", cleanTitle)
      }

      var rawList = executeSearchRequest(urlBuilder.build())
      if (rawList.isEmpty() && cleanArtist.isNotBlank()) {
        val fallbackUrl = "$LRCLIB_BASE_URL/search".toHttpUrl().newBuilder()
          .addQueryParameter("q", "$cleanTitle $cleanArtist")
          .build()
        rawList = executeSearchRequest(fallbackUrl)
      }

      rawList
        .filter { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
        .sortedByDescending { candidate ->
          LyricsMatcher.scoreCandidate(
            queryTitle = cleanTitle,
            queryArtist = cleanArtist,
            durationSec = durationSec,
            candidateTitle = candidate.trackName,
            candidateArtist = candidate.artistName,
            candidateDurationSec = candidate.duration,
            hasSyncedLyrics = !candidate.syncedLyrics.isNullOrBlank()
          ) + languageHint.scoreCandidateLanguage(
            title = candidate.trackName,
            lyricsSample = candidate.plainLyrics ?: candidate.syncedLyrics
          )
        }
        .take(15)
        .mapIndexed { idx, rec ->
          LyricsSearchCandidate(
            id = rec.id ?: idx.toLong(),
            trackName = rec.trackName?.trim().orEmpty().ifBlank { cleanTitle },
            artistName = rec.artistName?.trim().orEmpty().ifBlank { "Nghệ sĩ chưa rõ" },
            albumName = rec.albumName?.trim().orEmpty(),
            durationSec = rec.duration?.toInt()?.coerceAtLeast(0) ?: 0,
            syncedLyrics = rec.syncedLyrics?.trim()?.takeIf { it.isNotBlank() },
            plainLyrics = rec.plainLyrics?.trim()?.takeIf { it.isNotBlank() }
          )
        }
    }
  }

  /**
   * Saves a candidate chosen by the user from interactive search into Room DB.
   */
  suspend fun applySearchCandidate(
    trackId: String,
    candidate: LyricsSearchCandidate
  ): TrackLyricsEntity = withContext(Dispatchers.IO) {
    val synced = candidate.syncedLyrics?.trim()?.takeIf { it.isNotBlank() }
    val plain = candidate.plainLyrics?.trim()?.takeIf { it.isNotBlank() }
      ?: synced?.let { LrcParser.parse(it).plainText.takeIf(String::isNotBlank) }

    val entity = TrackLyricsEntity(
      trackId = trackId,
      syncedLrc = synced,
      plainLyrics = plain,
      source = LyricsSourceMeta.encode(
        origin = SOURCE_USER_PICKED,
        matchedTitle = candidate.trackName,
        matchedArtist = candidate.artistName
      ),
      updatedAtEpochMs = System.currentTimeMillis()
    )
    trackLyricsDao.upsert(entity)
    entity
  }

  /**
   * Saves user-pasted or edited `.lrc` / plain lyrics directly to Room DB.
   */
  suspend fun saveManualLyrics(
    trackId: String,
    rawContent: String
  ): TrackLyricsEntity? = withContext(Dispatchers.IO) {
    val trimmed = rawContent.trim()
    if (trimmed.isEmpty()) {
      trackLyricsDao.softDeleteByTrackId(trackId)
      return@withContext null
    }

    val parsed = LrcParser.parse(trimmed)
    val entity = TrackLyricsEntity(
      trackId = trackId,
      syncedLrc = if (parsed.isSynced) trimmed else null,
      plainLyrics = parsed.plainText.ifBlank { trimmed },
      source = SOURCE_MANUAL,
      updatedAtEpochMs = System.currentTimeMillis()
    )
    trackLyricsDao.upsert(entity)
    entity
  }

  /**
   * Updates only the global `[offset:+/-ms]` timing tag of cached synced lyrics for [trackId],
   * preserving `source` (including matched title/artist metadata) and `plainLyrics`.
   */
  suspend fun updateLyricsOffset(
    trackId: String,
    offsetMs: Long
  ): TrackLyricsEntity? = withContext(Dispatchers.IO) {
    val existing = trackLyricsDao.getByTrackId(trackId) ?: return@withContext null
    val rawSynced = existing.syncedLrc?.takeIf { it.isNotBlank() } ?: return@withContext existing
    val updatedLrc = LrcParser.withOffset(rawSynced, offsetMs)
    val updated = existing.copy(
      syncedLrc = updatedLrc,
      updatedAtEpochMs = System.currentTimeMillis(),
      syncState = com.cloudpulse.music.domain.model.SyncState.DIRTY.name,
      deletedAtEpochMs = null
    )
    trackLyricsDao.upsert(updated)
    updated
  }

  suspend fun clearLyrics(trackId: String) = withContext(Dispatchers.IO) {
    trackLyricsDao.softDeleteByTrackId(trackId)
  }

  fun parseEntity(entity: TrackLyricsEntity?): ParsedLyrics {
    if (entity == null) {
      return ParsedLyrics(emptyList(), "", isSynced = false)
    }
    if (!entity.syncedLrc.isNullOrBlank()) {
      val parsed = LrcParser.parse(entity.syncedLrc)
      if (!parsed.isEmpty) return parsed
    }
    return LrcParser.parse(entity.plainLyrics)
  }

  private suspend fun saveLrcLibRecord(
    trackId: String,
    remoteMatch: LrcLibResponse,
    originOverride: String? = null
  ): TrackLyricsEntity? {
    val synced = remoteMatch.syncedLyrics?.trim()?.takeIf { it.isNotBlank() }
    val plain = remoteMatch.plainLyrics?.trim()?.takeIf { it.isNotBlank() }
      ?: synced?.let { LrcParser.parse(it).plainText.takeIf(String::isNotBlank) }

    if (synced == null && plain == null) return null

    val entity = TrackLyricsEntity(
      trackId = trackId,
      syncedLrc = synced,
      plainLyrics = plain,
      source = LyricsSourceMeta.encode(
        origin = originOverride?.takeIf { it.isNotBlank() } ?: SOURCE_LRCLIB,
        matchedTitle = remoteMatch.trackName,
        matchedArtist = remoteMatch.artistName
      ),
      updatedAtEpochMs = System.currentTimeMillis()
    )
    trackLyricsDao.upsert(entity)
    return entity
  }

  private fun fetchExactFromLrcLib(
    title: String,
    artist: String,
    album: String,
    durationSec: Int?
  ): LrcLibResponse? {
    if (artist.isBlank()) return null

    val urlBuilder = "$LRCLIB_BASE_URL/get".toHttpUrl().newBuilder()
      .addQueryParameter("track_name", title)
      .addQueryParameter("artist_name", artist)
    if (album.isNotBlank()) {
      urlBuilder.addQueryParameter("album_name", album)
    }
    if (durationSec != null && durationSec > 0) {
      urlBuilder.addQueryParameter("duration", durationSec.toString())
    }

    val request = Request.Builder()
      .url(urlBuilder.build())
      .header("User-Agent", USER_AGENT)
      .header("Accept", "application/json")
      .get()
      .build()

    okHttpClient.newCall(request).execute().use { response ->
      if (response.code == 404) return null
      if (!response.isSuccessful) {
        throw IOException("LRCLIB trả về lỗi HTTP ${response.code}")
      }
      val body = response.body?.string().orEmpty()
      if (body.isBlank()) return null
      val decoded = runCatching { json.decodeFromString<LrcLibResponse>(body) }.getOrNull()
      return decoded?.takeIf { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
    }
  }

  private fun searchBestMatchFromLrcLib(
    title: String,
    artist: String,
    durationSec: Int?
  ): LrcLibResponse? {
    val urlBuilder = "$LRCLIB_BASE_URL/search".toHttpUrl().newBuilder()
    if (artist.isNotBlank()) {
      urlBuilder
        .addQueryParameter("track_name", title)
        .addQueryParameter("artist_name", artist)
    } else {
      urlBuilder.addQueryParameter("q", title)
    }

    val candidates = executeSearchRequest(urlBuilder.build())
      .ifEmpty {
        if (artist.isNotBlank()) {
          val broadUrl = "$LRCLIB_BASE_URL/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", title)
            .build()
          executeSearchRequest(broadUrl)
        } else {
          emptyList()
        }
      }

    return candidates
      .filter { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
      .mapNotNull { candidate ->
        val score = LyricsMatcher.scoreCandidate(
          queryTitle = title,
          queryArtist = artist,
          durationSec = durationSec,
          candidateTitle = candidate.trackName,
          candidateArtist = candidate.artistName,
          candidateDurationSec = candidate.duration,
          hasSyncedLyrics = !candidate.syncedLyrics.isNullOrBlank()
        )
        if (score >= MIN_AUTO_MATCH_SCORE) score to candidate else null
      }
      .maxByOrNull { it.first }
      ?.second
  }

  private fun peekRemoteEmbeddedLyrics(
    url: String?,
    headers: Map<String, String>
  ): com.cloudpulse.music.domain.lyrics.EmbeddedLyricsResult? {
    val cleanUrl = url?.trim().orEmpty()
    if (!cleanUrl.startsWith("http://", ignoreCase = true) && !cleanUrl.startsWith("https://", ignoreCase = true)) {
      return null
    }
    return runCatching {
      val reqBuilder = Request.Builder()
        .url(cleanUrl)
        .header("Range", "bytes=0-65535")
        .header("User-Agent", USER_AGENT)
        .get()
      headers.forEach { (k, v) -> reqBuilder.header(k, v) }
      okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
        if (!resp.isSuccessful) return@use null
        val bytes = resp.body?.bytes() ?: return@use null
        if (bytes.size > 128 * 1024) {
          EmbeddedLyricsReader.parseFromHeaderBytes(bytes.copyOf(128 * 1024))
        } else {
          EmbeddedLyricsReader.parseFromHeaderBytes(bytes)
        }
      }
    }.getOrNull()
  }

  private fun executeSearchRequest(url: okhttp3.HttpUrl): List<LrcLibResponse> {
    val request = Request.Builder()
      .url(url)
      .header("User-Agent", USER_AGENT)
      .header("Accept", "application/json")
      .get()
      .build()

    okHttpClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) {
        if (response.code == 404) return emptyList()
        throw IOException("LRCLIB search trả về HTTP ${response.code}")
      }
      val body = response.body?.string().orEmpty()
      if (body.isBlank()) return emptyList()
      return runCatching { json.decodeFromString<List<LrcLibResponse>>(body) }.getOrDefault(emptyList())
    }
  }

  private fun cleanQueryField(raw: String): String =
    LyricsMatcher.cleanTrackTitleForSearch(raw)

  private fun sanitizeArtistOrAlbum(raw: String): String {
    val trimmed = raw.trim()
    val lower = trimmed.lowercase()
    return if (lower in IGNORED_PLACEHOLDERS) "" else trimmed
  }

  companion object {
    const val SOURCE_LRCLIB = "lrclib"
    const val SOURCE_YOUTUBE_CAPTIONS = "youtube_captions"
    const val SOURCE_YOUTUBE_CAPTIONS_AUTO = "youtube_captions_auto"
    const val SOURCE_USER_PICKED = "user_picked"
    const val SOURCE_AI_FINGERPRINT = "ai_fingerprint"
    const val SOURCE_MANUAL = "manual"
    private const val MIN_AUTO_MATCH_SCORE = 85
    private const val LRCLIB_BASE_URL = "https://lrclib.net/api"
    private val USER_AGENT = "CloudPulseMusic/${BuildConfig.VERSION_NAME} (Android)"

    private val IGNORED_PLACEHOLDERS = setOf(
      "",
      "unknown",
      "<unknown>",
      "unknown artist",
      "unknown album",
      "nghệ sĩ chưa rõ",
      "album chưa rõ",
      "bộ nhớ máy",
      "google drive",
      "google drive (chia sẻ)",
      "nguồn trực tuyến",
      "dropbox",
      "youtube",
      "youtube (playlist)",
      "youtube playlist",
      "link trực tiếp"
    )
  }
}
