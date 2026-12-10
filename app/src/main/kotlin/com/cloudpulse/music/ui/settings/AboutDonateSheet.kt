package com.cloudpulse.music.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.ImageView
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.cloudpulse.music.BuildConfig
import com.cloudpulse.music.R

private val OPEN_SOURCE_CREDITS = listOf(
  "Kotlin",
  "Jetpack Compose",
  "AndroidX Media3",
  "Room",
  "Supabase",
  "OkHttp",
  "Coil",
  "LRCLIB"
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AboutDonateSheet(
  onShowMessage: (String) -> Unit,
  onDismiss: () -> Unit
) {
  val context = LocalContext.current
  val authorName = BuildConfig.APP_AUTHOR.trim().ifBlank { "Mr Cuong & CloudPulse Team" }
  val githubUrl = BuildConfig.APP_GITHUB_URL.trim()
  val donateUrl = BuildConfig.DONATE_URL.trim()
  val momoUrl = BuildConfig.DONATE_MOMO_URL.trim()
  val bankInfo = BuildConfig.DONATE_BANK_INFO.trim()
  val qrImageUrl = BuildConfig.DONATE_QR_IMAGE_URL.trim()

  val hasAnyDonateOption = true // Embedded VietQR code is always available

  ModalBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 24.dp)
        .padding(bottom = 32.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
      // 1. Brand & Version Header
      Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
      ) {
        AndroidView(
          factory = { ctx ->
            ImageView(ctx).apply {
              setImageResource(R.mipmap.ic_launcher_round)
              scaleType = ImageView.ScaleType.FIT_CENTER
              contentDescription = "Biểu tượng Music-C"
            }
          },
          modifier = Modifier.size(72.dp)
        )
        Spacer(Modifier.height(10.dp))
        Text(
          text = "Music-C",
          style = MaterialTheme.typography.headlineSmall,
          fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(4.dp))
        Surface(
          shape = RoundedCornerShape(999.dp),
          color = MaterialTheme.colorScheme.primaryContainer
        ) {
          Text(
            text = "v${BuildConfig.VERSION_NAME} - Build ${BuildConfig.VERSION_CODE}",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
          )
        }
      }

      HorizontalDivider()

      // 2. Credit & Open-source acknowledgements
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
          containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
              imageVector = Icons.Rounded.Code,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(8.dp))
            Text(
              text = "Giới thiệu & Tác giả",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold
            )
          }

          Text(
            text = "Phát triển bởi: $authorName",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
          )

          if (githubUrl.isNotBlank()) {
            OutlinedButton(
              onClick = { openExternalUrl(context, githubUrl, onShowMessage) },
              modifier = Modifier.fillMaxWidth()
            ) {
              Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text("Trang dự án / Liên hệ")
            }
          }

          Text(
            text = "Ghi nhận thư viện & dữ liệu mã nguồn mở:",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )

          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            OPEN_SOURCE_CREDITS.forEach { lib ->
              AssistChip(
                onClick = {},
                label = { Text(lib, style = MaterialTheme.typography.labelMedium) }
              )
            }
          }
        }
      }

      // 3. Donate / Support development
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
          containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        )
      ) {
        Column(
          modifier = Modifier.padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
              imageVector = Icons.Rounded.VolunteerActivism,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(8.dp))
            Text(
              text = "Ủng hộ phát triển (Donate)",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold
            )
          }

          Text(
            text = "Music-C hoàn toàn miễn phí và không quảng cáo. Nếu ứng dụng mang lại trải nghiệm nghe nhạc tuyệt vời cho bạn, hãy mời tác giả một ly cà phê nhé!",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )

          // Embedded VietQR / Custom QR Code card
          Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
          ) {
            Box(
              modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White)
                .padding(10.dp)
            ) {
              if (qrImageUrl.isNotBlank()) {
                AsyncImage(
                  model = qrImageUrl,
                  contentDescription = "Mã QR ủng hộ phát triển",
                  contentScale = ContentScale.Fit,
                  modifier = Modifier.size(220.dp)
                )
              } else {
                Image(
                  painter = painterResource(id = R.drawable.donate_qr),
                  contentDescription = "Mã VietQR ủng hộ NGUYEN HOANG CUONG",
                  contentScale = ContentScale.Fit,
                  modifier = Modifier.size(220.dp)
                )
              }
            }
            Spacer(Modifier.height(8.dp))
            Text(
              text = "Chủ tài khoản: NGUYEN HOANG CUONG",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                imageVector = Icons.Rounded.QrCode2,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary
              )
              Spacer(Modifier.width(4.dp))
              Text(
                text = "Quét mã VietQR (Napas 247) để ủng hộ phát triển",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }

          if (donateUrl.isNotBlank()) {
            Button(
              onClick = { openExternalUrl(context, donateUrl, onShowMessage) },
              modifier = Modifier.fillMaxWidth()
            ) {
              Icon(Icons.Rounded.Favorite, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text("Mở trang ủng hộ")
            }
          }

          if (momoUrl.isNotBlank()) {
            FilledTonalButton(
              onClick = { openExternalUrl(context, momoUrl, onShowMessage) },
              modifier = Modifier.fillMaxWidth()
            ) {
              Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text("Ủng hộ qua MoMo / VietQR")
            }
          }

          if (bankInfo.isNotBlank()) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surface
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Icon(
                  imageVector = Icons.Rounded.AccountBalance,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(10.dp))
                Text(
                  text = bankInfo,
                  style = MaterialTheme.typography.bodyMedium,
                  fontWeight = FontWeight.Medium,
                  modifier = Modifier.weight(1f)
                )
              }
            }

            OutlinedButton(
              onClick = {
                copyTextToClipboard(context, "Thông tin chuyển khoản Music-C", bankInfo)
                onShowMessage("Đã sao chép thông tin chuyển khoản. Cảm ơn sự ủng hộ của bạn!")
              },
              modifier = Modifier.fillMaxWidth()
            ) {
              Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(8.dp))
              Text("Sao chép thông tin chuyển khoản")
            }
          }

          if (!hasAnyDonateOption) {
            Surface(
              shape = RoundedCornerShape(12.dp),
              color = MaterialTheme.colorScheme.surface.copy(alpha = 0.75f)
            ) {
              Text(
                text = "Cảm ơn bạn đã tin dùng Music-C! Thông tin kênh ủng hộ (Link / QR / Chuyển khoản) sẽ được cập nhật sớm qua cấu hình bản phát hành.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(14.dp)
              )
            }
          }
        }
      }
    }
  }
}

private fun openExternalUrl(
  context: Context,
  rawUrl: String,
  onShowMessage: (String) -> Unit
) {
  val uri = runCatching { Uri.parse(rawUrl) }.getOrNull()
  if (uri == null || uri.scheme.isNullOrBlank()) {
    onShowMessage("Liên kết ủng hộ chưa hợp lệ.")
    return
  }
  runCatching {
    CustomTabsIntent.Builder()
      .setShowTitle(true)
      .build()
      .launchUrl(context, uri)
  }.onFailure {
    runCatching {
      context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure {
      onShowMessage("Không tìm thấy trình duyệt để mở liên kết.")
    }
  }
}

private fun copyTextToClipboard(context: Context, label: String, text: String) {
  val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
  clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
