package com.cloudpulse.music.audio

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Real-time Android audio output route detector (`RealTimeAudioRouteDetector`).
 *
 * Uses actual playback routing (`AudioManager.getAudioDevicesForAttributes` on API 33+,
 * `AudioManager.activePlaybackConfigurations` on API 26–32, plus direct AudioTrack routing
 * updates when playing) and reads hardware HAL capabilities (`encodings`, `sampleRates`,
 * `channelCounts`) to classify all 7 output connection types accurately on both TV and Phone.
 */
class AudioDeviceMonitor(context: Context) {

  private val appContext = context.applicationContext
  private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
  val isTvDevice: Boolean =
    (appContext.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)?.currentModeType ==
      Configuration.UI_MODE_TYPE_TELEVISION

  @Volatile
  private var lastReportedRoutedDeviceInfo: AudioDeviceInfo? = null

  private val _activeDevice = MutableStateFlow(detectCurrentOutputDevice())
  val activeDevice: StateFlow<AudioOutputDevice> = _activeDevice.asStateFlow()

  private val deviceCallback = object : AudioDeviceCallback() {
    override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
      refreshActiveDevice()
    }

    override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
      if (removedDevices?.any { it.id == lastReportedRoutedDeviceInfo?.id } == true) {
        lastReportedRoutedDeviceInfo = null
      }
      refreshActiveDevice()
    }
  }

  private val playbackCallback = object : AudioManager.AudioPlaybackCallback() {
    override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
      refreshActiveDevice()
    }
  }

  init {
    runCatching {
      audioManager.registerAudioDeviceCallback(deviceCallback, null)
    }
    runCatching {
      audioManager.registerAudioPlaybackCallback(playbackCallback, null)
    }
  }

  fun reportActualRoutedDevice(info: AudioDeviceInfo?) {
    if (info != null) {
      lastReportedRoutedDeviceInfo = info
    }
    refreshActiveDevice()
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

    // 1. Highest accuracy: Android 13+ direct media attributes routing query
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val mediaAttrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()
      val routedForMedia = runCatching {
        audioManager.getAudioDevicesForAttributes(mediaAttrs)
      }.getOrDefault(emptyList()).firstOrNull { it.isSink }
      if (routedForMedia != null) {
        return toOutputDevice(routedForMedia, isFromActualRouting = true)
      }
    }

    // 2. Android 11–12 (API 30–32, e.g. TCL Android 12 TV): active playback config deviceInfo
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      @Suppress("DEPRECATION")
      val activeConfigDevice = runCatching {
        audioManager.activePlaybackConfigurations
          .firstOrNull { cfg ->
            cfg.audioAttributes.usage == AudioAttributes.USAGE_MEDIA && cfg.audioDeviceInfo != null
          }
          ?.audioDeviceInfo
      }.getOrNull()
      if (activeConfigDevice != null) {
        return toOutputDevice(activeConfigDevice, isFromActualRouting = true)
      }
    }

    // 3. Last routed device reported directly from ExoPlayer / AudioTrack
    lastReportedRoutedDeviceInfo?.let { reported ->
      val liveMatch = outputs.firstOrNull { it.id == reported.id } ?: reported
      return toOutputDevice(liveMatch, isFromActualRouting = true)
    }

    // 4. Deterministic fallback priority over currently connected sink devices
    val btDevice = outputs.firstOrNull { isBluetoothType(it.type) }
    if (btDevice != null) return toOutputDevice(btDevice, isFromActualRouting = false)

    val usbDevice = outputs.firstOrNull { isUsbType(it.type) }
    if (usbDevice != null) return toOutputDevice(usbDevice, isFromActualRouting = false)

    val wiredDevice = outputs.firstOrNull { isWiredAnalogType(it.type) }
    if (wiredDevice != null) return toOutputDevice(wiredDevice, isFromActualRouting = false)

    val hdmiArcDevice = outputs.firstOrNull { isHdmiType(it.type) }
    if (hdmiArcDevice != null) return toOutputDevice(hdmiArcDevice, isFromActualRouting = false)

    val opticalDevice = outputs.firstOrNull { isOpticalType(it.type) }
    if (opticalDevice != null) return toOutputDevice(opticalDevice, isFromActualRouting = false)

    val builtInSpeaker = outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
    if (builtInSpeaker != null) return toOutputDevice(builtInSpeaker, isFromActualRouting = false)

    return if (isTvDevice) {
      AudioOutputDevice(
        key = "tv_speaker",
        scopedKey = "tv:speaker",
        displayName = "Loa tích hợp TV",
        category = AudioDeviceCategory.HDMI_OPTICAL,
        routeType = AudioRouteType.TV_SPEAKER
      )
    } else {
      AudioEqDefaults.DEFAULT_SPEAKER_DEVICE
    }
  }

  private fun toOutputDevice(
    info: AudioDeviceInfo,
    isFromActualRouting: Boolean
  ): AudioOutputDevice {
    val rawName = info.productName?.toString()?.trim().takeUnless { it.isNullOrBlank() }
    val caps = readCapabilities(info, isFromActualRouting)
    val type = info.type

    return when {
      isBluetoothType(type) -> {
        val label = rawName ?: "Bluetooth"
        AudioOutputDevice(
          key = AudioEqDefaults.buildDeviceKey(AudioDeviceCategory.BLUETOOTH, label),
          scopedKey = AdaptiveAudioProfileResolver.buildScopedRouteKey(AudioRouteType.BLUETOOTH, label, isTvDevice),
          displayName = "Bluetooth: $label",
          category = AudioDeviceCategory.BLUETOOTH,
          routeType = AudioRouteType.BLUETOOTH,
          capabilities = caps
        )
      }

      isUsbType(type) -> {
        val label = rawName ?: "USB DAC"
        AudioOutputDevice(
          key = AudioEqDefaults.buildDeviceKey(AudioDeviceCategory.USB, label),
          scopedKey = AdaptiveAudioProfileResolver.buildScopedRouteKey(AudioRouteType.USB_DAC, label, isTvDevice),
          displayName = "USB DAC: $label",
          category = AudioDeviceCategory.USB,
          routeType = AudioRouteType.USB_DAC,
          capabilities = caps
        )
      }

      isOpticalType(type) -> {
        val suffix = rawName?.let { " ($it)" }.orEmpty()
        AudioOutputDevice(
          key = AudioEqDefaults.buildDeviceKey(AudioDeviceCategory.HDMI_OPTICAL, "optical_${rawName.orEmpty()}"),
          scopedKey = AdaptiveAudioProfileResolver.buildScopedRouteKey(AudioRouteType.OPTICAL_SPDIF, rawName, isTvDevice),
          displayName = "Optical / SPDIF$suffix",
          category = AudioDeviceCategory.HDMI_OPTICAL,
          routeType = AudioRouteType.OPTICAL_SPDIF,
          capabilities = caps
        )
      }

      isHdmiType(type) -> {
        val portTag = when {
          Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_HDMI_EARC -> "HDMI eARC"
          type == AudioDeviceInfo.TYPE_HDMI_ARC -> "HDMI ARC"
          else -> "HDMI"
        }
        val suffix = rawName?.let { ": $it" }.orEmpty()
        AudioOutputDevice(
          key = AudioEqDefaults.buildDeviceKey(AudioDeviceCategory.HDMI_OPTICAL, rawName ?: portTag),
          scopedKey = AdaptiveAudioProfileResolver.buildScopedRouteKey(AudioRouteType.HDMI_ARC_EARC, rawName, isTvDevice),
          displayName = "$portTag$suffix",
          category = AudioDeviceCategory.HDMI_OPTICAL,
          routeType = AudioRouteType.HDMI_ARC_EARC,
          capabilities = caps
        )
      }

      isWiredAnalogType(type) -> {
        AudioOutputDevice(
          key = AudioEqDefaults.buildDeviceKey(AudioDeviceCategory.WIRED, null),
          scopedKey = AdaptiveAudioProfileResolver.buildScopedRouteKey(AudioRouteType.WIRED_ANALOG, rawName, isTvDevice),
          displayName = if (isTvDevice) "Cổng Analog / AUX" else "Tai nghe dây / 3.5mm",
          category = AudioDeviceCategory.WIRED,
          routeType = AudioRouteType.WIRED_ANALOG,
          capabilities = caps
        )
      }

      type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> {
        val routeType = if (isTvDevice) AudioRouteType.TV_SPEAKER else AudioRouteType.PHONE_SPEAKER
        AudioOutputDevice(
          key = if (isTvDevice) "tv_speaker" else "speaker",
          scopedKey = AdaptiveAudioProfileResolver.buildScopedRouteKey(routeType, rawName, isTvDevice),
          displayName = if (isTvDevice) "Loa tích hợp TV" else "Loa ngoài điện thoại",
          category = if (isTvDevice) AudioDeviceCategory.HDMI_OPTICAL else AudioDeviceCategory.SPEAKER,
          routeType = routeType,
          capabilities = caps
        )
      }

      else -> {
        AudioOutputDevice(
          key = AudioEqDefaults.buildDeviceKey(AudioDeviceCategory.OTHER, rawName),
          scopedKey = AdaptiveAudioProfileResolver.buildScopedRouteKey(AudioRouteType.OTHER, rawName, isTvDevice),
          displayName = rawName ?: "Thiết bị âm thanh",
          category = AudioDeviceCategory.OTHER,
          routeType = AudioRouteType.OTHER,
          capabilities = caps
        )
      }
    }
  }

  private fun readCapabilities(
    info: AudioDeviceInfo,
    isFromActualRouting: Boolean
  ): AudioRouteCapabilities {
    val encodings = runCatching { info.encodings.toSet() }.getOrDefault(emptySet())
    val sampleRates = runCatching { info.sampleRates.filter { it > 0 }.sorted() }.getOrDefault(emptyList())
    val maxCh = runCatching { info.channelCounts.maxOrNull() ?: 2 }.getOrDefault(2)

    val supportsFloat = AudioFormat.ENCODING_PCM_FLOAT in encodings
    val supports24Or32 = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      AudioFormat.ENCODING_PCM_24BIT_PACKED in encodings || AudioFormat.ENCODING_PCM_32BIT in encodings
    } else {
      false
    }

    return AudioRouteCapabilities(
      supportsPcmFloat = supportsFloat,
      supportsPcm24Or32Bit = supports24Or32,
      supportedSampleRates = sampleRates,
      maxChannelCount = maxCh,
      isFromActualRouting = isFromActualRouting
    )
  }

  private fun isBluetoothType(type: Int): Boolean =
    type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
      (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER || type == AudioDeviceInfo.TYPE_BLE_BROADCAST)) ||
      (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && type == AudioDeviceInfo.TYPE_HEARING_AID)

  private fun isUsbType(type: Int): Boolean =
    type == AudioDeviceInfo.TYPE_USB_HEADSET || type == AudioDeviceInfo.TYPE_USB_DEVICE

  private fun isOpticalType(type: Int): Boolean =
    type == AudioDeviceInfo.TYPE_LINE_DIGITAL

  private fun isHdmiType(type: Int): Boolean =
    type == AudioDeviceInfo.TYPE_HDMI ||
      type == AudioDeviceInfo.TYPE_HDMI_ARC ||
      (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_HDMI_EARC)

  private fun isWiredAnalogType(type: Int): Boolean =
    type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
      type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
      type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
      type == AudioDeviceInfo.TYPE_AUX_LINE
}
