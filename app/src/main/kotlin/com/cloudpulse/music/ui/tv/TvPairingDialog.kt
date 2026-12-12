package com.cloudpulse.music.ui.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.cloudpulse.music.sync.ActiveTvPairingSession
import com.cloudpulse.music.sync.TvPairingManager
import com.cloudpulse.music.sync.TvPairingPollResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Full 10-foot TV Pairing dialog showing a large 12-char v2 code (`XXXX-YYYY-ZZZZ`) + scannable QR Code.
 * Automatically polls Supabase every 2.5 seconds; upon phone/PC approval, decrypts the E2E
 * payload locally, imports the Supabase session, saves optional E2E passphrase, and notifies [onPairedSuccess].
 */
@Composable
fun TvPairingDialog(
  tvPairingManager: TvPairingManager,
  onPairedSuccess: (email: String?, importedPassphrase: Boolean, importedDrive: Boolean, driveLongLived: Boolean) -> Unit,
  onDismiss: () -> Unit
) {
  var session by remember { mutableStateOf<ActiveTvPairingSession?>(null) }
  var statusText by remember { mutableStateOf("Đang tạo mã ghép đôi an toàn...") }
  var errorText by remember { mutableStateOf<String?>(null) }
  var isCreating by remember { mutableStateOf(true) }
  var isCompleting by remember { mutableStateOf(false) }
  var remainingSeconds by remember { mutableIntStateOf(TvPairingManager.DEFAULT_TTL_SECONDS) }
  var refreshTrigger by remember { mutableIntStateOf(0) }

  LaunchedEffect(refreshTrigger) {
    isCreating = true
    errorText = null
    session = null
    statusText = "Đang tạo mã ghép đôi bảo mật E2E..."

    val created = tvPairingManager.createSession()
    isCreating = false
    if (created.isFailure) {
      errorText = created.exceptionOrNull()?.localizedMessage ?: "Không thể tạo phiên ghép đôi."
      return@LaunchedEffect
    }

    val active = created.getOrThrow()
    session = active
    statusText = "Đang chờ xác nhận từ Điện thoại hoặc Web Studio..."

    // Poll every 2.5s until approved, expired, or dialog closed
    while (isActive) {
      val leftSec = ((active.expiresAtEpochMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
      remainingSeconds = leftSec
      if (leftSec <= 0) {
        errorText = "Mã ghép đôi đã hết hạn (5 phút). Bấm \"Tạo mã mới\" để tiếp tục."
        break
      }

      delay(TvPairingManager.POLL_INTERVAL_MS)

      val pollRes = tvPairingManager.pollSession(active)
      if (pollRes.isFailure) {
        // Keep retrying quietly on transient network hiccups
        continue
      }

      when (val result = pollRes.getOrThrow()) {
        TvPairingPollResult.Pending -> Unit
        TvPairingPollResult.Expired, TvPairingPollResult.Consumed -> {
          errorText = "Phiên ghép đôi đã hết hạn. Bấm \"Tạo mã mới\" để tạo lại."
          break
        }
        is TvPairingPollResult.Approved -> {
          isCompleting = true
          statusText = "Đã nhận xác nhận! Đang giải mã E2E & đăng nhập TV..."
          val importRes = tvPairingManager.importPairedSession(result.payload)
          if (importRes.isSuccess) {
            onPairedSuccess(
              result.payload.email,
              !result.payload.syncPassphrase.isNullOrBlank(),
              result.payload.googleDriveSession != null,
              result.payload.googleDriveSession?.isLongLived == true
            )
            return@LaunchedEffect
          } else {
            isCompleting = false
            errorText = importRes.exceptionOrNull()?.localizedMessage
              ?: "Không thể hoàn tất đăng nhập trên TV. Hãy tạo mã mới và thử lại."
            break
          }
        }
      }
    }
  }

  AlertDialog(
    onDismissRequest = { if (!isCompleting) onDismiss() },
    properties = DialogProperties(usePlatformDefaultWidth = false),
    modifier = Modifier
      .fillMaxWidth(0.76f)
      .padding(24.dp),
    title = {
      Text(
        text = "Liên kết Android TV bằng Điện thoại / Mã QR",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold
      )
    },
    text = {
      when {
        isCreating || isCompleting -> {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
          ) {
            CircularProgressIndicator(modifier = Modifier.size(44.dp))
            Text(
              text = statusText,
              style = MaterialTheme.typography.titleMedium,
              textAlign = TextAlign.Center
            )
          }
        }

        errorText != null -> {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
          ) {
            Icon(
              imageVector = Icons.Rounded.ErrorOutline,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.error,
              modifier = Modifier.size(44.dp)
            )
            Text(
              text = errorText.orEmpty(),
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.error,
              textAlign = TextAlign.Center
            )
          }
        }

        session != null -> {
          val active = requireNotNull(session)
          val mins = remainingSeconds / 60
          val secs = remainingSeconds % 60
          val countdown = String.format("%d:%02d", mins, secs)

          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            // Left: Scannable QR Code
            Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              QrCodeCanvas(
                content = active.qrUrl,
                size = 210.dp
              )
              Text(
                text = "Quét QR (Web Studio — chỉ tài khoản Music-C)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
              )
            }

            // Right: Big 12-char code + 3-step instructions
            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
              Text(
                text = "Khuyên dùng: Nhập mã này trong App Music-C trên Điện thoại (Cài đặt → Liên kết TV) để gửi kèm cả phiên Google Drive + Khóa E2E!",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
              )

              Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
              ) {
                Box(
                  modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
                    .padding(vertical = 16.dp, horizontal = 12.dp),
                  contentAlignment = Alignment.Center
                ) {
                  val isV2Code = active.displayCode.length > 9
                  Text(
                    text = active.displayCode,
                    fontSize = if (isV2Code) 28.sp else 36.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = if (isV2Code) 2.sp else 4.sp,
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.primary
                  )
                }
              }

              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(
                  text = "$statusText (hết hạn sau $countdown)",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }

              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
              ) {
                Icon(
                  imageVector = Icons.Rounded.CheckCircle,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(16.dp)
                )
                Text(
                  text = "Bảo mật E2E AES-256-GCM: Phiên đăng nhập & Mật khẩu khóa được mã hóa đầu cuối chỉ TV này giải mã được.",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
            }
          }
        }
      }
    },
    confirmButton = {
      Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (!isCreating && !isCompleting) {
          TvActionButton(onClick = { refreshTrigger++ }) {
            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("Tạo mã mới", fontSize = 15.sp)
          }
          TvActionButton(onClick = onDismiss) {
            Text("Đóng", fontSize = 15.sp)
          }
        }
      }
    }
  )
}
