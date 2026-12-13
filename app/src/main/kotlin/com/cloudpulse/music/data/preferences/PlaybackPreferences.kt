package com.cloudpulse.music.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.cloudpulse.music.audio.AdaptiveAudioProfileResolver
import com.cloudpulse.music.audio.AudioDecoderMode
import com.cloudpulse.music.audio.AudioEqDefaults
import com.cloudpulse.music.audio.AudioOutputMode
import com.cloudpulse.music.audio.AudioProHelper
import com.cloudpulse.music.audio.AudioProSettings
import com.cloudpulse.music.audio.AudioRouteProfile
import com.cloudpulse.music.audio.AudiophileDspSettings
import com.cloudpulse.music.audio.CrossfeedLevel
import com.cloudpulse.music.audio.ReplayGainMode
import com.cloudpulse.music.domain.model.ThemeMode
import com.cloudpulse.music.playback.PlaybackSpeedHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.playbackDataStore: DataStore<Preferences> by preferencesDataStore(
  name = "cloudpulse_playback_prefs"
)

data class StoredEqPreferences(
  val enabled: Boolean = false,
  val activePresetId: String = AudioEqDefaults.PRESET_FLAT_ID,
  val activePresetName: String = "Phẳng (Flat)",
  val preampDb: Float = 0f,
  val bassBoostDb: Float = 0f,
  val trebleDb: Float = 0f,
  val limiterEnabled: Boolean = true,
  val autoEqEnabled: Boolean = true,
  val bandsDb: List<Float> = AudioEqDefaults.FLAT_BANDS,
  val outputModeDb: String = AudioOutputMode.AUTO_ADAPTIVE.dbValue,
  val decoderModeDb: String = AudioDecoderMode.FFMPEG_PREFER.dbValue,
  val routeProfiles: Map<String, AudioRouteProfile> = emptyMap()
)

/**
 * Persists user playback & Equalizer preferences across app restarts
 * using Jetpack DataStore Preferences.
 */
class PlaybackPreferences(private val appContext: Context) {

  val playbackSpeedFlow: Flow<Float> = appContext.playbackDataStore.data.map { prefs ->
    val saved = prefs[KEY_PLAYBACK_SPEED] ?: PlaybackSpeedHelper.DEFAULT_SPEED
    PlaybackSpeedHelper.snapToStep(saved)
  }

  val themeModeFlow: Flow<ThemeMode> = appContext.playbackDataStore.data.map { prefs ->
    ThemeMode.fromDb(prefs[KEY_THEME_MODE])
  }

  val dynamicColorFlow: Flow<Boolean> = appContext.playbackDataStore.data.map { prefs ->
    prefs[KEY_DYNAMIC_COLOR] ?: true
  }

  val tvPreviewModeFlow: Flow<Boolean> = appContext.playbackDataStore.data.map { prefs ->
    prefs[KEY_TV_PREVIEW_MODE] ?: false
  }

  val lastCloudSyncAtFlow: Flow<Long> = appContext.playbackDataStore.data.map { prefs ->
    prefs[KEY_LAST_CLOUD_SYNC_AT] ?: 0L
  }

  /**
   * When `false` (default — lightweight mode), Cloud Sync only syncs Sources (`saved_sources`),
   * App Settings (`user_settings`), EQ presets, and E2E-encrypted API Keys — skipping per-track
   * metadata rows so sync completes in < 1 second and uses minimal cloud storage.
   */
  val syncTracksMetadataFlow: Flow<Boolean> = appContext.playbackDataStore.data.map { prefs ->
    prefs[KEY_SYNC_TRACKS_METADATA] ?: false
  }

  val syncLyricsFlow: Flow<Boolean> = appContext.playbackDataStore.data.map { prefs ->
    prefs[KEY_SYNC_LYRICS] ?: true
  }

  val autoAiLyricsOnTvFlow: Flow<Boolean> = appContext.playbackDataStore.data.map { prefs ->
    prefs[KEY_AUTO_AI_LYRICS_TV] ?: true
  }

  /**
   * When `true` (default on Android TV), TV strictly pulls Sources, Tracks, Lyrics & E2E API Keys
   * from Supabase without pushing stale local TV data back to the cloud. Ignored on Phone/Tablet.
   */
  val tvPullOnlySyncFlow: Flow<Boolean> = appContext.playbackDataStore.data.map { prefs ->
    prefs[KEY_TV_PULL_ONLY_SYNC] ?: true
  }

  val driveQuotaBypassEnabledFlow: Flow<Boolean> = appContext.playbackDataStore.data.map { prefs ->
    prefs[KEY_DRIVE_QUOTA_BYPASS] ?: false
  }

  val hideLyricsRenameSuggestionFlow: Flow<Boolean> = appContext.playbackDataStore.data.map { prefs ->
    prefs[KEY_HIDE_LYRICS_RENAME_SUGGESTION] ?: false
  }

  val hideDuplicateBannerFlow: Flow<Boolean> = appContext.playbackDataStore.data.map { prefs ->
    prefs[KEY_HIDE_DUPLICATE_BANNER] ?: false
  }

  val settingsUpdatedAtFlow: Flow<Long> = appContext.playbackDataStore.data.map { prefs ->
    prefs[KEY_SETTINGS_UPDATED_AT] ?: 0L
  }

  val secretsUpdatedAtFlow: Flow<Long> = appContext.playbackDataStore.data.map { prefs ->
    prefs[KEY_SECRETS_UPDATED_AT] ?: 0L
  }

  val audioProSettingsFlow: Flow<AudioProSettings> = appContext.playbackDataStore.data.map { prefs ->
    AudioProSettings(
      skipSilenceEnabled = prefs[KEY_SKIP_SILENCE] ?: false,
      crossfadeSeconds = AudioProHelper.clampCrossfadeSeconds(prefs[KEY_CROSSFADE_SECONDS] ?: 0)
    )
  }

  /** ReplayGain (Track/Album) + L/R Balance + Mono downmix + BS2B Crossfeed settings for the 64-bit DSP. */
  val audiophileDspSettingsFlow: Flow<AudiophileDspSettings> = appContext.playbackDataStore.data.map { prefs ->
    AudiophileDspSettings(
      replayGainMode = ReplayGainMode.fromDb(prefs[KEY_RG_MODE]),
      preampWithoutRgDb = prefs[KEY_RG_PREAMP_NO_TAG_DB] ?: 0f,
      preventClipping = prefs[KEY_RG_PREVENT_CLIPPING] ?: true,
      balance = prefs[KEY_DSP_BALANCE] ?: 0f,
      monoDownmix = prefs[KEY_MONO_DOWNMIX] ?: false,
      crossfeedEnabled = prefs[KEY_CROSSFEED_ENABLED] ?: false,
      crossfeedLevel = CrossfeedLevel.fromDb(prefs[KEY_CROSSFEED_LEVEL])
    ).sanitized()
  }

  val eqPreferencesFlow: Flow<StoredEqPreferences> = appContext.playbackDataStore.data.map { prefs ->
    StoredEqPreferences(
      enabled = prefs[KEY_EQ_ENABLED] ?: false,
      activePresetId = prefs[KEY_EQ_PRESET_ID] ?: AudioEqDefaults.PRESET_FLAT_ID,
      activePresetName = prefs[KEY_EQ_PRESET_NAME] ?: "Phẳng (Flat)",
      preampDb = AudioEqDefaults.snapGainDb(prefs[KEY_EQ_PREAMP_DB] ?: 0f),
      bassBoostDb = AudioEqDefaults.snapGainDb(
        prefs[KEY_EQ_BASS_DB] ?: 0f,
        AudioEqDefaults.MIN_BASS_DB,
        AudioEqDefaults.MAX_BASS_DB
      ),
      trebleDb = AudioEqDefaults.snapGainDb(
        prefs[KEY_EQ_TREBLE_DB] ?: 0f,
        AudioEqDefaults.MIN_TREBLE_DB,
        AudioEqDefaults.MAX_TREBLE_DB
      ),
      limiterEnabled = prefs[KEY_EQ_LIMITER] ?: true,
      autoEqEnabled = prefs[KEY_EQ_AUTO_DEVICE] ?: true,
      bandsDb = AudioEqDefaults.decodeBandsJson(prefs[KEY_EQ_BANDS_JSON]),
      outputModeDb = AudioOutputMode.fromDb(prefs[KEY_AUDIO_OUTPUT_MODE]).dbValue,
      decoderModeDb = AudioDecoderMode.fromDb(prefs[KEY_AUDIO_DECODER_MODE]).dbValue,
      routeProfiles = AdaptiveAudioProfileResolver.decodeRouteProfilesJson(prefs[KEY_AUDIO_ROUTE_PROFILES_JSON])
    )
  }

  suspend fun savePlaybackSpeed(speed: Float, updatedAtEpochMs: Long = System.currentTimeMillis()) {
    val snapped = PlaybackSpeedHelper.snapToStep(speed)
    appContext.playbackDataStore.edit { prefs ->
      prefs[KEY_PLAYBACK_SPEED] = snapped
      prefs[KEY_SETTINGS_UPDATED_AT] = updatedAtEpochMs
    }
  }

  suspend fun saveThemeMode(mode: ThemeMode, updatedAtEpochMs: Long = System.currentTimeMillis()) {
    appContext.playbackDataStore.edit { prefs ->
      prefs[KEY_THEME_MODE] = mode.dbValue
      prefs[KEY_SETTINGS_UPDATED_AT] = updatedAtEpochMs
    }
  }

  suspend fun saveDynamicColor(enabled: Boolean, updatedAtEpochMs: Long = System.currentTimeMillis()) {
    appContext.playbackDataStore.edit { prefs ->
      prefs[KEY_DYNAMIC_COLOR] = enabled
      prefs[KEY_SETTINGS_UPDATED_AT] = updatedAtEpochMs
    }
  }

  suspend fun saveTvPreviewMode(enabled: Boolean) {
    appContext.playbackDataStore.edit { prefs ->
      prefs[KEY_TV_PREVIEW_MODE] = enabled
    }
  }

  suspend fun saveLastCloudSyncAt(epochMs: Long) {
    appContext.playbackDataStore.edit { prefs ->
      prefs[KEY_LAST_CLOUD_SYNC_AT] = epochMs
    }
  }

  suspend fun saveSyncTracksMetadata(enabled: Boolean, updatedAtEpochMs: Long = System.currentTimeMillis()) {
    appContext.playbackDataStore.edit { prefs ->
      prefs[KEY_SYNC_TRACKS_METADATA] = enabled
      prefs[KEY_SETTINGS_UPDATED_AT] = updatedAtEpochMs
    }
  }

  suspend fun saveSyncLyrics(enabled: Boolean, updatedAtEpochMs: Long = System.currentTimeMillis()) {
    appContext.playbackDataStore.edit { prefs ->
      prefs[KEY_SYNC_LYRICS] = enabled
      prefs[KEY_SETTINGS_UPDATED_AT] = updatedAtEpochMs
    }
  }

  suspend fun saveAutoAiLyricsOnTv(enabled: Boolean) {
    appContext.playbackDataStore.edit { prefs ->
      prefs[KEY_AUTO_AI_LYRICS_TV] = enabled
    }
  }

  suspend fun saveTvPullOnlySync(enabled: Boolean) {
    appContext.playbackDataStore.edit { prefs ->
      prefs[KEY_TV_PULL_ONLY_SYNC] = enabled
    }
  }

  suspend fun saveDriveQuotaBypassEnabled(enabled: Boolean) {
    appContext.playbackDataStore.edit { prefs ->
      prefs[KEY_DRIVE_QUOTA_BYPASS] = enabled
    }
  }

  suspend fun saveHideLyricsRenameSuggestion(hidden: Boolean) {
    appContext.playbackDataStore.edit { prefs ->
      prefs[KEY_HIDE_LYRICS_RENAME_SUGGESTION] = hidden
    }
  }

  suspend fun saveHideDuplicateBanner(hidden: Boolean) {
    appContext.playbackDataStore.edit { prefs ->
      prefs[KEY_HIDE_DUPLICATE_BANNER] = hidden
    }
  }

  suspend fun markSecretsUpdated(epochMs: Long = System.currentTimeMillis()) {
    appContext.playbackDataStore.edit { prefs ->
      prefs[KEY_SECRETS_UPDATED_AT] = epochMs
    }
  }

  suspend fun saveSkipSilence(enabled: Boolean, updatedAtEpochMs: Long = System.currentTimeMillis()) {
    appContext.playbackDataStore.edit { prefs ->
      prefs[KEY_SKIP_SILENCE] = enabled
      prefs[KEY_SETTINGS_UPDATED_AT] = updatedAtEpochMs
    }
  }

  suspend fun saveCrossfadeSeconds(seconds: Int, updatedAtEpochMs: Long = System.currentTimeMillis()) {
    val clamped = AudioProHelper.clampCrossfadeSeconds(seconds)
    appContext.playbackDataStore.edit { prefs ->
      prefs[KEY_CROSSFADE_SECONDS] = clamped
      prefs[KEY_SETTINGS_UPDATED_AT] = updatedAtEpochMs
    }
  }

  /** Persists Audiophile DSP settings (BS2B Crossfeed, Balance, Mono, ReplayGain) and bumps settings sync timestamp when [updatedAtEpochMs] is provided. */
  suspend fun saveAudiophileDspSettings(
    settings: AudiophileDspSettings,
    updatedAtEpochMs: Long? = System.currentTimeMillis()
  ) {
    val clean = settings.sanitized()
    appContext.playbackDataStore.edit { prefs ->
      prefs[KEY_RG_MODE] = clean.replayGainMode.dbValue
      prefs[KEY_RG_PREAMP_NO_TAG_DB] = clean.preampWithoutRgDb
      prefs[KEY_RG_PREVENT_CLIPPING] = clean.preventClipping
      prefs[KEY_DSP_BALANCE] = clean.balance
      prefs[KEY_MONO_DOWNMIX] = clean.monoDownmix
      prefs[KEY_CROSSFEED_ENABLED] = clean.crossfeedEnabled
      prefs[KEY_CROSSFEED_LEVEL] = clean.crossfeedLevel.dbValue
      if (updatedAtEpochMs != null) {
        prefs[KEY_SETTINGS_UPDATED_AT] = updatedAtEpochMs
      }
    }
  }

  suspend fun saveEqPreferences(stored: StoredEqPreferences, updatedAtEpochMs: Long = System.currentTimeMillis()) {
    appContext.playbackDataStore.edit { prefs ->
      prefs[KEY_EQ_ENABLED] = stored.enabled
      prefs[KEY_EQ_PRESET_ID] = stored.activePresetId
      prefs[KEY_EQ_PRESET_NAME] = stored.activePresetName
      prefs[KEY_EQ_PREAMP_DB] = stored.preampDb
      prefs[KEY_EQ_BASS_DB] = stored.bassBoostDb
      prefs[KEY_EQ_TREBLE_DB] = stored.trebleDb
      prefs[KEY_EQ_LIMITER] = stored.limiterEnabled
      prefs[KEY_EQ_AUTO_DEVICE] = stored.autoEqEnabled
      prefs[KEY_EQ_BANDS_JSON] = AudioEqDefaults.encodeBandsJson(stored.bandsDb)
      prefs[KEY_AUDIO_OUTPUT_MODE] = AudioOutputMode.fromDb(stored.outputModeDb).dbValue
      prefs[KEY_AUDIO_DECODER_MODE] = AudioDecoderMode.fromDb(stored.decoderModeDb).dbValue
      prefs[KEY_AUDIO_ROUTE_PROFILES_JSON] = AdaptiveAudioProfileResolver.encodeRouteProfilesJson(stored.routeProfiles)
      prefs[KEY_SETTINGS_UPDATED_AT] = updatedAtEpochMs
    }
  }

  companion object {
    private val KEY_PLAYBACK_SPEED = floatPreferencesKey("preferred_playback_speed")
    private val KEY_THEME_MODE = stringPreferencesKey("app_theme_mode")
    private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("app_dynamic_color")
    private val KEY_TV_PREVIEW_MODE = booleanPreferencesKey("tv_preview_mode_local")
    private val KEY_LAST_CLOUD_SYNC_AT = longPreferencesKey("last_cloud_sync_at_ms")
    private val KEY_SYNC_TRACKS_METADATA = booleanPreferencesKey("sync_tracks_metadata")
    private val KEY_SYNC_LYRICS = booleanPreferencesKey("sync_lyrics_enabled")
    private val KEY_AUTO_AI_LYRICS_TV = booleanPreferencesKey("auto_ai_lyrics_tv_enabled")
    private val KEY_TV_PULL_ONLY_SYNC = booleanPreferencesKey("tv_pull_only_sync_enabled")
    private val KEY_DRIVE_QUOTA_BYPASS = booleanPreferencesKey("drive_quota_bypass_enabled")
    private val KEY_HIDE_LYRICS_RENAME_SUGGESTION = booleanPreferencesKey("ui_hide_lyrics_rename_suggestion")
    private val KEY_HIDE_DUPLICATE_BANNER = booleanPreferencesKey("ui_hide_duplicate_banner")
    private val KEY_SETTINGS_UPDATED_AT = longPreferencesKey("settings_updated_at_ms")
    private val KEY_SECRETS_UPDATED_AT = longPreferencesKey("secrets_updated_at_ms")
    private val KEY_SKIP_SILENCE = booleanPreferencesKey("audio_pro_skip_silence")
    private val KEY_CROSSFADE_SECONDS = intPreferencesKey("audio_pro_crossfade_seconds")
    private val KEY_EQ_ENABLED = booleanPreferencesKey("eq_enabled")
    private val KEY_EQ_PRESET_ID = stringPreferencesKey("eq_preset_id")
    private val KEY_EQ_PRESET_NAME = stringPreferencesKey("eq_preset_name")
    private val KEY_EQ_PREAMP_DB = floatPreferencesKey("eq_preamp_db")
    private val KEY_EQ_BASS_DB = floatPreferencesKey("eq_bass_db")
    private val KEY_EQ_TREBLE_DB = floatPreferencesKey("eq_treble_db")
    private val KEY_EQ_LIMITER = booleanPreferencesKey("eq_limiter_enabled")
    private val KEY_EQ_AUTO_DEVICE = booleanPreferencesKey("eq_auto_device_enabled")
    private val KEY_EQ_BANDS_JSON = stringPreferencesKey("eq_bands_json")
    private val KEY_AUDIO_OUTPUT_MODE = stringPreferencesKey("audio_output_mode")
    private val KEY_AUDIO_DECODER_MODE = stringPreferencesKey("audio_decoder_mode")
    private val KEY_AUDIO_ROUTE_PROFILES_JSON = stringPreferencesKey("audio_route_profiles_json")
    private val KEY_RG_MODE = stringPreferencesKey("dsp_replaygain_mode")
    private val KEY_RG_PREAMP_NO_TAG_DB = floatPreferencesKey("dsp_replaygain_preamp_no_tag_db")
    private val KEY_RG_PREVENT_CLIPPING = booleanPreferencesKey("dsp_replaygain_prevent_clipping")
    private val KEY_DSP_BALANCE = floatPreferencesKey("dsp_balance")
    private val KEY_MONO_DOWNMIX = booleanPreferencesKey("dsp_mono_downmix")
    private val KEY_CROSSFEED_ENABLED = booleanPreferencesKey("dsp_crossfeed_enabled")
    private val KEY_CROSSFEED_LEVEL = stringPreferencesKey("dsp_crossfeed_level")
  }
}
