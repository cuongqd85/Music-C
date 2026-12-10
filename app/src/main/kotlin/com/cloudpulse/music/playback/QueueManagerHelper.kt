package com.cloudpulse.music.playback

/**
 * Immutable snapshot of a playback queue used by [QueueManagerHelper].
 * [currentIndex] is `-1` when nothing is selected (empty queue).
 */
data class QueueSnapshot<T>(
  val items: List<T>,
  val currentIndex: Int
) {
  val current: T? get() = items.getOrNull(currentIndex)
}

/**
 * Pure-Kotlin queue math (no Android / Media3 dependency) shared by [PlaybackController]
 * and the Up Next queue sheet. Every operation keeps `currentIndex` pointing at the same
 * playing item whenever that item still exists.
 */
object QueueManagerHelper {

  fun normalizeCurrentIndex(size: Int, currentIndex: Int): Int = when {
    size <= 0 -> -1
    currentIndex !in 0 until size -> 0
    else -> currentIndex
  }

  /** Position at which a "Phát kế tiếp" item should be inserted. */
  fun playNextInsertIndex(size: Int, currentIndex: Int): Int {
    if (size <= 0) return 0
    val safeCurrent = normalizeCurrentIndex(size, currentIndex)
    return (safeCurrent + 1).coerceIn(0, size)
  }

  fun <T> playNext(snapshot: QueueSnapshot<T>, item: T): QueueSnapshot<T> {
    val items = snapshot.items
    if (items.isEmpty()) return QueueSnapshot(listOf(item), 0)
    val insertAt = playNextInsertIndex(items.size, snapshot.currentIndex)
    val newItems = items.toMutableList().apply { add(insertAt, item) }
    return QueueSnapshot(newItems, normalizeCurrentIndex(items.size, snapshot.currentIndex))
  }

  fun <T> addToEnd(snapshot: QueueSnapshot<T>, item: T): QueueSnapshot<T> {
    val newItems = snapshot.items + item
    val current = if (snapshot.items.isEmpty()) 0 else normalizeCurrentIndex(snapshot.items.size, snapshot.currentIndex)
    return QueueSnapshot(newItems, current)
  }

  fun isValidMove(size: Int, fromIndex: Int, toIndex: Int): Boolean =
    fromIndex in 0 until size && toIndex in 0 until size && fromIndex != toIndex

  /** Computes where the currently playing item lands after moving `from -> to`. */
  fun currentIndexAfterMove(currentIndex: Int, fromIndex: Int, toIndex: Int): Int = when {
    currentIndex == fromIndex -> toIndex
    fromIndex < currentIndex && toIndex >= currentIndex -> currentIndex - 1
    fromIndex > currentIndex && toIndex <= currentIndex -> currentIndex + 1
    else -> currentIndex
  }

  fun <T> move(snapshot: QueueSnapshot<T>, fromIndex: Int, toIndex: Int): QueueSnapshot<T> {
    if (!isValidMove(snapshot.items.size, fromIndex, toIndex)) return snapshot
    val newItems = snapshot.items.toMutableList()
    val moved = newItems.removeAt(fromIndex)
    newItems.add(toIndex, moved)
    return QueueSnapshot(newItems, currentIndexAfterMove(snapshot.currentIndex, fromIndex, toIndex))
  }

  /**
   * Current index after removing [removeIndex]. Removing the playing item keeps the same
   * slot (so the next song starts), clamped to the new last index.
   */
  fun currentIndexAfterRemove(size: Int, currentIndex: Int, removeIndex: Int): Int {
    val newSize = size - 1
    if (newSize <= 0) return -1
    return when {
      removeIndex < currentIndex -> currentIndex - 1
      removeIndex == currentIndex -> currentIndex.coerceAtMost(newSize - 1)
      else -> currentIndex
    }
  }

  fun <T> remove(snapshot: QueueSnapshot<T>, removeIndex: Int): QueueSnapshot<T> {
    if (removeIndex !in snapshot.items.indices) return snapshot
    val newItems = snapshot.items.toMutableList().apply { removeAt(removeIndex) }
    return QueueSnapshot(
      newItems,
      currentIndexAfterRemove(snapshot.items.size, snapshot.currentIndex, removeIndex)
    )
  }

  /** "Xóa hàng đợi": keeps only the currently playing item (or empties the queue). */
  fun <T> clearKeepingCurrent(snapshot: QueueSnapshot<T>): QueueSnapshot<T> {
    val current = snapshot.current ?: return QueueSnapshot(emptyList(), -1)
    return QueueSnapshot(listOf(current), 0)
  }

  /** Number of upcoming items after the current one. */
  fun upcomingCount(size: Int, currentIndex: Int): Int {
    if (size <= 0) return 0
    return (size - 1 - normalizeCurrentIndex(size, currentIndex)).coerceAtLeast(0)
  }
}
