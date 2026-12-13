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
  @Volatile private var runtimeSourceMime: String? = null
  @Volatile private var runtimeSourceSampleRateHz: Int? = null
  @Volatile private var runtimeSourceBitrateKbps: Int? = null
  @Volatile private var runtimeSourceChannels: Int? = null
  @Volatile private var runtimeDecoderRawName: String? = null
  @Volatile private var audiophileSettings: AudiophileDspSettings = AudiophileDspSettings()
  @Volatile private var currentReplayGainTags: ReplayGainTags = ReplayGainTags.NONE
  @Volatile private var initialized: Boolean = false

  private val _state = MutableStateFlow(buildInitialState(deviceMonitor.activeDevice.value))
  val state: StateFlow<EqState> = _state.asStateFlow()

  val presets: Flow<List<EqPresetEntity>> = eqPresetDao.observePresets()

  init {
    scope.launch {
      ensureSystemPresetsSeeded()
      audiophileSettings = runCatching { playbackPreferences.audiophileDspSettingsFlow.first() }
        .getOrDefault(AudiophileDspSettings())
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
    runtimeSourceMime = null
    runtimeSourceSampleRateHz = null
    runtimeSourceBitrateKbps = null
    runtimeSourceChannels = null
    runtimeDecoderRawName = null
    currentReplayGainTags = ReplayGainTags.NONE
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
    outputSampleRateHz: Int? = null,
    sourceMimeType: String? = null,
    sourceSampleRateHz: Int? = null,
    sourceBitrateKbps: Int? = null,
    sourceChannelCount: Int? = null
  ) {
    if (!sourceSpec.isNullOrBlank()) runtimeSourceSpec = sourceSpec
    if (!decoderName.isNullOrBlank()) {
      runtimeDecoderLabel = formatDecoderLabel(decoderName)
      runtimeDecoderRawName = decoderName
    }
    if (!sourceMimeType.isNullOrBlank()) {
      // New input format → refresh every source field together (nulls clear stale values).
      runtimeSourceMime = sourceMimeType
      runtimeSourceSampleRateHz = sourceSampleRateHz?.takeIf { it > 0 }
      runtimeSourceBitrateKbps = sourceBitrateKbps?.takeIf { it > 0 }
      runtimeSourceChannels = sourceChannelCount?.takeIf { it > 0 }
    }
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

  /**
   * Called by [com.cloudpulse.music.playback.MusicPlaybackService] whenever ExoPlayer reports a new
   * audio input format, carrying the ReplayGain tags parsed from its container metadata.
   */
  fun reportReplayGainTags(tags: ReplayGainTags) {
    if (tags == currentReplayGainTags) return
    currentReplayGainTags = tags
    pushDspConfigAndTelemetry(_state.value)
  }

  fun setReplayGainMode(mode: ReplayGainMode) = updateAudiophile { it.copy(replayGainMode = mode) }

  fun setPreampWithoutRg(db: Float) = updateAudiophile { it.copy(preampWithoutRgDb = db) }

  fun setPreventClipping(enabled: Boolean) = updateAudiophile { it.copy(preventClipping = enabled) }

  fun setBalance(balance: Float) = updateAudiophile { it.copy(balance = balance) }

  fun setMonoDownmix(enabled: Boolean) = updateAudiophile { it.copy(monoDownmix = enabled) }

  fun setCrossfeedEnabled(enabled: Boolean) = updateAudiophile { it.copy(crossfeedEnabled = enabled) }

  fun setCrossfeedLevel(level: CrossfeedLevel) = updateAudiophile { it.copy(crossfeedLevel = level) }

  /** Applies Audiophile DSP settings pulled from Cloud Sync live without re-triggering a push. */
  fun applySyncedAudiophileSettings(synced: AudiophileDspSettings) {
    val clean = synced.sanitized()
    if (clean == audiophileSettings) return
    audiophileSettings = clean
    pushDspConfigAndTelemetry(_state.value)
  }

  /**
   * Computes and applies an optimal negative Preamp (dB) for the active PEQ bands so the
   * composite frequency curve stays below `-0.5 dB` across 20 Hz – 20 kHz (anti-clipping).
   */
  fun applyAutoPeqPreamp(): Float {
    val current = _state.value
    if (current.peqBands.isEmpty()) return current.preampDb
    val recommended = HiFiDspCore.recommendPeqPreampDb(
      peqBands = current.peqBands,
      sampleRateHz = (runtimeSourceSampleRateHz?.takeIf { it > 0 } ?: 48_000).toDouble(),
      headroomDb = 0.5
    )
    setPreamp(recommended)
    return recommended
  }

  private fun updateAudiophile(transform: (AudiophileDspSettings) -> AudiophileDspSettings) {
    val next = transform(audiophileSettings).sanitized()
    if (next == audiophileSettings) return
    audiophileSettings = next
    pushDspConfigAndTelemetry(_state.value)
    scope.launch {
      runCatching { playbackPreferences.saveAudiophileDspSettings(next) }
    }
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
        bandsDb = nextBands,
        peqBands = emptyList()
      )
    }
  }

  fun setPreamp(preampDb: Float) {
    val isPeq = _state.value.peqBands.isNotEmpty()
    val clamped = if (isPeq) {
      val clean = preampDb.coerceIn(PeqBand.MIN_PREAMP_DB, PeqBand.MAX_PREAMP_DB)
      kotlin.math.round(clean * 10f) / 10f
    } else {
      AudioEqDefaults.snapGainDb(preampDb)
    }
    updateCurrentRouteAndPersist { state ->
      state.copy(
        enabled = true,
        preampDb = clamped,
        activePresetId = AudioEqDefaults.PRESET_CUSTOM_ID,
        activePresetName = if (state.peqBands.isNotEmpty()) "PEQ tùy chỉnh" else "Tùy chỉnh"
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
        activePresetName = "Tùy chỉnh",
        peqBands = emptyList()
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
        activePresetName = "Tùy chỉnh",
        peqBands = emptyList()
      )
    }
  }

  fun togglePeqBandEnabled(index: Int) {
    updateCurrentRouteAndPersist { state ->
      if (index !in state.peqBands.indices) return@updateCurrentRouteAndPersist state
      val updated = state.peqBands.toMutableList()
      updated[index] = updated[index].copy(enabled = !updated[index].enabled)
      state.copy(
        enabled = true,
        peqBands = updated,
        activePresetId = AudioEqDefaults.PRESET_CUSTOM_ID,
        activePresetName = "PEQ tùy chỉnh"
      )
    }
  }

  fun updatePeqBand(index: Int, band: PeqBand) {
    updateCurrentRouteAndPersist { state ->
      if (index !in state.peqBands.indices) return@updateCurrentRouteAndPersist state
      val updated = state.peqBands.toMutableList()
      updated[index] = band.sanitized()
      state.copy(
        enabled = true,
        peqBands = updated,
        activePresetId = AudioEqDefaults.PRESET_CUSTOM_ID,
        activePresetName = "PEQ tùy chỉnh"
      )
    }
  }

  fun addPeqBand(band: PeqBand) {
    updateCurrentRouteAndPersist { state ->
      if (state.peqBands.size >= PeqBand.MAX_BANDS) return@updateCurrentRouteAndPersist state
      val updated = state.peqBands + band.sanitized()
      state.copy(
        enabled = true,
        bassBoostDb = 0f,
        trebleDb = 0f,
        peqBands = updated,
        activePresetId = AudioEqDefaults.PRESET_CUSTOM_ID,
        activePresetName = "PEQ tùy chỉnh"
      )
    }
  }

  fun removePeqBand(index: Int) {
    updateCurrentRouteAndPersist { state ->
      if (index !in state.peqBands.indices) return@updateCurrentRouteAndPersist state
      val updated = state.peqBands.toMutableList().apply { removeAt(index) }
      if (updated.isEmpty()) {
        state.copy(
          peqBands = emptyList(),
          activePresetId = AudioEqDefaults.PRESET_FLAT_ID,
          activePresetName = "Phẳng (Flat)"
        )
      } else {
        state.copy(
          enabled = true,
          peqBands = updated,
          activePresetId = AudioEqDefaults.PRESET_CUSTOM_ID,
          activePresetName = "PEQ tùy chỉnh"
        )
      }
    }
  }

  fun clearPeqMode() {
    updateCurrentRouteAndPersist { state ->
      state.copy(
        peqBands = emptyList(),
        activePresetId = AudioEqDefaults.PRESET_FLAT_ID,
        activePresetName = "Phẳng (Flat)",
        preampDb = 0f,
        bassBoostDb = 0f,
        trebleDb = 0f,
        bandsDb = AudioEqDefaults.FLAT_BANDS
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
        bandsDb = AudioEqDefaults.FLAT_BANDS,
        peqBands = emptyList()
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
        bassBoostDb = if (current.peqBands.isNotEmpty()) 0f else current.bassBoostDb,
        trebleDb = if (current.peqBands.isNotEmpty()) 0f else current.trebleDb,
        limiterEnabled = current.limiterEnabled,
        bandsDbJson = AudioEqDefaults.encodeBandsJson(current.bandsDb),
        peqBandsJson = PeqCodec.encode(current.peqBands),
        updatedAtEpochMs = System.currentTimeMillis(),
        syncState = SyncState.DIRTY.name
      )
      eqPresetDao.upsert(entity)
      applyPresetInternal(entity, enableEq = current.enabled)
      entity
    }
  }

  /**
   * Imports a parsed AutoEq / Equalizer APO Parametric EQ profile, saves it as a custom Room
   * `eq_presets` record, activates it immediately, and optionally binds it to the active headphone/device.
   */
  suspend fun importAutoEqPreset(
    name: String,
    profile: AutoEqProfile,
    assignToCurrentDevice: Boolean = false
  ): Result<EqPresetEntity> = withContext(Dispatchers.IO) {
    runCatching {
      val cleanName = name.trim()
      require(cleanName.isNotBlank()) { "Tên hồ sơ AutoEq không được để trống" }
      val peqJson = PeqCodec.encode(profile.bands)
      val device = _state.value.activeDevice
      val now = System.currentTimeMillis()
      if (assignToCurrentDevice) {
        eqPresetDao.clearDeviceAssignment(device.scopedKey, now)
        if (device.key != device.scopedKey) {
          eqPresetDao.clearDeviceAssignment(device.key, now)
        }
      }
      val entity = EqPresetEntity(
        id = UUID.randomUUID().toString(),
        name = cleanName,
        isSystem = false,
        preampDb = profile.preampDb.coerceIn(PeqBand.MIN_PREAMP_DB, PeqBand.MAX_PREAMP_DB),
        bassBoostDb = 0f,
        trebleDb = 0f,
        limiterEnabled = true,
        bandsDbJson = AudioEqDefaults.encodeBandsJson(AudioEqDefaults.FLAT_BANDS),
        peqBandsJson = peqJson,
        assignedDeviceKey = if (assignToCurrentDevice) device.scopedKey else null,
        updatedAtEpochMs = now,
        syncState = SyncState.DIRTY.name
      )
      eqPresetDao.upsert(entity)
      applyPresetInternal(entity, enableEq = true)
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
          bassBoostDb = if (current.peqBands.isNotEmpty()) 0f else current.bassBoostDb,
          trebleDb = if (current.peqBands.isNotEmpty()) 0f else current.trebleDb,
          limiterEnabled = current.limiterEnabled,
          bandsDbJson = AudioEqDefaults.encodeBandsJson(current.bandsDb),
          peqBandsJson = PeqCodec.encode(current.peqBands),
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
      assignedPreset != null -> {
        val assignedPeq = PeqCodec.decode(assignedPreset.peqBandsJson)
        AudioRouteProfile(
          routeKey = nextDevice.scopedKey,
          outputModeDb = AudioOutputMode.AUTO_ADAPTIVE.dbValue,
          eqEnabled = true,
          activePresetId = assignedPreset.id,
          activePresetName = assignedPreset.name,
          preampDb = if (assignedPeq.isNotEmpty()) {
            assignedPreset.preampDb.coerceIn(PeqBand.MIN_PREAMP_DB, PeqBand.MAX_PREAMP_DB)
          } else {
            AudioEqDefaults.snapGainDb(assignedPreset.preampDb)
          },
          bassBoostDb = AudioEqDefaults.snapGainDb(assignedPreset.bassBoostDb, AudioEqDefaults.MIN_BASS_DB, AudioEqDefaults.MAX_BASS_DB),
          trebleDb = AudioEqDefaults.snapGainDb(assignedPreset.trebleDb, AudioEqDefaults.MIN_TREBLE_DB, AudioEqDefaults.MAX_TREBLE_DB),
          limiterEnabled = assignedPreset.limiterEnabled,
          bandsDb = AudioEqDefaults.decodeBandsJson(assignedPreset.bandsDbJson),
          peqBands = assignedPeq
        )
      }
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
    val peq = PeqCodec.decode(preset.peqBandsJson)
    updateCurrentRouteAndPersist { state ->
      state.copy(
        enabled = enableEq,
        activePresetId = preset.id,
        activePresetName = preset.name,
        preampDb = if (peq.isNotEmpty()) {
          preset.preampDb.coerceIn(PeqBand.MIN_PREAMP_DB, PeqBand.MAX_PREAMP_DB)
        } else {
          AudioEqDefaults.snapGainDb(preset.preampDb)
        },
        bassBoostDb = if (peq.isNotEmpty()) 0f else AudioEqDefaults.snapGainDb(
          preset.bassBoostDb,
          AudioEqDefaults.MIN_BASS_DB,
          AudioEqDefaults.MAX_BASS_DB
        ),
        trebleDb = if (peq.isNotEmpty()) 0f else AudioEqDefaults.snapGainDb(
          preset.trebleDb,
          AudioEqDefaults.MIN_TREBLE_DB,
          AudioEqDefaults.MAX_TREBLE_DB
        ),
        limiterEnabled = preset.limiterEnabled,
        bandsDb = bands,
        peqBands = peq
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
      peqBands = profile.peqBands,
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
      peqBands = updated.peqBands,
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

    val audiophile = audiophileSettings
    val replayGain = ReplayGainResolver.resolve(audiophile, currentReplayGainTags)

    val dspConfig = SoftwareDspConfig(
      eqEnabled = raw.enabled,
      preampDb = raw.preampDb,
      effectiveBandsDb = effectiveBands,
      peqBands = raw.peqBands,
      // ReplayGain "prevent clipping" forces the true-peak limiter on for any positive gain.
      limiterEnabled = (raw.limiterEnabled && pipeline.enableSoftwareDsp) || replayGain.requiresLimiter,
      limiterCeilingDb = pipeline.limiterCeilingDb,
      enableTpdfDither = pipeline.enableTpdfDither,
      replayGainDb = if (replayGain.isActive) replayGain.gainDb else 0f,
      balance = audiophile.balance,
      monoDownmix = audiophile.monoDownmix,
      crossfeedEnabled = audiophile.crossfeedEnabled,
      crossfeedLevel = audiophile.crossfeedLevel
    )
    softwareDspProcessor.updateConfig(dspConfig)

    val dspLabel = when {
      dspConfig.hasActiveProcessing -> AudioSignalPathFormatter.formatDsp(
        config = dspConfig,
        channelCount = runtimeSourceChannels,
        presetName = raw.activePresetName,
        replayGain = replayGain
      ) + if (dspConfig.limiterEnabled) " + Limiter ${String.format(Locale.US, "%.1f", pipeline.limiterCeilingDb)} dB" else ""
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

    val structuredPath = AudioSignalPathFormatter.build(
      SignalPathSnapshot(
        mimeType = runtimeSourceMime,
        sampleRateHz = runtimeSourceSampleRateHz,
        bitrateKbps = runtimeSourceBitrateKbps,
        channelCount = runtimeSourceChannels,
        decoderName = runtimeDecoderRawName,
        preferredDecoder = raw.decoderMode,
        dspConfig = dspConfig,
        presetName = raw.activePresetName,
        replayGain = replayGain,
        routeType = raw.activeDevice.routeType,
        routeCategory = raw.activeDevice.category,
        routeDisplayName = raw.activeDevice.displayName,
        outputPcmLabel = actualOutputPcm
      )
    )

    _state.value = raw.copy(
      resolvedPipeline = pipeline,
      signalPath = signalPath,
      engineLabel = pipeline.strategySummary,
      isDspAttached = !dspConfig.isZeroCopyBypass,
      audiophile = audiophile,
      replayGain = replayGain,
      audioSignalPath = structuredPath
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
