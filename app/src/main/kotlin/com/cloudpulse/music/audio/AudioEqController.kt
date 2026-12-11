package com.cloudpulse.music.audio

import android.content.Context
import android.media.AudioDeviceInfo
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import com.cloudpulse.music.data.local.EqPresetDao
import com.cloudpulse.music.data.local.EqPresetEntity
import com.cloudpulse.music.data.preferences.PlaybackPreferences
import com.cloudpulse.music.data.preferences.StoredEqPreferences
import com.cloudpulse.music.domain.model.SyncState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

/**
 * Coordinates the unified 64-bit Software DSP processor, Room `eq_presets` storage,
 * per-route DataStore profiles (`AudioRouteProfile`), real-time route detection,
 * and honest real-time Audio Signal Path telemetry across both Android TV and Phone.
 */
@OptIn(UnstableApi::class)
class AudioEqController(
  context: Context,
  private val eqPresetDao: EqPresetDao,
  private val playbackPreferences: PlaybackPreferences
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val legacyDspEngine = AudioDspEngine()
  private val deviceMonitor = AudioDeviceMonitor(context)

  /** Shared Media3 64-bit Double Biquad EQ + Route-Aware Limiter + TPDF Dither processor. */
  val softwareDspProcessor: HiFiSoftwareEqAudioProcessor = HiFiSoftwareEqAudioProcessor()

  val isTvDevice: Boolean
    get() = deviceMonitor.isTvDevice

  @Volatile private var routeProfiles: MutableMap<String, AudioRouteProfile> = mutableMapOf()
  @Volatile private var runtimeSourceSpec: String = "Chưa phát"
  @Volatile private var runtimeDecoderLabel: String = "FFmpeg Hi-Res"
  @Volatile private var runtimeActualEncoding: Int = C.ENCODING_INVALID
  @Volatile private var runtimeActualSampleRateHz: Int = 0
  @Volatile private var initialized: Boolean = false

  private val _state = MutableStateFlow(buildInitialState(deviceMonitor.activeDevice.value))
  val state: StateFlow<EqState> = _state.asStateFlow()

  val presets: Flow<List<EqPresetEntity>> = eqPresetDao.observePresets()

  init {
    scope.launch {
      ensureSystemPresetsSeeded()
      val stored = runCatching { playbackPreferences.eqPreferencesFlow.first() }
        .getOrDefault(StoredEqPreferences())
      routeProfiles = stored.routeProfiles.toMutableMap()

      val currentDevice = deviceMonitor.activeDevice.value
      val initialProfile = resolveInitialProfile(currentDevice, stored)
      applyStateForDevice(
        device = currentDevice,
        profile = initialProfile,
        decoderMode = AudioDecoderMode.fromDb(stored.decoderModeDb),
        autoEqEnabled = stored.autoEqEnabled,
        persist = false
      )
      initialized = true

      // Observe real-time audio route changes and swap cleanly to each route's own profile!
      deviceMonitor.activeDevice.collectLatest { nextDevice ->
        if (!initialized) return@collectLatest
        onActiveRouteChanged(nextDevice)
      }
    }
  }

  /**
   * Synchronously computes initial AudioSink configuration (`useFloatOutput`, `decoderMode`)
   * when [MusicPlaybackService] starts, guaranteeing exact HAL-matched output from track #1.
   */
  fun resolveInitialSinkConfig(): Pair<Boolean, AudioDecoderMode> {
    val stored = runCatching {
      runBlocking(Dispatchers.IO) { playbackPreferences.eqPreferencesFlow.first() }
    }.getOrDefault(StoredEqPreferences())
    val device = deviceMonitor.activeDevice.value
    val profile = resolveInitialProfile(device, stored)
    val pipeline = AdaptiveAudioProfileResolver.resolvePipeline(
      device = device,
      mode = profile.outputMode,
      eqEnabled = profile.eqEnabled,
      limiterEnabled = profile.limiterEnabled
    )
    return pipeline.effectiveFloatOutput to AudioDecoderMode.fromDb(stored.decoderModeDb)
  }

  fun attachAudioSession(audioSessionId: Int) {
    // Always keep legacy system DynamicsProcessing detached so TV HAL / MS12 / Optical never conflict
    if (legacyDspEngine.isAttached) {
      legacyDspEngine.release()
    }
    deviceMonitor.refreshActiveDevice()
    pushDspConfigAndTelemetry(_state.value)
  }

  fun releaseAudioSession() {
    if (legacyDspEngine.isAttached) {
      legacyDspEngine.release()
    }
    runtimeSourceSpec = "Chưa phát"
    runtimeActualEncoding = C.ENCODING_INVALID
    runtimeActualSampleRateHz = 0
    pushDspConfigAndTelemetry(_state.value)
  }

  fun refreshActiveRoute() {
    deviceMonitor.refreshActiveDevice()
  }

  fun reportActualRoutedDevice(info: AudioDeviceInfo?) {
    deviceMonitor.reportActualRoutedDevice(info)
  }

  fun reportRuntimePlaybackTelemetry(
    sourceSpec: String? = null,
    decoderName: String? = null,
    outputEncoding: Int? = null,
    outputSampleRateHz: Int? = null
  ) {
    if (!sourceSpec.isNullOrBlank()) runtimeSourceSpec = sourceSpec
    if (!decoderName.isNullOrBlank()) runtimeDecoderLabel = formatDecoderLabel(decoderName)
    if (outputEncoding != null && outputEncoding != C.ENCODING_INVALID) {
      runtimeActualEncoding = outputEncoding
    }
    if (outputSampleRateHz != null && outputSampleRateHz > 0) {
      runtimeActualSampleRateHz = outputSampleRateHz
    }
    pushDspConfigAndTelemetry(_state.value)
  }

  /**
   * Applies freshly pulled route profiles from Cloud Sync live without overwriting fixed profiles
   * belonging to the other device type (`tv:*` vs `phone:*`).
   */
  fun applySyncedRouteProfiles(mergedProfiles: Map<String, AudioRouteProfile>) {
    routeProfiles = mergedProfiles.toMutableMap()
    val currentDevice = deviceMonitor.activeDevice.value
    val updatedProfile = routeProfiles[currentDevice.scopedKey] ?: return
    applyStateForDevice(
      device = currentDevice,
      profile = updatedProfile,
      decoderMode = _state.value.decoderMode,
      autoEqEnabled = _state.value.autoEqEnabled,
      persist = false
    )
  }

  fun setOutputMode(mode: AudioOutputMode) {
    updateCurrentRouteAndPersist { it.copy(outputMode = mode) }
  }

  fun setDecoderMode(mode: AudioDecoderMode) {
    updateCurrentRouteAndPersist { it.copy(decoderMode = mode) }
  }

  fun setEnabled(enabled: Boolean) {
    updateCurrentRouteAndPersist { it.copy(enabled = enabled) }
  }

  fun setLimiterEnabled(enabled: Boolean) {
    updateCurrentRouteAndPersist { it.copy(limiterEnabled = enabled) }
  }

  fun setAutoEqEnabled(enabled: Boolean) {
    updateCurrentRouteAndPersist { it.copy(autoEqEnabled = enabled) }
    if (enabled) {
      scope.launch {
        onActiveRouteChanged(_state.value.activeDevice)
      }
    }
  }

  fun setBandGain(bandIndex: Int, gainDb: Float) {
    if (bandIndex !in 0 until AudioEqDefaults.BAND_COUNT) return
    val snapped = AudioEqDefaults.snapGainDb(gainDb)
    updateCurrentRouteAndPersist { state ->
      val nextBands = state.bandsDb.toMutableList().apply {
        while (size < AudioEqDefaults.BAND_COUNT) add(0f)
        this[bandIndex] = snapped
      }
      state.copy(
        enabled = true,
        activePresetId = AudioEqDefaults.PRESET_CUSTOM_ID,
        activePresetName = "Tùy chỉnh",
        bandsDb = nextBands
      )
    }
  }

  fun setPreamp(preampDb: Float) {
    val snapped = AudioEqDefaults.snapGainDb(preampDb)
    updateCurrentRouteAndPersist { state ->
      state.copy(
        enabled = true,
        preampDb = snapped,
        activePresetId = AudioEqDefaults.PRESET_CUSTOM_ID,
        activePresetName = "Tùy chỉnh"
      )
    }
  }

  fun setBassBoost(bassDb: Float) {
    val snapped = AudioEqDefaults.snapGainDb(bassDb, AudioEqDefaults.MIN_BASS_DB, AudioEqDefaults.MAX_BASS_DB)
    updateCurrentRouteAndPersist { state ->
      state.copy(
        enabled = true,
        bassBoostDb = snapped,
        activePresetId = AudioEqDefaults.PRESET_CUSTOM_ID,
        activePresetName = "Tùy chỉnh"
      )
    }
  }

  fun setTreble(trebleDb: Float) {
    val snapped = AudioEqDefaults.snapGainDb(trebleDb, AudioEqDefaults.MIN_TREBLE_DB, AudioEqDefaults.MAX_TREBLE_DB)
    updateCurrentRouteAndPersist { state ->
      state.copy(
        enabled = true,
        trebleDb = snapped,
        activePresetId = AudioEqDefaults.PRESET_CUSTOM_ID,
        activePresetName = "Tùy chỉnh"
      )
    }
  }

  fun selectPreset(preset: EqPresetEntity) {
    applyPresetInternal(preset, enableEq = true)
  }

  fun resetFlat() {
    updateCurrentRouteAndPersist { state ->
      state.copy(
        activePresetId = AudioEqDefaults.PRESET_FLAT_ID,
        activePresetName = "Phẳng (Flat)",
        preampDb = 0f,
        bassBoostDb = 0f,
        trebleDb = 0f,
        bandsDb = AudioEqDefaults.FLAT_BANDS
      )
    }
  }

  suspend fun saveCustomPreset(name: String): Result<EqPresetEntity> = withContext(Dispatchers.IO) {
    runCatching {
      val cleanName = name.trim()
      require(cleanName.isNotBlank()) { "Tên preset không được để trống" }
      val current = _state.value
      val entity = EqPresetEntity(
        id = UUID.randomUUID().toString(),
        name = cleanName,
        isSystem = false,
        preampDb = current.preampDb,
        bassBoostDb = current.bassBoostDb,
        trebleDb = current.trebleDb,
        limiterEnabled = current.limiterEnabled,
        bandsDbJson = AudioEqDefaults.encodeBandsJson(current.bandsDb),
        updatedAtEpochMs = System.currentTimeMillis(),
        syncState = SyncState.DIRTY.name
      )
      eqPresetDao.upsert(entity)
      applyPresetInternal(entity, enableEq = current.enabled)
      entity
    }
  }

  suspend fun deleteCustomPreset(presetId: String) = withContext(Dispatchers.IO) {
    eqPresetDao.softDeleteCustom(presetId)
    if (_state.value.activePresetId == presetId) {
      updateCurrentRouteAndPersist {
        it.copy(activePresetId = AudioEqDefaults.PRESET_CUSTOM_ID, activePresetName = "Tùy chỉnh")
      }
    }
  }

  /**
   * Binds the current EQ preset (or saves a custom device profile) to the currently connected
   * audio output route for Auto-EQ.
   */
  suspend fun assignActiveToCurrentDevice(): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val current = _state.value
      val device = current.activeDevice
      eqPresetDao.clearDeviceAssignment(device.scopedKey)
      if (device.key != device.scopedKey) {
        eqPresetDao.clearDeviceAssignment(device.key)
      }

      val targetPreset = eqPresetDao.getById(current.activePresetId) ?: run {
        val autoName = "Auto-EQ • ${device.displayName}"
        val created = EqPresetEntity(
          id = UUID.randomUUID().toString(),
          name = autoName,
          isSystem = false,
          preampDb = current.preampDb,
          bassBoostDb = current.bassBoostDb,
          trebleDb = current.trebleDb,
          limiterEnabled = current.limiterEnabled,
          bandsDbJson = AudioEqDefaults.encodeBandsJson(current.bandsDb),
          assignedDeviceKey = device.scopedKey,
          updatedAtEpochMs = System.currentTimeMillis(),
          syncState = SyncState.DIRTY.name
        )
        eqPresetDao.upsert(created)
        applyPresetInternal(created, enableEq = true)
        return@runCatching "Đã lưu & gán \"$autoName\" cho ${device.displayName}"
      }

      eqPresetDao.assignToDevice(targetPreset.id, device.scopedKey)
      "Đã gán preset \"${targetPreset.name}\" cho ${device.displayName}"
    }
  }

  suspend fun clearCurrentDeviceAssignment() = withContext(Dispatchers.IO) {
    val device = _state.value.activeDevice
    eqPresetDao.clearDeviceAssignment(device.scopedKey)
    if (device.key != device.scopedKey) {
      eqPresetDao.clearDeviceAssignment(device.key)
    }
  }

  private suspend fun onActiveRouteChanged(nextDevice: AudioOutputDevice) {
    val current = _state.value
    val savedForRoute = routeProfiles[nextDevice.scopedKey]
    val assignedPreset = if (current.autoEqEnabled) {
      eqPresetDao.findByAssignedDevice(nextDevice.scopedKey)
        ?: eqPresetDao.findByAssignedDevice(nextDevice.key)
    } else {
      null
    }

    val targetProfile = when {
      savedForRoute != null -> savedForRoute
      assignedPreset != null -> AudioRouteProfile(
        routeKey = nextDevice.scopedKey,
        outputModeDb = AudioOutputMode.AUTO_ADAPTIVE.dbValue,
        eqEnabled = true,
        activePresetId = assignedPreset.id,
        activePresetName = assignedPreset.name,
        preampDb = AudioEqDefaults.snapGainDb(assignedPreset.preampDb),
        bassBoostDb = AudioEqDefaults.snapGainDb(assignedPreset.bassBoostDb, AudioEqDefaults.MIN_BASS_DB, AudioEqDefaults.MAX_BASS_DB),
        trebleDb = AudioEqDefaults.snapGainDb(assignedPreset.trebleDb, AudioEqDefaults.MIN_TREBLE_DB, AudioEqDefaults.MAX_TREBLE_DB),
        limiterEnabled = assignedPreset.limiterEnabled,
        bandsDb = AudioEqDefaults.decodeBandsJson(assignedPreset.bandsDbJson)
      )
      else -> AdaptiveAudioProfileResolver.defaultProfileForRoute(nextDevice)
    }

    applyStateForDevice(
      device = nextDevice,
      profile = targetProfile,
      decoderMode = current.decoderMode,
      autoEqEnabled = current.autoEqEnabled,
      persist = false
    )
  }

  private fun resolveInitialProfile(
    device: AudioOutputDevice,
    stored: StoredEqPreferences
  ): AudioRouteProfile {
    stored.routeProfiles[device.scopedKey]?.let { return it }
    // Migrate legacy flat preferences only if it's not a TV device being polluted by Phone defaults
    if (!isTvDevice && stored.enabled) {
      return AudioRouteProfile(
        routeKey = device.scopedKey,
        outputModeDb = stored.outputModeDb,
        eqEnabled = stored.enabled,
        activePresetId = stored.activePresetId,
        activePresetName = stored.activePresetName,
        preampDb = stored.preampDb,
        bassBoostDb = stored.bassBoostDb,
        trebleDb = stored.trebleDb,
        limiterEnabled = stored.limiterEnabled,
        bandsDb = stored.bandsDb
      )
    }
    return AdaptiveAudioProfileResolver.defaultProfileForRoute(device).copy(
      outputModeDb = stored.outputModeDb
    )
  }

  private fun applyPresetInternal(preset: EqPresetEntity, enableEq: Boolean) {
    val bands = AudioEqDefaults.decodeBandsJson(preset.bandsDbJson)
    updateCurrentRouteAndPersist { state ->
      state.copy(
        enabled = enableEq,
        activePresetId = preset.id,
        activePresetName = preset.name,
        preampDb = AudioEqDefaults.snapGainDb(preset.preampDb),
        bassBoostDb = AudioEqDefaults.snapGainDb(
          preset.bassBoostDb,
          AudioEqDefaults.MIN_BASS_DB,
          AudioEqDefaults.MAX_BASS_DB
        ),
        trebleDb = AudioEqDefaults.snapGainDb(
          preset.trebleDb,
          AudioEqDefaults.MIN_TREBLE_DB,
          AudioEqDefaults.MAX_TREBLE_DB
        ),
        limiterEnabled = preset.limiterEnabled,
        bandsDb = bands
      )
    }
  }

  private fun applyStateForDevice(
    device: AudioOutputDevice,
    profile: AudioRouteProfile,
    decoderMode: AudioDecoderMode,
    autoEqEnabled: Boolean,
    persist: Boolean
  ) {
    val next = EqState(
      enabled = profile.eqEnabled,
      activePresetId = profile.activePresetId,
      activePresetName = profile.activePresetName,
      preampDb = profile.preampDb,
      bassBoostDb = profile.bassBoostDb,
      trebleDb = profile.trebleDb,
      limiterEnabled = profile.limiterEnabled,
      bandsDb = profile.bandsDb,
      autoEqEnabled = autoEqEnabled,
      activeDevice = device,
      outputMode = profile.outputMode,
      decoderMode = decoderMode
    )
    pushDspConfigAndTelemetry(next)
    if (persist) {
      persistState(next)
    }
  }

  private fun updateCurrentRouteAndPersist(transform: (EqState) -> EqState) {
    val updated = transform(_state.value)
    val now = System.currentTimeMillis()
    val routeKey = updated.activeDevice.scopedKey
    routeProfiles[routeKey] = AudioRouteProfile(
      routeKey = routeKey,
      outputModeDb = updated.outputMode.dbValue,
      eqEnabled = updated.enabled,
      activePresetId = updated.activePresetId,
      activePresetName = updated.activePresetName,
      preampDb = updated.preampDb,
      bassBoostDb = updated.bassBoostDb,
      trebleDb = updated.trebleDb,
      limiterEnabled = updated.limiterEnabled,
      bandsDb = updated.bandsDb,
      updatedAtEpochMs = now
    )
    pushDspConfigAndTelemetry(updated)
    persistState(updated, now)
  }

  private fun pushDspConfigAndTelemetry(raw: EqState) {
    val pipeline = AdaptiveAudioProfileResolver.resolvePipeline(
      device = raw.activeDevice,
      mode = raw.outputMode,
      eqEnabled = raw.enabled,
      limiterEnabled = raw.limiterEnabled
    )
    val effectiveBands = AudioEqDefaults.computeEffectiveBandGains(
      bandsDb = raw.bandsDb,
      bassBoostDb = raw.bassBoostDb,
      trebleDb = raw.trebleDb
    )

    val dspConfig = SoftwareDspConfig(
      eqEnabled = raw.enabled,
      preampDb = raw.preampDb,
      effectiveBandsDb = effectiveBands,
      limiterEnabled = raw.limiterEnabled && pipeline.enableSoftwareDsp,
      limiterCeilingDb = pipeline.limiterCeilingDb,
      enableTpdfDither = pipeline.enableTpdfDither
    )
    softwareDspProcessor.updateConfig(dspConfig)

    val dspLabel = when {
      dspConfig.hasActiveEqOrPreamp -> "64-bit EQ (${raw.activePresetName}) + Limiter ${String.format(Locale.US, "%.1f", pipeline.limiterCeilingDb)} dB"
      dspConfig.limiterEnabled -> "True-Peak Limiter ${String.format(Locale.US, "%.1f", pipeline.limiterCeilingDb)} dBTP"
      dspConfig.enableTpdfDither -> "Pure Bypass + TPDF Dither"
      else -> "Zero-Copy Bypass (0 CPU)"
    }

    val actualOutputPcm = when (runtimeActualEncoding) {
      C.ENCODING_PCM_FLOAT -> "PCM 32-bit Float"
      C.ENCODING_PCM_16BIT -> if (pipeline.enableTpdfDither) "PCM 16-bit (+TPDF)" else "PCM 16-bit"
      C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> "PCM 24-bit"
      C.ENCODING_PCM_32BIT -> "PCM 32-bit"
      else -> pipeline.outputFormatLabel
    } + if (runtimeActualSampleRateHz > 0) {
      val khz = if (runtimeActualSampleRateHz % 1000 == 0) {
        "${runtimeActualSampleRateHz / 1000} kHz"
      } else {
        String.format(Locale.US, "%.1f kHz", runtimeActualSampleRateHz / 1000.0)
      }
      " / $khz"
    } else ""

    val signalPath = AudioSignalPathInfo(
      sourceSpec = runtimeSourceSpec,
      decoderLabel = if (runtimeSourceSpec == "Chưa phát") raw.decoderMode.label else runtimeDecoderLabel,
      dspStageLabel = dspLabel,
      outputPcmLabel = actualOutputPcm,
      routeLabel = raw.activeDevice.displayName,
      halCapabilityLabel = raw.activeDevice.capabilities.formatSummary(),
      advisoryNote = pipeline.advisoryNote
    )

    _state.value = raw.copy(
      resolvedPipeline = pipeline,
      signalPath = signalPath,
      engineLabel = pipeline.strategySummary,
      isDspAttached = !dspConfig.isZeroCopyBypass
    )
  }

  private fun persistState(updated: EqState, timestampMs: Long = System.currentTimeMillis()) {
    val profilesSnapshot = routeProfiles.toMap()
    scope.launch {
      runCatching {
        playbackPreferences.saveEqPreferences(
          StoredEqPreferences(
            enabled = updated.enabled,
            activePresetId = updated.activePresetId,
            activePresetName = updated.activePresetName,
            preampDb = updated.preampDb,
            bassBoostDb = updated.bassBoostDb,
            trebleDb = updated.trebleDb,
            limiterEnabled = updated.limiterEnabled,
            autoEqEnabled = updated.autoEqEnabled,
            bandsDb = updated.bandsDb,
            outputModeDb = updated.outputMode.dbValue,
            decoderModeDb = updated.decoderMode.dbValue,
            routeProfiles = profilesSnapshot
          ),
          updatedAtEpochMs = timestampMs
        )
      }
    }
  }

  private suspend fun ensureSystemPresetsSeeded() {
    val existingIds = eqPresetDao.getAllActive().map { it.id }.toSet()
    val missing = AudioEqDefaults.createSystemPresets().filterNot { it.id in existingIds }
    if (missing.isNotEmpty()) {
      eqPresetDao.upsertAll(missing)
    }
  }

  private fun buildInitialState(device: AudioOutputDevice): EqState {
    val pipeline = AdaptiveAudioProfileResolver.resolvePipeline(
      device = device,
      mode = AudioOutputMode.AUTO_ADAPTIVE,
      eqEnabled = false,
      limiterEnabled = true
    )
    return EqState(
      activeDevice = device,
      resolvedPipeline = pipeline,
      engineLabel = pipeline.strategySummary
    )
  }

  private fun formatDecoderLabel(rawName: String): String {
    val lower = rawName.lowercase(Locale.US)
    return when {
      lower.contains("ffmpeg") -> "FFmpeg Hi-Res (64-bit)"
      lower.contains("flac") && lower.contains("c2.") -> "MediaCodec ($rawName)"
      else -> rawName
    }
  }

  companion object {
    const val PURE_DIRECT_LABEL = "Pure Direct • Zero-Copy Bypass"
  }
}
