package com.cloudpulse.music.ui.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Equalizer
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloudpulse.music.BuildConfig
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
  onRescanAllSources: () -> Unit,
  onSignOut: () -> Unit,
  onToggleEqEnabled: (Boolean) -> Unit,
  onSelectEqPreset: (EqPresetEntity) -> Unit,
  onToggleSkipSilence: (Boolean) -> Unit,
  onSelectCrossfadeSeconds: (Int) -> Unit,
  onSelectThemeMode: (ThemeMode) -> Unit,
  onCheckForUpdates: () -> Unit,
  onStartUpdateDownload: (AppReleaseInfo) -> Unit,
  onExitPreviewMode: () -> Unit,
  modifier: Modifier = Modifier
) {
  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(start = 18.dp, end = 24.dp, top = 14.dp, bottom = 20.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp)
  ) {
    item {
      Text(
        text = "Đồng bộ & Cài đặt TV",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold
      )
    }

    // 1. Account & Sync Card
    item {
      TvSettingsCard(
        icon = if (syncState.isSignedIn) Icons.Rounded.CloudDone else Icons.Rounded.CloudSync,
        title = "Tài khoản & Đồng bộ Điện thoại ↔ TV",
        subtitle = when {
          !syncState.isSupabaseConfigured -> "Chưa cấu hình Supabase"
          syncState.isSignedIn -> "Đang đăng nhập: ${syncState.userEmail ?: "Music-C User"}"
          else -> "Liên kết nhanh bằng Mã QR / Mã 8 ký tự từ Điện thoại hoặc Web Companion — không cần gõ mật khẩu bằng Remote."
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
                CircularProgressIndicator(
                  modifier = Modifier.size(16.dp),
                  strokeWidth = 2.dp,
                  color = MaterialTheme.colorScheme.onPrimary
                )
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
              onClick = onRescanAllSources,
              enabled = !isRescanning && !syncState.isSyncing
            ) {
              if (isRescanning) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
              } else {
                Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
              }
              Text(
                text = if (isRescanning) "Đang quét nguồn..." else "Quét lại nguồn Cloud",
                fontSize = 14.sp
              )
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
              Text("Đăng nhập bằng Email (dự phòng)", fontSize = 14.sp)
            }
          }
        }
      }
    }

    // 2. Google Drive Connection Card (E2E transfer from Phone bypasses Android TV Google WebView Error 400!)
    item {
      val hasDrive = connectedDriveAccounts.isNotEmpty()
      val sessionBadge = when {
        !hasDrive -> ""
        hasLongLivedDriveToken -> " • Phiên dài hạn (tự gia hạn)"
        else -> " • Phiên tạm (~1 giờ)"
      }
      TvSettingsCard(
        icon = Icons.Rounded.CloudQueue,
        title = "Google Drive trên TV (Vượt lỗi hết lượt tải & Access blocked)",
        subtitle = when {
          hasDrive -> "Đã kết nối: ${connectedDriveAccounts.joinToString { it.accountEmail ?: it.accountLabel }}$sessionBadge. Phát thẳng qua Google Drive API v3 không giới hạn lượt tải."
          else -> "Android TV bị Google chặn đăng nhập Drive trực tiếp (Error 400). Hãy bấm nút bên dưới để nhận phiên Google Drive mã hóa E2E trực tiếp từ Điện thoại trong 3 giây!"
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
              text = if (hasDrive) "Cập nhật phiên Google Drive từ Điện thoại" else "Kết nối Google Drive qua Điện thoại (Khuyên dùng)",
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
                text = if (isConnectingDrive) "Đang thử kết nối..." else "Thử đăng nhập trực tiếp trên TV",
                fontSize = 13.sp
              )
            }
          }
        }
      }
    }

    // 3. Living Room Audio (Pure Direct Hi-Res Float PCM + 10-band EQ + Audio Pro)
    item {
      TvSettingsCard(
        icon = Icons.Rounded.Equalizer,
        title = "Âm thanh Phòng khách (Hi-Res Pure Direct & 10-band EQ)",
        subtitle = "Đầu ra: ${eqState.activeDevice.displayName} • ${eqState.engineLabel}\n" +
          "EQ: ${if (eqState.enabled) "BẬT (${eqState.activePresetName})" else "TẮT (Thuần Hi-Res 32-bit Float PCM)"} • " +
          "Chuyển bài: ${AudioProHelper.formatCrossfadeLabel(audioProSettings.crossfadeSeconds)}"
      ) {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          TvActionButton(
            onClick = { onToggleEqEnabled(!eqState.enabled) },
            selected = eqState.enabled,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
          ) {
            Text(
              text = if (eqState.enabled) "EQ: ĐANG BẬT" else "EQ: ĐANG TẮT",
              fontWeight = FontWeight.Bold,
              fontSize = 13.sp
            )
          }
          eqPresets.forEach { preset ->
            val selected = eqState.enabled && eqState.activePresetId == preset.id
            TvActionButton(
              onClick = { onSelectEqPreset(preset) },
              selected = selected,
              contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
              Text(
                text = preset.name,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 13.sp
              )
            }
          }
        }

        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.padding(top = 4.dp)
        ) {
          AudioProHelper.CROSSFADE_OPTIONS.forEach { sec ->
            TvActionButton(
              onClick = { onSelectCrossfadeSeconds(sec) },
              selected = audioProSettings.crossfadeSeconds == sec,
              contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp)
            ) {
              Text(if (sec == 0) "Gapless" else "Crossfade ${sec}s", fontSize = 13.sp)
            }
          }
          Spacer(Modifier.width(4.dp))
          TvActionButton(
            onClick = { onToggleSkipSilence(!audioProSettings.skipSilenceEnabled) },
            selected = audioProSettings.skipSilenceEnabled,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp)
          ) {
            Text(
              text = if (audioProSettings.skipSilenceEnabled) "✓ Skip Silence" else "Skip Silence: Tắt",
              fontSize = 13.sp
            )
          }
        }
      }
    }

    // 4. TV Theme Mode Card
    item {
      TvSettingsCard(
        icon = Icons.Rounded.Palette,
        title = "Giao diện TV",
        subtitle = "Chọn nền tối dịu mắt hoặc đen thuần AMOLED cho TV OLED / MiniLED"
      ) {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(10.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          TvActionButton(
            onClick = { onSelectThemeMode(ThemeMode.DARK) },
            selected = themeMode == ThemeMode.DARK || themeMode == ThemeMode.SYSTEM
          ) {
            Text("Tối (Dark)", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
          }
          TvActionButton(
            onClick = { onSelectThemeMode(ThemeMode.AMOLED) },
            selected = themeMode == ThemeMode.AMOLED
          ) {
            Text("AMOLED Đen thuần", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
          }
          if (isPreviewMode) {
            TvActionButton(onClick = onExitPreviewMode) {
              Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, modifier = Modifier.size(18.dp))
              Text("Quay lại giao diện Điện thoại", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            }
          }
        }
      }
    }

    // 5. OTA Self-Update Card
    item {
      val isChecking = updateState is AppUpdateState.Checking
      TvSettingsCard(
        icon = Icons.Rounded.SystemUpdate,
        title = "Cập nhật ứng dụng (OTA GitHub Releases)",
        subtitle = "Phiên bản hiện tại: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}) • Universal APK (Điện thoại + Android TV)"
      ) {
        when (updateState) {
          is AppUpdateState.UpToDate -> {
            Text(
              text = "✓ Bạn đang dùng phiên bản mới nhất (v${updateState.currentVersionName}).",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.primary
            )
          }
          is AppUpdateState.UpdateAvailable -> {
            Text(
              text = "Có bản cập nhật mới v${updateState.release.versionName} (Build ${updateState.release.versionCode})!",
              style = MaterialTheme.typography.bodyLarge,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.primary
            )
          }
          is AppUpdateState.Downloading -> {
            Text(
              text = "Đang tải v${updateState.release.versionName}: ${updateState.progressPercent}%...",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.primary
            )
          }
          is AppUpdateState.Error -> {
            Text(
              text = "⚠ ${updateState.message}",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.error
            )
          }
          else -> Unit
        }

        if (updateState is AppUpdateState.UpdateAvailable) {
          TvActionButton(
            onClick = { onStartUpdateDownload(updateState.release) },
            primary = true
          ) {
            Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
            Text(
              text = "Tải & Cài đặt ngay v${updateState.release.versionName}",
              color = MaterialTheme.colorScheme.onPrimary,
              fontWeight = FontWeight.Bold,
              fontSize = 14.sp
            )
          }
        } else {
          TvActionButton(
            onClick = onCheckForUpdates,
            enabled = !isChecking
          ) {
            if (isChecking) {
              CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
              Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Text(
              text = if (isChecking) "Đang kiểm tra bản mới..." else "Kiểm tra cập nhật OTA",
              fontWeight = FontWeight.SemiBold,
              fontSize = 14.sp
            )
          }
        }
      }
    }
  }
}

@Composable
private fun TvSettingsCard(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  title: String,
  subtitle: String,
  content: @Composable () -> Unit
) {
  Surface(
    shape = RoundedCornerShape(18.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.40f),
    modifier = Modifier.fillMaxWidth()
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(18.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp)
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
