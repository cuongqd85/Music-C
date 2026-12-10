package com.cloudpulse.music.audio

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Monitors active Android audio output routes (Bluetooth headphones/speakers, USB DAC,
 * wired headset, built-in speaker) in real time to power Auto-EQ profile switching.
 */
class AudioDeviceMonitor(context: Context) {

  private val appContext = context.applicationContext
  private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
  private val isTvDevice: Boolean =
    (appContext.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)?.currentModeType ==
      Configuration.UI_MODE_TYPE_TELEVISION
  private val _activeDevice = MutableStateFlow(detectCurrentOutputDevice())
  val activeDevice: StateFlow<AudioOutputDevice> = _activeDevice.asStateFlow()

  private val deviceCallback = object : AudioDeviceCallback() {
    override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
      refreshActiveDevice()
    }

    override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
      refreshActiveDevice()
    }
  }

  init {
    runCatching {
      audioManager.registerAudioDeviceCallback(deviceCallback, null)
    }
  }

  fun refreshActiveDevice() {
    val detected = detectCurrentOutputDevice()
    if (detected != _activeDevice.value) {
      _activeDevice.value = detected
    }
  }

  private fun detectCurrentOutputDevice(): AudioOutputDevice {
    val outputs = runCatching {
      audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
    }.getOrDefault(emptyList())

    // Priority: Bluetooth > USB DAC/Headset > Wired Headset > Speaker
    val btDevice = outputs.firstOrNull { info ->
      info.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
          (info.type == AudioDeviceInfo.TYPE_BLE_HEADSET || info.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)) ||
        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && info.type == AudioDeviceInfo.TYPE_HEARING_AID)
    }
    if (btDevice != null) {
      val name = btDevice.productName?.toString()?.trim().takeUnless { it.isNullOrBlank() } ?: "Bluetooth"
      return AudioOutputDevice(
        key = AudioEqDefaults.buildDeviceKey(AudioDeviceCategory.BLUETOOTH, name),
        displayName = "Bluetooth: $name",
        category = AudioDeviceCategory.BLUETOOTH
      )
    }

    val usbDevice = outputs.firstOrNull { info ->
      info.type == AudioDeviceInfo.TYPE_USB_HEADSET || info.type == AudioDeviceInfo.TYPE_USB_DEVICE
    }
    if (usbDevice != null) {
      val name = usbDevice.productName?.toString()?.trim().takeUnless { it.isNullOrBlank() } ?: "USB Audio"
      return AudioOutputDevice(
        key = AudioEqDefaults.buildDeviceKey(AudioDeviceCategory.USB, name),
        displayName = "USB DAC: $name",
        category = AudioDeviceCategory.USB
      )
    }

    val wiredDevice = outputs.firstOrNull { info ->
      info.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
        info.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
        info.type == AudioDeviceInfo.TYPE_LINE_ANALOG
    }
    if (wiredDevice != null) {
      return AudioOutputDevice(
        key = AudioEqDefaults.buildDeviceKey(AudioDeviceCategory.WIRED, null),
        displayName = if (isTvDevice) "Cổng Analog / Dàn âm thanh" else "Tai nghe có dây",
        category = AudioDeviceCategory.WIRED
      )
    }

    val hdmiOrOptical = outputs.firstOrNull { info ->
      info.type == AudioDeviceInfo.TYPE_HDMI ||
        info.type == AudioDeviceInfo.TYPE_HDMI_ARC ||
        info.type == AudioDeviceInfo.TYPE_LINE_DIGITAL ||
        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.type == AudioDeviceInfo.TYPE_HDMI_EARC)
    }
    if (hdmiOrOptical != null) {
      val name = hdmiOrOptical.productName?.toString()?.trim().takeUnless { it.isNullOrBlank() } ?: "HDMI / Optical"
      return AudioOutputDevice(
        key = AudioEqDefaults.buildDeviceKey(AudioDeviceCategory.HDMI_OPTICAL, name),
        displayName = "HDMI / Optical: $name",
        category = AudioDeviceCategory.HDMI_OPTICAL
      )
    }

    if (isTvDevice) {
      return AudioOutputDevice(
        key = "tv_speaker",
        displayName = "Loa TV / Soundbar",
        category = AudioDeviceCategory.HDMI_OPTICAL
      )
    }

    return AudioEqDefaults.DEFAULT_SPEAKER_DEVICE
  }
}
