package com.cloudpulse.music.sync

import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.model.CloudProviderType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvRemoteCastCodecTest {

  private fun cloudTrack(idx: Int, provider: CloudProviderType = CloudProviderType.GOOGLE_DRIVE) = TrackEntity(
    id = "track-$idx",
    cloudAccountId = "phone-acc-1",
    provider = provider.dbValue,
    remoteFileId = if (provider == CloudProviderType.LOCAL) "content://media/external/audio/media/$idx" else "remote-$idx",
    title = "Song $idx",
    artist = "Artist $idx",
    album = "Album A",
    artworkUrl = if (idx % 2 == 0) "https://example.com/art-$idx.jpg" else "file:///data/user/0/cache/art-$idx.jpg",
    durationMs = 210_000L
  )

  @Test
  fun rejectsLocalPhoneTracksAndAllowsAllCloudProviders() {
    assertFalse(TvRemoteCastCodec.canCastTrack(cloudTrack(1, CloudProviderType.LOCAL)))
    assertTrue(TvRemoteCastCodec.canCastTrack(cloudTrack(2, CloudProviderType.GOOGLE_DRIVE)))
    assertTrue(TvRemoteCastCodec.canCastTrack(cloudTrack(3, CloudProviderType.MEGA)))
    assertTrue(TvRemoteCastCodec.canCastTrack(cloudTrack(4, CloudProviderType.ONEDRIVE)))
    assertTrue(TvRemoteCastCodec.canCastTrack(cloudTrack(5, CloudProviderType.FSHARE)))
  }

  @Test
  fun buildsCompactQueueSlicePreservingActiveTrackAndStrippingLocalFileArtwork() {
    val tracks = (0 until 60).map { cloudTrack(it) }
    val payload = TvRemoteCastCodec.buildPlayQueuePayload(
      tracks = tracks,
      currentIndex = 25,
      positionMs = 42_500L,
      maxQueueSize = 20
    ).getOrThrow()

    assertEquals(20, payload.tracks.size)
    assertEquals("track-25", payload.tracks[payload.startIndex].trackId)
    assertEquals(42_500L, payload.positionMs)
    // Local file:// artwork must never be sent to TV, while https:// artwork is preserved
    assertNull(payload.tracks.first { it.trackId == "track-25" }.artworkUrl)
    assertEquals("https://example.com/art-24.jpg", payload.tracks.first { it.trackId == "track-24" }.artworkUrl)
  }

  @Test
  fun reconstructsPlayableTracksOnTvClearingPhoneAccountIdAndValidatingFreshness() {
    val payload = TvRemoteCastCodec.buildPlayQueuePayload(
      tracks = listOf(cloudTrack(10), cloudTrack(11)),
      currentIndex = 0,
      positionMs = 15_000L
    ).getOrThrow()

    val tvTracks = TvRemoteCastCodec.toPlayableTrackEntities(payload)
    assertEquals(2, tvTracks.size)
    assertNull("TV must clear phone's cloudAccountId so AUTO_ACCOUNT_ID / public fallback applies", tvTracks[0].cloudAccountId)
    assertEquals("remote-10", tvTracks[0].remoteFileId)

    val now = 1_765_000_000_000L
    assertTrue(TvRemoteCastCodec.isCommandFresh(now - 5_000L, now))
    assertFalse(TvRemoteCastCodec.isCommandFresh(now - 180_000L, now))
    assertFalse(TvRemoteCastCodec.isCommandFresh(null, now))
  }
}
