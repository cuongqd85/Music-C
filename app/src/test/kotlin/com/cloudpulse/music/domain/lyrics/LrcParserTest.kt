package com.cloudpulse.music.domain.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserTest {

  @Test
  fun parse_singleTimestampsCentisecondsAndMilliseconds() {
    val lrc = """
      [ti:CloudPulse Anthem]
      [ar:CloudPulse]
      [00:05.25]Dòng một
      [01:02.345]Dòng hai
      [02:10]Dòng ba không mili giây
    """.trimIndent()

    val parsed = LrcParser.parse(lrc)
    assertTrue(parsed.isSynced)
    assertEquals(0L, parsed.offsetMs)
    assertEquals(3, parsed.lines.size)

    assertEquals(5_250L, parsed.lines[0].timeMs)
    assertEquals("Dòng một", parsed.lines[0].text)

    assertEquals(62_345L, parsed.lines[1].timeMs)
    assertEquals("Dòng hai", parsed.lines[1].text)

    assertEquals(130_000L, parsed.lines[2].timeMs)
    assertEquals("Dòng ba không mili giây", parsed.lines[2].text)
  }

  @Test
  fun parse_multipleTimestampsOnSameLine_expandsAndSortsChronologically() {
    val lrc = """
      [00:12.00][01:05.50]Điệp khúc
      [00:30.00]Phiên khúc
    """.trimIndent()

    val parsed = LrcParser.parse(lrc)
    assertTrue(parsed.isSynced)
    assertEquals(3, parsed.lines.size)

    assertEquals(12_000L, parsed.lines[0].timeMs)
    assertEquals("Điệp khúc", parsed.lines[0].text)

    assertEquals(30_000L, parsed.lines[1].timeMs)
    assertEquals("Phiên khúc", parsed.lines[1].text)

    assertEquals(65_500L, parsed.lines[2].timeMs)
    assertEquals("Điệp khúc", parsed.lines[2].text)
  }

  @Test
  fun parse_offsetTag_adjustsTimestampsForPositiveAndNegativeOffsets() {
    val positiveOffsetLrc = """
      [offset:+500]
      [00:00.20]Câu mở đầu bị kẹp về 0
      [00:10.00]Câu thứ hai sớm hơn 500ms
    """.trimIndent()

    val positiveParsed = LrcParser.parse(positiveOffsetLrc)
    assertTrue(positiveParsed.isSynced)
    assertEquals(500L, positiveParsed.offsetMs)
    assertEquals(0L, positiveParsed.lines[0].timeMs)
    assertEquals(9_500L, positiveParsed.lines[1].timeMs)

    val negativeOffsetLrc = """
      [offset:-750]
      [00:10.00]Câu bị trễ thêm 750ms
    """.trimIndent()

    val negativeParsed = LrcParser.parse(negativeOffsetLrc)
    assertTrue(negativeParsed.isSynced)
    assertEquals(-750L, negativeParsed.offsetMs)
    assertEquals(10_750L, negativeParsed.lines[0].timeMs)
  }

  @Test
  fun parse_plainTextWithoutTimestamps_detectsPlainLyrics() {
    val plain = """
      Một bài hát không có mốc thời gian
      Dòng thứ hai của lời thường
    """.trimIndent()

    val parsed = LrcParser.parse(plain)
    assertFalse(parsed.isSynced)
    assertFalse(parsed.isEmpty)
    assertTrue(parsed.lines.isEmpty())
    assertEquals(plain, parsed.plainText)
  }

  @Test
  fun parse_emptyOrBlank_returnsEmptyParsedLyrics() {
    assertTrue(LrcParser.parse(null).isEmpty)
    assertTrue(LrcParser.parse("   \n\t  ").isEmpty)
  }

  @Test
  fun findActiveLineIndex_binarySearchHandlesAllBoundaries() {
    val lines = listOf(
      LrcLine(5_000L, "Line 0"),
      LrcLine(12_000L, "Line 1"),
      LrcLine(25_500L, "Line 2"),
      LrcLine(40_000L, "Line 3")
    )

    assertEquals(-1, LrcParser.findActiveLineIndex(emptyList(), 10_000L))
    assertEquals(-1, LrcParser.findActiveLineIndex(lines, 0L))
    assertEquals(-1, LrcParser.findActiveLineIndex(lines, 4_999L))
    assertEquals(0, LrcParser.findActiveLineIndex(lines, 5_000L))
    assertEquals(0, LrcParser.findActiveLineIndex(lines, 11_999L))
    assertEquals(1, LrcParser.findActiveLineIndex(lines, 12_000L))
    assertEquals(2, LrcParser.findActiveLineIndex(lines, 30_000L))
    assertEquals(3, LrcParser.findActiveLineIndex(lines, 40_000L))
    assertEquals(3, LrcParser.findActiveLineIndex(lines, 999_000L))
  }

  @Test
  fun withOffset_insertsReplacesRemovesAndClampsCorrectly() {
    val baseLrc = """
      [ti:Test Song]
      [00:10.00]First line
      [00:20.00]Second line
    """.trimIndent()

    // Positive offset shifts lyrics earlier
    val shiftedEarlier = LrcParser.withOffset(baseLrc, 1_200L)
    assertTrue(shiftedEarlier.startsWith("[offset:+1200]\n"))
    val parsedEarlier = LrcParser.parse(shiftedEarlier)
    assertEquals(1_200L, parsedEarlier.offsetMs)
    assertEquals(8_800L, parsedEarlier.lines[0].timeMs)
    assertEquals(18_800L, parsedEarlier.lines[1].timeMs)

    // Replacing existing offset with negative offset delays lyrics
    val shiftedLater = LrcParser.withOffset(shiftedEarlier, -800L)
    assertTrue(shiftedLater.startsWith("[offset:-800]\n"))
    assertEquals(1, Regex("""\[offset:""").findAll(shiftedLater).count())
    val parsedLater = LrcParser.parse(shiftedLater)
    assertEquals(-800L, parsedLater.offsetMs)
    assertEquals(10_800L, parsedLater.lines[0].timeMs)

    // Resetting to 0 strips the offset tag cleanly
    val reset = LrcParser.withOffset(shiftedLater, 0L)
    assertFalse(reset.contains("[offset:"))
    val parsedReset = LrcParser.parse(reset)
    assertEquals(0L, parsedReset.offsetMs)
    assertEquals(10_000L, parsedReset.lines[0].timeMs)

    // Clamps extreme offsets to ±MAX_OFFSET_MS
    val clampedPos = LrcParser.withOffset(baseLrc, 999_000L)
    assertTrue(clampedPos.startsWith("[offset:+${LrcParser.MAX_OFFSET_MS}]\n"))
    val clampedNeg = LrcParser.withOffset(baseLrc, -999_000L)
    assertTrue(clampedNeg.startsWith("[offset:-${LrcParser.MAX_OFFSET_MS}]\n"))
  }

  @Test
  fun formatOffsetSeconds_formatsZeroPositiveAndNegativeCleanly() {
    assertEquals("0.0s", LrcParser.formatOffsetSeconds(0L))
    assertEquals("+0.2s", LrcParser.formatOffsetSeconds(200L))
    assertEquals("+1.5s", LrcParser.formatOffsetSeconds(1_500L))
    assertEquals("-0.6s", LrcParser.formatOffsetSeconds(-600L))
    assertEquals("-2.0s", LrcParser.formatOffsetSeconds(-2_000L))
  }
}
