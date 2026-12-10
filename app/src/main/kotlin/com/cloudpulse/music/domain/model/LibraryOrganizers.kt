package com.cloudpulse.music.domain.model

import com.cloudpulse.music.data.local.TrackEntity
import java.text.Normalizer
import java.util.Locale

enum class AlbumSortOption(val label: String) {
  NAME_ASC("A → Z"),
  NAME_DESC("Z → A"),
  TRACK_COUNT_DESC("Nhiều bài"),
  RECENTLY_ADDED("Mới thêm")
}

data class AlphabetSection<T>(
  val letter: String,
  val items: List<T>
)

data class ArtistGroup(
  val key: String,
  val name: String,
  val artworkUrl: String?,
  val albums: List<AlbumGroup>,
  val tracks: List<TrackEntity>
) {
  val trackCount: Int
    get() = tracks.size

  val albumCount: Int
    get() = albums.size
}

/**
 * Pure-Kotlin Vietnamese-aware A–Z sectioning and sorting helpers for Albums & Artists.
 */
object AlphabetSectionHelper {
  private val COMBINING_MARKS_REGEX = Regex("""\p{InCombiningDiacriticalMarks}+""")

  /**
   * Normalizes a Vietnamese/Latin display name for A–Z sorting (`Đ -> D`, `Ă/Â -> A`, etc.).
   */
  fun sortKey(raw: String): String {
    val clean = raw.trim().replace('Đ', 'D').replace('đ', 'd')
    val decomposed = Normalizer.normalize(clean, Normalizer.Form.NFD)
    return COMBINING_MARKS_REGEX.replace(decomposed, "").lowercase(Locale.US)
  }

  /**
   * Returns an uppercase A–Z bucket label for [raw], or `#` for digits/symbols/blank strings.
   */
  fun sectionLetterFor(raw: String): String {
    val key = sortKey(raw)
    val firstChar = key.firstOrNull() ?: return "#"
    return if (firstChar in 'a'..'z') firstChar.uppercaseChar().toString() else "#"
  }

  fun <T> groupByLetter(
    items: List<T>,
    descending: Boolean = false,
    nameSelector: (T) -> String
  ): List<AlphabetSection<T>> {
    if (items.isEmpty()) return emptyList()
    val sorted = if (descending) {
      items.sortedByDescending { sortKey(nameSelector(it)) }
    } else {
      items.sortedBy { sortKey(nameSelector(it)) }
    }

    val grouped = LinkedHashMap<String, MutableList<T>>()
    for (item in sorted) {
      val letter = sectionLetterFor(nameSelector(item))
      grouped.getOrPut(letter) { mutableListOf() }.add(item)
    }

    val orderedLetters = grouped.keys.sortedWith(
      Comparator { a, b ->
        when {
          a == b -> 0
          a == "#" -> 1
          b == "#" -> -1
          descending -> b.compareTo(a)
          else -> a.compareTo(b)
        }
      }
    )

    return orderedLetters.map { letter ->
      AlphabetSection(letter = letter, items = grouped[letter].orEmpty())
    }
  }
}

object AlbumSorter {
  fun sort(albums: List<AlbumGroup>, option: AlbumSortOption): List<AlbumGroup> = when (option) {
    AlbumSortOption.NAME_ASC -> albums.sortedBy { AlphabetSectionHelper.sortKey(it.name) }
    AlbumSortOption.NAME_DESC -> albums.sortedByDescending { AlphabetSectionHelper.sortKey(it.name) }
    AlbumSortOption.TRACK_COUNT_DESC -> albums.sortedWith(
      compareByDescending<AlbumGroup> { it.trackCount }
        .thenBy { AlphabetSectionHelper.sortKey(it.name) }
    )
    AlbumSortOption.RECENTLY_ADDED -> albums.sortedWith(
      compareByDescending<AlbumGroup> { album -> album.tracks.maxOfOrNull { it.updatedAtEpochMs } ?: 0L }
        .thenBy { AlphabetSectionHelper.sortKey(it.name) }
    )
  }

  fun groupIntoAlphabetSections(
    albums: List<AlbumGroup>,
    descending: Boolean = false
  ): List<AlphabetSection<AlbumGroup>> =
    AlphabetSectionHelper.groupByLetter(albums, descending = descending) { it.name }
}

object ArtistGrouper {
  fun groupTracks(tracks: List<TrackEntity>): List<ArtistGroup> {
    if (tracks.isEmpty()) return emptyList()

    return tracks
      .groupBy { track ->
        val cleanArtist = track.artist.trim().ifBlank { "Nghệ sĩ chưa rõ" }
        AlphabetSectionHelper.sortKey(cleanArtist)
      }
      .map { (key, artistTracks) ->
        val sortedTracks = artistTracks.sortedBy { AlphabetSectionHelper.sortKey(it.title) }
        val displayName = sortedTracks.first().artist.trim().ifBlank { "Nghệ sĩ chưa rõ" }
        val artistAlbums = AlbumGrouper.groupTracks(sortedTracks)
        ArtistGroup(
          key = key,
          name = displayName,
          artworkUrl = sortedTracks.firstNotNullOfOrNull { it.artworkUrl?.takeIf(String::isNotBlank) },
          albums = artistAlbums,
          tracks = sortedTracks
        )
      }
      .sortedBy { AlphabetSectionHelper.sortKey(it.name) }
  }

  fun groupIntoAlphabetSections(artists: List<ArtistGroup>): List<AlphabetSection<ArtistGroup>> =
    AlphabetSectionHelper.groupByLetter(artists, descending = false) { it.name }
}
