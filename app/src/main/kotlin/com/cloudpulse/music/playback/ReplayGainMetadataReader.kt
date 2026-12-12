package com.cloudpulse.music.playback

import androidx.annotation.OptIn
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import com.cloudpulse.music.audio.ReplayGainResolver
import com.cloudpulse.music.audio.ReplayGainTags

/**
 * Thin Media3 adapter: flattens ExoPlayer container [Metadata] (FLAC/Ogg/Opus VorbisComment,
 * MP3 ID3v2 `TXXX`, MP4/M4A iTunes freeform `----` atoms) into `key -> value` pairs and hands
 * them to the pure-Kotlin [ReplayGainResolver].
 */
@OptIn(UnstableApi::class)
object ReplayGainMetadataReader {

  @Suppress("DEPRECATION")
  fun collectReplayGainPairs(metadata: Metadata?): Map<String, String> {
    if (metadata == null || metadata.length() == 0) return emptyMap()
    val out = LinkedHashMap<String, String>()
    fun put(key: String?, value: String?) {
      if (key.isNullOrBlank() || value.isNullOrBlank()) return
      if (!ReplayGainResolver.isReplayGainKey(key)) return
      if (!out.containsKey(key)) out[key] = value
    }
    for (i in 0 until metadata.length()) {
      when (val entry = metadata.get(i)) {
        is VorbisComment -> put(entry.key, entry.value)
        is TextInformationFrame -> if (entry.id == "TXXX") put(entry.description, entry.values.firstOrNull())
        is InternalFrame -> put(entry.description, entry.text)
        else -> Unit
      }
    }
    return out
  }

  fun read(metadata: Metadata?): ReplayGainTags =
    ReplayGainResolver.parseTags(collectReplayGainPairs(metadata))
}
