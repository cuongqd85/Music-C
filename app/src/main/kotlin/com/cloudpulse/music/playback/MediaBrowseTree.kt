package com.cloudpulse.music.playback

/** Lightweight track descriptor used to build the Android Auto browse tree. */
data class BrowseTrack(
  val id: String,
  val title: String,
  val artist: String,
  val album: String,
  val artworkUrl: String? = null,
  val isFavorite: Boolean = false,
  val lastPlayedAtEpochMs: Long? = null,
  val albumKey: String = album.trim().lowercase()
)

data class BrowseAlbum(
  val key: String,
  val title: String,
  val subtitle: String,
  val artworkUrl: String?,
  val trackIds: List<String>
)

data class BrowsePlaylist(
  val id: String,
  val name: String,
  val trackIds: List<String>,
  val coverUrl: String? = null
)

data class BrowseLibrarySnapshot(
  val tracks: List<BrowseTrack> = emptyList(),
  val albums: List<BrowseAlbum> = emptyList(),
  val playlists: List<BrowsePlaylist> = emptyList()
) {
  val trackById: Map<String, BrowseTrack> by lazy { tracks.associateBy { it.id } }
}

data class BrowseNode(
  val id: String,
  val title: String,
  val subtitle: String? = null,
  val artworkUrl: String? = null,
  val isBrowsable: Boolean,
  val isPlayable: Boolean
)

/** What to play when a node is selected in the car UI: an ordered list of track ids + start index. */
data class BrowsePlayRequest(
  val trackIds: List<String>,
  val startIndex: Int
)

/**
 * Pure-Kotlin browse tree for Android Auto / Bluetooth car browsing:
 * `Root -> Yêu thích, Nghe gần đây, Album, Playlist, Tất cả bài hát`.
 *
 * Track node ids are encoded as `"<parentId>|<trackId>"` so the service can expand
 * a single tapped song into the full container queue (album / playlist / favorites ...).
 */
object MediaBrowseTree {
  const val ROOT_ID = "music_c_root"
  const val FAVORITES_ID = "music_c_favorites"
  const val RECENT_ID = "music_c_recent"
  const val ALBUMS_ID = "music_c_albums"
  const val PLAYLISTS_ID = "music_c_playlists"
  const val ALL_TRACKS_ID = "music_c_all_tracks"
  const val ALBUM_PREFIX = "album:"
  const val PLAYLIST_PREFIX = "playlist:"
  const val TRACK_SEPARATOR = "|"

  const val RECENT_LIMIT = 25
  const val MAX_CHILDREN = 500

  fun rootNode(): BrowseNode = BrowseNode(
    id = ROOT_ID,
    title = "Music-C",
    isBrowsable = true,
    isPlayable = false
  )

  fun rootChildren(snapshot: BrowseLibrarySnapshot): List<BrowseNode> {
    val favCount = favoriteTracks(snapshot).size
    val recentCount = recentTracks(snapshot).size
    return listOf(
      BrowseNode(FAVORITES_ID, "Yêu thích", "$favCount bài hát", isBrowsable = true, isPlayable = favCount > 0),
      BrowseNode(RECENT_ID, "Nghe gần đây", "$recentCount bài hát", isBrowsable = true, isPlayable = recentCount > 0),
      BrowseNode(ALBUMS_ID, "Album", "${snapshot.albums.size} album", isBrowsable = true, isPlayable = false),
      BrowseNode(PLAYLISTS_ID, "Playlist", "${snapshot.playlists.size} playlist", isBrowsable = true, isPlayable = false),
      BrowseNode(ALL_TRACKS_ID, "Tất cả bài hát", "${snapshot.tracks.size} bài hát", isBrowsable = true, isPlayable = snapshot.tracks.isNotEmpty())
    )
  }

  fun favoriteTracks(snapshot: BrowseLibrarySnapshot): List<BrowseTrack> =
    snapshot.tracks.filter { it.isFavorite }

  fun recentTracks(snapshot: BrowseLibrarySnapshot): List<BrowseTrack> =
    snapshot.tracks
      .filter { it.lastPlayedAtEpochMs != null }
      .sortedByDescending { it.lastPlayedAtEpochMs }
      .take(RECENT_LIMIT)

  fun encodeTrackNodeId(parentId: String, trackId: String): String = "$parentId$TRACK_SEPARATOR$trackId"

  /** Returns `(parentId, trackId)` for encoded track nodes, or `null` for container nodes. */
  fun decodeTrackNodeId(nodeId: String): Pair<String, String>? {
    val idx = nodeId.lastIndexOf(TRACK_SEPARATOR)
    if (idx <= 0 || idx >= nodeId.lastIndex) return null
    return nodeId.substring(0, idx) to nodeId.substring(idx + 1)
  }

  /** Ordered track ids contained in a container node, or `null` if [containerId] is unknown. */
  fun containerTrackIds(containerId: String, snapshot: BrowseLibrarySnapshot): List<String>? = when {
    containerId == FAVORITES_ID -> favoriteTracks(snapshot).map { it.id }
    containerId == RECENT_ID -> recentTracks(snapshot).map { it.id }
    containerId == ALL_TRACKS_ID -> snapshot.tracks.map { it.id }
    containerId.startsWith(ALBUM_PREFIX) -> {
      val key = containerId.removePrefix(ALBUM_PREFIX)
      snapshot.albums.firstOrNull { it.key == key }?.trackIds
    }
    containerId.startsWith(PLAYLIST_PREFIX) -> {
      val id = containerId.removePrefix(PLAYLIST_PREFIX)
      snapshot.playlists.firstOrNull { it.id == id }?.trackIds
    }
    else -> null
  }?.filter { it in snapshot.trackById }

  fun children(parentId: String, snapshot: BrowseLibrarySnapshot): List<BrowseNode> {
    val nodes = when (parentId) {
      ROOT_ID -> rootChildren(snapshot)
      ALBUMS_ID -> snapshot.albums.map { album ->
        BrowseNode(
          id = ALBUM_PREFIX + album.key,
          title = album.title,
          subtitle = "${album.subtitle} • ${album.trackIds.size} bài",
          artworkUrl = album.artworkUrl,
          isBrowsable = true,
          isPlayable = album.trackIds.isNotEmpty()
        )
      }
      PLAYLISTS_ID -> snapshot.playlists.map { pl ->
        BrowseNode(
          id = PLAYLIST_PREFIX + pl.id,
          title = pl.name,
          subtitle = "${pl.trackIds.size} bài hát",
          artworkUrl = pl.coverUrl ?: pl.trackIds.firstNotNullOfOrNull { snapshot.trackById[it]?.artworkUrl },
          isBrowsable = true,
          isPlayable = pl.trackIds.isNotEmpty()
        )
      }
      else -> {
        val ids = containerTrackIds(parentId, snapshot) ?: return emptyList()
        ids.mapNotNull { snapshot.trackById[it] }.map { t -> trackNode(parentId, t) }
      }
    }
    return nodes.take(MAX_CHILDREN)
  }

  fun trackNode(parentId: String, track: BrowseTrack): BrowseNode = BrowseNode(
    id = encodeTrackNodeId(parentId, track.id),
    title = track.title,
    subtitle = track.artist,
    artworkUrl = track.artworkUrl,
    isBrowsable = false,
    isPlayable = true
  )

  /**
   * Resolves the tapped node into a full play request:
   * - encoded track node -> whole parent container starting at that track
   * - container node (album / playlist / favorites ...) -> play all from the start
   * - raw track id -> that single track
   */
  fun resolvePlayRequest(nodeId: String, snapshot: BrowseLibrarySnapshot): BrowsePlayRequest? {
    decodeTrackNodeId(nodeId)?.let { (parentId, trackId) ->
      val ids = containerTrackIds(parentId, snapshot)
      if (ids != null) {
        val start = ids.indexOf(trackId)
        if (start >= 0) return BrowsePlayRequest(ids, start)
      }
      return if (trackId in snapshot.trackById) BrowsePlayRequest(listOf(trackId), 0) else null
    }
    containerTrackIds(nodeId, snapshot)?.let { ids ->
      return if (ids.isEmpty()) null else BrowsePlayRequest(ids, 0)
    }
    return if (nodeId in snapshot.trackById) BrowsePlayRequest(listOf(nodeId), 0) else null
  }

  /** Simple case-insensitive search across title / artist / album (for voice "Play X on Music-C"). */
  fun search(query: String, snapshot: BrowseLibrarySnapshot, limit: Int = 50): List<BrowseTrack> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return emptyList()
    return snapshot.tracks.filter {
      it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) || it.album.lowercase().contains(q)
    }.take(limit)
  }
}
