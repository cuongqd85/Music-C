package com.cloudpulse.music.sync

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.cloudpulse.music.audio.AdaptiveAudioProfileResolver
import com.cloudpulse.music.audio.AudioDecoderMode
import com.cloudpulse.music.audio.AudioEqDefaults
import com.cloudpulse.music.audio.AudioOutputMode
import com.cloudpulse.music.audio.AudioRouteProfile
import com.cloudpulse.music.cloud.MultiHostCloudProvider
import com.cloudpulse.music.cloud.SecureTokenStore
import com.cloudpulse.music.data.local.CloudAccountEntity
import com.cloudpulse.music.data.local.CloudPulseDatabase
import com.cloudpulse.music.data.local.EqPresetEntity
import com.cloudpulse.music.data.local.PlaylistEntity
import com.cloudpulse.music.data.local.PlaylistTrackEntity
import com.cloudpulse.music.data.local.SavedSourceEntity
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.data.local.TrackLyricsEntity
import com.cloudpulse.music.data.preferences.PlaybackPreferences
import com.cloudpulse.music.data.preferences.StoredEqPreferences
import com.cloudpulse.music.data.remote.SupabaseClientProvider
import com.cloudpulse.music.domain.lyrics.AiLyricsService
import com.cloudpulse.music.domain.lyrics.AudioFingerprintService
import com.cloudpulse.music.domain.model.SyncState
import com.cloudpulse.music.domain.model.ThemeMode
import com.cloudpulse.music.playback.PlaybackHandoffSelector
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.concurrent.TimeUnit

data class CloudSyncUiState(
  val isSupabaseConfigured: Boolean = false,
  val isSignedIn: Boolean = false,
  val userId: String? = null,
  val userEmail: String? = null,
  val isAuthBusy: Boolean = false,
  val isSyncing: Boolean = false,
  val lastSyncedAtEpochMs: Long = 0L,
  val lastSyncMessage: String? = null,
  val errorMessage: String? = null,
  val syncTracksMetadata: Boolean = false,
  val syncLyricsEnabled: Boolean = true,
  val hasSyncPassphrase: Boolean = false,
  val hasRemoteEncryptedVault: Boolean = false,
  val vaultStatusMessage: String? = null
)

data class CloudSyncSummary(
  val pushedCount: Int,
  val pulledCount: Int,
  val syncedSettings: Boolean = false,
  val syncedSecretsCount: Int = 0,
  val syncedLyricsCount: Int = 0,
  val unscannedSourcesCount: Int = 0
)

@Serializable
data class RemoteHandoffDto(
  val trackId: String,
  val remoteFileId: String = "",
  val title: String = "",
  val album: String = "",
  val positionMs: Long = 0L,
  val playedAtEpochMs: Long = 0L
)

@Serializable
private data class RemoteUserSettingsDto(
  @SerialName("user_id") val userId: String,
  @SerialName("theme_mode") val themeMode: String = "system",
  @SerialName("dynamic_color") val dynamicColor: Boolean = true,
  @SerialName("crossfade_ms") val crossfadeMs: Int = 0,
  @SerialName("skip_silence_enabled") val skipSilenceEnabled: Boolean = false,
  @SerialName("playback_speed") val playbackSpeed: Float = 1.0f,
  @SerialName("eq_settings") val eqSettings: JsonObject = JsonObject(emptyMap()),
  @SerialName("sync_tracks_metadata") val syncTracksMetadata: Boolean = false,
  @SerialName("encrypted_secrets_vault") val encryptedSecretsVault: String? = null,
  @SerialName("secrets_updated_at") val secretsUpdatedAt: String? = null,
  @SerialName("last_handoff") val lastHandoff: RemoteHandoffDto? = null,
  @SerialName("updated_at") val updatedAt: String
)

@Serializable
private data class RemoteCloudAccountDto(
  val id: String,
  @SerialName("user_id") val userId: String,
  val provider: String,
  @SerialName("account_label") val accountLabel: String,
  @SerialName("provider_account_id") val providerAccountId: String? = null,
  @SerialName("account_email") val accountEmail: String? = null,
  @SerialName("server_url") val serverUrl: String? = null,
  @SerialName("updated_at") val updatedAt: String,
  @SerialName("deleted_at") val deletedAt: String? = null
)

@Serializable
private data class RemoteSavedSourceDto(
  val id: String,
  @SerialName("user_id") val userId: String,
  @SerialName("cloud_account_id") val cloudAccountId: String? = null,
  @SerialName("source_type") val sourceType: String,
  @SerialName("display_name") val displayName: String,
  @SerialName("remote_id") val remoteId: String? = null,
  @SerialName("remote_path") val remotePath: String? = null,
  @SerialName("stream_url") val streamUrl: String? = null,
  @SerialName("auto_sync") val autoSync: Boolean = true,
  @SerialName("last_scanned_at") val lastScannedAt: String? = null,
  @SerialName("updated_at") val updatedAt: String,
  @SerialName("deleted_at") val deletedAt: String? = null
)

@Serializable
private data class RemoteTrackDto(
  val id: String,
  @SerialName("user_id") val userId: String,
  @SerialName("saved_source_id") val savedSourceId: String? = null,
  @SerialName("cloud_account_id") val cloudAccountId: String? = null,
  val provider: String,
  @SerialName("remote_file_id") val remoteFileId: String,
  val title: String,
  val artist: String = "Unknown Artist",
  val album: String = "Unknown Album",
  @SerialName("album_artist") val albumArtist: String? = null,
  val genre: String? = null,
  @SerialName("duration_ms") val durationMs: Long = 0L,
  @SerialName("file_size_bytes") val fileSizeBytes: Long = 0L,
  @SerialName("mime_type") val mimeType: String? = null,
  @SerialName("bitrate_kbps") val bitrateKbps: Int? = null,
  @SerialName("sample_rate_hz") val sampleRateHz: Int? = null,
  @SerialName("artwork_url") val artworkUrl: String? = null,
  @SerialName("is_favorite") val isFavorite: Boolean = false,
  @SerialName("play_count") val playCount: Int = 0,
  @SerialName("last_position_ms") val lastPositionMs: Long = 0L,
  @SerialName("last_played_at") val lastPlayedAt: String? = null,
  @SerialName("updated_at") val updatedAt: String,
  @SerialName("deleted_at") val deletedAt: String? = null
)

@Serializable
private data class RemotePlaylistDto(
  val id: String,
  @SerialName("user_id") val userId: String,
  val name: String,
  val description: String? = null,
  @SerialName("cover_url") val coverUrl: String? = null,
  @SerialName("is_pinned_offline") val isPinnedOffline: Boolean = false,
  @SerialName("updated_at") val updatedAt: String,
  @SerialName("deleted_at") val deletedAt: String? = null
)

@Serializable
private data class RemotePlaylistTrackDto(
  val id: String,
  @SerialName("user_id") val userId: String,
  @SerialName("playlist_id") val playlistId: String,
  @SerialName("track_id") val trackId: String,
  val position: Int = 0,
  @SerialName("added_at") val addedAt: String,
  @SerialName("updated_at") val updatedAt: String,
  @SerialName("deleted_at") val deletedAt: String? = null
)

@Serializable
private data class RemoteEqPresetDto(
  val id: String,
  @SerialName("user_id") val userId: String,
  val name: String,
  @SerialName("is_system") val isSystem: Boolean = false,
  @SerialName("preamp_db") val preampDb: Float = 0f,
  @SerialName("bass_boost_db") val bassBoostDb: Float = 0f,
  @SerialName("treble_db") val trebleDb: Float = 0f,
  @SerialName("virtualizer_strength") val virtualizerStrength: Int = 0,
  @SerialName("limiter_enabled") val limiterEnabled: Boolean = true,
  @SerialName("bands_db") val bandsDb: JsonArray = JsonArray(List(10) { JsonPrimitive(0f) }),
  @SerialName("assigned_device_key") val assignedDeviceKey: String? = null,
  @SerialName("updated_at") val updatedAt: String,
  @SerialName("deleted_at") val deletedAt: String? = null
)

@Serializable
private data class RemoteTrackLyricsDto(
  val id: String,
  @SerialName("user_id") val userId: String,
  @SerialName("track_fingerprint") val trackFingerprint: String,
  @SerialName("track_id") val trackId: String? = null,
  val provider: String = "",
  @SerialName("remote_file_id") val remoteFileId: String = "",
  @SerialName("synced_lrc") val syncedLrc: String? = null,
  @SerialName("plain_lyrics") val plainLyrics: String? = null,
  val source: String = "manual",
  @SerialName("updated_at") val updatedAt: String,
  @SerialName("deleted_at") val deletedAt: String? = null
)

/**
 * Manages Supabase Auth (Email/Password) and fast 2-way Last-Write-Wins + Soft-Delete sync.
 *
 * Lightweight mode (default): syncs **Saved Sources** (`saved_sources`), **App Settings** (`user_settings`),
 * **EQ Presets**, and optional **End-to-End Encrypted API Keys / Fshare VIP Vault** (`PBKDF2 + AES-256-GCM`).
 * Per-track metadata & Playlists sync is optional (`syncTracksMetadata`) to stay fast and low-storage.
 * Audio files & Google OAuth tokens are NEVER uploaded to Supabase.
 */
class CloudSyncManager(
  context: Context,
  private val supabaseClient: SupabaseClient?,
  private val database: CloudPulseDatabase,
  private val playbackPreferences: PlaybackPreferences,
  private val secureTokenStore: SecureTokenStore? = null,
  private val aiLyricsService: AiLyricsService? = null,
  private val audioFingerprintService: AudioFingerprintService? = null,
  private val multiHostCloudProvider: MultiHostCloudProvider? = null
) {
  private val appContext = context.applicationContext
  private val isTvDevice: Boolean =
    (appContext.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)?.currentModeType ==
      Configuration.UI_MODE_TYPE_TELEVISION
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val syncMutex = Mutex()

  /** Invoked whenever route-scoped audio profiles are merged from Cloud Sync. */
  var onRouteProfilesSynced: ((Map<String, AudioRouteProfile>) -> Unit)? = null

  private val _state = MutableStateFlow(
    CloudSyncUiState(
      isSupabaseConfigured = supabaseClient != null,
      hasSyncPassphrase = !secureTokenStore?.getSecret(SECRET_SYNC_VAULT_PASSPHRASE).isNullOrBlank()
    )
  )
  val state: StateFlow<CloudSyncUiState> = _state.asStateFlow()

  init {
    scope.launch {
      val lastSync = runCatching { playbackPreferences.lastCloudSyncAtFlow.first() }.getOrDefault(0L)
      val syncTracks = runCatching { playbackPreferences.syncTracksMetadataFlow.first() }.getOrDefault(false)
      val syncLyrics = runCatching { playbackPreferences.syncLyricsFlow.first() }.getOrDefault(true)
      _state.update {
        it.copy(
          lastSyncedAtEpochMs = lastSync,
          syncTracksMetadata = syncTracks,
          syncLyricsEnabled = syncLyrics
        )
      }
    }
    scope.launch {
      playbackPreferences.syncTracksMetadataFlow.collectLatest { enabled ->
        _state.update { it.copy(syncTracksMetadata = enabled) }
      }
    }
    scope.launch {
      playbackPreferences.syncLyricsFlow.collectLatest { enabled ->
        _state.update { it.copy(syncLyricsEnabled = enabled) }
      }
    }

    if (supabaseClient != null) {
      scope.launch {
        supabaseClient.auth.sessionStatus.collectLatest { status ->
          when (status) {
            is SessionStatus.Authenticated -> {
              val user = status.session.user
              _state.update {
                it.copy(
                  isSignedIn = true,
                  userId = user?.id,
                  userEmail = user?.email,
                  errorMessage = null
                )
              }
              schedulePeriodicBackgroundSync()
            }
            is SessionStatus.NotAuthenticated -> {
              _state.update {
                it.copy(
                  isSignedIn = false,
                  userId = null,
                  userEmail = null
                )
              }
              cancelPeriodicBackgroundSync()
            }
            else -> Unit
          }
        }
      }
    }
  }

  suspend fun signInWithEmail(email: String, password: String): Result<Unit> = withContext(Dispatchers.IO) {
    val client = supabaseClient
      ?: return@withContext Result.failure(IllegalStateException("Chưa cấu hình Supabase."))
    val cleanEmail = email.trim()
    if (cleanEmail.isBlank() || password.length < 6) {
      return@withContext Result.failure(IllegalArgumentException("Vui lòng nhập email hợp lệ và mật khẩu từ 6 ký tự."))
    }

    _state.update { it.copy(isAuthBusy = true, errorMessage = null) }
    runCatching {
      client.auth.signInWith(Email) {
        this.email = cleanEmail
        this.password = password
      }
      val user = client.auth.currentUserOrNull()
      _state.update {
        it.copy(
          isAuthBusy = false,
          isSignedIn = user != null,
          userId = user?.id,
          userEmail = user?.email ?: cleanEmail,
          errorMessage = null
        )
      }
      schedulePeriodicBackgroundSync()
      Unit
    }.onFailure { err ->
      _state.update {
        it.copy(
          isAuthBusy = false,
          errorMessage = SyncConflictResolver.sanitizeErrorMessage(
            err.localizedMessage,
            "Đăng nhập thất bại. Kiểm tra email/mật khẩu."
          )
        )
      }
    }
  }

  suspend fun signUpWithEmail(email: String, password: String): Result<String> = withContext(Dispatchers.IO) {
    val client = supabaseClient
      ?: return@withContext Result.failure(IllegalStateException("Chưa cấu hình Supabase."))
    val cleanEmail = email.trim()
    if (cleanEmail.isBlank() || password.length < 6) {
      return@withContext Result.failure(IllegalArgumentException("Vui lòng nhập email hợp lệ và mật khẩu từ 6 ký tự."))
    }

    _state.update { it.copy(isAuthBusy = true, errorMessage = null) }
    runCatching {
      client.auth.signUpWith(Email, redirectUrl = SupabaseClientProvider.AUTH_REDIRECT_URL) {
        this.email = cleanEmail
        this.password = password
      }
      val currentUser = client.auth.currentUserOrNull()
      _state.update {
        it.copy(
          isAuthBusy = false,
          isSignedIn = currentUser != null,
          userId = currentUser?.id,
          userEmail = currentUser?.email ?: if (currentUser != null) cleanEmail else null,
          errorMessage = null
        )
      }
      if (currentUser != null) {
        schedulePeriodicBackgroundSync()
        "Đăng ký & đăng nhập thành công!"
      } else {
        "Đăng ký thành công! Vui lòng kiểm tra hộp thư $cleanEmail để xác nhận tài khoản rồi đăng nhập."
      }
    }.onFailure { err ->
      _state.update {
        it.copy(
          isAuthBusy = false,
          errorMessage = SyncConflictResolver.sanitizeErrorMessage(
            err.localizedMessage,
            "Không thể đăng ký tài khoản."
          )
        )
      }
    }
  }

  suspend fun signOut(): Result<Unit> = withContext(Dispatchers.IO) {
    val client = supabaseClient ?: return@withContext Result.success(Unit)
    _state.update { it.copy(isAuthBusy = true, errorMessage = null) }
    runCatching {
      client.auth.signOut()
      cancelPeriodicBackgroundSync()
      _state.update {
        it.copy(
          isAuthBusy = false,
          isSignedIn = false,
          userId = null,
          userEmail = null,
          lastSyncMessage = null
        )
      }
    }.onFailure { err ->
      _state.update {
        it.copy(
          isAuthBusy = false,
          errorMessage = err.localizedMessage ?: "Lỗi khi đăng xuất"
        )
      }
    }
  }

  fun hasSyncPassphrase(): Boolean =
    !secureTokenStore?.getSecret(SECRET_SYNC_VAULT_PASSPHRASE).isNullOrBlank()

  fun getCurrentSyncPassphrase(): String? =
    secureTokenStore?.getSecret(SECRET_SYNC_VAULT_PASSPHRASE)?.trim()?.takeIf { it.length >= 4 }

  fun saveSyncPassphrase(passphrase: String) {
    val clean = passphrase.trim()
    require(clean.length >= 4) { "Mật khẩu đồng bộ khóa cần ít nhất 4 ký tự." }
    secureTokenStore?.saveSecret(SECRET_SYNC_VAULT_PASSPHRASE, clean)
    _state.update { it.copy(hasSyncPassphrase = true, vaultStatusMessage = null) }
  }

  fun clearSyncPassphrase() {
    secureTokenStore?.deleteSecret(SECRET_SYNC_VAULT_PASSPHRASE)
    _state.update { it.copy(hasSyncPassphrase = false, vaultStatusMessage = null) }
  }

  suspend fun setSyncTracksMetadata(enabled: Boolean) {
    playbackPreferences.saveSyncTracksMetadata(enabled)
  }

  suspend fun setSyncLyricsEnabled(enabled: Boolean) {
    playbackPreferences.saveSyncLyrics(enabled)
  }

  /**
   * Instant on-demand cloud lyrics lookup for a single track (used on TV before falling back to LRCLIB).
   * Matches via canonical `provider:remoteFileId` fingerprint so curated Phone lyrics/offsets appear immediately.
   */
  suspend fun fetchSingleTrackLyricsFromCloud(trackId: String): TrackLyricsEntity? = withContext(Dispatchers.IO) {
    val client = supabaseClient ?: return@withContext null
    val userId = client.auth.currentUserOrNull()?.id ?: return@withContext null
    if (!runCatching { playbackPreferences.syncLyricsFlow.first() }.getOrDefault(true)) return@withContext null
    val track = database.trackDao().getById(trackId) ?: return@withContext null
    val fingerprint = LyricsSyncCodec.buildTrackFingerprint(
      provider = track.provider,
      remoteFileId = track.remoteFileId,
      title = track.title,
      artist = track.artist
    )

    val remote = runCatching {
      client.from("track_lyrics").select {
        filter {
          eq("user_id", userId)
          eq("track_fingerprint", fingerprint)
        }
        limit(1)
      }.decodeList<RemoteTrackLyricsDto>().firstOrNull()
    }.getOrNull() ?: return@withContext null

    if (remote.deletedAt != null) return@withContext null
    if (remote.syncedLrc.isNullOrBlank() && remote.plainLyrics.isNullOrBlank()) return@withContext null

    val remoteUpdated = SyncConflictResolver.isoToEpochMs(remote.updatedAt) ?: System.currentTimeMillis()
    val entity = TrackLyricsEntity(
      trackId = track.id,
      syncedLrc = remote.syncedLrc,
      plainLyrics = remote.plainLyrics,
      source = remote.source,
      updatedAtEpochMs = remoteUpdated,
      syncState = SyncState.SYNCED.name,
      deletedAtEpochMs = null
    )
    database.trackLyricsDao().upsert(entity)
    entity
  }

  /**
   * Returns active synced sources (e.g. added from PC Web Companion) that have not been scanned
   * into the local Room tracks table yet (`lastScannedAtEpochMs == null && !streamUrl.isNullOrBlank()`).
   */
  suspend fun findUnscannedSyncedSources(): List<SavedSourceEntity> = withContext(Dispatchers.IO) {
    database.savedSourceDao().getAllActive().filter { src ->
      val hasAddress = !src.streamUrl.isNullOrBlank() || (!src.remoteId.isNullOrBlank() && !src.remoteId.contains(':'))
      src.lastScannedAtEpochMs == null && hasAddress
    }
  }

  /**
   * Executes a fast 2-way Push + Pull sync cycle guarded by [syncMutex].
   * Always syncs Saved Sources + App Settings + EQ Presets + optional E2E Secrets Vault.
   * Only syncs per-track rows & Playlists when `syncTracksMetadata` is enabled.
   */
  suspend fun syncNow(): Result<CloudSyncSummary> = withContext(Dispatchers.IO) {
    syncMutex.withLock {
      val client = supabaseClient
        ?: return@withLock Result.failure(IllegalStateException("Chưa cấu hình Supabase."))
      val userId = client.auth.currentUserOrNull()?.id
        ?: return@withLock Result.failure(IllegalStateException("Hãy đăng nhập tài khoản Music-C để đồng bộ."))

      _state.update { it.copy(isSyncing = true, errorMessage = null) }
      runCatching {
        val lastSyncMs = playbackPreferences.lastCloudSyncAtFlow.first()
        val syncTracks = playbackPreferences.syncTracksMetadataFlow.first()
        val syncLyrics = playbackPreferences.syncLyricsFlow.first()
        val syncStartedMs = System.currentTimeMillis()

        // 1. PUSH dirty / pending-delete local records (always push cloud_accounts before saved_sources for FK safety)
        var pushed = 0
        pushed += pushCloudAccounts(client, userId)
        pushed += pushSavedSources(client, userId)
        if (syncTracks) {
          pushed += pushTracks(client, userId)
          pushed += pushPlaylists(client, userId)
          pushed += pushPlaylistTracks(client, userId)
        }
        pushed += pushEqPresets(client, userId)

        // 2. PULL remote changes newer than lastSyncMs
        val sinceIso = if (lastSyncMs > 0L) {
          SyncConflictResolver.epochMsToIso((lastSyncMs - 5_000L).coerceAtLeast(0L))
        } else {
          null
        }
        var pulled = 0
        pulled += pullCloudAccounts(client, sinceIso)
        pulled += pullSavedSources(client, sinceIso)
        if (syncTracks) {
          pulled += pullTracks(client, sinceIso)
          pulled += pullPlaylists(client, sinceIso)
          pulled += pullPlaylistTracks(client, sinceIso)
        }
        pulled += pullEqPresets(client, sinceIso)

        // 2b. Cross-device Lyrics (.lrc + timing offset) Sync — runs even in Lightweight Mode!
        var lyricsSyncedCount = 0
        if (syncLyrics) {
          val pushedLyrics = runCatching { pushTrackLyrics(client, userId) }.getOrDefault(0)
          val pulledLyrics = runCatching { pullTrackLyrics(client, userId, sinceIso) }.getOrDefault(0)
          pushed += pushedLyrics
          pulled += pulledLyrics
          lyricsSyncedCount = pushedLyrics + pulledLyrics
        }

        // 3. 2-way Sync App Settings + Scoped Audio Route Profiles + E2E Vault (`public.user_settings`)
        val settingsOutcome = syncUserSettingsAndVault(client, userId, syncStartedMs)
        val unscannedCount = findUnscannedSyncedSources().size

        playbackPreferences.saveLastCloudSyncAt(syncStartedMs)
        val summary = CloudSyncSummary(
          pushedCount = pushed,
          pulledCount = pulled,
          syncedSettings = settingsOutcome.syncedSettings,
          syncedSecretsCount = settingsOutcome.syncedSecretsCount,
          syncedLyricsCount = lyricsSyncedCount,
          unscannedSourcesCount = unscannedCount
        )
        val modeTag = if (syncTracks) "Đầy đủ" else "Nhẹ (Nguồn & Cài đặt)"
        val secretTag = if (settingsOutcome.syncedSecretsCount > 0) " • ${settingsOutcome.syncedSecretsCount} Key" else ""
        val lyricsTag = if (lyricsSyncedCount > 0) " • $lyricsSyncedCount lời" else ""
        _state.update {
          it.copy(
            isSyncing = false,
            lastSyncedAtEpochMs = syncStartedMs,
            lastSyncMessage = "$modeTag: Đẩy $pushed • Kéo $pulled$lyricsTag$secretTag",
            hasRemoteEncryptedVault = settingsOutcome.hasRemoteVault,
            vaultStatusMessage = settingsOutcome.vaultNotice,
            errorMessage = null
          )
        }
        summary
      }.onFailure { err ->
        _state.update {
          it.copy(
            isSyncing = false,
            errorMessage = SyncConflictResolver.sanitizeErrorMessage(
              err.localizedMessage,
              "Đồng bộ đám mây thất bại"
            )
          )
        }
      }
    }
  }

  private data class SettingsSyncOutcome(
    val syncedSettings: Boolean,
    val syncedSecretsCount: Int,
    val hasRemoteVault: Boolean,
    val vaultNotice: String?
  )

  private suspend fun syncUserSettingsAndVault(
    client: SupabaseClient,
    userId: String,
    nowEpochMs: Long
  ): SettingsSyncOutcome {
    val remote = client.from("user_settings").select {
      filter { eq("user_id", userId) }
    }.decodeList<RemoteUserSettingsDto>().firstOrNull()

    val localTheme = playbackPreferences.themeModeFlow.first()
    val localDynamic = playbackPreferences.dynamicColorFlow.first()
    val localAudioPro = playbackPreferences.audioProSettingsFlow.first()
    val localSpeed = playbackPreferences.playbackSpeedFlow.first()
    val localEq = playbackPreferences.eqPreferencesFlow.first()
    val localSyncTracks = playbackPreferences.syncTracksMetadataFlow.first()
    val localSettingsUpdated = playbackPreferences.settingsUpdatedAtFlow.first()
    val remoteUpdated = remote?.updatedAt?.let(SyncConflictResolver::isoToEpochMs) ?: 0L

    val applyRemoteSettings = remote != null && remoteUpdated > localSettingsUpdated
    val finalTheme: ThemeMode
    val finalDynamic: Boolean
    val finalCrossfadeSec: Int
    val finalSkipSilence: Boolean
    val finalSpeed: Float
    val finalEq: StoredEqPreferences
    val finalSyncTracks: Boolean

    // Always merge route-scoped audio profiles so `tv:*` never overwrites `phone:*` while `bt:*`/`usb:*` travel seamlessly!
    val remoteParsedEq = remote?.eqSettings?.let { parseEqSettingsJson(it, localEq) }
    val mergedRouteProfiles = AdaptiveAudioProfileResolver.mergeRouteProfiles(
      local = localEq.routeProfiles,
      remote = remoteParsedEq?.routeProfiles.orEmpty(),
      isTvDevice = isTvDevice
    )
    val routeProfilesChanged = mergedRouteProfiles != localEq.routeProfiles
    val routeProfilesRemoteDiffers = mergedRouteProfiles != remoteParsedEq?.routeProfiles.orEmpty()

    if (remote != null && remoteUpdated > localSettingsUpdated) {
      finalTheme = ThemeMode.fromDb(remote.themeMode)
      finalDynamic = remote.dynamicColor
      finalCrossfadeSec = (remote.crossfadeMs / 1000).coerceIn(0, 5)
      finalSkipSilence = remote.skipSilenceEnabled
      finalSpeed = remote.playbackSpeed
      finalSyncTracks = remote.syncTracksMetadata
      // Preserve local host's active flat EQ fields while adopting merged scoped routeProfiles & autoEqEnabled
      finalEq = localEq.copy(
        autoEqEnabled = remoteParsedEq?.autoEqEnabled ?: localEq.autoEqEnabled,
        routeProfiles = mergedRouteProfiles
      )

      playbackPreferences.saveThemeMode(finalTheme, remoteUpdated)
      playbackPreferences.saveDynamicColor(finalDynamic, remoteUpdated)
      playbackPreferences.saveCrossfadeSeconds(finalCrossfadeSec, remoteUpdated)
      playbackPreferences.saveSkipSilence(finalSkipSilence, remoteUpdated)
      playbackPreferences.savePlaybackSpeed(finalSpeed, remoteUpdated)
      playbackPreferences.saveEqPreferences(finalEq, remoteUpdated)
      playbackPreferences.saveSyncTracksMetadata(finalSyncTracks, remoteUpdated)
    } else {
      finalTheme = localTheme
      finalDynamic = localDynamic
      finalCrossfadeSec = localAudioPro.crossfadeSeconds
      finalSkipSilence = localAudioPro.skipSilenceEnabled
      finalSpeed = localSpeed
      finalEq = localEq.copy(routeProfiles = mergedRouteProfiles)
      finalSyncTracks = localSyncTracks
      if (routeProfilesChanged) {
        playbackPreferences.saveEqPreferences(finalEq, maxOf(localSettingsUpdated, nowEpochMs))
      }
    }
    if (routeProfilesChanged) {
      onRouteProfilesSynced?.invoke(mergedRouteProfiles)
    }

    // E2E Encrypted API Keys + Fshare VIP Vault Sync
    val passphrase = secureTokenStore?.getSecret(SECRET_SYNC_VAULT_PASSPHRASE)?.trim().orEmpty()
    val remoteVaultRaw = remote?.encryptedSecretsVault?.takeIf { it.isNotBlank() }
    val remoteSecretsUpdated = remote?.secretsUpdatedAt?.let(SyncConflictResolver::isoToEpochMs) ?: 0L
    val localSecretsUpdated = playbackPreferences.secretsUpdatedAtFlow.first()

    val localBundle = SyncedSecretsBundle(
      aiKeys = aiLyricsService?.exportKeyEntries().orEmpty(),
      fingerprintConfig = audioFingerprintService?.getConfig() ?: com.cloudpulse.music.domain.lyrics.FingerprintConfig(),
      fshareVip = multiHostCloudProvider?.getFshareCredentials(),
      updatedAtEpochMs = localSecretsUpdated
    )

    var finalVaultCiphertext: String? = remoteVaultRaw
    var finalSecretsUpdatedIso: String? = remote?.secretsUpdatedAt
    var syncedSecretsCount = 0
    var vaultNotice: String? = null
    var shouldPushRow = remote == null || !applyRemoteSettings || routeProfilesRemoteDiffers

    // Lightweight Playback Handoff Sync (Phone <-> TV continuity even when per-track sync is OFF)
    val allActiveTracks = database.trackDao().getAllActive()
    val localCloudHandoff = PlaybackHandoffSelector.selectMostRecent(
      allActiveTracks.filter { it.provider != "local" }
    )
    val remoteHandoff = remote?.lastHandoff?.takeIf { it.playedAtEpochMs > 0L }
    var finalHandoff: RemoteHandoffDto? = remoteHandoff

    if (remoteHandoff != null && (localCloudHandoff == null || remoteHandoff.playedAtEpochMs > localCloudHandoff.lastPlayedAtEpochMs)) {
      val matchedLocal = allActiveTracks.firstOrNull { it.id == remoteHandoff.trackId }
        ?: allActiveTracks.firstOrNull {
          remoteHandoff.remoteFileId.isNotBlank() && it.remoteFileId == remoteHandoff.remoteFileId
        }
        ?: allActiveTracks.firstOrNull {
          remoteHandoff.title.isNotBlank() &&
            it.title.equals(remoteHandoff.title, ignoreCase = true) &&
            it.album.equals(remoteHandoff.album, ignoreCase = true)
        }
      if (matchedLocal != null) {
        database.trackDao().updatePlaybackProgress(
          trackId = matchedLocal.id,
          positionMs = remoteHandoff.positionMs.coerceAtLeast(0L),
          timestampMs = remoteHandoff.playedAtEpochMs
        )
      }
    } else if (localCloudHandoff != null && (remoteHandoff == null || localCloudHandoff.lastPlayedAtEpochMs > remoteHandoff.playedAtEpochMs)) {
      finalHandoff = RemoteHandoffDto(
        trackId = localCloudHandoff.track.id,
        remoteFileId = localCloudHandoff.track.remoteFileId,
        title = localCloudHandoff.track.title,
        album = localCloudHandoff.track.album,
        positionMs = localCloudHandoff.resumePositionMs,
        playedAtEpochMs = localCloudHandoff.lastPlayedAtEpochMs
      )
      shouldPushRow = true
    }

    if (passphrase.isNotBlank()) {
      if (remoteVaultRaw != null) {
        val decrypted = SyncVaultCrypto.decryptVault(remoteVaultRaw, passphrase)
        if (decrypted.isSuccess) {
          val remoteBundle = decrypted.getOrThrow().copy(
            updatedAtEpochMs = maxOf(decrypted.getOrThrow().updatedAtEpochMs, remoteSecretsUpdated)
          )
          val merged = SyncVaultCrypto.mergeSecretsBundles(localBundle, remoteBundle)
          applySecretsBundleLocally(merged)
          playbackPreferences.markSecretsUpdated(merged.updatedAtEpochMs)
          syncedSecretsCount = merged.totalSecretItems

          val mergedChangedFromRemote = merged.aiKeys != remoteBundle.aiKeys ||
            merged.fingerprintConfig != remoteBundle.fingerprintConfig ||
            merged.fshareVip != remoteBundle.fshareVip
          if (mergedChangedFromRemote && !merged.isEmpty) {
            finalVaultCiphertext = SyncVaultCrypto.encryptVault(merged, passphrase)
            finalSecretsUpdatedIso = SyncConflictResolver.epochMsToIso(nowEpochMs)
            shouldPushRow = true
          }
          vaultNotice = "Đã đồng bộ $syncedSecretsCount khóa mã hóa E2E"
        } else {
          vaultNotice = decrypted.exceptionOrNull()?.message ?: "Sai Mật khẩu đồng bộ khóa"
        }
      } else if (!localBundle.isEmpty) {
        val stamped = localBundle.copy(updatedAtEpochMs = nowEpochMs)
        finalVaultCiphertext = SyncVaultCrypto.encryptVault(stamped, passphrase)
        finalSecretsUpdatedIso = SyncConflictResolver.epochMsToIso(nowEpochMs)
        syncedSecretsCount = stamped.totalSecretItems
        playbackPreferences.markSecretsUpdated(nowEpochMs)
        shouldPushRow = true
        vaultNotice = "Đã tải lên $syncedSecretsCount khóa mã hóa E2E"
      } else {
        vaultNotice = "Kho mã hóa E2E sẵn sàng (chưa có khóa nào)"
      }
    } else if (remoteVaultRaw != null) {
      vaultNotice = "Phát hiện kho API Key mã hóa trên đám mây — nhập Mật khẩu đồng bộ để tải về."
    }

    if (shouldPushRow) {
      val dto = RemoteUserSettingsDto(
        userId = userId,
        themeMode = finalTheme.dbValue,
        dynamicColor = finalDynamic,
        crossfadeMs = finalCrossfadeSec * 1000,
        skipSilenceEnabled = finalSkipSilence,
        playbackSpeed = finalSpeed,
        eqSettings = buildEqSettingsJson(finalEq),
        syncTracksMetadata = finalSyncTracks,
        encryptedSecretsVault = finalVaultCiphertext,
        secretsUpdatedAt = finalSecretsUpdatedIso,
        lastHandoff = finalHandoff,
        updatedAt = SyncConflictResolver.epochMsToIso(maxOf(localSettingsUpdated, nowEpochMs))
      )
      client.from("user_settings").upsert(dto)
    }

    return SettingsSyncOutcome(
      syncedSettings = true,
      syncedSecretsCount = syncedSecretsCount,
      hasRemoteVault = !finalVaultCiphertext.isNullOrBlank(),
      vaultNotice = vaultNotice
    )
  }

  private fun applySecretsBundleLocally(bundle: SyncedSecretsBundle) {
    if (bundle.aiKeys.isNotEmpty()) {
      aiLyricsService?.replaceKeyEntries(bundle.aiKeys)
    }
    if (bundle.fingerprintConfig.isConfigured) {
      audioFingerprintService?.saveConfig(bundle.fingerprintConfig)
    }
    bundle.fshareVip?.takeIf { it.email.isNotBlank() && it.password.isNotBlank() }?.let { creds ->
      multiHostCloudProvider?.saveFshareCredentials(creds)
    }
  }

  private fun buildEqSettingsJson(eq: StoredEqPreferences): JsonObject = buildJsonObject {
    put("enabled", eq.enabled)
    put("activePresetId", eq.activePresetId)
    put("activePresetName", eq.activePresetName)
    put("preampDb", eq.preampDb)
    put("bassBoostDb", eq.bassBoostDb)
    put("trebleDb", eq.trebleDb)
    put("limiterEnabled", eq.limiterEnabled)
    put("autoEqEnabled", eq.autoEqEnabled)
    put("bandsDb", JsonArray(eq.bandsDb.map { JsonPrimitive(it) }))
    put("outputModeDb", eq.outputModeDb)
    put("decoderModeDb", eq.decoderModeDb)
    put("routeProfilesJson", AdaptiveAudioProfileResolver.encodeRouteProfilesJson(eq.routeProfiles))
  }

  private fun parseEqSettingsJson(obj: JsonObject, fallback: StoredEqPreferences): StoredEqPreferences {
    if (obj.isEmpty()) return fallback
    val bands = runCatching {
      obj["bandsDb"]?.jsonArray?.mapNotNull { it.jsonPrimitive.floatOrNull }
    }.getOrNull()?.takeIf { it.size == 10 } ?: fallback.bandsDb
    val remoteRouteProfiles = AdaptiveAudioProfileResolver.decodeRouteProfilesJson(
      obj["routeProfilesJson"]?.jsonPrimitive?.contentOrNull
    )
    return StoredEqPreferences(
      enabled = obj["enabled"]?.jsonPrimitive?.booleanOrNull ?: fallback.enabled,
      activePresetId = obj["activePresetId"]?.jsonPrimitive?.contentOrNull ?: fallback.activePresetId,
      activePresetName = obj["activePresetName"]?.jsonPrimitive?.contentOrNull ?: fallback.activePresetName,
      preampDb = obj["preampDb"]?.jsonPrimitive?.floatOrNull ?: fallback.preampDb,
      bassBoostDb = obj["bassBoostDb"]?.jsonPrimitive?.floatOrNull ?: fallback.bassBoostDb,
      trebleDb = obj["trebleDb"]?.jsonPrimitive?.floatOrNull ?: fallback.trebleDb,
      limiterEnabled = obj["limiterEnabled"]?.jsonPrimitive?.booleanOrNull ?: fallback.limiterEnabled,
      autoEqEnabled = obj["autoEqEnabled"]?.jsonPrimitive?.booleanOrNull ?: fallback.autoEqEnabled,
      bandsDb = bands,
      outputModeDb = AudioOutputMode.fromDb(obj["outputModeDb"]?.jsonPrimitive?.contentOrNull ?: fallback.outputModeDb).dbValue,
      decoderModeDb = AudioDecoderMode.fromDb(obj["decoderModeDb"]?.jsonPrimitive?.contentOrNull ?: fallback.decoderModeDb).dbValue,
      routeProfiles = remoteRouteProfiles.ifEmpty { fallback.routeProfiles }
    )
  }

  private suspend fun pushCloudAccounts(client: SupabaseClient, userId: String): Int {
    val dirty = database.cloudAccountDao().getPendingSync()
    if (dirty.isEmpty()) return 0
    val dtos = dirty.map { acc ->
      RemoteCloudAccountDto(
        id = SyncConflictResolver.ensureUuid(acc.id),
        userId = userId,
        provider = acc.provider,
        accountLabel = acc.accountLabel,
        providerAccountId = acc.providerAccountId,
        accountEmail = acc.accountEmail,
        serverUrl = acc.serverUrl,
        updatedAt = SyncConflictResolver.epochMsToIso(acc.updatedAtEpochMs),
        deletedAt = acc.deletedAtEpochMs?.let(SyncConflictResolver::epochMsToIso)
      )
    }
    client.from("cloud_accounts").upsert(dtos)
    database.cloudAccountDao().markSynced(dirty.map { it.id })
    return dirty.size
  }

  private suspend fun pushSavedSources(client: SupabaseClient, userId: String): Int {
    val dirty = database.savedSourceDao().getPendingSync()
    if (dirty.isEmpty()) return 0

    // Guarantee FK integrity: ensure every referenced cloud_account exists on Supabase before upserting saved_sources.
    val referencedAccountIds = dirty.mapNotNull { it.cloudAccountId?.takeIf(String::isNotBlank) }.distinct()
    val validAccountIds = mutableSetOf<String>()
    if (referencedAccountIds.isNotEmpty()) {
      val parentAccountsToEnsure = referencedAccountIds.mapNotNull { accId ->
        database.cloudAccountDao().getByIdIncludingDeleted(accId)
      }
      if (parentAccountsToEnsure.isNotEmpty()) {
        val parentDtos = parentAccountsToEnsure.map { acc ->
          RemoteCloudAccountDto(
            id = SyncConflictResolver.ensureUuid(acc.id),
            userId = userId,
            provider = acc.provider,
            accountLabel = acc.accountLabel,
            providerAccountId = acc.providerAccountId,
            accountEmail = acc.accountEmail,
            serverUrl = acc.serverUrl,
            updatedAt = SyncConflictResolver.epochMsToIso(acc.updatedAtEpochMs),
            deletedAt = acc.deletedAtEpochMs?.let(SyncConflictResolver::epochMsToIso)
          )
        }
        client.from("cloud_accounts").upsert(parentDtos)
        database.cloudAccountDao().markSynced(parentAccountsToEnsure.map { it.id })
        parentAccountsToEnsure.forEach { validAccountIds.add(it.id) }
      }
    }

    val dtos = dirty.map { src ->
      val safeAccountId = src.cloudAccountId
        ?.takeIf { it in validAccountIds }
        ?.let(SyncConflictResolver::ensureUuid)
      RemoteSavedSourceDto(
        id = SyncConflictResolver.ensureUuid(src.id),
        userId = userId,
        cloudAccountId = safeAccountId,
        sourceType = src.sourceType,
        displayName = src.displayName,
        remoteId = src.remoteId,
        remotePath = src.remotePath,
        streamUrl = src.streamUrl,
        autoSync = src.autoSync,
        lastScannedAt = src.lastScannedAtEpochMs?.let(SyncConflictResolver::epochMsToIso),
        updatedAt = SyncConflictResolver.epochMsToIso(src.updatedAtEpochMs),
        deletedAt = src.deletedAtEpochMs?.let(SyncConflictResolver::epochMsToIso)
      )
    }
    client.from("saved_sources").upsert(dtos)
    database.savedSourceDao().markSynced(dirty.map { it.id })
    return dirty.size
  }

  private suspend fun pushTracks(client: SupabaseClient, userId: String): Int {
    val dirty = database.trackDao().getPendingSyncCloudTracks()
    if (dirty.isEmpty()) return 0
    val dtos = dirty.map { t ->
      // Never push local file:// artwork URIs (other devices cannot read them)
      val shareableArtwork = t.artworkUrl?.takeIf {
        it.startsWith("http://", ignoreCase = true) || it.startsWith("https://", ignoreCase = true)
      }
      RemoteTrackDto(
        id = SyncConflictResolver.ensureUuid(t.id),
        userId = userId,
        savedSourceId = t.savedSourceId?.let(SyncConflictResolver::ensureUuid),
        cloudAccountId = t.cloudAccountId?.let(SyncConflictResolver::ensureUuid),
        provider = t.provider,
        remoteFileId = t.remoteFileId,
        title = t.title,
        artist = t.artist,
        album = t.album,
        albumArtist = t.albumArtist,
        genre = t.genre,
        durationMs = t.durationMs,
        fileSizeBytes = t.fileSizeBytes,
        mimeType = t.mimeType,
        bitrateKbps = t.bitrateKbps,
        sampleRateHz = t.sampleRateHz,
        artworkUrl = shareableArtwork,
        isFavorite = t.isFavorite,
        playCount = t.playCount,
        lastPositionMs = t.lastPositionMs,
        lastPlayedAt = t.lastPlayedAtEpochMs?.let(SyncConflictResolver::epochMsToIso),
        updatedAt = SyncConflictResolver.epochMsToIso(t.updatedAtEpochMs),
        deletedAt = t.deletedAtEpochMs?.let(SyncConflictResolver::epochMsToIso)
      )
    }
    client.from("tracks").upsert(dtos)
    database.trackDao().markSynced(dirty.map { it.id })
    return dirty.size
  }

  private suspend fun pushPlaylists(client: SupabaseClient, userId: String): Int {
    val dirty = database.playlistDao().getPendingSync()
    if (dirty.isEmpty()) return 0
    val dtos = dirty.map { pl ->
      RemotePlaylistDto(
        id = SyncConflictResolver.ensureUuid(pl.id),
        userId = userId,
        name = pl.name,
        description = pl.description,
        coverUrl = pl.coverUrl?.takeIf { it.startsWith("http", ignoreCase = true) },
        isPinnedOffline = pl.isPinnedOffline,
        updatedAt = SyncConflictResolver.epochMsToIso(pl.updatedAtEpochMs),
        deletedAt = pl.deletedAtEpochMs?.let(SyncConflictResolver::epochMsToIso)
      )
    }
    client.from("playlists").upsert(dtos)
    database.playlistDao().markSynced(dirty.map { it.id })
    return dirty.size
  }

  private suspend fun pushPlaylistTracks(client: SupabaseClient, userId: String): Int {
    val dirty = database.playlistTrackDao().getPendingSync()
    if (dirty.isEmpty()) return 0
    // Only push entries whose track is a non-local cloud track present in Supabase
    val eligible = dirty.filter { entry ->
      val track = database.trackDao().getById(entry.trackId)
      track != null && track.provider != "local"
    }
    if (eligible.isEmpty()) return 0
    val dtos = eligible.map { pt ->
      RemotePlaylistTrackDto(
        id = SyncConflictResolver.ensureUuid(pt.id),
        userId = userId,
        playlistId = SyncConflictResolver.ensureUuid(pt.playlistId),
        trackId = SyncConflictResolver.ensureUuid(pt.trackId),
        position = pt.position,
        addedAt = SyncConflictResolver.epochMsToIso(pt.addedAtEpochMs),
        updatedAt = SyncConflictResolver.epochMsToIso(pt.updatedAtEpochMs),
        deletedAt = pt.deletedAtEpochMs?.let(SyncConflictResolver::epochMsToIso)
      )
    }
    client.from("playlist_tracks").upsert(dtos)
    database.playlistTrackDao().markSynced(eligible.map { it.id })
    return eligible.size
  }

  private suspend fun pushEqPresets(client: SupabaseClient, userId: String): Int {
    val dirty = database.eqPresetDao().getPendingSyncCustom()
    if (dirty.isEmpty()) return 0
    val dtos = dirty.map { eq ->
      val bands = AudioEqDefaults.decodeBandsJson(eq.bandsDbJson)
      RemoteEqPresetDto(
        id = SyncConflictResolver.ensureUuid(eq.id),
        userId = userId,
        name = eq.name,
        isSystem = false,
        preampDb = eq.preampDb,
        bassBoostDb = eq.bassBoostDb,
        trebleDb = eq.trebleDb,
        virtualizerStrength = eq.virtualizerStrength,
        limiterEnabled = eq.limiterEnabled,
        bandsDb = JsonArray(bands.map { JsonPrimitive(it) }),
        assignedDeviceKey = eq.assignedDeviceKey,
        updatedAt = SyncConflictResolver.epochMsToIso(eq.updatedAtEpochMs),
        deletedAt = eq.deletedAtEpochMs?.let(SyncConflictResolver::epochMsToIso)
      )
    }
    client.from("eq_presets").upsert(dtos)
    database.eqPresetDao().markSynced(dirty.map { it.id })
    return dirty.size
  }

  private suspend fun pullCloudAccounts(client: SupabaseClient, sinceIso: String?): Int {
    val rows = client.from("cloud_accounts").select {
      if (sinceIso != null) filter { gt("updated_at", sinceIso) }
    }.decodeList<RemoteCloudAccountDto>()
    var applied = 0
    for (dto in rows) {
      val remoteUpdated = SyncConflictResolver.isoToEpochMs(dto.updatedAt) ?: continue
      val remoteDeleted = SyncConflictResolver.isoToEpochMs(dto.deletedAt)
      val local = database.cloudAccountDao().getByIdIncludingDeleted(dto.id)
      val decision = if (local == null) {
        MergeDecision.APPLY_REMOTE
      } else {
        SyncConflictResolver.decideLastWriteWins(local.updatedAtEpochMs, local.deletedAtEpochMs, remoteUpdated, remoteDeleted)
      }
      if (decision == MergeDecision.APPLY_REMOTE) {
        database.cloudAccountDao().upsert(
          CloudAccountEntity(
            id = dto.id,
            provider = dto.provider,
            accountLabel = dto.accountLabel,
            providerAccountId = dto.providerAccountId,
            accountEmail = dto.accountEmail,
            serverUrl = dto.serverUrl,
            updatedAtEpochMs = remoteUpdated,
            deletedAtEpochMs = remoteDeleted,
            syncState = SyncState.SYNCED.name
          )
        )
        applied++
      }
    }
    return applied
  }

  private suspend fun pullSavedSources(client: SupabaseClient, sinceIso: String?): Int {
    val rows = client.from("saved_sources").select {
      if (sinceIso != null) filter { gt("updated_at", sinceIso) }
    }.decodeList<RemoteSavedSourceDto>()
    var applied = 0
    for (dto in rows) {
      val remoteUpdated = SyncConflictResolver.isoToEpochMs(dto.updatedAt) ?: continue
      val remoteDeleted = SyncConflictResolver.isoToEpochMs(dto.deletedAt)
      val local = database.savedSourceDao().getByIdIncludingDeleted(dto.id)
      val decision = if (local == null) {
        MergeDecision.APPLY_REMOTE
      } else {
        SyncConflictResolver.decideLastWriteWins(local.updatedAtEpochMs, local.deletedAtEpochMs, remoteUpdated, remoteDeleted)
      }
      if (decision == MergeDecision.APPLY_REMOTE) {
        database.savedSourceDao().upsert(
          SavedSourceEntity(
            id = dto.id,
            cloudAccountId = dto.cloudAccountId,
            sourceType = dto.sourceType,
            displayName = dto.displayName,
            remoteId = dto.remoteId,
            remotePath = dto.remotePath,
            streamUrl = dto.streamUrl,
            autoSync = dto.autoSync,
            lastScannedAtEpochMs = SyncConflictResolver.isoToEpochMs(dto.lastScannedAt),
            updatedAtEpochMs = remoteUpdated,
            deletedAtEpochMs = remoteDeleted,
            syncState = SyncState.SYNCED.name
          )
        )
        applied++
      }
    }
    return applied
  }

  private suspend fun pullTracks(client: SupabaseClient, sinceIso: String?): Int {
    val rows = client.from("tracks").select {
      if (sinceIso != null) filter { gt("updated_at", sinceIso) }
    }.decodeList<RemoteTrackDto>()
    var applied = 0
    for (dto in rows) {
      val remoteUpdated = SyncConflictResolver.isoToEpochMs(dto.updatedAt) ?: continue
      val remoteDeleted = SyncConflictResolver.isoToEpochMs(dto.deletedAt)
      val local = database.trackDao().getById(dto.id)
      val decision = if (local == null) {
        MergeDecision.APPLY_REMOTE
      } else {
        SyncConflictResolver.decideLastWriteWins(local.updatedAtEpochMs, local.deletedAtEpochMs, remoteUpdated, remoteDeleted)
      }
      if (decision == MergeDecision.APPLY_REMOTE) {
        val remoteEntity = TrackEntity(
          id = dto.id,
          savedSourceId = dto.savedSourceId,
          cloudAccountId = dto.cloudAccountId,
          provider = dto.provider,
          remoteFileId = dto.remoteFileId,
          title = dto.title,
          artist = dto.artist,
          album = dto.album,
          albumArtist = dto.albumArtist,
          genre = dto.genre,
          durationMs = dto.durationMs,
          fileSizeBytes = dto.fileSizeBytes,
          mimeType = dto.mimeType,
          bitrateKbps = dto.bitrateKbps,
          sampleRateHz = dto.sampleRateHz,
          artworkUrl = dto.artworkUrl,
          isFavorite = dto.isFavorite,
          playCount = dto.playCount,
          lastPositionMs = dto.lastPositionMs,
          lastPlayedAtEpochMs = SyncConflictResolver.isoToEpochMs(dto.lastPlayedAt),
          updatedAtEpochMs = remoteUpdated,
          deletedAtEpochMs = remoteDeleted,
          syncState = SyncState.SYNCED.name
        )
        val merged = SyncConflictResolver.mergeRemoteTrackPreservingLocalOffline(local, remoteEntity)
        database.trackDao().upsert(merged)
        applied++
      }
    }
    return applied
  }

  private suspend fun pullPlaylists(client: SupabaseClient, sinceIso: String?): Int {
    val rows = client.from("playlists").select {
      if (sinceIso != null) filter { gt("updated_at", sinceIso) }
    }.decodeList<RemotePlaylistDto>()
    var applied = 0
    for (dto in rows) {
      val remoteUpdated = SyncConflictResolver.isoToEpochMs(dto.updatedAt) ?: continue
      val remoteDeleted = SyncConflictResolver.isoToEpochMs(dto.deletedAt)
      val local = database.playlistDao().getByIdIncludingDeleted(dto.id)
      val decision = if (local == null) {
        MergeDecision.APPLY_REMOTE
      } else {
        SyncConflictResolver.decideLastWriteWins(local.updatedAtEpochMs, local.deletedAtEpochMs, remoteUpdated, remoteDeleted)
      }
      if (decision == MergeDecision.APPLY_REMOTE) {
        database.playlistDao().upsert(
          PlaylistEntity(
            id = dto.id,
            name = dto.name,
            description = dto.description,
            coverUrl = dto.coverUrl,
            isPinnedOffline = dto.isPinnedOffline,
            updatedAtEpochMs = remoteUpdated,
            deletedAtEpochMs = remoteDeleted,
            syncState = SyncState.SYNCED.name
          )
        )
        applied++
      }
    }
    return applied
  }

  private suspend fun pullPlaylistTracks(client: SupabaseClient, sinceIso: String?): Int {
    val rows = client.from("playlist_tracks").select {
      if (sinceIso != null) filter { gt("updated_at", sinceIso) }
    }.decodeList<RemotePlaylistTrackDto>()
    var applied = 0
    for (dto in rows) {
      val remoteUpdated = SyncConflictResolver.isoToEpochMs(dto.updatedAt) ?: continue
      val remoteDeleted = SyncConflictResolver.isoToEpochMs(dto.deletedAt)
      val local = database.playlistTrackDao().getByIdIncludingDeleted(dto.id)
      val decision = if (local == null) {
        MergeDecision.APPLY_REMOTE
      } else {
        SyncConflictResolver.decideLastWriteWins(local.updatedAtEpochMs, local.deletedAtEpochMs, remoteUpdated, remoteDeleted)
      }
      if (decision == MergeDecision.APPLY_REMOTE) {
        // Ensure parent playlist and track exist locally to satisfy Room FK constraints
        val hasPlaylist = database.playlistDao().getByIdIncludingDeleted(dto.playlistId) != null
        val hasTrack = database.trackDao().getById(dto.trackId) != null
        if (hasPlaylist && hasTrack) {
          database.playlistTrackDao().upsert(
            PlaylistTrackEntity(
              id = dto.id,
              playlistId = dto.playlistId,
              trackId = dto.trackId,
              position = dto.position,
              addedAtEpochMs = SyncConflictResolver.isoToEpochMs(dto.addedAt) ?: remoteUpdated,
              updatedAtEpochMs = remoteUpdated,
              deletedAtEpochMs = remoteDeleted,
              syncState = SyncState.SYNCED.name
            )
          )
          applied++
        }
      }
    }
    return applied
  }

  private suspend fun pullEqPresets(client: SupabaseClient, sinceIso: String?): Int {
    val rows = client.from("eq_presets").select {
      if (sinceIso != null) filter { gt("updated_at", sinceIso) }
    }.decodeList<RemoteEqPresetDto>()
    var applied = 0
    for (dto in rows) {
      if (dto.isSystem) continue
      val remoteUpdated = SyncConflictResolver.isoToEpochMs(dto.updatedAt) ?: continue
      val remoteDeleted = SyncConflictResolver.isoToEpochMs(dto.deletedAt)
      val local = database.eqPresetDao().getByIdIncludingDeleted(dto.id)
      val decision = if (local == null) {
        MergeDecision.APPLY_REMOTE
      } else {
        SyncConflictResolver.decideLastWriteWins(local.updatedAtEpochMs, local.deletedAtEpochMs, remoteUpdated, remoteDeleted)
      }
      if (decision == MergeDecision.APPLY_REMOTE) {
        val bandFloats = dto.bandsDb.mapNotNull { (it as? JsonPrimitive)?.floatOrNull }
        database.eqPresetDao().upsert(
          EqPresetEntity(
            id = dto.id,
            name = dto.name,
            isSystem = false,
            preampDb = dto.preampDb,
            bassBoostDb = dto.bassBoostDb,
            trebleDb = dto.trebleDb,
            virtualizerStrength = dto.virtualizerStrength,
            limiterEnabled = dto.limiterEnabled,
            bandsDbJson = AudioEqDefaults.encodeBandsJson(bandFloats),
            assignedDeviceKey = dto.assignedDeviceKey,
            updatedAtEpochMs = remoteUpdated,
            deletedAtEpochMs = remoteDeleted,
            syncState = SyncState.SYNCED.name
          )
        )
        applied++
      }
    }
    return applied
  }

  private suspend fun pushTrackLyrics(client: SupabaseClient, userId: String): Int {
    val dirty = database.trackLyricsDao().getPendingSync()
    if (dirty.isEmpty()) return 0

    val allTracks = database.trackDao().getAllActive().associateBy { it.id }
    val dtos = mutableListOf<RemoteTrackLyricsDto>()
    val syncedIds = mutableListOf<String>()

    for (item in dirty) {
      val track = allTracks[item.trackId] ?: continue
      val fingerprint = LyricsSyncCodec.buildTrackFingerprint(
        provider = track.provider,
        remoteFileId = track.remoteFileId,
        title = track.title,
        artist = track.artist
      )
      dtos += RemoteTrackLyricsDto(
        id = LyricsSyncCodec.deterministicRowUuid(userId, fingerprint),
        userId = userId,
        trackFingerprint = fingerprint,
        trackId = track.id,
        provider = track.provider,
        remoteFileId = track.remoteFileId,
        syncedLrc = item.syncedLrc,
        plainLyrics = item.plainLyrics,
        source = item.source,
        updatedAt = SyncConflictResolver.epochMsToIso(item.updatedAtEpochMs),
        deletedAt = item.deletedAtEpochMs?.let(SyncConflictResolver::epochMsToIso)
      )
      syncedIds += item.trackId
    }

    if (dtos.isEmpty()) return 0
    dtos.chunked(40).forEach { batch ->
      client.from("track_lyrics").upsert(batch) {
        onConflict = "user_id,track_fingerprint"
      }
    }
    database.trackLyricsDao().markSynced(syncedIds)
    return syncedIds.size
  }

  private suspend fun pullTrackLyrics(client: SupabaseClient, userId: String, sinceIso: String?): Int {
    val rows = client.from("track_lyrics").select {
      filter {
        eq("user_id", userId)
        if (sinceIso != null) gt("updated_at", sinceIso)
      }
    }.decodeList<RemoteTrackLyricsDto>()
    if (rows.isEmpty()) return 0

    val localTracks = database.trackDao().getAllActive()
    val byFingerprint = localTracks.associateBy { t ->
      LyricsSyncCodec.buildTrackFingerprint(t.provider, t.remoteFileId, t.title, t.artist)
    }
    val byId = localTracks.associateBy { it.id }

    var applied = 0
    for (dto in rows) {
      val matchedTrack = byFingerprint[dto.trackFingerprint]
        ?: dto.trackId?.let { byId[it] }
        ?: continue
      val remoteUpdated = SyncConflictResolver.isoToEpochMs(dto.updatedAt) ?: continue
      val remoteDeleted = SyncConflictResolver.isoToEpochMs(dto.deletedAt)
      val local = database.trackLyricsDao().getByTrackIdIncludingDeleted(matchedTrack.id)

      val shouldApply = when {
        local == null -> true
        remoteDeleted != null -> remoteDeleted > local.updatedAtEpochMs
        local.deletedAtEpochMs != null -> remoteUpdated > local.deletedAtEpochMs
        else -> LyricsSyncCodec.shouldRemoteWin(
          localSource = local.source,
          localUpdatedAtMs = local.updatedAtEpochMs,
          localHasSynced = !local.syncedLrc.isNullOrBlank(),
          remoteSource = dto.source,
          remoteUpdatedAtMs = remoteUpdated,
          remoteHasSynced = !dto.syncedLrc.isNullOrBlank()
        )
      }

      if (shouldApply) {
        database.trackLyricsDao().upsert(
          TrackLyricsEntity(
            trackId = matchedTrack.id,
            syncedLrc = dto.syncedLrc,
            plainLyrics = dto.plainLyrics,
            source = dto.source,
            updatedAtEpochMs = remoteUpdated,
            syncState = SyncState.SYNCED.name,
            deletedAtEpochMs = remoteDeleted
          )
        )
        applied++
      }
    }
    return applied
  }

  private fun schedulePeriodicBackgroundSync() {
    val constraints = Constraints.Builder()
      .setRequiredNetworkType(NetworkType.CONNECTED)
      .build()
    val work = PeriodicWorkRequestBuilder<CloudSyncWorker>(6, TimeUnit.HOURS)
      .setConstraints(constraints)
      .build()
    WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
      PERIODIC_SYNC_WORK_NAME,
      ExistingPeriodicWorkPolicy.KEEP,
      work
    )
  }

  private fun cancelPeriodicBackgroundSync() {
    WorkManager.getInstance(appContext).cancelUniqueWork(PERIODIC_SYNC_WORK_NAME)
  }

  companion object {
    const val PERIODIC_SYNC_WORK_NAME = "cloudpulse_periodic_cloud_sync"
    const val SECRET_SYNC_VAULT_PASSPHRASE = "sync_vault_passphrase_v1"
  }
}
