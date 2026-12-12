package com.cloudpulse.music.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltInAutoEqCatalogTest {

  @Test
  fun catalogEntries_haveUniqueIdsValidPreampAndBandsWithinLimits() {
    val entries = BuiltInAutoEqCatalog.ENTRIES
    assertTrue("Expected at least 10 curated AutoEq headphone entries", entries.size >= 10)
    assertEquals(entries.size, entries.map { it.id }.toSet().size)

    for (entry in entries) {
      assertTrue(entry.brand.isNotBlank())
      assertTrue(entry.modelName.isNotBlank())
      assertTrue(entry.preampDb in PeqBand.MIN_PREAMP_DB..0f)
      assertTrue(entry.bands.size in 4..PeqBand.MAX_BANDS)
      for (band in entry.bands) {
        assertTrue(band.freqHz in PeqBand.MIN_FREQ_HZ..PeqBand.MAX_FREQ_HZ)
        assertTrue(band.gainDb in PeqBand.MIN_GAIN_DB..PeqBand.MAX_GAIN_DB)
        assertTrue(band.q in PeqBand.MIN_Q..PeqBand.MAX_Q)
      }
    }
  }

  @Test
  fun filter_matchesBrandModelAndFormFactorCaseInsensitively() {
    val sony = BuiltInAutoEqCatalog.filter("sony")
    assertTrue(sony.size >= 3)
    assertTrue(sony.all { it.brand.equals("Sony", ignoreCase = true) })

    val sennOverEar = BuiltInAutoEqCatalog.filter("hd 6", HeadphoneFormFactor.OVER_EAR)
    assertEquals(2, sennOverEar.size)

    val iems = BuiltInAutoEqCatalog.filter("", HeadphoneFormFactor.IEM)
    assertTrue(iems.size >= 3)
    assertTrue(iems.all { it.formFactor == HeadphoneFormFactor.IEM })
  }

  @Test
  fun autoEqExporter_roundTripsCleanlyThroughAutoEqParser() {
    for (entry in BuiltInAutoEqCatalog.ENTRIES) {
      val exported = AutoEqExporter.exportToText(
        presetName = "${entry.brand} ${entry.modelName}",
        preampDb = entry.preampDb,
        bands = entry.bands
      )
      assertTrue(exported.startsWith("# ${entry.brand} ${entry.modelName}"))
      assertTrue(exported.contains("Preamp:"))

      val reparsed = AutoEqParser.parse(exported).getOrThrow()
      assertEquals("${entry.brand} ${entry.modelName}", reparsed.suggestedName)
      assertEquals(entry.preampDb, reparsed.preampDb, 0.05f)
      assertEquals(entry.bands.size, reparsed.bands.size)

      entry.bands.forEachIndexed { idx, expected ->
        val actual = reparsed.bands[idx]
        assertEquals(expected.filterType, actual.filterType)
        assertEquals(expected.freqHz, actual.freqHz, 0.1f)
        assertEquals(expected.gainDb, actual.gainDb, 0.1f)
        assertEquals(expected.q, actual.q, 0.02f)
      }
    }

    assertEquals(
      "Sony WH-1000XM5 ParametricEQ.txt",
      AutoEqExporter.suggestExportFileName("Sony WH-1000XM5")
    )
    assertEquals(
      "My EQ Preset ParametricEQ.txt",
      AutoEqExporter.suggestExportFileName("My/EQ:Preset*")
    )
  }
}
