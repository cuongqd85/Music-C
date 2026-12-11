package com.cloudpulse.music.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveAudioProfileResolverTest {

  @Test
  fun resolvePipeline_matches16BitHdmiArcHalWithTpdfDither() {
    val hdmiArc16 = AudioOutputDevice(
      key = "hdmi:smart_tv_pro",
      scopedKey = "tv:hdmi_arc",
      displayName = "HDMI ARC: Smart TV Pro",
      category = AudioDeviceCategory.HDMI_OPTICAL,
      routeType = AudioRouteType.HDMI_ARC_EARC,
      capabilities = AudioRouteCapabilities(
        supportsPcmFloat = false,
        supportsPcm24Or32Bit = false,
        supportedSampleRates = listOf(32000, 44100, 48000)
      )
    )
    val pipeline = AdaptiveAudioProfileResolver.resolvePipeline(
      device = hdmiArc16,
      mode = AudioOutputMode.AUTO_ADAPTIVE,
      eqEnabled = false,
      limiterEnabled = true
    )
    assertFalse("16-bit HDMI ARC HAL should output Int16 instead of Float", pipeline.effectiveFloatOutput)
    assertTrue("Int16 output should enable TPDF dither", pipeline.enableTpdfDither)
    assertEquals(-0.5f, pipeline.limiterCeilingDb, 0.001f)
  }

  @Test
  fun resolvePipeline_usesFloat32ForUsbDacAndProtectBluetoothHeadroom() {
    val usbDac = AudioOutputDevice(
      key = "usb:fiio_ka11",
      scopedKey = "usb:fiio_ka11",
      displayName = "USB DAC: FiiO KA11",
      category = AudioDeviceCategory.USB,
      routeType = AudioRouteType.USB_DAC,
      capabilities = AudioRouteCapabilities(supportsPcmFloat = true, supportedSampleRates = listOf(48000, 96000, 192000))
    )
    val usbPipeline = AdaptiveAudioProfileResolver.resolvePipeline(
      device = usbDac,
      mode = AudioOutputMode.AUTO_ADAPTIVE,
      eqEnabled = false,
      limiterEnabled = true
    )
    assertTrue(usbPipeline.effectiveFloatOutput)
    assertEquals(-0.3f, usbPipeline.limiterCeilingDb, 0.001f)

    val bt = AudioOutputDevice(
      key = "bt:sony_xm5",
      scopedKey = "bt:sony_xm5",
      displayName = "Bluetooth: Sony XM5",
      category = AudioDeviceCategory.BLUETOOTH,
      routeType = AudioRouteType.BLUETOOTH
    )
    val btPipeline = AdaptiveAudioProfileResolver.resolvePipeline(
      device = bt,
      mode = AudioOutputMode.AUTO_ADAPTIVE,
      eqEnabled = false,
      limiterEnabled = true
    )
    assertTrue(btPipeline.enableSoftwareDsp)
    assertEquals(-1.0f, btPipeline.limiterCeilingDb, 0.001f)
  }

  @Test
  fun scopedRouteKeys_isolateTvAndPhoneWhileKeepingPortableGearShared() {
    assertEquals("tv:hdmi_arc", AdaptiveAudioProfileResolver.buildScopedRouteKey(AudioRouteType.HDMI_ARC_EARC, "Smart TV Pro", isTvDevice = true))
    assertEquals("tv:optical", AdaptiveAudioProfileResolver.buildScopedRouteKey(AudioRouteType.OPTICAL_SPDIF, null, isTvDevice = true))
    assertEquals("tv:speaker", AdaptiveAudioProfileResolver.buildScopedRouteKey(AudioRouteType.TV_SPEAKER, null, isTvDevice = true))
    assertEquals("phone:speaker", AdaptiveAudioProfileResolver.buildScopedRouteKey(AudioRouteType.PHONE_SPEAKER, null, isTvDevice = false))
    assertEquals("bt:airpods_pro", AdaptiveAudioProfileResolver.buildScopedRouteKey(AudioRouteType.BLUETOOTH, "AirPods Pro", isTvDevice = true))
    assertEquals("bt:airpods_pro", AdaptiveAudioProfileResolver.buildScopedRouteKey(AudioRouteType.BLUETOOTH, "AirPods Pro", isTvDevice = false))

    assertTrue(AdaptiveAudioProfileResolver.isKeyApplicableToHost("bt:airpods_pro", isTvDevice = true))
    assertTrue(AdaptiveAudioProfileResolver.isKeyApplicableToHost("usb:fiio", isTvDevice = false))
    assertTrue(AdaptiveAudioProfileResolver.isKeyApplicableToHost("tv:hdmi_arc", isTvDevice = true))
    assertFalse(AdaptiveAudioProfileResolver.isKeyApplicableToHost("tv:hdmi_arc", isTvDevice = false))
    assertFalse(AdaptiveAudioProfileResolver.isKeyApplicableToHost("phone:speaker", isTvDevice = true))
  }

  @Test
  fun routeProfilesJson_roundTripsAndMergesNewestWithoutDroppingOtherHost() {
    val local = mapOf(
      "tv:hdmi_arc" to AudioRouteProfile("tv:hdmi_arc", eqEnabled = false, updatedAtEpochMs = 2000L),
      "bt:sony" to AudioRouteProfile("bt:sony", eqEnabled = true, bassBoostDb = 2f, updatedAtEpochMs = 1000L)
    )
    val remote = mapOf(
      "phone:speaker" to AudioRouteProfile("phone:speaker", eqEnabled = true, updatedAtEpochMs = 3000L),
      "bt:sony" to AudioRouteProfile("bt:sony", eqEnabled = true, bassBoostDb = 4f, updatedAtEpochMs = 5000L)
    )
    val merged = AdaptiveAudioProfileResolver.mergeRouteProfiles(local, remote, isTvDevice = true)
    assertEquals(3, merged.size)
    assertEquals(false, merged["tv:hdmi_arc"]?.eqEnabled)
    assertEquals(4f, merged["bt:sony"]?.bassBoostDb ?: 0f, 0.001f)
    assertTrue(merged.containsKey("phone:speaker"))

    val encoded = AdaptiveAudioProfileResolver.encodeRouteProfilesJson(merged)
    val decoded = AdaptiveAudioProfileResolver.decodeRouteProfilesJson(encoded)
    assertEquals(merged, decoded)
  }
}
