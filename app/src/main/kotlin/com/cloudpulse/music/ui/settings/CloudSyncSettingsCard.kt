package com.cloudpulse.music.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.cloudpulse.music.BuildConfig
import com.cloudpulse.music.audio.AudioProHelper
import com.cloudpulse.music.audio.AudioProSettings
import com.cloudpulse.music.domain.model.ThemeMode
import com.cloudpulse.music.sync.CloudSyncUiState
import com.cloudpulse.music.sync.TvPairingCrypto
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CloudSyncCard(
  syncState: CloudSyncUiState,
  onOpenAuthDialog: () -> Unit,
  onSyncNow: () -> Unit,
  onReconcileLibrary: () -> Unit = {},
  onSignOut: () -> Unit,
  onToggleSyncTracksMetadata: (Boolean) -> Unit,
  onToggleSyncLyrics: (Boolean) -> Unit = {},
  onOpenSyncPassphraseDialog: () -> Unit,
  onOpenLinkTvDialog: () -> Unit = {}
) {
  val context = LocalContext.current
  val webCompanionUrl = remember { resolveWebCompanionUrl() }

  Card(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = if (syncState.isSignedIn) Icons.Rounded.CloudDone else Icons.Rounded.Sync,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Đồng bộ Nguồn, Cài đặt & Khóa API",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
          )
          Text(
            text = when {
              !syncState.isSupabaseConfigured -> "Chưa cấu hình SUPABASE_URL trong local.properties"
              syncState.isSignedIn -> "Đã đăng nhập: ${syncState.userEmail ?: "Music-C User"}"
              else -> "Đăng nhập để đồng bộ nhanh Nguồn Cloud, Cài đặt & API Keys giữa máy tính bàn và điện thoại"
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (syncState.isSignedIn) {
              MaterialTheme.colorScheme.primary
            } else {
              MaterialTheme.colorScheme.onSurfaceVariant
            }
          )
        }
      }

      if (syncState.lastSyncedAtEpochMs > 0L) {
        val timeText = remember(syncState.lastSyncedAtEpochMs) {
          SimpleDateFormat("HH:mm dd/MM/yyyy", Locale.getDefault()).format(Date(syncState.lastSyncedAtEpochMs))
        }
        val summarySuffix = syncState.lastSyncMessage?.let { " • $it" }.orEmpty()
        Text(
          text = "Đồng bộ gần nhất: $timeText$summarySuffix",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }

      if (!syncState.vaultStatusMessage.isNullOrBlank()) {
        Text(
          text = syncState.vaultStatusMessage,
          style = MaterialTheme.typography.bodySmall,
          color = if (syncState.vaultStatusMessage.contains("Sai", ignoreCase = true)) {
            MaterialTheme.colorScheme.error
          } else {
            MaterialTheme.colorScheme.primary
          }
        )
      }

      if (!syncState.errorMessage.isNullOrBlank()) {
        Text(
          text = "⚠ ${syncState.errorMessage}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error
        )
      }

      if (!syncState.isSignedIn) {
        Button(
          onClick = onOpenAuthDialog,
          enabled = syncState.isSupabaseConfigured && !syncState.isAuthBusy,
          modifier = Modifier.fillMaxWidth()
        ) {
          Icon(Icons.Rounded.AccountCircle, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text("Đăng nhập / Đăng ký tài khoản")
        }
      } else {
        // Lightweight Sync mode toggle
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Đồng bộ cả danh sách từng bài & Playlist",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Medium
            )
            Text(
              text = if (syncState.syncTracksMetadata) {
                "Đang đồng bộ đầy đủ (Nguồn + Cài đặt + Chi tiết từng bài & Playlist)."
              } else {
                "Chế độ Nhẹ (Khuyên dùng): Chỉ đồng bộ Nguồn link, Cài đặt, EQ & API Keys — siêu nhanh, không tốn dung lượng."
              },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
          Switch(
            checked = syncState.syncTracksMetadata,
            onCheckedChange = onToggleSyncTracksMetadata
          )
        }

        // Cross-device Lyrics (.lrc + timing offset) Sync toggle
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Đồng bộ lời bài hát (.lrc) sang TV",
              style = MaterialTheme.typography.bodyMedium,
              fontWeight = FontWeight.Medium
            )
            Text(
              text = "Lời bài hát & nhịp lệch đã tìm/chỉnh trên Điện thoại sẽ tự chuyển sang TV theo mã file gốc — không cần tìm lại.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
          Switch(
            checked = syncState.syncLyricsEnabled,
            onCheckedChange = onToggleSyncLyrics
          )
        }

        // E2E Encrypted API Keys Sync button
        FilledTonalButton(
          onClick = onOpenSyncPassphraseDialog,
          enabled = !syncState.isSyncing,
          modifier = Modifier.fillMaxWidth()
        ) {
          Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text(
            when {
              syncState.hasSyncPassphrase -> "Khóa mã hóa E2E API Keys (Đang bật • Đổi/Tắt)"
              syncState.hasRemoteEncryptedVault -> "Nhập Mật khẩu E2E để tải API Keys từ PC"
              else -> "Bật đồng bộ API Keys & Fshare VIP (Mã hóa E2E)"
            }
          )
        }

        // Link Android TV button (E2E pairing code)
        FilledTonalButton(
          onClick = onOpenLinkTvDialog,
          enabled = !syncState.isAuthBusy,
          modifier = Modifier.fillMaxWidth()
        ) {
          Icon(Icons.Rounded.Tv, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text("Liên kết Android TV (Nhập mã ghép đôi)")
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Button(
            onClick = onSyncNow,
            enabled = !syncState.isSyncing && !syncState.isAuthBusy,
            modifier = Modifier.weight(1f)
          ) {
            if (syncState.isSyncing) {
              CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary
              )
              Spacer(Modifier.width(8.dp))
              Text("Đang đồng bộ...")
            } else {
              Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text("Đồng bộ ngay")
            }
          }
          OutlinedButton(
            onClick = onSignOut,
            enabled = !syncState.isSyncing && !syncState.isAuthBusy
          ) {
            Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("Đăng xuất")
          }
        }

        // Reconcile & clean orphaned library tracks/sources button
        OutlinedButton(
          onClick = onReconcileLibrary,
          enabled = !syncState.isSyncing && !syncState.isAuthBusy,
          modifier = Modifier.fillMaxWidth()
        ) {
          Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text("Đồng bộ & Dọn sạch thư viện (Reconcile)")
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        OutlinedButton(
          onClick = { openCompanionUrl(context, webCompanionUrl) },
          modifier = Modifier.weight(1f)
        ) {
          Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text("Mở Web Companion (PC / Trình duyệt)", maxLines = 1)
        }
        IconButton(
          onClick = {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("Music-C Web Companion", webCompanionUrl))
            Toast.makeText(context, "Đã sao chép link Web Companion", Toast.LENGTH_SHORT).show()
          }
        ) {
          Icon(
            imageVector = Icons.Rounded.ContentCopy,
            contentDescription = "Sao chép link Web Companion",
            modifier = Modifier.size(20.dp)
          )
        }
      }

      Text(
        text = "An toàn & Siêu nhẹ: Không bao giờ tải file nhạc hay Google OAuth token lên đám mây. API Keys (Gemini, Groq, AudD, ACRCloud, Fshare VIP) chỉ đồng bộ khi bạn đặt Mật khẩu E2E (AES-256-GCM).",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
    }
  }
}

private fun resolveWebCompanionUrl(): String {
  val repo = BuildConfig.GITHUB_RELEASES_REPO.trim()
  val parts = repo.split("/")
  return if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
    "https://${parts[0].lowercase()}.github.io/${parts[1]}/studio.html"
  } else {
    TvPairingCrypto.DEFAULT_COMPANION_BASE_URL
  }
}

private fun openCompanionUrl(context: Context, url: String) {
  runCatching {
    CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, Uri.parse(url))
  }.onFailure {
    runCatching {
      context.startActivity(
        Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      )
    }
  }
}

@Composable
fun LinkTvPairingDialog(
  hasSyncPassphrase: Boolean,
  hasGoogleDriveSession: Boolean,
  hasLongLivedDriveToken: Boolean,
  canLaunchBrowserDriveOAuth: Boolean,
  isBusy: Boolean,
  errorMessage: String?,
  onLaunchLongLivedDriveLogin: () -> Unit,
  onApprovePairing: (code: String, includePassphrase: Boolean, includeDriveSession: Boolean) -> Unit,
  onDismiss: () -> Unit
) {
  var codeInput by rememberSaveable { mutableStateOf("") }
  var includePassphrase by rememberSaveable { mutableStateOf(hasSyncPassphrase) }
  var includeDriveSession by rememberSaveable { mutableStateOf(hasGoogleDriveSession) }
  LaunchedEffect(hasGoogleDriveSession) {
    if (hasGoogleDriveSession) includeDriveSession = true
  }
  val parsedCode = remember(codeInput) { TvPairingCrypto.parseDeepLinkPairingCode(codeInput) }
  val isCodeValid = parsedCode != null

  AlertDialog(
    onDismissRequest = { if (!isBusy) onDismiss() },
    title = { Text("Liên kết & Cấp Google Drive cho TV") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "Mở Music-C trên Android TV → Cài đặt → Kết nối / Liên kết qua Điện thoại, rồi nhập mã 12 ký tự (dạng XXXX-YYYY-ZZZZ) đang hiện trên TV (vẫn hỗ trợ mã 8 ký tự XXXX-YYYY cũ):",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
          value = codeInput,
          onValueChange = { codeInput = it.uppercase() },
          label = { Text("Mã ghép đôi trên TV (VD: H7K2-M9P4-Q3W8)") },
          placeholder = { Text("XXXX-YYYY-ZZZZ hoặc XXXX-YYYY") },
          supportingText = if (codeInput.isNotBlank()) {
            {
              if (parsedCode != null) {
                val isV2 = TvPairingCrypto.normalizeCode(parsedCode).length == TvPairingCrypto.FULL_CODE_LENGTH_V2
                Text(
                  text = if (isV2) "Mã v2 hợp lệ: $parsedCode" else "Mã v1 tương thích ngược: $parsedCode",
                  color = MaterialTheme.colorScheme.primary
                )
              } else {
                Text("Nhập đủ 12 ký tự (XXXX-YYYY-ZZZZ) hoặc 8 ký tự (XXXX-YYYY)")
              }
            }
          } else {
            null
          },
          singleLine = true,
          enabled = !isBusy,
          modifier = Modifier.fillMaxWidth()
        )
        if (hasGoogleDriveSession) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Checkbox(
              checked = includeDriveSession,
              onCheckedChange = { includeDriveSession = it },
              enabled = !isBusy
            )
            Text(
              text = if (hasLongLivedDriveToken) {
                "Gửi kèm phiên Google Drive dài hạn sang TV (mã hóa E2E — vượt lỗi hết lượt tải & Access blocked trên TV)"
              } else {
                "Gửi kèm phiên Google Drive sang TV (vượt lỗi hết lượt tải ngay lập tức; phiên Native hiệu lực ~1 giờ)"
              },
              style = MaterialTheme.typography.bodySmall,
              modifier = Modifier.weight(1f)
            )
          }
        }
        if (!hasLongLivedDriveToken && canLaunchBrowserDriveOAuth) {
          OutlinedButton(
            onClick = onLaunchLongLivedDriveLogin,
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth()
          ) {
            Text(
              if (hasGoogleDriveSession) "Nâng cấp phiên Google Drive dài hạn cho TV (Chrome)"
              else "Đăng nhập Google Drive (Chrome) để gửi sang TV"
            )
          }
        }
        if (hasSyncPassphrase) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Checkbox(
              checked = includePassphrase,
              onCheckedChange = { includePassphrase = it },
              enabled = !isBusy
            )
            Text(
              text = "Gửi kèm mật khẩu E2E API Keys sang TV (AES-256-GCM)",
              style = MaterialTheme.typography.bodySmall,
              modifier = Modifier.weight(1f)
            )
          }
        }
        if (!errorMessage.isNullOrBlank()) {
          Text(
            text = "⚠ $errorMessage",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onApprovePairing(
            codeInput,
            includePassphrase && hasSyncPassphrase,
            includeDriveSession && hasGoogleDriveSession
          )
        },
        enabled = isCodeValid && !isBusy
      ) {
        if (isBusy) {
          CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.onPrimary
          )
          Spacer(Modifier.width(6.dp))
          Text("Đang liên kết...")
        } else {
          Text("Xác nhận gửi sang TV")
        }
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, enabled = !isBusy) { Text("Đóng") }
    }
  )
}

@Composable
fun SyncPassphraseDialog(
  hasExistingPassphrase: Boolean,
  onSaveAndSync: (String) -> Unit,
  onClearPassphrase: () -> Unit,
  onDismiss: () -> Unit
) {
  var passphrase by rememberSaveable { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Mật khẩu đồng bộ khóa (E2E)") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "Dùng cùng 1 mật khẩu này trên Điện thoại và trang Web Companion máy tính để mã hóa đầu cuối (PBKDF2 + AES-256-GCM) toàn bộ AI API Keys, AudD/ACRCloud và Fshare VIP. Máy chủ Supabase chỉ lưu bản mã hóa.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
          value = passphrase,
          onValueChange = { passphrase = it },
          label = { Text("Mật khẩu đồng bộ (tối thiểu 4 ký tự)") },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          modifier = Modifier.fillMaxWidth()
        )
        if (hasExistingPassphrase) {
          TextButton(onClick = {
            onClearPassphrase()
            onDismiss()
          }) {
            Text("Tắt đồng bộ API Keys trên máy này", color = MaterialTheme.colorScheme.error)
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSaveAndSync(passphrase.trim())
          onDismiss()
        },
        enabled = passphrase.trim().length >= 4
      ) {
        Text("Lưu & Đồng bộ ngay")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Đóng") }
    }
  )
}

@Composable
fun CloudAuthDialog(
  isBusy: Boolean,
  onSignIn: (email: String, password: String) -> Unit,
  onSignUp: (email: String, password: String) -> Unit,
  onDismiss: () -> Unit
) {
  var isSignUpMode by rememberSaveable { mutableStateOf(false) }
  var email by rememberSaveable { mutableStateOf("") }
  var password by rememberSaveable { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = { if (!isBusy) onDismiss() },
    title = {
      Text(if (isSignUpMode) "Tạo tài khoản Music-C" else "Đăng nhập đồng bộ đám mây")
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
          text = "Đồng bộ 2 chiều thư viện Cloud, Playlist, Yêu thích và EQ Preset qua Supabase.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
          value = email,
          onValueChange = { email = it },
          label = { Text("Email") },
          singleLine = true,
          enabled = !isBusy,
          modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
          value = password,
          onValueChange = { password = it },
          label = { Text("Mật khẩu (tối thiểu 6 ký tự)") },
          singleLine = true,
          visualTransformation = PasswordVisualTransformation(),
          enabled = !isBusy,
          modifier = Modifier.fillMaxWidth()
        )
        TextButton(
          onClick = { isSignUpMode = !isSignUpMode },
          enabled = !isBusy
        ) {
          Text(
            if (isSignUpMode) "Đã có tài khoản? Chuyển sang Đăng nhập"
            else "Chưa có tài khoản? Đăng ký mới"
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          if (isSignUpMode) onSignUp(email, password) else onSignIn(email, password)
        },
        enabled = email.contains("@") && password.length >= 6 && !isBusy
      ) {
        if (isBusy) {
          CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.onPrimary
          )
          Spacer(Modifier.width(6.dp))
          Text("Đang xử lý...")
        } else {
          Text(if (isSignUpMode) "Đăng ký" else "Đăng nhập")
        }
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss, enabled = !isBusy) { Text("Hủy") }
    }
  )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeSettingsCard(
  themeMode: ThemeMode,
  dynamicColor: Boolean,
  onSelectThemeMode: (ThemeMode) -> Unit,
  onToggleDynamicColor: (Boolean) -> Unit,
  onOpenTvPreview: (() -> Unit)? = null
) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = Icons.Rounded.Palette,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Giao diện & Màu sắc",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
          )
          Text(
            text = "Chế độ hiện tại: ${themeMode.label}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        ThemeMode.entries.forEach { mode ->
          FilterChip(
            selected = themeMode == mode,
            onClick = { onSelectThemeMode(mode) },
            label = { Text(mode.label) }
          )
        }
      }

      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = "Màu động Material You",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Medium
            )
            Text(
              text = "Tự hòa màu theo hình nền Android 12+ (trừ chế độ AMOLED).",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
          Switch(
            checked = dynamicColor,
            onCheckedChange = onToggleDynamicColor
          )
        }
      }

      if (onOpenTvPreview != null) {
        OutlinedButton(
          onClick = onOpenTvPreview,
          modifier = Modifier.fillMaxWidth()
        ) {
          Icon(Icons.Rounded.Tv, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text("Xem thử giao diện Android TV (16:9)")
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioProSettingsCard(
  settings: AudioProSettings,
  onToggleSkipSilence: (Boolean) -> Unit,
  onSelectCrossfadeSeconds: (Int) -> Unit
) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = Icons.Rounded.GraphicEq,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Âm thanh Pro (Skip Silence & Crossfade)",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
          )
          Text(
            text = "Chuyển bài: ${AudioProHelper.formatCrossfadeLabel(settings.crossfadeSeconds)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Bỏ qua khoảng lặng (Skip Silence)",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium
          )
          Text(
            text = "Tự rút gọn đoạn im lặng thừa, rất hữu ích cho podcast, sách nói và bản thu live.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
        Switch(
          checked = settings.skipSilenceEnabled,
          onCheckedChange = onToggleSkipSilence
        )
      }

      Text(
        text = "Chuyển bài êm (Crossfade / Gapless):",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        AudioProHelper.CROSSFADE_OPTIONS.forEach { seconds ->
          FilterChip(
            selected = settings.crossfadeSeconds == seconds,
            onClick = { onSelectCrossfadeSeconds(seconds) },
            label = { Text(if (seconds == 0) "Gapless (0s)" else "${seconds}s") }
          )
        }
      }
    }
  }
}

@Composable
fun BackupRestoreCard(
  isBusy: Boolean,
  onExportBackup: () -> Unit,
  onImportBackup: () -> Unit
) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = Icons.Rounded.SaveAlt,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Sao lưu & Khôi phục ngoại tuyến (JSON)",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
          )
          Text(
            text = "Xuất hoặc nhập Nguồn Cloud, Bài hát, Playlist, Lời bài hát & Preset EQ mà không cần tài khoản.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }

      Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(
          onClick = onExportBackup,
          enabled = !isBusy,
          modifier = Modifier.weight(1f)
        ) {
          Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Xuất JSON")
        }
        OutlinedButton(
          onClick = onImportBackup,
          enabled = !isBusy,
          modifier = Modifier.weight(1f)
        ) {
          Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Nhập JSON")
        }
      }

      Text(
        text = "An toàn: File JSON chỉ lưu danh mục nhạc & tùy chỉnh, tuyệt đối không chứa OAuth token hay Gemini API Key.",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
    }
  }
}
