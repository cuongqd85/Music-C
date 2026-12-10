package com.cloudpulse.music.audio

import android.content.Context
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
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Coordinates the 10-band EQ DSP engine, Room `eq_presets` storage, DataStore state,
 * and automatic Auto-EQ switching when headphones / Bluetooth speakers connect.
 */
class AudioEqController(
  context: Context,
  private val eqPresetDao: EqPresetDao,
  private val playbackPreferences: PlaybackPreferences
) {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val dspEngine = AudioDspEngine()
  private val deviceMonitor = AudioDeviceMonitor(context)
  @Volatile private var activeAudioSessionId: Int = 0

  private val _state = MutableStateFlow(EqState(activeDevice = deviceMonitor.activeDevice.value))
  val state: StateFlow<EqState> = _state.asStateFlow()

  val presets: Flow<List<EqPresetEntity>> = eqPresetDao.observePresets()

  init {
    scope.launch {
      ensureSystemPresetsSeeded()
      val stored = runCatching { playbackPreferences.eqPreferencesFlow.first() }
        .getOrDefault(StoredEqPreferences())
      _state.update { current ->
        current.copy(
          enabled = stored.enabled,
          activePresetId = stored.activePresetId,
          activePresetName = stored.activePresetName,
          preampDb = stored.preampDb,
          bassBoostDb = stored.bassBoostDb,
          trebleDb = stored.trebleDb,
          limiterEnabled = stored.limiterEnabled,
          autoEqEnabled = stored.autoEqEnabled,
          bandsDb = stored.bandsDb
        )
      }
      syncDspAttachment(_state.value)

      // Observe real-time audio route changes for Auto-EQ
      deviceMonitor.activeDevice.collectLatest { device ->
        _state.update { it.copy(activeDevice = device) }
        if (_state.value.autoEqEnabled) {
          val assignedPreset = eqPresetDao.findByAssignedDevice(device.key)
          if (assignedPreset != null) {
            applyPresetInternal(assignedPreset, enableEq = true)
          }
        }
      }
    }
  }

  fun attachAudioSession(audioSessionId: Int) {
    if (audioSessionId <= 0) return
    activeAudioSessionId = audioSessionId
    syncDspAttachment(_state.value)
  }

  fun releaseAudioSession() {
    activeAudioSessionId = 0
    dspEngine.release()
    _state.update {
      it.copy(
        isDspAttached = false,
        engineLabel = PURE_DIRECT_LABEL
      )
    }
  }

  /**
   * Pure Direct Hi-Res guarantee:
   * - When EQ is OFF, releases system `DynamicsProcessing` completely so Android AudioFlinger
   *   stays on the clean 32-bit Float / Direct PCM path (critical for Android TV HDMI/Optical/DAC!).
   * - When EQ is ON, attaches 10-band DynamicsProcessing + Limiter on demand.
   */
  private fun syncDspAttachment(config: EqState) {
    if (!config.enabled) {
      if (dspEngine.isAttached) {
        dspEngine.release()
      }
      _state.update { it.copy(isDspAttached = false, engineLabel = PURE_DIRECT_LABEL) }
      return
    }
    val sid = activeAudioSessionId
    if (sid > 0) {
      val (attached, label) = dspEngine.attachToSession(sid, config)
      _state.update { it.copy(isDspAttached = attached, engineLabel = label) }
    }
  }

  fun setEnabled(enabled: Boolean) {
    updateAndPersist { it.copy(enabled = enabled) }
  }

  fun setLimiterEnabled(enabled: Boolean) {
    updateAndPersist { it.copy(limiterEnabled = enabled) }
  }

  fun setAutoEqEnabled(enabled: Boolean) {
    updateAndPersist { it.copy(autoEqEnabled = enabled) }
    if (enabled) {
      scope.launch {
        val device = _state.value.activeDevice
        eqPresetDao.findByAssignedDevice(device.key)?.let { preset ->
          applyPresetInternal(preset, enableEq = true)
        }
      }
    }
  }

  fun setBandGain(bandIndex: Int, gainDb: Float) {
    if (bandIndex !in 0 until AudioEqDefaults.BAND_COUNT) return
    val snapped = AudioEqDefaults.snapGainDb(gainDb)
    updateAndPersist { state ->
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
    updateAndPersist { state ->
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
    updateAndPersist { state ->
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
    updateAndPersist { state ->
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
    updateAndPersist { state ->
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
      updateAndPersist {
        it.copy(activePresetId = AudioEqDefaults.PRESET_CUSTOM_ID, activePresetName = "Tùy chỉnh")
      }
    }
  }

  /**
   * Binds the current EQ preset (or saves a custom device profile if modified)
   * to the currently connected audio output device for Auto-EQ.
   */
  suspend fun assignActiveToCurrentDevice(): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val current = _state.value
      val device = current.activeDevice
      eqPresetDao.clearDeviceAssignment(device.key)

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
          assignedDeviceKey = device.key,
          updatedAtEpochMs = System.currentTimeMillis(),
          syncState = SyncState.DIRTY.name
        )
        eqPresetDao.upsert(created)
        applyPresetInternal(created, enableEq = true)
        return@runCatching "Đã lưu & gán \"$autoName\" cho ${device.displayName}"
      }

      eqPresetDao.assignToDevice(targetPreset.id, device.key)
      "Đã gán preset \"${targetPreset.name}\" cho ${device.displayName}"
    }
  }

  suspend fun clearCurrentDeviceAssignment() = withContext(Dispatchers.IO) {
    eqPresetDao.clearDeviceAssignment(_state.value.activeDevice.key)
  }

  private fun applyPresetInternal(preset: EqPresetEntity, enableEq: Boolean) {
    val bands = AudioEqDefaults.decodeBandsJson(preset.bandsDbJson)
    updateAndPersist { state ->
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

  private fun updateAndPersist(transform: (EqState) -> EqState) {
    var updated = _state.value
    _state.update { prev ->
      transform(prev).also { updated = it }
    }
    syncDspAttachment(updated)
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
            bandsDb = updated.bandsDb
          )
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

  companion object {
    const val PURE_DIRECT_LABEL = "Pure Direct Hi-Res (32-bit Float PCM • Bỏ qua DSP hệ thống)"
  }
}
