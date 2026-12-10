package com.cloudpulse.music.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaBrowseTreeTest {

  private val snapshot = BrowseLibrarySnapshot(
    tracks = listOf(
      BrowseTrack("t1", "Rhythm of the Rain", "The Cascades", "Golden Oldies", "https://a/1.jpg", isFavorite = true, lastPlayedAtEpochMs = 100L),
      BrowseTrack("t2", "Diem Xua", "Khanh Ly", "Trinh Cong Son", null, isFavorite = false, lastPlayedAtEpochMs = 300L),
      BrowseTrack("t3", "Ha Trang", "Khanh Ly", "Trinh Cong Son", null, isFavorite = true, lastPlayedAtEpochMs = null),
      BrowseTrack("t4", "Yesterday", "The Beatles", "Help!", null)
    ),
    albums = listOf(
      BrowseAlbum("golden oldies", "Golden Oldies", "The Cascades", "https://a/1.jpg", listOf("t1")),
      BrowseAlbum("trinh cong son", "Trinh Cong Son", "Khanh Ly", null, listOf("t2", "t3"))
    ),
    playlists = listOf(
      BrowsePlaylist("pl1", "Lai xe dem", listOf("t4", "t2", "ghost")),
      BrowsePlaylist("pl2", "Trong", emptyList())
    )
  )

  @Test
  fun root_hasFiveCategoriesInOrder() {
    val children = MediaBrowseTree.children(MediaBrowseTree.ROOT_ID, snapshot)
    assertEquals(
      listOf(
        MediaBrowseTree.FAVORITES_ID,
        MediaBrowseTree.RECENT_ID,
        MediaBrowseTree.ALBUMS_ID,
        MediaBrowseTree.PLAYLISTS_ID,
        MediaBrowseTree.ALL_TRACKS_ID
      ),
      children.map { it.id }
    )
    assertEquals(listOf("Yêu thích", "Nghe gần đây", "Album", "Playlist", "Tất cả bài hát"), children.map { it.title })
    assertTrue(children.all { it.isBrowsable })
  }

  @Test
  fun favoritesAndRecent_areFilteredAndOrdered() {
    val favorites = MediaBrowseTree.children(MediaBrowseTree.FAVORITES_ID, snapshot)
    assertEquals(listOf("t1", "t3"), favorites.map { MediaBrowseTree.decodeTrackNodeId(it.id)?.second })
    assertTrue(favorites.all { it.isPlayable && !it.isBrowsable })

    val recent = MediaBrowseTree.children(MediaBrowseTree.RECENT_ID, snapshot)
    assertEquals(listOf("t2", "t1"), recent.map { MediaBrowseTree.decodeTrackNodeId(it.id)?.second })
  }

  @Test
  fun albumsAndPlaylists_areBrowsableContainers() {
    val albums = MediaBrowseTree.children(MediaBrowseTree.ALBUMS_ID, snapshot)
    assertEquals(listOf("album:golden oldies", "album:trinh cong son"), albums.map { it.id })
    assertTrue(albums.all { it.isBrowsable && it.isPlayable })

    val albumTracks = MediaBrowseTree.children("album:trinh cong son", snapshot)
    assertEquals(listOf("Diem Xua", "Ha Trang"), albumTracks.map { it.title })

    val playlists = MediaBrowseTree.children(MediaBrowseTree.PLAYLISTS_ID, snapshot)
    assertEquals(2, playlists.size)
    assertFalse(playlists.first { it.id == "playlist:pl2" }.isPlayable)

    // Deleted / missing tracks ("ghost") are skipped
    val playlistTracks = MediaBrowseTree.children("playlist:pl1", snapshot)
    assertEquals(listOf("Yesterday", "Diem Xua"), playlistTracks.map { it.title })
  }

  @Test
  fun trackNodeId_roundTrip() {
    val id = MediaBrowseTree.encodeTrackNodeId("album:trinh cong son", "t3")
    assertEquals("album:trinh cong son" to "t3", MediaBrowseTree.decodeTrackNodeId(id))
    assertNull(MediaBrowseTree.decodeTrackNodeId(MediaBrowseTree.ALBUMS_ID))
    assertNull(MediaBrowseTree.decodeTrackNodeId("|t1"))
    assertNull(MediaBrowseTree.decodeTrackNodeId("album:x|"))
  }

  @Test
  fun resolvePlayRequest_expandsTappedSongIntoContainerQueue() {
    val tapped = MediaBrowseTree.encodeTrackNodeId("album:trinh cong son", "t3")
    val request = MediaBrowseTree.resolvePlayRequest(tapped, snapshot)
    assertNotNull(request)
    assertEquals(listOf("t2", "t3"), request!!.trackIds)
    assertEquals(1, request.startIndex)
  }

  @Test
  fun resolvePlayRequest_containerRawTrackAndUnknown() {
    val playlist = MediaBrowseTree.resolvePlayRequest("playlist:pl1", snapshot)
    assertEquals(listOf("t4", "t2"), playlist?.trackIds)
    assertEquals(0, playlist?.startIndex)

    val all = MediaBrowseTree.resolvePlayRequest(MediaBrowseTree.ALL_TRACKS_ID, snapshot)
    assertEquals(4, all?.trackIds?.size)

    assertEquals(listOf("t4"), MediaBrowseTree.resolvePlayRequest("t4", snapshot)?.trackIds)
    assertNull(MediaBrowseTree.resolvePlayRequest("playlist:pl2", snapshot))
    assertNull(MediaBrowseTree.resolvePlayRequest("unknown", snapshot))
    assertTrue(MediaBrowseTree.children("unknown", snapshot).isEmpty())
  }

  @Test
  fun search_matchesTitleArtistAndAlbum() {
    assertEquals(listOf("t2", "t3"), MediaBrowseTree.search("khanh", snapshot).map { it.id })
    assertEquals(listOf("t4"), MediaBrowseTree.search("HELP", snapshot).map { it.id })
    assertTrue(MediaBrowseTree.search("  ", snapshot).isEmpty())
  }
}
