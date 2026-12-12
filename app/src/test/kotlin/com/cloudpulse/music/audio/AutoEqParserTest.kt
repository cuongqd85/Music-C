package com.cloudpulse.music.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoEqParserTest {

  @Test
  fun parse_standardAutoEqWithPreampPkLscHsc_extractsAllFieldsAccurately() {
    val sample = """
      # Sony WH-1000XM5 Harman Over-Ear 2018
      Preamp: -6.2 dB
      Filter 1: ON LSC Fc 105 Hz Gain 4.5 dB Q 0.70
      Filter 2: ON PK Fc 220 Hz Gain -3.8 dB Q 1.25
      Filter 3: ON PK Fc 1000 Hz Gain 2.1 dB Q 1.80
      Filter 4: ON HSC Fc 10000 Hz Gain -2.5 dB Q 0.71
    """.trimIndent()

    val result = AutoEqParser.parse(sample, fileNameHint = "Sony WH-1000XM5 ParametricEQ.txt")
    assertTrue(result.isSuccess)
    val profile = result.getOrThrow()

    assertEquals("Sony WH-1000XM5", profile.suggestedName)
    assertEquals(-6.2f, profile.preampDb, 0.001f)
    assertEquals(4, profile.bands.size)
    assertEquals(0, profile.disabledFilterCount)
    assertEquals(0, profile.truncatedFilterCount)

    assertEquals(PeqFilterType.LOW_SHELF, profile.bands[0].filterType)
    assertEquals(105f, profile.bands[0].freqHz, 0.01f)
    assertEquals(4.5f, profile.bands[0].gainDb, 0.01f)
    assertEquals(0.70f, profile.bands[0].q, 0.001f)

    assertEquals(PeqFilterType.PEAK, profile.bands[1].filterType)
    assertEquals(220f, profile.bands[1].freqHz, 0.01f)
    assertEquals(-3.8f, profile.bands[1].gainDb, 0.01f)
    assertEquals(1.25f, profile.bands[1].q, 0.001f)

    assertEquals(PeqFilterType.HIGH_SHELF, profile.bands[3].filterType)
    assertEquals(10_000f, profile.bands[3].freqHz, 0.01f)
    assertEquals(-2.5f, profile.bands[3].gainDb, 0.01f)
    assertEquals(0.71f, profile.bands[3].q, 0.001f)
  }

  @Test
  fun parse_handlesUtf8BomUtf16KhzDecimalCommasOffFiltersAndMaxTenLimit() {
    val raw = buildString {
      append('\uFEFF')
      appendLine("Preamp: -4,5 dB")
      appendLine("Filter: ON LS Fc 80 Hz Gain +3,0 dB") // default Q for LS
      appendLine("Filter 2: OFF PK Fc 500 Hz Gain -6.0 dB Q 1.0") // skipped OFF
      appendLine("Filter 3: ON NONE Fc 800 Hz Gain 2.0 dB Q 1.0") // skipped NONE
      appendLine("Filter 4: ON PEQ Fc 1.5 kHz Gain -2.2 dB Q 2.40")
      appendLine("Filter 5: ON HS Fc 8 kHz Gain 1.8 dB") // default Q for HS
      for (i in 6..15) {
        appendLine("Filter $i: ON PK Fc ${i * 500} Hz Gain 1.0 dB Q 1.41")
      }
    }

    val utf16Bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + raw.toByteArray(Charsets.UTF_16LE)
    val profile = AutoEqParser.parse(utf16Bytes).getOrThrow()

    assertEquals(-4.5f, profile.preampDb, 0.001f)
    assertEquals(PeqBand.MAX_BANDS, profile.bands.size)
    assertEquals(2, profile.disabledFilterCount)
    assertEquals(3, profile.truncatedFilterCount) // 13 active filters -> 10 kept, 3 truncated

    // Band 0: LS without explicit Q gets Butterworth shelf default Q
    assertEquals(PeqFilterType.LOW_SHELF, profile.bands[0].filterType)
    assertEquals(80f, profile.bands[0].freqHz, 0.01f)
    assertEquals(3.0f, profile.bands[0].gainDb, 0.01f)
    assertEquals(PeqBand.DEFAULT_SHELF_Q, profile.bands[0].q, 0.001f)

    // Band 1: PEQ with kHz unit
    assertEquals(PeqFilterType.PEAK, profile.bands[1].filterType)
    assertEquals(1500f, profile.bands[1].freqHz, 0.01f)
    assertEquals(-2.2f, profile.bands[1].gainDb, 0.01f)

    // Band 2: HS with kHz unit & default Q
    assertEquals(PeqFilterType.HIGH_SHELF, profile.bands[2].filterType)
    assertEquals(8000f, profile.bands[2].freqHz, 0.01f)
    assertEquals(PeqBand.DEFAULT_SHELF_Q, profile.bands[2].q, 0.001f)
  }

  @Test
  fun parse_rejectsEmptyOrInvalidTextAndRoundTripsPeqCodec() {
    assertTrue(AutoEqParser.parse("").isFailure)
    assertTrue(AutoEqParser.parse("   \n# comment only\n").isFailure)
    assertTrue(AutoEqParser.parse("Just some random text without filters").isFailure)

    val bands = listOf(
      PeqBand(105f, 4.5f, 0.70f, PeqFilterType.LOW_SHELF, enabled = true),
      PeqBand(2500f, -3.2f, 2.10f, PeqFilterType.PEAK, enabled = false),
      PeqBand(9500f, 2.0f, 0.71f, PeqFilterType.HIGH_SHELF, enabled = true)
    )
    val encoded = PeqCodec.encode(bands)
    assertTrue(!encoded.isNullOrBlank())
    val decoded = PeqCodec.decode(encoded)
    assertEquals(bands, decoded)
    assertNull(PeqCodec.encode(emptyList()))
    assertTrue(PeqCodec.decode("malformed json").isEmpty())
  }
}
