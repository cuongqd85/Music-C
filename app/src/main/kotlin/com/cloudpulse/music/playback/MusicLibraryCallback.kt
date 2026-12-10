package com.cloudpulse.music.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import com.cloudpulse.music.data.local.CloudPulseDatabase
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.model.AlbumGrouper
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Media3 [MediaLibrarySession.Callback] exposing the Music-C library to Android Auto,
 * car head units and Bluetooth browsers, and resolving browse-node ids into playable
 * queues (whole album / playlist / favorites starting at the tapped song).
 */
class MusicLibraryCallback(
  private val database: CloudPulseDatabase,
  private val scope: CoroutineScope
) : MediaLibrarySession.Callback {

  private data class CachedLibrary(
    val snapshot: BrowseLibrarySnapshot,
    val tracksById: Map<String, TrackEntity>,
    val loadedAtMs: Long
  )

  @Volatile
  private var cache: CachedLibrary? = null

  private fun <T> launchFuture(block: suspend () -> T): ListenableFuture<T> {
    val future = SettableFuture.create<T>()
    scope.launch {
      try {
        future.set(block())
      } catch (t: Throwable) {
        future.setException(t)
      }
    }
    return future
  }

  private suspend fun loadLibrary(forceRefresh: Boolean = false): CachedLibrary {
    val now = System.currentTimeMillis()
    val existing = cache
    if (!forceRefresh && existing != null && now - existing.loadedAtMs < CACHE_TTL_MS) return existing

    return withContext(Dispatchers.IO) {
      val tracks = database.trackDao().getAllActive()
      val playlists = database.playlistDao().getAllActive()
      val entries = database.playlistTrackDao().getAllActive()
      val entriesByPlaylist = entries.groupBy { it.playlistId }

      val snapshot = BrowseLibrarySnapshot(
        tracks = tracks.map { t ->
          BrowseTrack(
            id = t.id,
            title = t.title,
            artist = t.artist,
            album = t.album,
            artworkUrl = t.artworkUrl,
            isFavorite = t.isFavorite,
            lastPlayedAtEpochMs = t.lastPlayedAtEpochMs
          )
        },
        albums = AlbumGrouper.groupTracks(tracks).map { album ->
          BrowseAlbum(
            key = album.key,
            title = album.name,
            subtitle = album.subtitle,
            artworkUrl = album.artworkUrl,
            trackIds = album.tracks.map { it.id }
          )
        },
        playlists = playlists.map { pl ->
          BrowsePlaylist(
            id = pl.id,
            name = pl.name,
            trackIds = entriesByPlaylist[pl.id].orEmpty().sortedBy { it.position }.map { it.trackId },
            coverUrl = pl.coverUrl
          )
        }
      )
      CachedLibrary(snapshot, tracks.associateBy { it.id }, now).also { cache = it }
    }
  }

  override fun onGetLibraryRoot(
    session: MediaLibrarySession,
    browser: MediaSession.ControllerInfo,
    params: LibraryParams?
  ): ListenableFuture<LibraryResult<MediaItem>> =
    launchFuture {
      loadLibrary(forceRefresh = true)
      LibraryResult.ofItem(nodeToMediaItem(MediaBrowseTree.rootNode()), params)
    }

  override fun onGetItem(
    session: MediaLibrarySession,
    browser: MediaSession.ControllerInfo,
    mediaId: String
  ): ListenableFuture<LibraryResult<MediaItem>> =
    launchFuture {
      val library = loadLibrary()
      val decoded = MediaBrowseTree.decodeTrackNodeId(mediaId)
      val trackId = decoded?.second ?: mediaId
      val track = library.tracksById[trackId]
      when {
        mediaId == MediaBrowseTree.ROOT_ID ->
          LibraryResult.ofItem(nodeToMediaItem(MediaBrowseTree.rootNode()), null)
        track != null -> LibraryResult.ofItem(MediaItemMapper.toMediaItem(track), null)
        else -> {
          val node = MediaBrowseTree.rootChildren(library.snapshot).firstOrNull { it.id == mediaId }
            ?: MediaBrowseTree.children(MediaBrowseTree.ALBUMS_ID, library.snapshot).firstOrNull { it.id == mediaId }
            ?: MediaBrowseTree.children(MediaBrowseTree.PLAYLISTS_ID, library.snapshot).firstOrNull { it.id == mediaId }
          if (node != null) LibraryResult.ofItem(nodeToMediaItem(node), null)
          else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
        }
      }
    }

  override fun onGetChildren(
    session: MediaLibrarySession,
    browser: MediaSession.ControllerInfo,
    parentId: String,
    page: Int,
    pageSize: Int,
    params: LibraryParams?
  ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
    launchFuture {
      val library = loadLibrary(forceRefresh = parentId == MediaBrowseTree.ROOT_ID)
      val nodes = MediaBrowseTree.children(parentId, library.snapshot)
      val paged = paginate(nodes, page, pageSize)
      LibraryResult.ofItemList(ImmutableList.copyOf(paged.map(::nodeToMediaItem)), params)
    }

  override fun onSearch(
    session: MediaLibrarySession,
    browser: MediaSession.ControllerInfo,
    query: String,
    params: LibraryParams?
  ): ListenableFuture<LibraryResult<Void>> =
    launchFuture {
      val library = loadLibrary()
      val count = MediaBrowseTree.search(query, library.snapshot).size
      session.notifySearchResultChanged(browser, query, count, params)
      LibraryResult.ofVoid()
    }

  override fun onGetSearchResult(
    session: MediaLibrarySession,
    browser: MediaSession.ControllerInfo,
    query: String,
    page: Int,
    pageSize: Int,
    params: LibraryParams?
  ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
    launchFuture {
      val library = loadLibrary()
      val nodes = MediaBrowseTree.search(query, library.snapshot)
        .map { MediaBrowseTree.trackNode(MediaBrowseTree.ALL_TRACKS_ID, it) }
      LibraryResult.ofItemList(ImmutableList.copyOf(paginate(nodes, page, pageSize).map(::nodeToMediaItem)), params)
    }

  override fun onAddMediaItems(
    mediaSession: MediaSession,
    controller: MediaSession.ControllerInfo,
    mediaItems: MutableList<MediaItem>
  ): ListenableFuture<MutableList<MediaItem>> =
    launchFuture {
      if (mediaItems.all { it.localConfiguration != null }) return@launchFuture mediaItems
      val library = loadLibrary()
      mediaItems.flatMap { item -> resolveItem(item, library) }.toMutableList()
    }

  override fun onSetMediaItems(
    mediaSession: MediaSession,
    controller: MediaSession.ControllerInfo,
    mediaItems: MutableList<MediaItem>,
    startIndex: Int,
    startPositionMs: Long
  ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
    launchFuture {
      // In-app controller already sends fully-resolved playable items -> keep them untouched.
      if (mediaItems.all { it.localConfiguration != null }) {
        return@launchFuture MediaSession.MediaItemsWithStartPosition(mediaItems, startIndex, startPositionMs)
      }

      val library = loadLibrary()
      if (mediaItems.size == 1) {
        val request = MediaBrowseTree.resolvePlayRequest(mediaItems.first().mediaId, library.snapshot)
        if (request != null) {
          val resolved = request.trackIds.mapNotNull { library.tracksById[it] }
          if (resolved.isNotEmpty()) {
            val start = request.startIndex.coerceIn(0, resolved.lastIndex)
            return@launchFuture MediaSession.MediaItemsWithStartPosition(
              resolved.map(MediaItemMapper::toMediaItem),
              start,
              androidx.media3.common.C.TIME_UNSET
            )
          }
        }
      }

      val resolvedItems = mediaItems.flatMap { resolveItem(it, library) }
      val safeStart = if (resolvedItems.isEmpty()) 0 else startIndex.coerceIn(0, resolvedItems.lastIndex)
      MediaSession.MediaItemsWithStartPosition(resolvedItems, safeStart, startPositionMs)
    }

  private fun resolveItem(item: MediaItem, library: CachedLibrary): List<MediaItem> {
    if (item.localConfiguration != null) return listOf(item)
    val trackId = MediaBrowseTree.decodeTrackNodeId(item.mediaId)?.second ?: item.mediaId
    library.tracksById[trackId]?.let { return listOf(MediaItemMapper.toMediaItem(it)) }
    val request = MediaBrowseTree.resolvePlayRequest(item.mediaId, library.snapshot) ?: return emptyList()
    return request.trackIds.mapNotNull { library.tracksById[it] }.map(MediaItemMapper::toMediaItem)
  }

  private fun <T> paginate(items: List<T>, page: Int, pageSize: Int): List<T> {
    if (pageSize <= 0 || pageSize == Int.MAX_VALUE) return items
    val from = (page.coerceAtLeast(0).toLong() * pageSize).coerceAtMost(items.size.toLong()).toInt()
    val to = (from + pageSize).coerceAtMost(items.size)
    return items.subList(from, to)
  }

  @OptIn(UnstableApi::class)
  private fun nodeToMediaItem(node: BrowseNode): MediaItem {
    val mediaType = when {
      node.id == MediaBrowseTree.ROOT_ID -> MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
      node.id == MediaBrowseTree.ALBUMS_ID -> MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS
      node.id == MediaBrowseTree.PLAYLISTS_ID -> MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS
      node.id.startsWith(MediaBrowseTree.ALBUM_PREFIX) -> MediaMetadata.MEDIA_TYPE_ALBUM
      node.id.startsWith(MediaBrowseTree.PLAYLIST_PREFIX) -> MediaMetadata.MEDIA_TYPE_PLAYLIST
      node.isBrowsable -> MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
      else -> MediaMetadata.MEDIA_TYPE_MUSIC
    }
    val metadata = MediaMetadata.Builder()
      .setTitle(node.title)
      .setSubtitle(node.subtitle)
      .setArtist(if (node.isBrowsable) null else node.subtitle)
      .setIsBrowsable(node.isBrowsable)
      .setIsPlayable(node.isPlayable)
      .setMediaType(mediaType)
      .apply {
        // Car head units can only fetch remote artwork; device-local file:// URIs are skipped.
        node.artworkUrl
          ?.takeIf { it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true) }
          ?.let { setArtworkUri(Uri.parse(it)) }
      }
      .build()
    return MediaItem.Builder()
      .setMediaId(node.id)
      .setMediaMetadata(metadata)
      .build()
  }

  fun invalidateCache() {
    cache = null
  }

  private companion object {
    const val CACHE_TTL_MS = 5_000L
  }
}
