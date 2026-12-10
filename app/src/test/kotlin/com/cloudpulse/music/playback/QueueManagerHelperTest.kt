package com.cloudpulse.music.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueManagerHelperTest {

  private val base = QueueSnapshot(listOf("A", "B", "C", "D"), currentIndex = 1)

  @Test
  fun playNext_insertsRightAfterCurrent_andKeepsCurrent() {
    val result = QueueManagerHelper.playNext(base, "X")
    assertEquals(listOf("A", "B", "X", "C", "D"), result.items)
    assertEquals(1, result.currentIndex)
    assertEquals("B", result.current)
  }

  @Test
  fun playNext_onEmptyQueue_startsNewQueue() {
    val result = QueueManagerHelper.playNext(QueueSnapshot(emptyList<String>(), -1), "X")
    assertEquals(listOf("X"), result.items)
    assertEquals(0, result.currentIndex)
  }

  @Test
  fun playNextInsertIndex_handlesLastAndInvalidCurrent() {
    assertEquals(0, QueueManagerHelper.playNextInsertIndex(size = 0, currentIndex = -1))
    assertEquals(4, QueueManagerHelper.playNextInsertIndex(size = 4, currentIndex = 3))
    assertEquals(1, QueueManagerHelper.playNextInsertIndex(size = 4, currentIndex = 99))
  }

  @Test
  fun addToEnd_appends_andInitializesCurrentForEmptyQueue() {
    val appended = QueueManagerHelper.addToEnd(base, "Z")
    assertEquals(listOf("A", "B", "C", "D", "Z"), appended.items)
    assertEquals(1, appended.currentIndex)

    val fromEmpty = QueueManagerHelper.addToEnd(QueueSnapshot(emptyList<String>(), -1), "Z")
    assertEquals(0, fromEmpty.currentIndex)
  }

  @Test
  fun move_tracksCurrentItemAcrossAllDirections() {
    // Move current item itself
    val movedCurrent = QueueManagerHelper.move(base, fromIndex = 1, toIndex = 3)
    assertEquals(listOf("A", "C", "D", "B"), movedCurrent.items)
    assertEquals("B", movedCurrent.current)

    // Move item from before current to after it -> current shifts left
    val beforeToAfter = QueueManagerHelper.move(base, fromIndex = 0, toIndex = 2)
    assertEquals(listOf("B", "C", "A", "D"), beforeToAfter.items)
    assertEquals("B", beforeToAfter.current)

    // Move item from after current to before it -> current shifts right
    val afterToBefore = QueueManagerHelper.move(base, fromIndex = 3, toIndex = 0)
    assertEquals(listOf("D", "A", "B", "C"), afterToBefore.items)
    assertEquals("B", afterToBefore.current)

    // Move unrelated items after current -> unchanged current
    val unrelated = QueueManagerHelper.move(base, fromIndex = 2, toIndex = 3)
    assertEquals("B", unrelated.current)
  }

  @Test
  fun move_invalidIndices_returnsSameSnapshot() {
    assertEquals(base, QueueManagerHelper.move(base, 1, 1))
    assertEquals(base, QueueManagerHelper.move(base, -1, 2))
    assertEquals(base, QueueManagerHelper.move(base, 0, 9))
    assertFalse(QueueManagerHelper.isValidMove(4, 2, 2))
    assertTrue(QueueManagerHelper.isValidMove(4, 0, 3))
  }

  @Test
  fun remove_beforeCurrent_afterCurrent_andCurrent() {
    val removeBefore = QueueManagerHelper.remove(base, 0)
    assertEquals(listOf("B", "C", "D"), removeBefore.items)
    assertEquals("B", removeBefore.current)

    val removeAfter = QueueManagerHelper.remove(base, 3)
    assertEquals("B", removeAfter.current)

    // Removing the playing item -> next song takes the same slot
    val removeCurrent = QueueManagerHelper.remove(base, 1)
    assertEquals(listOf("A", "C", "D"), removeCurrent.items)
    assertEquals("C", removeCurrent.current)

    // Removing the playing last item -> clamps to new last index
    val lastPlaying = QueueSnapshot(listOf("A", "B"), 1)
    assertEquals("A", QueueManagerHelper.remove(lastPlaying, 1).current)

    // Removing the only item -> empty queue
    val single = QueueManagerHelper.remove(QueueSnapshot(listOf("A"), 0), 0)
    assertTrue(single.items.isEmpty())
    assertEquals(-1, single.currentIndex)
    assertNull(single.current)
  }

  @Test
  fun clearKeepingCurrent_andUpcomingCount() {
    val cleared = QueueManagerHelper.clearKeepingCurrent(base)
    assertEquals(listOf("B"), cleared.items)
    assertEquals(0, cleared.currentIndex)

    val emptyCleared = QueueManagerHelper.clearKeepingCurrent(QueueSnapshot(emptyList<String>(), -1))
    assertTrue(emptyCleared.items.isEmpty())

    assertEquals(2, QueueManagerHelper.upcomingCount(4, 1))
    assertEquals(0, QueueManagerHelper.upcomingCount(4, 3))
    assertEquals(0, QueueManagerHelper.upcomingCount(0, -1))
  }
}
