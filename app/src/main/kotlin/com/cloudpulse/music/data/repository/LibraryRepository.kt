package com.cloudpulse.music.data.repository

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.room.withTransaction
import com.cloudpulse.music.cloud.CloudItem
import com.cloudpulse.music.cloud.FolderAlbumPlanner
import com.cloudpulse.music.cloud.GoogleDriveProvider
import com.cloudpulse.music.cloud.GoogleDriveStreamHelper
import com.cloudpulse.music.cloud.MegaPublicProvider
import com.cloudpulse.music.cloud.MultiHostCloudProvider
import com.cloudpulse.music.cloud.OneDriveShareInspection
import com.cloudpulse.music.cloud.ScannedFolderAlbum
import com.cloudpulse.music.cloud.ShareLinkResolver
import com.cloudpulse.music.cloud.ShareLinkSource
import com.cloudpulse.music.cloud.YouTubeProvider
import com.cloudpulse.music.cloud.YouTubeUriCodec
import com.cloudpulse.music.data.local.CloudAccountEntity
import com.cloudpulse.music.data.local.CloudPulseDatabase
import com.cloudpulse.music.data.local.SavedSourceEntity
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.cue.CueAlbumExpander
import com.cloudpulse.music.domain.cue.CueSheet
import com.cloudpulse.music.domain.cue.CueSheetMatcher
import com.cloudpulse.music.domain.cue.CueSheetParser
import com.cloudpulse.music.domain.cue.FlacEmbeddedCueReader
import com.cloudpulse.music.domain.cue.ParsedCueEntry
import com.cloudpulse.music.domain.model.AlbumGroup
import com.cloudpulse.music.domain.model.CloudProviderType
import com.cloudpulse.music.domain.model.DownloadState
import com.cloudpulse.music.domain.model.SourceType
import com.cloudpulse.music.domain.model.SyncState
import com.cloudpulse.music.sync.SyncConflictResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class AddedLinkOutcome(
  val sourceTitle: String,
  val tracks: List<TrackEntity>,
  val isFolder: Boolean,
  val albumCount: Int = 1,
  val providerName: String = "Cloud",
  val notice: String? = null,
  val autoPlay: Boolean = true
)

data class RescanSourceOutcome(
  val sourceName: String,
  val totalTracks: Int,
  val newTracksAdded: Int,
  val albumCount: Int = 1
)

enum class RescanSourceStatus {
  OK,
  EMPTY_TRACKS,
  ERROR
}

data class RescanAllItemResult(
  val source: SavedSourceEntity,
  val status: RescanSourceStatus,
  val totalTracks: Int = 0,
  val newTracksAdded: Int = 0,
  val errorMessage: String? = null
)

data class RescanAllSummary(
  val totalSourcesScanned: Int,
  val healthyCount: Int,
  val totalNewTracksAdded: Int,
  val items: List<RescanAllItemResult>
) {
  val problematicItems: List<RescanAllItemResult>
    get() = items.filter { it.status != RescanSourceStatus.OK }
}

data class CopyToPersonalDriveOutcome(
  val newFolderName: String,
  val destinationFolderPath: String,
  val totalTracksCount: Int,
  val copiedTracksCount: Int,
  val failedTracksCount: Int,
  val firstErrorMessage: String? = null,
  val deletedOldSource: Boolean = true,
  val removedOldTrackIds: Set<String> = emptySet(),
  val remainingOldSourceIds: List<String> = emptyList()
)

data class SourceOriginGroup(
  val originKey: String,
  val originLabel: String,
  val sources: List<SavedSourceEntity>
)

/**
 * Pure-Kotlin helper that groups saved sources by their root folder/link origin (`remotePath` prefix)
 * so users can see which Albums came from the same parent link and delete the entire group at once.
 */
object SourceOriginGrouper {
  fun resolveRootOriginLabel(source: SavedSourceEntity): String? {
    val path = source.remotePath?.trim()?.takeIf { it.isNotBlank() } ?: return null
    val segments = path.split('/').map { it.trim() }.filter { it.isNotBlank() }
    return when {
      segments.size >= 3 -> "${segments[0]} / ${segments[1]}"
      segments.size == 2 -> segments[0]
      else -> null
    }
  }

  fun groupByRootOrigin(sources: List<SavedSourceEntity>): Map<String, SourceOriginGroup> {
    val grouped = LinkedHashMap<String, MutableList<SavedSourceEntity>>()
    for (src in sources) {
      val label = resolveRootOriginLabel(src) ?: continue
      val key = label.lowercase()
      grouped.getOrPut(key) { mutableListOf() }.add(src)
    }
    return grouped
      .filterValues { it.size >= 2 }
      .mapValues { (key, list) ->
        SourceOriginGroup(
          originKey = key,
          originLabel = resolveRootOriginLabel(list.first()) ?: key,
          sources = list
        )
      }
  }

  fun isGoogleDriveCopyCandidate(source: SavedSourceEntity): Boolean {
    if (source.sourceType == SourceType.LOCAL_FOLDER.name) return false
    val path = source.remotePath.orEmpty()
    if (path.contains("Music-C Personal", ignoreCase = true)) return false
    val url = source.streamUrl.orEmpty()
    return url.contains("drive.google.com", ignoreCase = true) ||
      url.contains("drive.usercontent.google.com", ignoreCase = true) ||
      path.contains("Google Drive", ignoreCase = true) ||
      !source.cloudAccountId.isNullOrBlank()
  }
}

/**
 * Pure-Kotlin merge helper ensuring Re-scanning an existing cloud folder NEVER loses user state
 * (favorites, play counts, playback progress, offline files, extracted artwork, or edited titles).
 */
object TrackRescanMerger {
  fun mergePreservingUserState(existing: TrackEntity?, incoming: TrackEntity): TrackEntity {
    if (existing == null) return incoming
    val wasActive = existing.deletedAtEpochMs == null
    return incoming.copy(
      title = if (wasActive && existing.title.isNotBlank()) existing.title else incoming.title,
      artist = if (wasActive && existing.artist.isNotBlank()) existing.artist else incoming.artist,
      albumArtist = existing.albumArtist ?: incoming.albumArtist,
      genre = existing.genre ?: incoming.genre,
      durationMs = if (incoming.isCueTrack && incoming.durationMs > 0L) {
        incoming.durationMs
      } else if (existing.durationMs > 0L) {
        existing.durationMs
      } else {
        incoming.durationMs
      },
      fileSizeBytes = if (incoming.fileSizeBytes > 0L) incoming.fileSizeBytes else existing.fileSizeBytes,
      mimeType = incoming.mimeType ?: existing.mimeType,
      bitrateKbps = existing.bitrateKbps ?: incoming.bitrateKbps,
      sampleRateHz = existing.sampleRateHz ?: incoming.sampleRateHz,
      artworkUrl = existing.artworkUrl?.takeIf { it.isNotBlank() } ?: incoming.artworkUrl,
      localFilePath = existing.localFilePath ?: incoming.localFilePath,
      downloadState = existing.downloadState,
      cueStartMs = incoming.cueStartMs ?: existing.cueStartMs,
      cueEndMs = incoming.cueEndMs ?: existing.cueEndMs,
      cueTrackNumber = if (incoming.cueTrackNumber > 0) incoming.cueTrackNumber else existing.cueTrackNumber,
      isFavorite = existing.isFavorite,
      playCount = existing.playCount,
      lastPositionMs = existing.lastPositionMs,
      lastPlayedAtEpochMs = existing.lastPlayedAtEpochMs,
      deletedAtEpochMs = null
    )
  }

  fun mergeBatch(
    existingById: Map<String, TrackEntity>,
    incoming: List<TrackEntity>
  ): Pair<List<TrackEntity>, Int> {
    var newCount = 0
    val merged = incoming.map { track ->
      val prev = existingById[track.id]
      if (prev == null || prev.deletedAtEpochMs != null) {
        newCount++
      }
      mergePreservingUserState(prev, track)
    }
    return merged to newCount
  }
}

class LibraryRepository(
  private val appContext: Context,
  private val database: CloudPulseDatabase
) {
  fun observeAllTracks(): Flow<List<TrackEntity>> = database.trackDao().observeAllTracks()

  fun observeRecentlyPlayed(): Flow<List<TrackEntity>> = database.trackDao().observeRecentlyPlayed()

  fun searchTracks(query: String): Flow<List<TrackEntity>> =
    if (query.isBlank()) database.trackDao().observeAllTracks()
    else database.trackDao().searchTracks(query.trim())

  fun observeSavedSources(): Flow<List<SavedSourceEntity>> =
    database.savedSourceDao().observeActiveSources()

  fun observeCloudAccounts(): Flow<List<CloudAccountEntity>> =
    database.cloudAccountDao().observeActiveAccounts()

  suspend fun upsertCloudAccount(account: CloudAccountEntity) = withContext(Dispatchers.IO) {
    database.cloudAccountDao().upsert(account)
  }

  suspend fun findCloudAccountByProviderId(
    provider: CloudProviderType,
    providerAccountId: String
  ): CloudAccountEntity? = withContext(Dispatchers.IO) {
    database.cloudAccountDao().findByProviderAccountId(provider.dbValue, providerAccountId)
  }

  suspend fun getCloudAccountById(accountId: String): CloudAccountEntity? = withContext(Dispatchers.IO) {
    database.cloudAccountDao().getById(accountId)
  }

  suspend fun getActiveCloudAccounts(provider: CloudProviderType): List<CloudAccountEntity> = withContext(Dispatchers.IO) {
    database.cloudAccountDao().getActiveAccountsByProvider(provider.dbValue)
  }

  suspend fun rebindOrphanedGoogleDriveItems(accountId: String) = withContext(Dispatchers.IO) {
    database.savedSourceDao().rebindOrphanedDriveSources(accountId)
    database.trackDao().rebindOrphanedDriveTracks(accountId)
  }

  suspend fun removeCloudAccount(accountId: String) = withContext(Dispatchers.IO) {
    database.cloudAccountDao().softDelete(accountId)
  }

  fun observeTrackCount(): Flow<Int> = database.trackDao().observeTrackCount()
  fun observeDownloadedCount(): Flow<Int> = database.trackDao().observeDownloadedCount()
  fun observeSourceCount(): Flow<Int> = database.savedSourceDao().observeSourceCount()
  fun observePlaylistCount(): Flow<Int> = database.playlistDao().observePlaylistCount()

  /**
   * Scans device audio via MediaStore and stores tracks into Room DB for unified search & playback.
   * Automatically detects accompanying `.cue` sheets in the same folder and splits full-disc
   * `.flac` / `.wav` / `.ape` images into virtual tracks with exact `cueStartMs` / `cueEndMs`.
   */
  @Suppress("DEPRECATION")
  suspend fun scanLocalAudio(): Result<Int> = withContext(Dispatchers.IO) {
    runCatching {
      val projection = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.ALBUM_ID,
        MediaStore.Audio.Media.DURATION,
        MediaStore.Audio.Media.SIZE,
        MediaStore.Audio.Media.MIME_TYPE,
        MediaStore.Audio.Media.DATA,
        MediaStore.Audio.Media.DISPLAY_NAME
      )
      val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 5000"
      val sortOrder = "${MediaStore.Audio.Media.TITLE} ASC"

      data class LocalScannedEntry(
        val track: TrackEntity,
        val file: File?,
        val fileName: String
      )

      val rawEntries = mutableListOf<LocalScannedEntry>()
      val albumArtBaseUri = Uri.parse("content://media/external/audio/albumart")

      appContext.contentResolver.query(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        projection,
        selection,
        null,
        sortOrder
      )?.use { cursor ->
        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
        val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
        val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
        val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
        val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
        val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
        val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
        val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
        val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
        val displayNameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)

        while (cursor.moveToNext()) {
          val mediaId = cursor.getLong(idCol)
          val contentUri = ContentUris.withAppendedId(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            mediaId
          ).toString()
          val albumId = cursor.getLong(albumIdCol)
          val artworkUri = if (albumId > 0L) {
            ContentUris.withAppendedId(albumArtBaseUri, albumId).toString()
          } else {
            null
          }

          val rawArtist = cursor.getString(artistCol).orEmpty()
          val artist = if (rawArtist.isBlank() || rawArtist == "<unknown>") "Nghệ sĩ chưa rõ" else rawArtist
          val rawAlbum = cursor.getString(albumCol).orEmpty()
          val album = if (rawAlbum.isBlank() || rawAlbum == "<unknown>") "Bộ nhớ máy" else rawAlbum
          val dataPath = if (dataCol >= 0) cursor.getString(dataCol)?.takeIf { it.isNotBlank() } else null
          val localFile = dataPath?.let(::File)?.takeIf { it.exists() && it.isFile }
          val displayName = if (displayNameCol >= 0) {
            cursor.getString(displayNameCol)?.takeIf { it.isNotBlank() }
          } else null

          val track = TrackEntity(
            id = UUID.nameUUIDFromBytes("local:$contentUri".toByteArray()).toString(),
            provider = CloudProviderType.LOCAL.dbValue,
            remoteFileId = contentUri,
            title = cursor.getString(titleCol).orEmpty().ifBlank { "Bài hát #$mediaId" },
            artist = artist,
            album = album,
            durationMs = cursor.getLong(durationCol).coerceAtLeast(0L),
            fileSizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L),
            mimeType = cursor.getString(mimeCol),
            artworkUrl = artworkUri,
            localFilePath = localFile?.absolutePath,
            downloadState = DownloadState.DOWNLOADED.name
          )
          rawEntries += LocalScannedEntry(
            track = track,
            file = localFile,
            fileName = localFile?.name ?: displayName ?: track.title
          )
        }
      }

      val scanned = mutableListOf<TrackEntity>()
      val matchedDiscTrackIds = HashSet<String>()
      val processedCueFiles = HashSet<String>()
      val parsedCuesByDir = HashMap<File, List<Pair<File, CueSheet>>>()

      fun loadDirCues(dir: File): List<Pair<File, CueSheet>> = parsedCuesByDir.getOrPut(dir) {
        val cueFiles = runCatching {
          dir.listFiles { f -> f.isFile && CueSheetMatcher.isCueFileName(f.name) && f.length() in 1L..512_000L }
        }.getOrNull().orEmpty()
        cueFiles.mapNotNull { cueFile ->
          runCatching { CueSheetParser.parse(cueFile.readBytes()).getOrNull() }
            .getOrNull()
            ?.let { cueFile to it }
        }
      }

      // Group entries that have a readable parent directory so sibling .cue files can split full-disc images
      val entriesByDir = rawEntries.filter { it.file?.parentFile != null }.groupBy { it.file!!.parentFile!! }
      for ((dir, dirEntries) in entriesByDir) {
        val cues = loadDirCues(dir)
        if (cues.isEmpty()) continue

        for ((cueFile, sheet) in cues) {
          if (!processedCueFiles.add(cueFile.absolutePath)) continue
          val tracksByRefFile = sheet.tracks.groupBy { it.fileName }
          for ((refFile, cueTracks) in tracksByRefFile) {
            val matched = CueSheetMatcher.matchAudioItem(
              cueFileName = cueFile.name,
              referencedFileName = refFile.ifBlank { null },
              candidates = dirEntries,
              nameOf = { it.fileName },
              totalCueFilesInFolder = cues.size
            )
            if (matched != null && matchedDiscTrackIds.add(matched.track.id)) {
              val subSheet = sheet.copy(tracks = cueTracks)
              scanned += CueAlbumExpander.expandLocalDiscTrack(
                baseTrack = matched.track,
                sheet = subSheet,
                totalDiscDurationMs = matched.track.durationMs.takeIf { it > 0L }
              )
            } else if (matched == null && refFile.isNotBlank()) {
              // Fallback for formats MediaStore skips (e.g. .ape): check direct file next to the .cue
              val refBase = CueSheetParser.extractBaseFileName(refFile)
              val directFile = File(dir, refBase).takeIf { it.exists() && it.isFile }
                ?: dir.listFiles { f ->
                  f.isFile && CueSheetParser.fileStem(f.name).equals(CueSheetParser.fileStem(refBase), ignoreCase = true) &&
                    !CueSheetMatcher.isCueFileName(f.name)
                }?.firstOrNull()
              if (directFile != null) {
                val fileUri = Uri.fromFile(directFile).toString()
                val baseTrack = TrackEntity(
                  id = UUID.nameUUIDFromBytes("local:$fileUri".toByteArray()).toString(),
                  provider = CloudProviderType.LOCAL.dbValue,
                  remoteFileId = fileUri,
                  title = CueSheetParser.fileStem(directFile.name),
                  artist = sheet.albumPerformer?.takeIf { it.isNotBlank() } ?: "Nghệ sĩ chưa rõ",
                  album = sheet.albumTitle?.takeIf { it.isNotBlank() } ?: dir.name.ifBlank { "Bộ nhớ máy" },
                  fileSizeBytes = directFile.length(),
                  mimeType = MegaPublicProvider.guessAudioMimeFromName(directFile.name),
                  localFilePath = directFile.absolutePath,
                  downloadState = DownloadState.DOWNLOADED.name
                )
                scanned += CueAlbumExpander.expandLocalDiscTrack(
                  baseTrack = baseTrack,
                  sheet = sheet.copy(tracks = cueTracks)
                )
              }
            }
          }
        }
      }

      // Append all regular non-CUE tracks, checking large local .flac discs for embedded CUESHEET metadata
      for (entry in rawEntries) {
        if (entry.track.id !in matchedDiscTrackIds) {
          val localFile = entry.file
          val embeddedSheet = if (
            localFile != null && FlacEmbeddedCueReader.isLocalCandidate(localFile, entry.track.durationMs)
          ) {
            FlacEmbeddedCueReader.readFromLocalFile(
              file = localFile,
              fallbackDurationMs = entry.track.durationMs.takeIf { it > 0L }
            )
          } else {
            null
          }
          if (embeddedSheet != null) {
            scanned += CueAlbumExpander.expandLocalDiscTrack(
              baseTrack = entry.track,
              sheet = embeddedSheet,
              totalDiscDurationMs = entry.track.durationMs.takeIf { it > 0L }
            )
          } else {
            scanned += entry.track
          }
        }
      }

      if (scanned.isNotEmpty()) {
        upsertPreservingUserState(scanned)
      }
      scanned.size
    }
  }

  /**
   * Saves a Direct Audio URL or smart single-file share link (Google Drive / Dropbox / Direct)
   * both as a SavedSource and playable Track.
   */
  suspend fun addDirectUrlTrack(
    rawUrl: String,
    customTitle: String = "",
    customArtist: String = ""
  ): Result<TrackEntity> = withContext(Dispatchers.IO) {
    runCatching {
      val resolved = ShareLinkResolver.resolve(rawUrl).getOrThrow()
      val providerType = mapShareSourceToProvider(resolved.source)
      saveSingleExternalTrack(
        provider = providerType,
        streamUri = resolved.streamUrl,
        originalUrl = resolved.originalUrl,
        remoteId = resolved.remoteFileId,
        rawFileName = resolved.suggestedTitle ?: "Nhạc trực tuyến",
        customTitle = customTitle,
        customArtist = customArtist,
        defaultArtist = resolved.source.defaultArtist,
        defaultAlbum = resolved.source.defaultAlbum
      )
    }
  }

  private suspend fun saveSingleExternalTrack(
    provider: CloudProviderType,
    streamUri: String,
    originalUrl: String,
    remoteId: String?,
    rawFileName: String,
    customTitle: String,
    customArtist: String,
    defaultArtist: String,
    defaultAlbum: String,
    sizeBytes: Long = 0L,
    mimeType: String? = null
  ): TrackEntity {
    val cleanBaseName = stripAudioExtension(rawFileName).ifBlank { rawFileName }
    val (parsedArtist, parsedTitle) = splitArtistAndTitle(cleanBaseName, defaultArtist)
    val inferredTitle = customTitle.trim().ifBlank { parsedTitle.ifBlank { "Nhạc trực tuyến" } }
    val artist = customArtist.trim().ifBlank { parsedArtist }

    val sourceId = UUID.nameUUIDFromBytes("source:${provider.dbValue}:$streamUri".toByteArray()).toString()
    val trackId = UUID.nameUUIDFromBytes("track:${provider.dbValue}:$streamUri".toByteArray()).toString()
    val now = System.currentTimeMillis()

    database.savedSourceDao().upsert(
      SavedSourceEntity(
        id = sourceId,
        sourceType = SourceType.DIRECT_URL.dbValue,
        displayName = inferredTitle,
        remoteId = remoteId,
        remotePath = "${provider.displayName} / $inferredTitle",
        streamUrl = originalUrl,
        lastScannedAtEpochMs = now,
        updatedAtEpochMs = now,
        deletedAtEpochMs = null,
        syncState = SyncState.DIRTY.name
      )
    )

    val track = TrackEntity(
      id = trackId,
      savedSourceId = sourceId,
      provider = provider.dbValue,
      remoteFileId = streamUri,
      title = inferredTitle,
      artist = artist,
      album = defaultAlbum,
      fileSizeBytes = sizeBytes,
      mimeType = mimeType,
      updatedAtEpochMs = now,
      deletedAtEpochMs = null,
      syncState = SyncState.DIRTY.name
    )
    database.trackDao().upsert(track)
    return track
  }

  /**
   * Unified entry point for "Thêm Link": handles single audio URLs AND recursive multi-folder Albums
   * across Google Drive, OneDrive, Dropbox, MediaFire, MEGA, Fshare, and Direct HTTPS URLs.
   */
  suspend fun addSharedLinkOrFolder(
    rawUrl: String,
    customTitle: String = "",
    customArtist: String = "",
    googleDriveProvider: GoogleDriveProvider,
    multiHostCloudProvider: MultiHostCloudProvider? = null,
    megaPublicProvider: MegaPublicProvider? = null,
    youTubeProvider: YouTubeProvider? = null,
    mergeSubfoldersIntoParentAlbum: Boolean = false
  ): Result<AddedLinkOutcome> = withContext(Dispatchers.IO) {
    runCatching {
      val resolved = ShareLinkResolver.resolve(rawUrl).getOrThrow()

      when (resolved.source) {
        ShareLinkSource.GOOGLE_DRIVE_FOLDER -> {
          val folderId = resolved.remoteFileId
            ?: throw IllegalArgumentException("Không tìm thấy Folder ID trong link Google Drive.")

          // 1. Try connected Google Drive OAuth account first (supports private + multi-subfolders)
          val connectedDriveAccounts = database.cloudAccountDao()
            .getActiveAccountsByProvider(CloudProviderType.GOOGLE_DRIVE.dbValue)
            .filter { googleDriveProvider.hasValidStoredSession(it.id) }

          for (account in connectedDriveAccounts) {
            val remoteFolderName = googleDriveProvider.getFolderName(account.id, folderId)
              .getOrDefault("Thư mục Google Drive")
            val scannedAlbums = googleDriveProvider.listFolderAlbumsRecursive(
              accountId = account.id,
              rootFolderId = folderId,
              rootFolderName = remoteFolderName,
              rootPath = "Google Drive / $remoteFolderName"
            ).getOrNull()

            if (!scannedAlbums.isNullOrEmpty()) {
              val resolvedAlbums = if (mergeSubfoldersIntoParentAlbum) {
                FolderAlbumPlanner.flattenToSingleParentAlbum(
                  folderAlbums = scannedAlbums,
                  rootFolderId = folderId,
                  rootFolderName = remoteFolderName,
                  rootPath = "Google Drive / $remoteFolderName",
                  customSingleAlbumTitle = customTitle
                )
              } else {
                FolderAlbumPlanner.resolveDisplayNames(scannedAlbums, customTitle)
              }
              val savedTracks = saveCloudFolderAlbums(
                account = account,
                folderAlbums = resolvedAlbums,
                artistOverride = customArtist.trim(),
                cueDownloader = { cueItem ->
                  googleDriveProvider.downloadSmallFileBytes(cueItem.remoteId, accountId = account.id)
                }
              ).getOrThrow()
              return@runCatching AddedLinkOutcome(
                sourceTitle = resolvedAlbums.first().folderName,
                tracks = savedTracks,
                isFolder = true,
                albumCount = resolvedAlbums.size,
                providerName = CloudProviderType.GOOGLE_DRIVE.displayName
              )
            }
          }

          // 2. Fallback to publicly shared Google Drive folder tree
          val publicAlbums = googleDriveProvider.scanPublicSharedFolderAlbums(
            rootFolderId = folderId
          ).getOrThrow()

          if (publicAlbums.isEmpty()) {
            throw IllegalStateException(
              "Không tìm thấy file nhạc hỗ trợ (mp3, flac, m4a, ogg, wav, opus, aac) trong thư mục này. " +
                "Hãy đảm bảo thư mục đã bật chia sẻ \"Bất kỳ ai có liên kết\" hoặc đăng nhập Google Drive trong tab Nguồn Cloud."
            )
          }

          val resolvedAlbums = if (mergeSubfoldersIntoParentAlbum) {
            val inferredRoot = publicAlbums.firstOrNull()?.folderPath
              ?.split('/')?.map { it.trim() }?.filter { it.isNotBlank() }?.getOrNull(1)
              ?: publicAlbums.firstOrNull()?.folderName
              ?: "Thư mục Google Drive"
            FolderAlbumPlanner.flattenToSingleParentAlbum(
              folderAlbums = publicAlbums,
              rootFolderId = folderId,
              rootFolderName = inferredRoot,
              rootPath = "Google Drive (Chia sẻ) / $inferredRoot",
              customSingleAlbumTitle = customTitle
            )
          } else {
            FolderAlbumPlanner.resolveDisplayNames(publicAlbums, customTitle)
          }
          val savedTracks = savePublicDriveFolderAlbums(
            folderAlbums = resolvedAlbums,
            originalRootUrl = resolved.originalUrl,
            customArtist = customArtist.trim(),
            cueDownloader = { cueItem ->
              googleDriveProvider.downloadSmallFileBytes(cueItem.remoteId, accountId = null)
            }
          ).getOrThrow()

          AddedLinkOutcome(
            sourceTitle = resolvedAlbums.first().folderName,
            tracks = savedTracks,
            isFolder = true,
            albumCount = resolvedAlbums.size,
            providerName = CloudProviderType.GOOGLE_DRIVE.displayName
          )
        }

        ShareLinkSource.ONEDRIVE_SHARE, ShareLinkSource.ONEDRIVE_FOLDER -> {
          val provider = multiHostCloudProvider
            ?: throw IllegalStateException("Chưa khởi tạo bộ kết nối OneDrive.")
          when (val inspection = provider.inspectOneDriveShare(resolved.originalUrl).getOrThrow()) {
            is OneDriveShareInspection.SingleFile -> {
              val item = inspection.item
              val track = saveSingleExternalTrack(
                provider = CloudProviderType.ONEDRIVE,
                streamUri = item.remoteId,
                originalUrl = resolved.originalUrl,
                remoteId = item.remoteId,
                rawFileName = item.name,
                customTitle = customTitle,
                customArtist = customArtist,
                defaultArtist = ShareLinkSource.ONEDRIVE_SHARE.defaultArtist,
                defaultAlbum = ShareLinkSource.ONEDRIVE_SHARE.defaultAlbum,
                sizeBytes = item.sizeBytes,
                mimeType = item.mimeType
              )
              AddedLinkOutcome(
                sourceTitle = track.title,
                tracks = listOf(track),
                isFolder = false,
                providerName = CloudProviderType.ONEDRIVE.displayName
              )
            }
            is OneDriveShareInspection.FolderAlbums -> {
              if (inspection.albums.isEmpty()) {
                throw IllegalStateException("Không tìm thấy file nhạc hỗ trợ trong thư mục OneDrive này.")
              }
              val resolvedAlbums = if (mergeSubfoldersIntoParentAlbum) {
                val rootName = inspection.albums.firstOrNull()?.folderPath
                  ?.split('/')?.map { it.trim() }?.filter { it.isNotBlank() }?.getOrNull(1)
                  ?: inspection.albums.firstOrNull()?.folderName ?: "OneDrive"
                FolderAlbumPlanner.flattenToSingleParentAlbum(
                  folderAlbums = inspection.albums,
                  rootFolderId = resolved.remoteFileId ?: inspection.albums.first().folderId,
                  rootFolderName = rootName,
                  rootPath = "OneDrive / $rootName",
                  customSingleAlbumTitle = customTitle
                )
              } else {
                FolderAlbumPlanner.resolveDisplayNames(inspection.albums, customTitle)
              }
              val savedTracks = saveExternalFolderAlbums(
                provider = CloudProviderType.ONEDRIVE,
                folderAlbums = resolvedAlbums,
                originalRootUrl = resolved.originalUrl,
                customArtist = customArtist.trim(),
                cueDownloader = { cueItem -> provider.downloadSmallFileBytes(cueItem.remoteId) }
              ).getOrThrow()
              AddedLinkOutcome(
                sourceTitle = resolvedAlbums.first().folderName,
                tracks = savedTracks,
                isFolder = true,
                albumCount = resolvedAlbums.size,
                providerName = CloudProviderType.ONEDRIVE.displayName
              )
            }
          }
        }

        ShareLinkSource.DROPBOX_FOLDER -> {
          throw IllegalStateException(
            "Dropbox hiện không cung cấp API liệt kê thư mục công khai nếu chưa đăng nhập tài khoản Dropbox. " +
              "Bạn có thể dán link từng file Dropbox (tự chuyển raw=1) hoặc dùng thư mục Google Drive / OneDrive / MEGA / MediaFire / Fshare để quét cả Album tự động!"
          )
        }

        ShareLinkSource.MEDIAFIRE_FILE -> {
          val quickKey = resolved.remoteFileId
          val metaItem = if (!quickKey.isNullOrBlank() && multiHostCloudProvider != null) {
            multiHostCloudProvider.resolveMediaFireFileInfo(quickKey).getOrNull()
          } else null
          val track = saveSingleExternalTrack(
            provider = CloudProviderType.MEDIAFIRE,
            streamUri = metaItem?.remoteId ?: resolved.streamUrl,
            originalUrl = resolved.originalUrl,
            remoteId = quickKey,
            rawFileName = metaItem?.name ?: resolved.suggestedTitle ?: "MediaFire",
            customTitle = customTitle,
            customArtist = customArtist,
            defaultArtist = ShareLinkSource.MEDIAFIRE_FILE.defaultArtist,
            defaultAlbum = ShareLinkSource.MEDIAFIRE_FILE.defaultAlbum,
            sizeBytes = metaItem?.sizeBytes ?: 0L,
            mimeType = metaItem?.mimeType
          )
          AddedLinkOutcome(
            sourceTitle = track.title,
            tracks = listOf(track),
            isFolder = false,
            providerName = CloudProviderType.MEDIAFIRE.displayName
          )
        }

        ShareLinkSource.MEDIAFIRE_FOLDER -> {
          val provider = multiHostCloudProvider
            ?: throw IllegalStateException("Chưa khởi tạo bộ kết nối MediaFire.")
          val folderKey = resolved.remoteFileId
            ?: throw IllegalArgumentException("Không tìm thấy mã thư mục MediaFire.")
          val scannedAlbums = provider.scanMediaFireFolderAlbums(folderKey).getOrThrow()
          if (scannedAlbums.isEmpty()) {
            throw IllegalStateException("Không tìm thấy file nhạc hỗ trợ trong thư mục MediaFire này.")
          }
          val resolvedAlbums = if (mergeSubfoldersIntoParentAlbum) {
            val rootName = scannedAlbums.firstOrNull()?.folderPath
              ?.split('/')?.map { it.trim() }?.filter { it.isNotBlank() }?.getOrNull(1)
              ?: scannedAlbums.firstOrNull()?.folderName ?: "MediaFire"
            FolderAlbumPlanner.flattenToSingleParentAlbum(
              folderAlbums = scannedAlbums,
              rootFolderId = folderKey,
              rootFolderName = rootName,
              rootPath = "MediaFire / $rootName",
              customSingleAlbumTitle = customTitle
            )
          } else {
            FolderAlbumPlanner.resolveDisplayNames(scannedAlbums, customTitle)
          }
          val savedTracks = saveExternalFolderAlbums(
            provider = CloudProviderType.MEDIAFIRE,
            folderAlbums = resolvedAlbums,
            originalRootUrl = resolved.originalUrl,
            customArtist = customArtist.trim(),
            cueDownloader = { cueItem -> provider.downloadSmallFileBytes(cueItem.remoteId) }
          ).getOrThrow()
          AddedLinkOutcome(
            sourceTitle = resolvedAlbums.first().folderName,
            tracks = savedTracks,
            isFolder = true,
            albumCount = resolvedAlbums.size,
            providerName = CloudProviderType.MEDIAFIRE.displayName
          )
        }

        ShareLinkSource.MEGA_FILE -> {
          val mega = megaPublicProvider
            ?: throw IllegalStateException("Chưa khởi tạo bộ kết nối MEGA.")
          val fileId = resolved.remoteFileId
            ?: throw IllegalArgumentException("Không tìm thấy File ID trong link MEGA.")
          val fileKey = resolved.extraKey
            ?: throw IllegalArgumentException("Link MEGA bị thiếu khóa giải mã (#key).")
          val item = mega.resolveSingleFile(fileId, fileKey).getOrThrow()
          val track = saveSingleExternalTrack(
            provider = CloudProviderType.MEGA,
            streamUri = item.remoteId,
            originalUrl = resolved.originalUrl,
            remoteId = fileId,
            rawFileName = item.name,
            customTitle = customTitle,
            customArtist = customArtist,
            defaultArtist = ShareLinkSource.MEGA_FILE.defaultArtist,
            defaultAlbum = ShareLinkSource.MEGA_FILE.defaultAlbum,
            sizeBytes = item.sizeBytes,
            mimeType = item.mimeType
          )
          AddedLinkOutcome(
            sourceTitle = track.title,
            tracks = listOf(track),
            isFolder = false,
            providerName = CloudProviderType.MEGA.displayName
          )
        }

        ShareLinkSource.MEGA_FOLDER -> {
          val mega = megaPublicProvider
            ?: throw IllegalStateException("Chưa khởi tạo bộ kết nối MEGA.")
          val folderId = resolved.remoteFileId
            ?: throw IllegalArgumentException("Không tìm thấy Folder ID trong link MEGA.")
          val folderKey = resolved.extraKey
            ?: throw IllegalArgumentException("Link thư mục MEGA bị thiếu khóa giải mã (#key).")
          val scannedAlbums = mega.scanPublicFolderAlbums(folderId, folderKey).getOrThrow()
          if (scannedAlbums.isEmpty()) {
            throw IllegalStateException("Không tìm thấy file nhạc hỗ trợ trong thư mục MEGA này.")
          }
          val resolvedAlbums = if (mergeSubfoldersIntoParentAlbum) {
            val rootName = scannedAlbums.firstOrNull()?.folderPath
              ?.split('/')?.map { it.trim() }?.filter { it.isNotBlank() }?.getOrNull(1)
              ?: scannedAlbums.firstOrNull()?.folderName ?: "MEGA"
            FolderAlbumPlanner.flattenToSingleParentAlbum(
              folderAlbums = scannedAlbums,
              rootFolderId = folderId,
              rootFolderName = rootName,
              rootPath = "MEGA / $rootName",
              customSingleAlbumTitle = customTitle
            )
          } else {
            FolderAlbumPlanner.resolveDisplayNames(scannedAlbums, customTitle)
          }
          val savedTracks = saveExternalFolderAlbums(
            provider = CloudProviderType.MEGA,
            folderAlbums = resolvedAlbums,
            originalRootUrl = resolved.originalUrl,
            customArtist = customArtist.trim(),
            cueDownloader = { cueItem -> mega.downloadSmallDecryptedFileBytes(cueItem.remoteId) }
          ).getOrThrow()
          AddedLinkOutcome(
            sourceTitle = resolvedAlbums.first().folderName,
            tracks = savedTracks,
            isFolder = true,
            albumCount = resolvedAlbums.size,
            providerName = CloudProviderType.MEGA.displayName
          )
        }

        ShareLinkSource.FSHARE_FILE -> {
          val code = resolved.remoteFileId
            ?: throw IllegalArgumentException("Không tìm thấy mã file Fshare.")
          val pageTitle = multiHostCloudProvider?.resolveFshareFileTitle(code)
          val track = saveSingleExternalTrack(
            provider = CloudProviderType.FSHARE,
            streamUri = resolved.streamUrl,
            originalUrl = resolved.originalUrl,
            remoteId = code,
            rawFileName = pageTitle ?: resolved.suggestedTitle ?: "Fshare ($code)",
            customTitle = customTitle,
            customArtist = customArtist,
            defaultArtist = ShareLinkSource.FSHARE_FILE.defaultArtist,
            defaultAlbum = ShareLinkSource.FSHARE_FILE.defaultAlbum
          )
          val notice = if (multiHostCloudProvider?.hasFshareCredentials() == false) {
            "Đã lưu bài Fshare! Hãy đăng nhập Fshare VIP ở tab Nguồn Cloud để phát tốc độ cao."
          } else null
          AddedLinkOutcome(
            sourceTitle = track.title,
            tracks = listOf(track),
            isFolder = false,
            providerName = CloudProviderType.FSHARE.displayName,
            notice = notice
          )
        }

        ShareLinkSource.FSHARE_FOLDER -> {
          val provider = multiHostCloudProvider
            ?: throw IllegalStateException("Chưa khởi tạo bộ kết nối Fshare.")
          val folderCode = resolved.remoteFileId
            ?: throw IllegalArgumentException("Không tìm thấy mã thư mục Fshare.")
          val scannedAlbums = provider.scanFshareFolderAlbums(folderCode).getOrThrow()
          if (scannedAlbums.isEmpty()) {
            throw IllegalStateException("Không tìm thấy file nhạc hỗ trợ trong thư mục Fshare này.")
          }
          val resolvedAlbums = if (mergeSubfoldersIntoParentAlbum) {
            val rootName = scannedAlbums.firstOrNull()?.folderPath
              ?.split('/')?.map { it.trim() }?.filter { it.isNotBlank() }?.getOrNull(1)
              ?: scannedAlbums.firstOrNull()?.folderName ?: "Fshare"
            FolderAlbumPlanner.flattenToSingleParentAlbum(
              folderAlbums = scannedAlbums,
              rootFolderId = folderCode,
              rootFolderName = rootName,
              rootPath = "Fshare / $rootName",
              customSingleAlbumTitle = customTitle
            )
          } else {
            FolderAlbumPlanner.resolveDisplayNames(scannedAlbums, customTitle)
          }
          val savedTracks = saveExternalFolderAlbums(
            provider = CloudProviderType.FSHARE,
            folderAlbums = resolvedAlbums,
            originalRootUrl = resolved.originalUrl,
            customArtist = customArtist.trim(),
            cueDownloader = { cueItem -> provider.downloadSmallFileBytes(cueItem.remoteId) }
          ).getOrThrow()
          val notice = if (!provider.hasFshareCredentials()) {
            "Đã quét xong ${resolvedAlbums.size} Album Fshare (${savedTracks.size} bài). Đăng nhập tài khoản Fshare VIP trong tab Nguồn Cloud để phát nhạc!"
          } else null
          AddedLinkOutcome(
            sourceTitle = resolvedAlbums.first().folderName,
            tracks = savedTracks,
            isFolder = true,
            albumCount = resolvedAlbums.size,
            providerName = CloudProviderType.FSHARE.displayName,
            notice = notice,
            autoPlay = notice == null
          )
        }

        ShareLinkSource.YOUTUBE_VIDEO -> {
          val ytProvider = youTubeProvider
            ?: throw IllegalStateException("Chưa khởi tạo trình trích xuất YouTube.")
          val videoId = resolved.remoteFileId
            ?: throw IllegalArgumentException("Không tìm thấy mã video YouTube.")
          val meta = ytProvider.extractVideoMetadata(videoId).getOrThrow()
          val now = System.currentTimeMillis()
          val effectiveTitle = customTitle.trim().ifBlank { meta.title }
          val effectiveArtist = customArtist.trim().ifBlank { meta.artist }
          val effectiveAlbum = meta.uploaderName.trim().ifBlank { "YouTube" }
          val sourceId = UUID.nameUUIDFromBytes("source:youtube_video:$videoId".toByteArray()).toString()
          val trackId = UUID.nameUUIDFromBytes("track:youtube:$videoId".toByteArray()).toString()

          database.savedSourceDao().upsert(
            SavedSourceEntity(
              id = sourceId,
              cloudAccountId = null,
              sourceType = SourceType.DIRECT_URL.dbValue,
              displayName = effectiveTitle,
              remoteId = videoId,
              remotePath = "YouTube / $effectiveAlbum",
              streamUrl = resolved.originalUrl,
              autoSync = false,
              lastScannedAtEpochMs = now,
              updatedAtEpochMs = now,
              deletedAtEpochMs = null,
              syncState = SyncState.DIRTY.name
            )
          )

          val incoming = TrackEntity(
            id = trackId,
            savedSourceId = sourceId,
            cloudAccountId = null,
            provider = CloudProviderType.YOUTUBE.dbValue,
            remoteFileId = YouTubeUriCodec.buildVideoUri(videoId),
            title = effectiveTitle,
            artist = effectiveArtist,
            album = effectiveAlbum,
            durationMs = meta.durationMs,
            mimeType = meta.bestAudio.mimeType,
            bitrateKbps = meta.bestAudio.bitrateKbps,
            sampleRateHz = meta.bestAudio.sampleRateHz,
            artworkUrl = meta.thumbnailUrl,
            updatedAtEpochMs = now,
            deletedAtEpochMs = null,
            syncState = SyncState.DIRTY.name
          )
          val (merged, _) = upsertPreservingUserState(listOf(incoming))
          val captionHint = if (meta.captions.isNotEmpty()) " • Có phụ đề đồng bộ" else ""
          AddedLinkOutcome(
            sourceTitle = effectiveTitle,
            tracks = merged,
            isFolder = false,
            providerName = CloudProviderType.YOUTUBE.displayName,
            notice = "Chất lượng tốt nhất: ${meta.bestAudio.qualityLabel}$captionHint"
          )
        }

        ShareLinkSource.YOUTUBE_PLAYLIST -> {
          val ytProvider = youTubeProvider
            ?: throw IllegalStateException("Chưa khởi tạo trình trích xuất YouTube.")
          val playlistId = resolved.remoteFileId
            ?: throw IllegalArgumentException("Không tìm thấy mã Playlist YouTube.")
          val scan = ytProvider.scanPlaylist(resolved.originalUrl, playlistId).getOrThrow()
          val now = System.currentTimeMillis()
          val albumName = customTitle.trim().ifBlank { scan.playlistTitle }
          val sourceId = UUID.nameUUIDFromBytes("source:youtube_playlist:$playlistId".toByteArray()).toString()

          database.savedSourceDao().upsert(
            SavedSourceEntity(
              id = sourceId,
              cloudAccountId = null,
              sourceType = SourceType.PLAYLIST_URL.dbValue,
              displayName = albumName,
              remoteId = playlistId,
              remotePath = "YouTube / $albumName",
              streamUrl = resolved.originalUrl,
              autoSync = true,
              lastScannedAtEpochMs = now,
              updatedAtEpochMs = now,
              deletedAtEpochMs = null,
              syncState = SyncState.DIRTY.name
            )
          )

          val incomingTracks = scan.items.map { item ->
            TrackEntity(
              id = UUID.nameUUIDFromBytes("track:youtube:${item.videoId}".toByteArray()).toString(),
              savedSourceId = sourceId,
              cloudAccountId = null,
              provider = CloudProviderType.YOUTUBE.dbValue,
              remoteFileId = YouTubeUriCodec.buildVideoUri(item.videoId),
              title = item.title,
              artist = customArtist.trim().ifBlank { item.artist },
              album = albumName,
              durationMs = item.durationMs,
              mimeType = "audio/webm; codecs=opus",
              bitrateKbps = 160,
              sampleRateHz = 48_000,
              artworkUrl = item.thumbnailUrl,
              updatedAtEpochMs = now,
              deletedAtEpochMs = null,
              syncState = SyncState.DIRTY.name
            )
          }
          val (merged, _) = upsertPreservingUserState(incomingTracks)
          AddedLinkOutcome(
            sourceTitle = albumName,
            tracks = merged,
            isFolder = true,
            albumCount = 1,
            providerName = CloudProviderType.YOUTUBE.displayName,
            notice = "Đã nhập Playlist YouTube (${merged.size} bài) — tự chọn âm thanh cao nhất & phụ đề khi phát."
          )
        }

        else -> {
          val track = addDirectUrlTrack(rawUrl, customTitle, customArtist).getOrThrow()
          AddedLinkOutcome(
            sourceTitle = track.title,
            tracks = listOf(track),
            isFolder = false,
            providerName = mapShareSourceToProvider(resolved.source).displayName
          )
        }
      }
    }
  }

  /**
   * Saves scanned folder albums from external multi-host providers (OneDrive, MediaFire, MEGA, Fshare)
   * so each subfolder containing music becomes its own independent `SavedSourceEntity` and Album.
   */
  suspend fun saveExternalFolderAlbums(
    provider: CloudProviderType,
    folderAlbums: List<ScannedFolderAlbum>,
    originalRootUrl: String,
    customArtist: String = "",
    cueDownloader: (suspend (CloudItem) -> ByteArray?)? = null
  ): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
    runCatching {
      val now = System.currentTimeMillis()
      val allSaved = mutableListOf<TrackEntity>()
      val fallbackArtist = customArtist.ifBlank { provider.displayName }

      for (folderAlbum in folderAlbums) {
        val sourceId = UUID.nameUUIDFromBytes(
          "source:${provider.dbValue}_folder:${folderAlbum.folderId}".toByteArray()
        ).toString()

        database.savedSourceDao().upsert(
          SavedSourceEntity(
            id = sourceId,
            cloudAccountId = null,
            sourceType = SourceType.FOLDER.dbValue,
            displayName = folderAlbum.folderName,
            remoteId = folderAlbum.folderId,
            remotePath = folderAlbum.folderPath,
            streamUrl = originalRootUrl,
            autoSync = true,
            lastScannedAtEpochMs = now,
            updatedAtEpochMs = now,
            deletedAtEpochMs = null,
            syncState = SyncState.DIRTY.name
          )
        )

        val parsedCues = downloadAndParseCues(folderAlbum.cueItems, cueDownloader, folderAlbum.audioItems)
        val tracks = CueAlbumExpander.expandCloudFolder(
          audioItems = folderAlbum.audioItems,
          parsedCues = parsedCues,
          defaultAlbumName = folderAlbum.folderName,
          fallbackArtist = fallbackArtist,
          artistOverride = customArtist
        ) { item ->
          val cleanBaseName = stripAudioExtension(item.name)
          val (parsedArtist, parsedTitle) = splitArtistAndTitle(cleanBaseName, fallbackArtist)
          TrackEntity(
            id = UUID.nameUUIDFromBytes("track:${provider.dbValue}:${item.remoteId}".toByteArray()).toString(),
            savedSourceId = sourceId,
            cloudAccountId = null,
            provider = provider.dbValue,
            remoteFileId = item.remoteId,
            title = parsedTitle,
            artist = if (customArtist.isNotBlank()) customArtist else parsedArtist,
            album = folderAlbum.folderName,
            fileSizeBytes = item.sizeBytes,
            mimeType = item.mimeType,
            updatedAtEpochMs = now,
            deletedAtEpochMs = null,
            syncState = SyncState.DIRTY.name
          )
        }

        if (tracks.isNotEmpty()) {
          val (merged, _) = upsertPreservingUserState(tracks)
          allSaved += merged
        }
      }

      if (allSaved.isEmpty()) {
        throw IllegalStateException("Không có bài hát nào để lưu.")
      }
      allSaved
    }
  }

  private fun mapShareSourceToProvider(source: ShareLinkSource): CloudProviderType = when (source) {
    ShareLinkSource.GOOGLE_DRIVE_SHARE, ShareLinkSource.GOOGLE_DRIVE_FOLDER -> CloudProviderType.GOOGLE_DRIVE
    ShareLinkSource.ONEDRIVE_SHARE, ShareLinkSource.ONEDRIVE_FOLDER -> CloudProviderType.ONEDRIVE
    ShareLinkSource.DROPBOX_SHARE, ShareLinkSource.DROPBOX_FOLDER -> CloudProviderType.DROPBOX
    ShareLinkSource.MEDIAFIRE_FILE, ShareLinkSource.MEDIAFIRE_FOLDER -> CloudProviderType.MEDIAFIRE
    ShareLinkSource.MEGA_FILE, ShareLinkSource.MEGA_FOLDER -> CloudProviderType.MEGA
    ShareLinkSource.FSHARE_FILE, ShareLinkSource.FSHARE_FOLDER -> CloudProviderType.FSHARE
    ShareLinkSource.YOUTUBE_VIDEO, ShareLinkSource.YOUTUBE_PLAYLIST -> CloudProviderType.YOUTUBE
    ShareLinkSource.DIRECT_URL -> CloudProviderType.DIRECT_URL
  }

  private suspend fun findUsableDriveAccount(
    preferredAccountId: String?,
    googleDriveProvider: GoogleDriveProvider
  ): CloudAccountEntity? {
    if (!preferredAccountId.isNullOrBlank() && googleDriveProvider.hasValidStoredSession(preferredAccountId)) {
      database.cloudAccountDao().getById(preferredAccountId)?.let { return it }
    }
    val activeDriveAccounts = database.cloudAccountDao()
      .getActiveAccountsByProvider(CloudProviderType.GOOGLE_DRIVE.dbValue)
    return activeDriveAccounts.firstOrNull { googleDriveProvider.hasValidStoredSession(it.id) }
  }

  /**
   * Scans newly synced sources (e.g., added via Phone or PC Web Companion with `lastScannedAtEpochMs == null`)
   * into local Room tracks using the authenticated Drive or multi-host scanners, and stamps
   * local `lastScannedAtEpochMs` so they are not re-scanned repeatedly.
   */
  suspend fun materializeUnscannedSyncedSources(
    sources: List<SavedSourceEntity>,
    googleDriveProvider: GoogleDriveProvider,
    multiHostCloudProvider: MultiHostCloudProvider,
    megaPublicProvider: MegaPublicProvider,
    youTubeProvider: YouTubeProvider? = null
  ): Pair<Int, Int> = withContext(Dispatchers.IO) {
    var scannedSources = 0
    var totalTracks = 0
    for (src in sources) {
      val remoteFolderId = src.remoteId?.trim()?.takeIf { it.isNotBlank() && !it.contains(':') }
      val isPersonalDrive = SyncConflictResolver.isPersonalGoogleDriveSource(
        cloudAccountId = src.cloudAccountId,
        sourceType = src.sourceType,
        remoteId = src.remoteId,
        remotePath = src.remotePath,
        streamUrl = src.streamUrl
      )

      // 1. Personal Google Drive source: scan with ANY valid local Drive account (independent of Phone's UUID)
      if (isPersonalDrive && remoteFolderId != null) {
        val driveAccount = findUsableDriveAccount(src.cloudAccountId, googleDriveProvider)
        if (driveAccount != null) {
          val scannedAlbums = googleDriveProvider.listFolderAlbumsRecursive(
            accountId = driveAccount.id,
            rootFolderId = remoteFolderId,
            rootFolderName = src.displayName,
            rootPath = src.remotePath ?: "Google Drive / ${src.displayName}"
          ).getOrNull()
          if (!scannedAlbums.isNullOrEmpty()) {
            val resolvedAlbums = FolderAlbumPlanner.resolveDisplayNames(scannedAlbums, src.displayName)
            val savedTracks = saveCloudFolderAlbums(
              account = driveAccount,
              folderAlbums = resolvedAlbums,
              overrideRootSourceId = src.id,
              rootFolderId = remoteFolderId,
              preserveRootSyncStateSynced = true,
              cueDownloader = { cueItem ->
                googleDriveProvider.downloadSmallFileBytes(cueItem.remoteId, accountId = driveAccount.id)
              }
            ).getOrNull()
            if (!savedTracks.isNullOrEmpty()) {
              val now = System.currentTimeMillis()
              database.savedSourceDao().updateLocalLastScannedAt(src.id, now)
              scannedSources++
              totalTracks += savedTracks.size
              continue
            }
          }
        }
      }

      // 2. Fallback: public shared link / multi-host URL source
      val url = src.streamUrl?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
        ?: remoteFolderId?.let { "https://drive.google.com/drive/folders/$it" }
        ?: continue
      val customTitle = src.displayName.trim().takeIf {
        it.isNotBlank() &&
          !it.startsWith("Nguồn ", ignoreCase = true) &&
          !it.startsWith("http", ignoreCase = true)
      }.orEmpty()

      val outcome = addSharedLinkOrFolder(
        rawUrl = url,
        customTitle = customTitle,
        customArtist = "",
        googleDriveProvider = googleDriveProvider,
        multiHostCloudProvider = multiHostCloudProvider,
        megaPublicProvider = megaPublicProvider,
        youTubeProvider = youTubeProvider
      ).getOrNull()

      if (outcome != null && outcome.tracks.isNotEmpty()) {
        val now = System.currentTimeMillis()
        database.savedSourceDao().updateLocalLastScannedAt(src.id, now)
        scannedSources++
        totalTracks += outcome.tracks.size
      }
    }
    scannedSources to totalTracks
  }

  /**
   * Saves multiple publicly shared Google Drive subfolders so each music folder becomes
   * its own independent `SavedSourceEntity` and Album.
   */
  suspend fun savePublicDriveFolderAlbums(
    folderAlbums: List<ScannedFolderAlbum>,
    originalRootUrl: String,
    customArtist: String = "",
    cueDownloader: (suspend (CloudItem) -> ByteArray?)? = null
  ): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
    runCatching {
      val allSaved = mutableListOf<TrackEntity>()
      for (folderAlbum in folderAlbums) {
        val tracks = savePublicDriveFolderSource(
          folderId = folderAlbum.folderId,
          folderName = folderAlbum.folderName,
          originalUrl = "https://drive.google.com/drive/folders/${folderAlbum.folderId}",
          customArtist = customArtist,
          audioItems = folderAlbum.audioItems,
          remotePath = folderAlbum.folderPath,
          cueItems = folderAlbum.cueItems,
          cueDownloader = cueDownloader
        ).getOrThrow()
        allSaved += tracks
      }
      if (allSaved.isEmpty() && originalRootUrl.isBlank()) {
        throw IllegalStateException("Không có bài hát nào để lưu.")
      }
      allSaved
    }
  }

  /**
   * Saves a publicly shared Google Drive folder (no OAuth login required) into `saved_sources` + `tracks`.
   */
  suspend fun savePublicDriveFolderSource(
    folderId: String,
    folderName: String,
    originalUrl: String,
    customArtist: String = "",
    audioItems: List<CloudItem>,
    remotePath: String = "Google Drive (Chia sẻ) / $folderName",
    cueItems: List<CloudItem> = emptyList(),
    cueDownloader: (suspend (CloudItem) -> ByteArray?)? = null
  ): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
    runCatching {
      val now = System.currentTimeMillis()
      val sourceId = UUID.nameUUIDFromBytes("source:gdrive_public_folder:$folderId".toByteArray()).toString()

      database.savedSourceDao().upsert(
        SavedSourceEntity(
          id = sourceId,
          cloudAccountId = null,
          sourceType = SourceType.FOLDER.dbValue,
          displayName = folderName,
          remoteId = folderId,
          remotePath = remotePath,
          streamUrl = originalUrl,
          autoSync = true,
          lastScannedAtEpochMs = now,
          updatedAtEpochMs = now,
          deletedAtEpochMs = null,
          syncState = SyncState.DIRTY.name
        )
      )

      val fallbackArtist = customArtist.ifBlank { "Google Drive (Chia sẻ)" }
      val parsedCues = downloadAndParseCues(cueItems, cueDownloader, audioItems)
      val tracks = CueAlbumExpander.expandCloudFolder(
        audioItems = audioItems,
        parsedCues = parsedCues,
        defaultAlbumName = folderName,
        fallbackArtist = fallbackArtist,
        artistOverride = customArtist
      ) { item ->
        val streamUrl = ShareLinkResolver.buildGoogleDriveDirectDownloadUrl(item.remoteId)
        val cleanBaseName = stripAudioExtension(item.name)
        val (parsedArtist, parsedTitle) = splitArtistAndTitle(cleanBaseName, fallbackArtist)
        TrackEntity(
          id = UUID.nameUUIDFromBytes("track:direct:$streamUrl".toByteArray()).toString(),
          savedSourceId = sourceId,
          cloudAccountId = null,
          provider = CloudProviderType.DIRECT_URL.dbValue,
          remoteFileId = streamUrl,
          title = parsedTitle,
          artist = if (customArtist.isNotBlank()) customArtist else parsedArtist,
          album = folderName,
          fileSizeBytes = item.sizeBytes,
          mimeType = item.mimeType,
          updatedAtEpochMs = now
        )
      }

      if (tracks.isNotEmpty()) {
        val (merged, _) = upsertPreservingUserState(tracks)
        return@runCatching merged
      }
      tracks
    }
  }

  /**
   * Saves multiple authenticated cloud subfolders so each music folder maps to its own Album.
   */
  suspend fun saveCloudFolderAlbums(
    account: CloudAccountEntity,
    folderAlbums: List<ScannedFolderAlbum>,
    artistOverride: String = "",
    overrideRootSourceId: String? = null,
    rootFolderId: String? = null,
    preserveRootSyncStateSynced: Boolean = false,
    cueDownloader: (suspend (CloudItem) -> ByteArray?)? = null
  ): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
    runCatching {
      val allSaved = mutableListOf<TrackEntity>()
      for (folderAlbum in folderAlbums) {
        val isRootMatch = !overrideRootSourceId.isNullOrBlank() &&
          ((!rootFolderId.isNullOrBlank() && folderAlbum.folderId == rootFolderId) || folderAlbums.size == 1)
        val tracks = saveCloudFolderSourceAndReturnTracks(
          account = account,
          folderId = folderAlbum.folderId,
          folderName = folderAlbum.folderName,
          folderPath = folderAlbum.folderPath,
          audioItems = folderAlbum.audioItems,
          artistOverride = artistOverride,
          overrideSourceId = if (isRootMatch) overrideRootSourceId else null,
          preserveSyncStateSynced = isRootMatch && preserveRootSyncStateSynced,
          cueItems = folderAlbum.cueItems,
          cueDownloader = cueDownloader
        ).getOrThrow()
        allSaved += tracks
      }
      allSaved
    }
  }

  /**
   * Saves a Google Drive (or other cloud) folder as a SavedSource and indexes all discovered audio items
   * into Room DB (`tracks` + `saved_sources`).
   */
  suspend fun saveCloudFolderSource(
    account: CloudAccountEntity,
    folderId: String,
    folderName: String,
    folderPath: String,
    audioItems: List<CloudItem>
  ): Result<Int> = saveCloudFolderSourceAndReturnTracks(
    account = account,
    folderId = folderId,
    folderName = folderName,
    folderPath = folderPath,
    audioItems = audioItems
  ).map { it.size }

  suspend fun saveCloudFolderSourceAndReturnTracks(
    account: CloudAccountEntity,
    folderId: String,
    folderName: String,
    folderPath: String,
    audioItems: List<CloudItem>,
    artistOverride: String = "",
    overrideSourceId: String? = null,
    preserveSyncStateSynced: Boolean = false,
    cueItems: List<CloudItem> = emptyList(),
    cueDownloader: (suspend (CloudItem) -> ByteArray?)? = null
  ): Result<List<TrackEntity>> = withContext(Dispatchers.IO) {
    runCatching {
      val now = System.currentTimeMillis()
      val providerType = CloudProviderType.fromDb(account.provider)
      val sourceId = overrideSourceId?.takeIf { it.isNotBlank() }
        ?: SyncConflictResolver.canonicalCloudSourceId(providerType.dbValue, folderId)
      val existingSource = database.savedSourceDao().getByIdIncludingDeleted(sourceId)

      database.savedSourceDao().upsert(
        SavedSourceEntity(
          id = sourceId,
          cloudAccountId = account.id,
          sourceType = SourceType.FOLDER.dbValue,
          displayName = folderName,
          remoteId = folderId,
          remotePath = folderPath,
          autoSync = existingSource?.autoSync ?: true,
          lastScannedAtEpochMs = now,
          updatedAtEpochMs = if (preserveSyncStateSynced && existingSource != null) {
            existingSource.updatedAtEpochMs
          } else {
            now
          },
          deletedAtEpochMs = null,
          syncState = if (preserveSyncStateSynced) SyncState.SYNCED.name else SyncState.DIRTY.name
        )
      )

      val parsedCues = downloadAndParseCues(cueItems, cueDownloader, audioItems)
      val tracks = CueAlbumExpander.expandCloudFolder(
        audioItems = audioItems,
        parsedCues = parsedCues,
        defaultAlbumName = folderName,
        fallbackArtist = account.accountLabel,
        artistOverride = artistOverride
      ) { item ->
        val baseTrack = buildCloudTrackEntity(
          account = account,
          item = item,
          folderName = folderName,
          savedSourceId = sourceId,
          nowEpochMs = now
        )
        if (artistOverride.isNotBlank()) baseTrack.copy(artist = artistOverride) else baseTrack
      }

      if (tracks.isNotEmpty()) {
        val (merged, _) = upsertPreservingUserState(tracks)
        return@runCatching merged
      }
      tracks
    }
  }

  private suspend fun downloadAndParseCues(
    cueItems: List<CloudItem>,
    cueDownloader: (suspend (CloudItem) -> ByteArray?)?,
    audioItems: List<CloudItem> = emptyList()
  ): List<ParsedCueEntry> {
    if (cueDownloader == null) return emptyList()
    val parsed = cueItems.mapNotNull { cueItem ->
      val bytes = runCatching { cueDownloader(cueItem) }.getOrNull() ?: return@mapNotNull null
      val sheet = CueSheetParser.parse(bytes).getOrNull() ?: return@mapNotNull null
      ParsedCueEntry(cueFileName = cueItem.name, sheet = sheet)
    }.toMutableList()

    // Fallback: peek header bytes of large full-disc .flac files lacking a sibling .cue for embedded CUESHEET
    if (audioItems.isNotEmpty()) {
      val files = audioItems.filterNot { it.isFolder }
      val coveredRemoteIds = HashSet<String>()
      for (entry in parsed) {
        for (refFile in entry.sheet.tracks.map { it.fileName }.distinct()) {
          CueSheetMatcher.matchAudioItem(
            cueFileName = entry.cueFileName,
            referencedFileName = refFile.ifBlank { null },
            candidates = files,
            nameOf = { it.name },
            totalCueFilesInFolder = parsed.size
          )?.let { coveredRemoteIds += it.remoteId }
        }
      }

      val flacCandidates = files
        .filter { it.remoteId !in coveredRemoteIds && FlacEmbeddedCueReader.isCloudCandidate(it.name, it.sizeBytes) }
        .take(4)

      for (flacItem in flacCandidates) {
        val headerBytes = runCatching { cueDownloader(flacItem) }.getOrNull() ?: continue
        val embeddedSheet = FlacEmbeddedCueReader.parseFromFlacBytes(
          bytes = headerBytes,
          fileName = flacItem.name
        ) ?: continue
        parsed += ParsedCueEntry(cueFileName = flacItem.name, sheet = embeddedSheet)
      }
    }

    return parsed
  }

  private suspend fun upsertPreservingUserState(incoming: List<TrackEntity>): Pair<List<TrackEntity>, Int> {
    if (incoming.isEmpty()) return emptyList<TrackEntity>() to 0
    val existingById = LinkedHashMap<String, TrackEntity>(incoming.size)
    for (track in incoming) {
      database.trackDao().getById(track.id)?.let { existingById[track.id] = it }
    }
    val (merged, newCount) = TrackRescanMerger.mergeBatch(existingById, incoming)
    database.trackDao().upsertAll(merged)
    return merged to newCount
  }

  /**
   * Re-scans an existing cloud folder/link source to discover newly added songs while
   * preserving 100% of existing user state (favorites, play counts, offline downloads, artwork).
   */
  suspend fun rescanSavedSource(
    source: SavedSourceEntity,
    googleDriveProvider: GoogleDriveProvider,
    multiHostCloudProvider: MultiHostCloudProvider,
    megaPublicProvider: MegaPublicProvider,
    youTubeProvider: YouTubeProvider? = null
  ): Result<RescanSourceOutcome> = withContext(Dispatchers.IO) {
    runCatching {
      val beforeActiveIds = database.trackDao().getAllActive().map { it.id }.toSet()

      // Case 1: Authenticated Google Drive folder (mapped to any valid local Drive session, not locked to old UUID)
      val remoteFolderId = source.remoteId?.trim()?.takeIf { it.isNotBlank() && !it.contains(':') }
      val isPersonalDrive = SyncConflictResolver.isPersonalGoogleDriveSource(
        cloudAccountId = source.cloudAccountId,
        sourceType = source.sourceType,
        remoteId = source.remoteId,
        remotePath = source.remotePath,
        streamUrl = source.streamUrl
      )
      if (isPersonalDrive && remoteFolderId != null) {
        val account = findUsableDriveAccount(source.cloudAccountId, googleDriveProvider)
        if (account != null) {
          val scannedAlbums = googleDriveProvider.listFolderAlbumsRecursive(
            accountId = account.id,
            rootFolderId = remoteFolderId,
            rootFolderName = source.displayName,
            rootPath = source.remotePath ?: "Google Drive / ${source.displayName}"
          ).getOrNull()
          if (!scannedAlbums.isNullOrEmpty()) {
            val resolvedAlbums = FolderAlbumPlanner.resolveDisplayNames(scannedAlbums, source.displayName)
            val savedTracks = saveCloudFolderAlbums(
              account = account,
              folderAlbums = resolvedAlbums,
              overrideRootSourceId = source.id,
              rootFolderId = remoteFolderId,
              cueDownloader = { cueItem ->
                googleDriveProvider.downloadSmallFileBytes(cueItem.remoteId, accountId = account.id)
              }
            ).getOrThrow()
            val newlyAdded = savedTracks.count { it.id !in beforeActiveIds }
            return@runCatching RescanSourceOutcome(
              sourceName = source.displayName,
              totalTracks = savedTracks.size,
              newTracksAdded = newlyAdded,
              albumCount = resolvedAlbums.size
            )
          }
        }
      }

      // Case 2: Any share URL / public folder source (Google Drive, OneDrive, MEGA, MediaFire, Fshare, Dropbox)
      val targetUrl = source.streamUrl?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }
        ?: if (!remoteFolderId.isNullOrBlank() && !remoteFolderId.contains(':')) {
          "https://drive.google.com/drive/folders/$remoteFolderId"
        } else {
          throw IllegalStateException("Nguồn \"${source.displayName}\" không có đường dẫn để quét lại.")
        }

      val outcome = addSharedLinkOrFolder(
        rawUrl = targetUrl,
        customTitle = source.displayName,
        customArtist = "",
        googleDriveProvider = googleDriveProvider,
        multiHostCloudProvider = multiHostCloudProvider,
        megaPublicProvider = megaPublicProvider,
        youTubeProvider = youTubeProvider
      ).getOrThrow()

      val newlyAdded = outcome.tracks.count { it.id !in beforeActiveIds }
      RescanSourceOutcome(
        sourceName = source.displayName,
        totalTracks = outcome.tracks.size,
        newTracksAdded = newlyAdded,
        albumCount = outcome.albumCount
      )
    }
  }

  /**
   * Re-scans the backing cloud source for an [AlbumGroup] when the user taps Refresh inside Album Detail.
   */
  suspend fun rescanAlbum(
    album: AlbumGroup,
    googleDriveProvider: GoogleDriveProvider,
    multiHostCloudProvider: MultiHostCloudProvider,
    megaPublicProvider: MegaPublicProvider,
    youTubeProvider: YouTubeProvider? = null
  ): Result<RescanSourceOutcome> = withContext(Dispatchers.IO) {
    runCatching {
      val sourceId = album.savedSourceId
        ?: album.tracks.firstNotNullOfOrNull { it.savedSourceId }
        ?: throw IllegalStateException("Album này thuộc bộ nhớ máy hoặc không gắn nguồn Cloud để quét lại.")
      val source = database.savedSourceDao().getByIdIncludingDeleted(sourceId)
        ?.takeIf { it.deletedAtEpochMs == null }
        ?: throw IllegalStateException("Không tìm thấy nguồn Cloud gốc của Album \"${album.name}\".")
      rescanSavedSource(source, googleDriveProvider, multiHostCloudProvider, megaPublicProvider, youTubeProvider).getOrThrow()
    }
  }

  /**
   * Re-scans all active cloud/link [SavedSourceEntity] entries sequentially and reports
   * both healthy results and problematic sources (0 tracks / inaccessible links).
   */
  suspend fun rescanAllSavedSources(
    sources: List<SavedSourceEntity>,
    googleDriveProvider: GoogleDriveProvider,
    multiHostCloudProvider: MultiHostCloudProvider,
    megaPublicProvider: MegaPublicProvider,
    youTubeProvider: YouTubeProvider? = null,
    onProgress: suspend (current: Int, total: Int, sourceName: String) -> Unit = { _, _, _ -> }
  ): RescanAllSummary = withContext(Dispatchers.IO) {
    val cloudSources = sources.filter { src ->
      src.deletedAtEpochMs == null && src.sourceType != SourceType.LOCAL_FOLDER.name
    }
    val results = mutableListOf<RescanAllItemResult>()
    var healthyCount = 0
    var totalNewAdded = 0

    cloudSources.forEachIndexed { index, source ->
      onProgress(index + 1, cloudSources.size, source.displayName)
      val res = rescanSavedSource(
        source = source,
        googleDriveProvider = googleDriveProvider,
        multiHostCloudProvider = multiHostCloudProvider,
        megaPublicProvider = megaPublicProvider,
        youTubeProvider = youTubeProvider
      )
      res.onSuccess { outcome ->
        if (outcome.totalTracks <= 0) {
          results += RescanAllItemResult(
            source = source,
            status = RescanSourceStatus.EMPTY_TRACKS,
            totalTracks = 0,
            newTracksAdded = 0,
            errorMessage = "Không tìm thấy bài hát nào (0 bài)"
          )
        } else {
          healthyCount++
          totalNewAdded += outcome.newTracksAdded
          results += RescanAllItemResult(
            source = source,
            status = RescanSourceStatus.OK,
            totalTracks = outcome.totalTracks,
            newTracksAdded = outcome.newTracksAdded
          )
        }
      }.onFailure { err ->
        val rawMsg = err.localizedMessage?.takeIf { it.isNotBlank() } ?: "Không thể truy cập nguồn này"
        val isEmptyHint = rawMsg.contains("không có bài", ignoreCase = true) ||
          rawMsg.contains("0 bài", ignoreCase = true) ||
          rawMsg.contains("không tìm thấy file nhạc", ignoreCase = true)
        results += RescanAllItemResult(
          source = source,
          status = if (isEmptyHint) RescanSourceStatus.EMPTY_TRACKS else RescanSourceStatus.ERROR,
          totalTracks = 0,
          newTracksAdded = 0,
          errorMessage = rawMsg
        )
      }
    }

    RescanAllSummary(
      totalSourcesScanned = cloudSources.size,
      healthyCount = healthyCount,
      totalNewTracksAdded = totalNewAdded,
      items = results
    )
  }

  /**
   * Replaces a broken/empty cloud source link with a new [newUrl], scans the new link,
   * and removes the old dead source entry once the replacement succeeds.
   */
  suspend fun updateSavedSourceLink(
    oldSource: SavedSourceEntity,
    newUrl: String,
    newDisplayName: String?,
    googleDriveProvider: GoogleDriveProvider,
    multiHostCloudProvider: MultiHostCloudProvider,
    megaPublicProvider: MegaPublicProvider,
    youTubeProvider: YouTubeProvider? = null
  ): Result<RescanSourceOutcome> = withContext(Dispatchers.IO) {
    runCatching {
      val trimmedUrl = newUrl.trim()
      require(trimmedUrl.startsWith("http://", ignoreCase = true) || trimmedUrl.startsWith("https://", ignoreCase = true)) {
        "Đường dẫn mới phải bắt đầu bằng http:// hoặc https://"
      }
      val targetName = newDisplayName?.trim()?.takeIf { it.isNotBlank() } ?: oldSource.displayName
      val beforeActiveIds = database.trackDao().getAllActive().map { it.id }.toSet()

      val outcome = addSharedLinkOrFolder(
        rawUrl = trimmedUrl,
        customTitle = targetName,
        customArtist = "",
        googleDriveProvider = googleDriveProvider,
        multiHostCloudProvider = multiHostCloudProvider,
        megaPublicProvider = megaPublicProvider,
        youTubeProvider = youTubeProvider
      ).getOrThrow()

      if (outcome.tracks.isEmpty()) {
        throw IllegalStateException("Link mới không có bài hát nào để cập nhật.")
      }

      if (outcome.tracks.none { it.savedSourceId == oldSource.id }) {
        deleteSource(oldSource.id)
      }

      val newlyAdded = outcome.tracks.count { it.id !in beforeActiveIds }
      RescanSourceOutcome(
        sourceName = outcome.sourceTitle,
        totalTracks = outcome.tracks.size,
        newTracksAdded = newlyAdded,
        albumCount = outcome.albumCount
      )
    }
  }

  fun buildCloudTrackEntity(
    account: CloudAccountEntity,
    item: CloudItem,
    folderName: String,
    savedSourceId: String? = null,
    nowEpochMs: Long = System.currentTimeMillis()
  ): TrackEntity {
    val cleanBaseName = stripAudioExtension(item.name)
    val (parsedArtist, parsedTitle) = splitArtistAndTitle(cleanBaseName, account.accountLabel)
    return TrackEntity(
      id = SyncConflictResolver.canonicalCloudTrackId(account.provider, item.remoteId),
      savedSourceId = savedSourceId,
      cloudAccountId = account.id,
      provider = account.provider,
      remoteFileId = item.remoteId,
      title = parsedTitle,
      artist = parsedArtist,
      album = folderName.ifBlank { "Google Drive" },
      fileSizeBytes = item.sizeBytes,
      mimeType = item.mimeType,
      artworkUrl = item.thumbnailUrl,
      updatedAtEpochMs = nowEpochMs
    )
  }

  private fun stripAudioExtension(name: String): String {
    val lastDot = name.lastIndexOf('.')
    return if (lastDot > 0) name.substring(0, lastDot).trim() else name.trim()
  }

  private fun splitArtistAndTitle(baseName: String, fallbackArtist: String): Pair<String, String> =
    com.cloudpulse.music.domain.model.AlbumDuplicateFinder.splitFilenameArtistAndTitle(baseName, fallbackArtist)

  /**
   * Inserts 3 public HTTPS MP3 streams so background playback, seek, repeat & shuffle
   * can be verified immediately even without local audio files.
   */
  suspend fun seedDemoStreams(): Int = withContext(Dispatchers.IO) {
    val samples = listOf(
      Triple("SoundHelix Song 1 (Demo HTTPS)", "SoundHelix", "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-1.mp3"),
      Triple("SoundHelix Song 2 (Demo HTTPS)", "SoundHelix", "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-2.mp3"),
      Triple("SoundHelix Song 3 (Demo HTTPS)", "SoundHelix", "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-3.mp3")
    )
    var added = 0
    samples.forEach { (title, artist, url) ->
      if (addDirectUrlTrack(url, title, artist).isSuccess) {
        added++
      }
    }
    added
  }

  suspend fun toggleFavorite(track: TrackEntity) = withContext(Dispatchers.IO) {
    database.trackDao().setFavorite(track.id, !track.isFavorite)
  }

  suspend fun clearRecentlyPlayed() = withContext(Dispatchers.IO) {
    database.trackDao().clearRecentlyPlayed()
  }

  private suspend fun deleteOfflineFileIfUnreferenced(track: TrackEntity?) {
    if (track == null || track.provider == CloudProviderType.LOCAL.dbValue) return
    val path = track.localFilePath?.takeIf { it.isNotBlank() } ?: return
    val others = database.trackDao().countOtherActiveTracksUsingLocalFile(path, track.id)
    if (others == 0) {
      runCatching { File(path).delete() }
    }
  }

  suspend fun deleteTrack(trackId: String): Set<String> = withContext(Dispatchers.IO) {
    val existing = database.trackDao().getById(trackId)
    database.trackDao().softDelete(trackId)
    deleteOfflineFileIfUnreferenced(existing)
    setOf(trackId)
  }

  /**
   * Atomically soft-deletes a batch of tracks (and removes any unreferenced local offline cache files)
   * with `PENDING_DELETE` so Supabase & other devices stay in sync.
   */
  suspend fun deleteTracksBatch(trackIds: Collection<String>): Set<String> = withContext(Dispatchers.IO) {
    val uniqueIds = trackIds.distinct()
    if (uniqueIds.isEmpty()) return@withContext emptySet()

    val existingTracks = uniqueIds.mapNotNull { database.trackDao().getById(it) }

    val now = System.currentTimeMillis()
    database.withTransaction {
      uniqueIds.chunked(200).forEach { batch ->
        database.trackDao().softDeleteByIds(batch, now)
      }
    }
    existingTracks.forEach { deleteOfflineFileIfUnreferenced(it) }
    uniqueIds.toSet()
  }

  /**
   * Atomically soft-deletes a saved cloud source (plus any duplicate active folder rows with the
   * same `remoteId`) AND all tracks belonging to it (plus offline cached files) with
   * `PENDING_DELETE` so Supabase & other devices cascade-delete them cleanly.
   */
  suspend fun deleteSource(sourceId: String): Set<String> = withContext(Dispatchers.IO) {
    val targetSource = database.savedSourceDao().getByIdIncludingDeleted(sourceId)
    val allSourceIds = linkedSetOf(sourceId)
    val remoteId = targetSource?.remoteId?.trim()?.takeIf { it.isNotBlank() }
    if (targetSource != null && targetSource.sourceType == SourceType.FOLDER.dbValue && remoteId != null) {
      database.savedSourceDao().getActiveByRemoteId(targetSource.sourceType, remoteId)
        .forEach { allSourceIds += it.id }
    }

    val removedTracks = mutableListOf<TrackEntity>()
    val removedTrackIds = mutableSetOf<String>()
    allSourceIds.forEach { srcId ->
      val linkedTracks = database.trackDao().getBySourceId(srcId)
      linkedTracks.forEach { track ->
        removedTracks += track
        removedTrackIds += track.id
      }
    }

    val now = System.currentTimeMillis()
    database.withTransaction {
      allSourceIds.forEach { srcId ->
        database.trackDao().softDeleteBySourceId(srcId, now)
        database.savedSourceDao().softDelete(srcId, now)
      }
    }
    removedTracks.forEach { deleteOfflineFileIfUnreferenced(it) }
    removedTrackIds
  }

  /**
   * Atomically soft-deletes an entire Album, all its tracks, any linked folder source (and
   * duplicate folder rows sharing the same `remoteId`), and unreferenced local offline cache files.
   */
  suspend fun deleteAlbum(album: AlbumGroup): Set<String> = withContext(Dispatchers.IO) {
    val trackIds = album.tracks.map { it.id }.toMutableSet()
    val candidateTracks = LinkedHashMap<String, TrackEntity>().apply {
      album.tracks.forEach { put(it.id, it) }
    }
    val sourceIds = album.tracks.mapNotNull { it.savedSourceId }.toMutableSet().apply {
      album.savedSourceId?.let { add(it) }
    }
    // Also capture any duplicate active folder sources with the same remoteId
    val expandedSourceIds = LinkedHashSet(sourceIds)
    sourceIds.forEach { srcId ->
      val src = database.savedSourceDao().getByIdIncludingDeleted(srcId)
      val remoteId = src?.remoteId?.trim()?.takeIf { it.isNotBlank() }
      if (src != null && src.sourceType == SourceType.FOLDER.dbValue && remoteId != null) {
        database.savedSourceDao().getActiveByRemoteId(src.sourceType, remoteId)
          .forEach { expandedSourceIds += it.id }
      }
    }

    expandedSourceIds.forEach { srcId ->
      database.trackDao().getBySourceId(srcId).forEach { track ->
        candidateTracks[track.id] = track
        trackIds += track.id
      }
    }

    val now = System.currentTimeMillis()
    database.withTransaction {
      if (trackIds.isNotEmpty()) {
        trackIds.toList().chunked(200).forEach { batch ->
          database.trackDao().softDeleteByIds(batch, now)
        }
      }
      expandedSourceIds.forEach { srcId ->
        database.trackDao().softDeleteBySourceId(srcId, now)
        database.savedSourceDao().softDelete(srcId, now)
      }
    }
    candidateTracks.values.forEach { deleteOfflineFileIfUnreferenced(it) }
    trackIds
  }

  /**
   * Atomically deletes multiple saved cloud sources and all their linked tracks + offline files.
   */
  suspend fun deleteSourcesBatch(sourceIds: Collection<String>): Set<String> = withContext(Dispatchers.IO) {
    val removed = mutableSetOf<String>()
    sourceIds.distinct().forEach { srcId ->
      removed += deleteSource(srcId)
    }
    removed
  }

  /**
   * Atomically deletes multiple Albums, their tracks, linked folder sources, and local offline cache files.
   */
  suspend fun deleteAlbumsBatch(albums: Collection<AlbumGroup>): Set<String> = withContext(Dispatchers.IO) {
    val removed = mutableSetOf<String>()
    albums.forEach { album ->
      removed += deleteAlbum(album)
    }
    removed
  }

  /**
   * Server-side copies all Google Drive tracks belonging to [source] into a chosen destination
   * folder on the user's own Google Drive, saves the new personal album source, and optionally
   * deletes the old shared link source.
   */
  suspend fun copyGoogleDriveSourceToPersonalDrive(
    source: SavedSourceEntity,
    googleDriveProvider: GoogleDriveProvider,
    targetAlbumName: String = source.displayName,
    destinationParentFolderId: String? = null,
    destinationParentPath: String? = null,
    deleteOldSourceAfterCopy: Boolean = true,
    onProgress: suspend (GoogleDriveProvider.DriveCopyProgress) -> Unit = {}
  ): Result<CopyToPersonalDriveOutcome> = withContext(Dispatchers.IO) {
    runCatching {
      val tracks = database.trackDao().getBySourceId(source.id)
        .filter { it.deletedAtEpochMs == null }
      if (tracks.isEmpty()) {
        throw IllegalStateException("Nguồn \"${source.displayName}\" không có bài hát nào để sao chép.")
      }

      val filesToCopy = tracks.mapNotNull { track ->
        val raw = track.remoteFileId.trim()
        val fileId = GoogleDriveStreamHelper.extractPublicDriveFileId(raw)
          ?: if (track.provider == CloudProviderType.GOOGLE_DRIVE.dbValue && !raw.startsWith("http", ignoreCase = true)) {
            raw
          } else {
            null
          }
        if (fileId.isNullOrBlank()) return@mapNotNull null
        val ext = track.mimeType?.substringAfter('/')?.lowercase()?.let { sub ->
          when {
            sub.contains("flac") -> "flac"
            sub.contains("mpeg") || sub.contains("mp3") -> "mp3"
            sub.contains("wav") -> "wav"
            sub.contains("mp4") || sub.contains("aac") || sub.contains("m4a") -> "m4a"
            sub.contains("ogg") -> "ogg"
            sub.contains("opus") -> "opus"
            else -> null
          }
        }
        val baseTitle = track.title.ifBlank { "Track" }
        val fileName = if (ext != null && !baseTitle.endsWith(".$ext", ignoreCase = true)) "$baseTitle.$ext" else baseTitle
        fileId to fileName
      }

      if (filesToCopy.isEmpty()) {
        throw IllegalStateException("Nguồn \"${source.displayName}\" không chứa file Google Drive để sao chép.")
      }

      val copyRes = googleDriveProvider.copyFilesToPersonalDrive(
        targetFolderName = targetAlbumName.trim().ifBlank { source.displayName },
        sourceFiles = filesToCopy,
        destinationParentFolderId = destinationParentFolderId,
        destinationParentPath = destinationParentPath,
        onProgress = onProgress
      ).getOrThrow()

      val account = database.cloudAccountDao().getById(copyRes.accountId)
        ?: throw IllegalStateException("Không tìm thấy tài khoản Google Drive đã kết nối.")

      val newAlbum = ScannedFolderAlbum(
        folderId = copyRes.folderId,
        folderName = copyRes.folderName,
        folderPath = copyRes.folderPath,
        audioItems = copyRes.copiedItems
      )
      saveCloudFolderAlbums(account = account, folderAlbums = listOf(newAlbum)).getOrThrow()

      val removedOldIds = if (deleteOldSourceAfterCopy) deleteSource(source.id) else emptySet()

      CopyToPersonalDriveOutcome(
        newFolderName = copyRes.folderName,
        destinationFolderPath = copyRes.folderPath,
        totalTracksCount = filesToCopy.size,
        copiedTracksCount = copyRes.copiedItems.size,
        failedTracksCount = copyRes.failedCount,
        firstErrorMessage = copyRes.firstErrorMessage,
        deletedOldSource = deleteOldSourceAfterCopy,
        removedOldTrackIds = removedOldIds,
        remainingOldSourceIds = if (deleteOldSourceAfterCopy) emptyList() else listOf(source.id)
      )
    }
  }

  /**
   * Server-side copies an ENTIRE [SourceOriginGroup] (all child Google Drive albums extracted from
   * one parent link) into the user's chosen destination on personal Google Drive.
   */
  suspend fun copyGoogleDriveOriginGroupToPersonalDrive(
    group: SourceOriginGroup,
    googleDriveProvider: GoogleDriveProvider,
    targetGroupName: String = group.originLabel.substringAfterLast('/').trim().ifBlank { group.originLabel },
    destinationParentFolderId: String? = null,
    destinationParentPath: String? = null,
    deleteOldSourcesAfterCopy: Boolean = true,
    onProgress: suspend (GoogleDriveProvider.DriveCopyProgress) -> Unit = {}
  ): Result<CopyToPersonalDriveOutcome> = withContext(Dispatchers.IO) {
    runCatching {
      val driveSources = group.sources.filter { SourceOriginGrouper.isGoogleDriveCopyCandidate(it) }
      if (driveSources.isEmpty()) {
        throw IllegalStateException("Nhóm \"${group.originLabel}\" không có nguồn Google Drive chia sẻ nào để sao chép.")
      }

      val sourceTrackPairs = driveSources.mapNotNull { src ->
        val tracks = database.trackDao().getBySourceId(src.id).filter { it.deletedAtEpochMs == null }
        val files = tracks.mapNotNull { track ->
          val raw = track.remoteFileId.trim()
          val fileId = GoogleDriveStreamHelper.extractPublicDriveFileId(raw)
            ?: if (track.provider == CloudProviderType.GOOGLE_DRIVE.dbValue && !raw.startsWith("http", ignoreCase = true)) raw else null
          if (fileId.isNullOrBlank()) return@mapNotNull null
          val ext = track.mimeType?.substringAfter('/')?.lowercase()?.let { sub ->
            when {
              sub.contains("flac") -> "flac"
              sub.contains("mpeg") || sub.contains("mp3") -> "mp3"
              sub.contains("wav") -> "wav"
              sub.contains("mp4") || sub.contains("aac") || sub.contains("m4a") -> "m4a"
              sub.contains("ogg") -> "ogg"
              sub.contains("opus") -> "opus"
              else -> null
            }
          }
          val baseTitle = track.title.ifBlank { "Track" }
          val fileName = if (ext != null && !baseTitle.endsWith(".$ext", ignoreCase = true)) "$baseTitle.$ext" else baseTitle
          fileId to fileName
        }
        if (files.isEmpty()) null else (src to files)
      }

      val grandTotal = sourceTrackPairs.sumOf { it.second.size }
      if (grandTotal == 0) {
        throw IllegalStateException("Nhóm \"${group.originLabel}\" không có bài hát Google Drive nào để sao chép.")
      }

      var globalProcessed = 0
      var globalSucceeded = 0
      var globalFailed = 0
      var firstError: String? = null
      val copiedOldSourceIds = mutableListOf<String>()
      var lastDestPath = destinationParentPath ?: "Google Drive / Music-C Personal"

      for ((src, files) in sourceTrackPairs) {
        val baseProcessed = globalProcessed
        val baseSucceeded = globalSucceeded
        val baseFailed = globalFailed

        val res = copyGoogleDriveSourceToPersonalDrive(
          source = src,
          googleDriveProvider = googleDriveProvider,
          targetAlbumName = src.displayName,
          destinationParentFolderId = destinationParentFolderId,
          destinationParentPath = destinationParentPath,
          deleteOldSourceAfterCopy = false,
          onProgress = { sub ->
            onProgress(
              GoogleDriveProvider.DriveCopyProgress(
                processed = baseProcessed + sub.processed,
                total = grandTotal,
                succeeded = baseSucceeded + sub.succeeded,
                failed = baseFailed + sub.failed,
                currentFileName = "[${src.displayName}] ${sub.currentFileName}"
              )
            )
          }
        )
        res.onSuccess { out ->
          globalProcessed += files.size
          globalSucceeded += out.copiedTracksCount
          globalFailed += out.failedTracksCount
          if (firstError == null && out.firstErrorMessage != null) firstError = out.firstErrorMessage
          lastDestPath = out.destinationFolderPath.substringBeforeLast('/').trim()
          copiedOldSourceIds += src.id
        }.onFailure { err ->
          globalProcessed += files.size
          globalFailed += files.size
          if (firstError == null) firstError = err.localizedMessage ?: err.message
        }
      }

      if (globalSucceeded == 0) {
        throw IllegalStateException(firstError ?: "Không thể sao chép bài hát nào trong nhóm \"${group.originLabel}\".")
      }

      val removedOldIds = if (deleteOldSourcesAfterCopy) {
        deleteSourcesBatch(copiedOldSourceIds)
      } else {
        emptySet()
      }

      CopyToPersonalDriveOutcome(
        newFolderName = targetGroupName,
        destinationFolderPath = lastDestPath,
        totalTracksCount = grandTotal,
        copiedTracksCount = globalSucceeded,
        failedTracksCount = globalFailed,
        firstErrorMessage = firstError,
        deletedOldSource = deleteOldSourcesAfterCopy,
        removedOldTrackIds = removedOldIds,
        remainingOldSourceIds = if (deleteOldSourcesAfterCopy) emptyList() else copiedOldSourceIds
      )
    }
  }

  /**
   * Updates track title, artist, and optional artwork URL in Room DB (e.g., after resolving
   * a generic filename like `AudioTrack 02` via ID3 tags or interactive Lyrics search).
   */
  suspend fun updateTrackMetadata(
    trackId: String,
    title: String,
    artist: String,
    artworkUrl: String? = null
  ) = withContext(Dispatchers.IO) {
    val cleanTitle = title.trim()
    val cleanArtist = artist.trim()
    if (cleanTitle.isNotBlank()) {
      database.trackDao().updateTitleAndArtist(
        trackId = trackId,
        title = cleanTitle,
        artist = cleanArtist.ifBlank { "Nghệ sĩ chưa rõ" }
      )
    }
    if (!artworkUrl.isNullOrBlank()) {
      database.trackDao().updateArtworkUrl(trackId, artworkUrl)
    }
  }

  /**
   * Saves a full user edit from the Metadata Editor (title / artist / album / genre / artwork),
   * marks the row `DIRTY` for Supabase sync + JSON backup, and returns the refreshed entity.
   */
  suspend fun applyMetadataEdit(
    trackId: String,
    metadata: com.cloudpulse.music.domain.metadata.NormalizedTrackMetadata
  ): TrackEntity? = withContext(Dispatchers.IO) {
    database.trackDao().updateEditableMetadata(
      trackId = trackId,
      title = metadata.title,
      artist = metadata.artist,
      album = metadata.album,
      genre = metadata.genre,
      artworkUrl = metadata.artworkUrl,
      timestampMs = System.currentTimeMillis()
    )
    database.trackDao().getById(trackId)
  }

  suspend fun getTrackById(trackId: String): TrackEntity? = withContext(Dispatchers.IO) {
    database.trackDao().getById(trackId)
  }

  /**
   * Renames an Album across all its tracks and its linked SavedSource (if created from a folder).
   */
  suspend fun renameAlbum(
    oldAlbumName: String,
    newAlbumName: String,
    savedSourceId: String? = null
  ): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val cleanNew = newAlbumName.trim()
      require(cleanNew.isNotBlank()) { "Tên album không được để trống" }
      val now = System.currentTimeMillis()
      if (!savedSourceId.isNullOrBlank()) {
        database.savedSourceDao().renameSource(savedSourceId, cleanNew, now)
        database.trackDao().renameAlbumBySource(savedSourceId, cleanNew, now)
      } else {
        database.trackDao().renameAlbumByName(oldAlbumName.trim(), cleanNew, now)
      }
      cleanNew
    }
  }
}
