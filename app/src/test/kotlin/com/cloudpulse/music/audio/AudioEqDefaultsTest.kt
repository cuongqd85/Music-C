package com.cloudpulse.music.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioEqDefaultsTest {

  @Test
  fun snapGainDb_clampsAndRoundsToHalfDbIncrements() {
    assertEquals(-12.0f, AudioEqDefaults.snapGainDb(-20f), 0.001f)
    assertEquals(12.0f, AudioEqDefaults.snapGainDb(25f), 0.001f)
    assertEquals(0.0f, AudioEqDefaults.snapGainDb(Float.NaN), 0.001f)
    assertEquals(3.5f, AudioEqDefaults.snapGainDb(3.4f), 0.001f)
    assertEquals(3.5f, AudioEqDefaults.snapGainDb(3.7f), 0.001f)
    assertEquals(4.0f, AudioEqDefaults.snapGainDb(3.8f), 0.001f)
  }

  @Test
  fun computeEffectiveBandGains_appliesBassAndTrebleShelvesSmoothlyAndClamps() {
    val flat = List(10) { 0f }
    val withBass = AudioEqDefaults.computeEffectiveBandGains(flat, bassBoostDb = 10f, trebleDb = 0f)
    assertEquals(10, withBass.size)
    assertEquals(10.0f, withBass[0], 0.001f) // 31Hz full bass boost
    assertTrue(withBass[1] > withBass[2] && withBass[2] > withBass[3])
    assertEquals(0.0f, withBass[5], 0.001f) // 1kHz untouched
    assertEquals(0.0f, withBass[9], 0.001f) // 16kHz untouched

    val withTreble = AudioEqDefaults.computeEffectiveBandGains(flat, bassBoostDb = 0f, trebleDb = 8f)
    assertEquals(0.0f, withTreble[0], 0.001f)
    assertEquals(8.0f, withTreble[9], 0.001f) // 16kHz full treble boost
    assertTrue(withTreble[9] > withTreble[8] && withTreble[8] > withTreble[7])

    // Extreme stacking should clamp safely at +15 dB
    val extreme = AudioEqDefaults.computeEffectiveBandGains(List(10) { 12f }, bassBoostDb = 12f, trebleDb = 12f)
    extreme.forEach { gain ->
      assertTrue("Gain $gain exceeded safe DSP limit", gain <= AudioEqDefaults.MAX_EFFECTIVE_DB)
    }
  }

  @Test
  fun bandsJson_roundTripsAndHandlesMalformedInput() {
    val input = listOf(4.5f, 3.0f, 1.5f, 0f, -1.5f, -0.5f, 1.0f, 2.5f, 3.5f, 2.0f)
    val encoded = AudioEqDefaults.encodeBandsJson(input)
    val decoded = AudioEqDefaults.decodeBandsJson(encoded)
    assertEquals(10, decoded.size)
    input.forEachIndexed { idx, expected ->
      assertEquals(expected, decoded[idx], 0.001f)
    }

    // Malformed / short JSON always pads cleanly to 10 bands
    assertEquals(AudioEqDefaults.FLAT_BANDS, AudioEqDefaults.decodeBandsJson(null))
    assertEquals(10, AudioEqDefaults.decodeBandsJson("[2.0, -1.0]").size)
  }

  @Test
  fun systemPresets_haveUniqueIdsValidBandsAndLimiterEnabled() {
    val presets = AudioEqDefaults.createSystemPresets()
    assertEquals(8, presets.size)
    assertEquals(8, presets.map { it.id }.toSet().size)
    presets.forEach { preset ->
      assertTrue(preset.isSystem)
      assertTrue(preset.limiterEnabled)
      assertEquals(10, AudioEqDefaults.decodeBandsJson(preset.bandsDbJson).size)
    }
  }

  @Test
  fun buildDeviceKey_normalizesDeviceNamesDeterministically() {
    assertEquals("speaker", AudioEqDefaults.buildDeviceKey(AudioDeviceCategory.SPEAKER, "Built-in"))
    assertEquals("wired_headset", AudioEqDefaults.buildDeviceKey(AudioDeviceCategory.WIRED, null))
    assertEquals("bt:sony_wh_1000xm5", AudioEqDefaults.buildDeviceKey(AudioDeviceCategory.BLUETOOTH, "Sony WH-1000XM5"))
    assertEquals("usb:fiio_ka11", AudioEqDefaults.buildDeviceKey(AudioDeviceCategory.USB, "FiiO KA11"))
  }
}
