package com.cloudpulse.music.ui.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloudpulse.music.BuildConfig
import com.cloudpulse.music.audio.AudioDecoderMode
import com.cloudpulse.music.audio.AudioOutputMode
import com.cloudpulse.music.audio.AudioProHelper
import com.cloudpulse.music.audio.AudioProSettings
import com.cloudpulse.music.audio.EqState
import com.cloudpulse.music.data.local.CloudAccountEntity
import com.cloudpulse.music.data.local.EqPresetEntity
import com.cloudpulse.music.domain.model.ThemeMode
import com.cloudpulse.music.sync.CloudSyncUiState
import com.cloudpulse.music.update.AppReleaseInfo
import com.cloudpulse.music.update.AppUpdateState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class TvSettingsCategory(val title: String, val icon: ImageVector) {
  AUDIO("Âm thanh & EQ", Icons.Rounded.Equalizer),
  GOOGLE_DRIVE("Google Drive", Icons.Rounded.CloudQueue),
  SYNC("Tài khoản & Đồng bộ", Icons.Rounded.CloudSync),
  APPEARANCE("Giao diện & Lyrics", Icons.Rounded.Palette),
  UPDATE("Cập nhật OTA", Icons.Rounded.SystemUpdate)
}

/**
 * 2-Column Master-Detail Android TV Settings (`v1.8.0`):
 * - Left column (5 categories): jump to Audio/Drive/Sync/UI/OTA in 1–4 D-Pad clicks.
 * - Right column: Live Audio Signal Path, Adaptive Output Mode, FFmpeg/System Decoder,
 *   direct Preamp/Bass/Treble controls, Lyrics Sync toggle, and E2E Google Drive status.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TvSettingsScreen(
  syncState: CloudSyncUiState,
  connectedDriveAccounts: List<CloudAccountEntity>,
  hasLongLivedDriveToken: Boolean,
  isGooglePlayServicesAvailable: Boolean,
  isConnectingDrive: Boolean,
  eqState: EqState,
  eqPresets: List<EqPresetEntity>,
  audioProSettings: AudioProSettings,
  themeMode: ThemeMode,
  updateState: AppUpdateState,
  isRescanning: Boolean,
  isPreviewMode: Boolean,
  onOpenPairingDialog: () -> Unit,
  onOpenEmailLoginDialog: () -> Unit,
  onConnectGoogleDrive: () -> Unit,
  onSyncNow: () -> Unit,
  onReconcileLibrary: () -> Unit = {},
  onToggleTvPullOnlySync: (Boolean) -> Unit = {},
  onToggleSyncLyrics: (Boolean) -> Unit = {},
  autoAiLyricsOnTv: Boolean = true,
  onToggleAutoAiLyricsOnTv: (Boolean) -> Unit = {},
  onRescanAllSources: () -> Unit,
  onSignOut: () -> Unit,
  onToggleEqEnabled: (Boolean) -> Unit,
  onSelectEqPreset: (EqPresetEntity) -> Unit,
  onSelectOutputMode: (AudioOutputMode) -> Unit = {},
  onSelectDecoderMode: (AudioDecoderMode) -> Unit = {},
  onAdjustPreamp: (Float) -> Unit = {},
  onAdjustBass: (Float) -> Unit = {},
  onAdjustTreble: (Float) -> Unit = {},
  onToggleSkipSilence: (Boolean) -> Unit,
  onSelectCrossfadeSeconds: (Int) -> Unit,
  onSelectThemeMode: (ThemeMode) -> Unit,
  onCheckForUpdates: () -> Unit,
  onStartUpdateDownload: (AppReleaseInfo) -> Unit,
  onExitPreviewMode: () -> Unit,
  modifier: Modifier = Modifier
) {
  var selectedCategory by rememberSaveable { mutableStateOf(TvSettingsCategory.AUDIO) }

  Column(
    modifier = modifier
      .fillMaxSize()
      .padding(start = 18.dp, end = 24.dp, top = 14.dp, bottom = 14.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    Text(
      text = "Cài đặt Music-C Android TV",
      style = MaterialTheme.typography.headlineSmall,
      fontWeight = FontWeight.Bold
    )

    Row(
      modifier = Modifier
        .weight(1f)
        .fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(18.dp)
    ) {
      // ================= LEFT MASTER COLUMN (5 categories) =================
      Column(
        modifier = Modifier
          .width(236.dp)
          .fillMaxHeight(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        TvSettingsCategory.entries.forEach { cat ->
          val isSelected = selectedCategory == cat
          TvFocusableSurface(
            onClick = { selectedCategory = cat },
            focusedScale = 1.02f,
            containerColor = if (isSelected) {
              MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.56f)
            } else {
              MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f)
            },
            unfocusedBorderColor = if (isSelected) {
              MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
              MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.16f)
            },
            modifier = Modifier.fillMaxWidth()
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
              Icon(
                imageVector = cat.icon,
                contentDescription = null,
                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
              )
              Text(
                text = cat.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
              )
            }
          }
        }

        Spacer(Modifier.weight(1f))

        if (isPreviewMode) {
          TvActionButton(onClick = onExitPreviewMode, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("Về giao diện Điện thoại", fontSize = 13.sp)
          }
        }
      }

      // ================= RIGHT DETAIL PANE =================
      LazyColumn(
        modifier = Modifier
          .weight(1f)
          .fillMaxHeight(),
        contentPadding = PaddingValues(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
      ) {
        when (selectedCategory) {
          TvSettingsCategory.AUDIO -> {
            item {
              TvSettingsCard(
                icon = Icons.Rounded.Equalizer,
                title = "Âm thanh Thích ứng theo Ngõ ra (Hi-Fi 64-bit DSP)",
                subtitle = "Ngõ ra thật: ${eqState.activeDevice.displayName} (${eqState.activeDevice.capabilities.formatSummary()}) • ${eqState.engineLabel}"
              ) {
                Surface(
                  shape = RoundedCornerShape(12.dp),
                  color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                ) {
                  Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                      text = "Audio Signal Path thực tế:",
                      style = MaterialTheme.typography.labelMedium,
                      color = MaterialTheme.colorScheme.primary,
                      fontWeight = FontWeight.Bold
                    )
                    Text(
                      text = eqState.signalPath.compactLine(),
                      style = MaterialTheme.typography.bodyMedium,
                      fontWeight = FontWeight.SemiBold
                    )
                    if (!eqState.signalPath.advisoryNote.isNullOrBlank()) {
                      Text(
                        text = "💡 ${eqState.signalPath.advisoryNote}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                      )
                    }
                  }
                }

                Text("Chế độ xuất âm thanh (riêng cho ${eqState.activeDevice.routeType.label}):", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                FlowRow(
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                  AudioOutputMode.entries.forEach { mode ->
                    TvActionButton(
                      onClick = { onSelectOutputMode(mode) },
                      selected = eqState.outputMode == mode,
                      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                      Text(
                        text = mode.shortLabel,
                        fontSize = 13.sp,
                        fontWeight = if (eqState.outputMode == mode) FontWeight.Bold else FontWeight.Normal
                      )
                    }
                  }
                }

                Text("Bộ giải mã Audio (áp dụng khi mở lại dịch vụ / bài mới):", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                FlowRow(
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                  AudioDecoderMode.entries.forEach { dec ->
                    TvActionButton(
                      onClick = { onSelectDecoderMode(dec) },
                      selected = eqState.decoderMode == dec,
                      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                      Text(
                        text = dec.label,
                        fontSize = 13.sp,
                        fontWeight = if (eqState.decoderMode == dec) FontWeight.Bold else FontWeight.Normal
                      )
                    }
                  }
                }
              }
            }

            item {
              val audiophileBadges = buildList {
                if (eqState.audiophile.monoDownmix) add("Mono")
                else if (eqState.audiophile.crossfeedEnabled) add("BS2B ${eqState.audiophile.crossfeedLevel.label}")
                if (kotlin.math.abs(eqState.audiophile.balance) >= 0.01f) {
                  add(com.cloudpulse.music.audio.BalanceMath.formatLabel(eqState.audiophile.balance))
                }
              }
              val audiophileSuffix = if (audiophileBadges.isNotEmpty()) {
                " • DSP đồng bộ: ${audiophileBadges.joinToString(" · ")}"
              } else {
                ""
              }
              TvSettingsCard(
                icon = Icons.Rounded.Equalizer,
                title = "Tinh chỉnh EQ 10-band, Preamp / Bass / Treble",
                subtitle = (if (eqState.enabled) {
                  "Đang bật: ${eqState.activePresetName} (64-bit Biquad + Limiter)"
                } else {
                  "Đang tắt EQ (Zero-Copy Bypass / Pure Direct) • Tách riêng hoàn toàn với Điện thoại"
                }) + audiophileSuffix
              ) {
                TvToneStepRow("Preamp", eqState.preampDb, { onAdjustPreamp(eqState.preampDb - 1f) }, { onAdjustPreamp(eqState.preampDb + 1f) })
                TvToneStepRow("Bass", eqState.bassBoostDb, { onAdjustBass(eqState.bassBoostDb - 1f) }, { onAdjustBass(eqState.bassBoostDb + 1f) })
                TvToneStepRow("Treble", eqState.trebleDb, { onAdjustTreble(eqState.trebleDb - 1f) }, { onAdjustTreble(eqState.trebleDb + 1f) })

                FlowRow(
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                  TvActionButton(
                    onClick = { onToggleEqEnabled(!eqState.enabled) },
                    selected = eqState.enabled,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                  ) {
                    Text(
                      text = if (eqState.enabled) "EQ: ĐANG BẬT" else "EQ: ĐANG TẮT",
                      fontSize = 13.sp,
                      fontWeight = FontWeight.Bold
                    )
                  }
                  eqPresets.forEach { preset ->
                    val isSelected = eqState.enabled && eqState.activePresetId == preset.id
                    val isPeq = !preset.peqBandsJson.isNullOrBlank()
                    TvActionButton(
                      onClick = { onSelectEqPreset(preset) },
                      selected = isSelected,
                      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                      Text(
                        text = if (isPeq) "PEQ • ${preset.name}" else preset.name,
                        fontSize = 13.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                      )
                    }
                  }
                }

                FlowRow(
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                  AudioProHelper.CROSSFADE_OPTIONS.forEach { sec ->
                    TvActionButton(
                      onClick = { onSelectCrossfadeSeconds(sec) },
                      selected = audioProSettings.crossfadeSeconds == sec,
                      contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                      Text(if (sec == 0) "Gapless" else "Crossfade ${sec}s", fontSize = 13.sp)
                    }
                  }
                  TvActionButton(
                    onClick = { onToggleSkipSilence(!audioProSettings.skipSilenceEnabled) },
                    selected = audioProSettings.skipSilenceEnabled,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                  ) {
                    Text(
                      text = if (audioProSettings.skipSilenceEnabled) "Skip Silence: Bật" else "Skip Silence: Tắt",
                      fontSize = 13.sp
                    )
                  }
                }
              }
            }
          }

          TvSettingsCategory.GOOGLE_DRIVE -> {
            item {
              val hasDrive = connectedDriveAccounts.isNotEmpty()
              val sessionBadge = when {
                !hasDrive -> ""
                hasLongLivedDriveToken -> " • Phiên dài hạn (tự gia hạn)"
                else -> " • Phiên tạm (~1 giờ)"
              }
              TvSettingsCard(
                icon = Icons.Rounded.CloudQueue,
                title = "Google Drive trên TV (Vượt lỗi hết lượt tải & Error 400)",
                subtitle = when {
                  hasDrive -> "Đã kết nối: ${connectedDriveAccounts.joinToString { it.accountEmail ?: it.accountLabel }}$sessionBadge. Phát thẳng qua Google Drive API v3."
                  else -> "Android TV bị Google chặn đăng nhập Drive trực tiếp (Error 400). Hãy dùng Điện thoại gửi phiên Drive mã hóa E2E sang TV trong 3 giây!"
                }
              ) {
                FlowRow(
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                  verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                  TvActionButton(
                    onClick = onOpenPairingDialog,
                    primary = !hasDrive,
                    enabled = syncState.isSupabaseConfigured
                  ) {
                    Icon(
                      Icons.Rounded.QrCode2,
                      contentDescription = null,
                      tint = if (!hasDrive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                      modifier = Modifier.size(18.dp)
                    )
                    Text(
                      text = if (hasDrive) "Cập nhật phiên Drive từ Điện thoại" else "Nhận phiên Google Drive từ Điện thoại",
                      color = if (!hasDrive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                      fontWeight = FontWeight.Bold,
                      fontSize = 14.sp
                    )
                  }

                  if (isGooglePlayServicesAvailable) {
                    TvActionButton(
                      onClick = onConnectGoogleDrive,
                      enabled = !isConnectingDrive
                    ) {
                      if (isConnectingDrive) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                      } else {
                        Icon(Icons.Rounded.CloudQueue, contentDescription = null, modifier = Modifier.size(18.dp))
                      }
                      Text(
                        text = if (isConnectingDrive) "Đang kết nối..." else "Thử đăng nhập Native TV (dự phòng)",
                        fontSize = 13.sp
                      )
                    }
                  }
                }
              }
            }
          }

          TvSettingsCategory.SYNC -> {
            item {
              TvSettingsCard(
                icon = if (syncState.isSignedIn) Icons.Rounded.CloudDone else Icons.Rounded.CloudSync,
                title = "Tài khoản & Đồng bộ Điện thoại ↔ TV",
                subtitle = when {
                  !syncState.isSupabaseConfigured -> "Chưa cấu hình Supabase"
                  syncState.isSignedIn -> "Đang đăng nhập: ${syncState.userEmail ?: "Music-C User"}"
                  else -> "Liên kết nhanh bằng Mã QR / Mã 8 ký tự từ Điện thoại hoặc Web Companion."
                }
              ) {
                if (syncState.lastSyncedAtEpochMs > 0L) {
                  val formattedTime = remember(syncState.lastSyncedAtEpochMs) {
                    SimpleDateFormat("HH:mm dd/MM/yyyy", Locale.getDefault()).format(Date(syncState.lastSyncedAtEpochMs))
                  }
                  val detail = syncState.lastSyncMessage?.let { " • $it" }.orEmpty()
                  Text(
                    text = "Đồng bộ gần nhất: $formattedTime$detail",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                  )
                }
                if (!syncState.vaultStatusMessage.isNullOrBlank()) {
                  Text(
                    text = syncState.vaultStatusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
                if (!syncState.errorMessage.isNullOrBlank()) {
                  Text(
                    text = "⚠ ${syncState.errorMessage}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error
                  )
                }

                FlowRow(
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                  verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                  TvActionButton(
                    onClick = onOpenPairingDialog,
                    primary = !syncState.isSignedIn,
                    enabled = syncState.isSupabaseConfigured
                  ) {
                    Icon(
                      Icons.Rounded.QrCode2,
                      contentDescription = null,
                      tint = if (!syncState.isSignedIn) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                      modifier = Modifier.size(18.dp)
                    )
                    Text(
                      text = if (syncState.isSignedIn) "Liên kết lại bằng Mã QR" else "Liên kết bằng Điện thoại / QR",
                      color = if (!syncState.isSignedIn) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                      fontWeight = FontWeight.Bold,
                      fontSize = 14.sp
                    )
                  }

                  if (syncState.isSignedIn) {
                    TvActionButton(
                      onClick = onSyncNow,
                      primary = true,
                      enabled = !syncState.isSyncing && !syncState.isAuthBusy
                    ) {
                      if (syncState.isSyncing) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                      } else {
                        Icon(Icons.Rounded.CloudSync, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                      }
                      Text(
                        text = if (syncState.isSyncing) "Đang đồng bộ..." else "Đồng bộ ngay",
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                      )
                    }

                    TvActionButton(
                      onClick = onReconcileLibrary,
                      enabled = !syncState.isSyncing && !isRescanning && !syncState.isAuthBusy
                    ) {
                      Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                      Text("Đồng bộ & Dọn sạch (Reconcile)", fontSize = 14.sp)
                    }

                    TvActionButton(
                      onClick = onRescanAllSources,
                      enabled = !isRescanning && !syncState.isSyncing
                    ) {
                      if (isRescanning) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                      } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                      }
                      Text(if (isRescanning) "Đang quét nguồn..." else "Quét lại nguồn Cloud", fontSize = 14.sp)
                    }

                    TvActionButton(
                      onClick = onSignOut,
                      enabled = !syncState.isSyncing && !syncState.isAuthBusy
                    ) {
                      Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                      Text("Đăng xuất", color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
                    }
                  } else {
                    TvActionButton(
                      onClick = onOpenEmailLoginDialog,
                      enabled = syncState.isSupabaseConfigured && !syncState.isAuthBusy
                    ) {
                      Icon(Icons.Rounded.AccountCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                      Text("Đăng nhập bằng Email", fontSize = 14.sp)
                    }
                  }
                }
              }
            }

            item {
              TvSettingsCard(
                icon = Icons.Rounded.CloudSync,
                title = "Chế độ TV: Chỉ nhận từ Cloud (Pull-Only)",
                subtitle = "Mặc định BẬT trên Android TV: chỉ kéo Nguồn Cloud, Bài hát, Lời bài hát & API Keys mới nhất từ Web Studio / Điện thoại về TV — không đẩy ngược dữ liệu cũ từ TV lên Cloud."
              ) {
                TvActionButton(
                  onClick = { onToggleTvPullOnlySync(!syncState.tvPullOnlySync) },
                  selected = syncState.tvPullOnlySync
                ) {
                  Icon(Icons.Rounded.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                  Text(
                    text = if (syncState.tvPullOnlySync) {
                      "🔒 TV chỉ nhận từ Cloud: ĐANG BẬT (Khuyên dùng)"
                    } else {
                      "TV đồng bộ 2 chiều (Đẩy + Kéo): ĐANG MỞ"
                    },
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                  )
                }
              }
            }
          }

          TvSettingsCategory.APPEARANCE -> {
            item {
              TvSettingsCard(
                icon = Icons.Rounded.Lyrics,
                title = "Đồng bộ Lời bài hát (.lrc) & Timing Offset",
                subtitle = "Tự động đồng bộ lời bài hát đã chọn/chỉnh từ Điện thoại sang TV theo mã file gốc — không cần tìm lại và giữ nguyên độ chính xác."
              ) {
                TvActionButton(
                  onClick = { onToggleSyncLyrics(!syncState.syncLyricsEnabled) },
                  selected = syncState.syncLyricsEnabled
                ) {
                  Icon(Icons.Rounded.Lyrics, contentDescription = null, modifier = Modifier.size(18.dp))
                  Text(
                    text = if (syncState.syncLyricsEnabled) "Đồng bộ Lời bài hát: ĐANG BẬT" else "Đồng bộ Lời bài hát: ĐANG TẮT",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                  )
                }
              }
            }

            item {
              TvSettingsCard(
                icon = Icons.Rounded.Lyrics,
                title = "AI tự rà lấy Lyric trên TV",
                subtitle = "Khi bài hát chưa có lời trên LRCLIB (hoặc tên file chưa chuẩn), TV tự động dùng AI / Sóng âm từ Kho khóa E2E để nhận diện và tải lời."
              ) {
                TvActionButton(
                  onClick = { onToggleAutoAiLyricsOnTv(!autoAiLyricsOnTv) },
                  selected = autoAiLyricsOnTv
                ) {
                  Text(
                    text = if (autoAiLyricsOnTv) "AI tự rà Lyric: ĐANG BẬT" else "AI tự rà Lyric: ĐANG TẮT",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                  )
                }
              }
            }

            item {
              TvSettingsCard(
                icon = Icons.Rounded.Palette,
                title = "Giao diện TV",
                subtitle = "Chọn nền tối dịu mắt hoặc đen thuần AMOLED cho TV OLED / MiniLED"
              ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                  listOf(
                    ThemeMode.DARK to "Tối (Dark)",
                    ThemeMode.AMOLED to "AMOLED Đen thuần"
                  ).forEach { (mode, label) ->
                    TvActionButton(
                      onClick = { onSelectThemeMode(mode) },
                      selected = themeMode == mode
                    ) {
                      Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                  }
                }
              }
            }
          }

          TvSettingsCategory.UPDATE -> {
            item {
              TvSettingsCard(
                icon = Icons.Rounded.SystemUpdate,
                title = "Cập nhật ứng dụng (OTA GitHub Releases)",
                subtitle = "Phiên bản hiện tại: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}) • Universal APK (Điện thoại + Android TV)"
              ) {
                Row(
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  when (updateState) {
                    is AppUpdateState.UpdateAvailable -> {
                      TvActionButton(
                        onClick = { onStartUpdateDownload(updateState.release) },
                        primary = true
                      ) {
                        Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                        Text(
                          text = "Cài bản mới v${updateState.release.versionName}",
                          color = MaterialTheme.colorScheme.onPrimary,
                          fontWeight = FontWeight.Bold,
                          fontSize = 14.sp
                        )
                      }
                    }

                    is AppUpdateState.Downloading -> {
                      CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                      Text("Đang tải v${updateState.release.versionName} (${updateState.progressPercent}%)...", fontSize = 14.sp)
                    }

                    else -> {
                      TvActionButton(
                        onClick = onCheckForUpdates,
                        enabled = updateState !is AppUpdateState.Checking
                      ) {
                        if (updateState is AppUpdateState.Checking) {
                          CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                          Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Text(
                          text = if (updateState is AppUpdateState.Checking) "Đang kiểm tra..." else "Kiểm tra cập nhật OTA",
                          fontSize = 14.sp
                        )
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun TvSettingsCard(
  icon: ImageVector,
  title: String,
  subtitle: String,
  content: @Composable () -> Unit
) {
  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(18.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.34f)
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(24.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
          )
          Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }
      content()
    }
  }
}
