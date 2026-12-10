package com.cloudpulse.music.ui.settings

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cloudpulse.music.domain.lyrics.AiApiKeySummary
import com.cloudpulse.music.domain.lyrics.AiLyricsService
import com.cloudpulse.music.domain.lyrics.AiProviderType
import kotlinx.coroutines.launch

@Composable
fun AiApiConfigDialog(
  aiLyricsService: AiLyricsService,
  onConfigChanged: () -> Unit,
  onShowMessage: (String) -> Unit,
  onDismiss: () -> Unit
) {
  val scope = rememberCoroutineScope()
  var keys by remember { mutableStateOf(aiLyricsService.getKeySummaries()) }
  var selectedProvider by rememberSaveable { mutableStateOf(AiProviderType.GEMINI) }
  var keyInput by rememberSaveable { mutableStateOf("") }
  var labelInput by rememberSaveable { mutableStateOf("") }
  var modelInput by rememberSaveable { mutableStateOf(AiProviderType.GEMINI.defaultModel) }
  var baseUrlInput by rememberSaveable { mutableStateOf(AiProviderType.GEMINI.defaultBaseUrl) }

  var isTestingAll by remember { mutableStateOf(false) }
  var testingKeyId by remember { mutableStateOf<String?>(null) }
  var keyStatuses by remember { mutableStateOf<Map<String, Pair<Boolean, String>>>(emptyMap()) }
  var globalStatus by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

  fun refreshKeys() {
    keys = aiLyricsService.getKeySummaries()
    onConfigChanged()
  }

  fun addPendingKeys(): Int {
    if (keyInput.isBlank()) return 0
    val added = aiLyricsService.addApiKeys(
      rawKeysInput = keyInput,
      provider = selectedProvider,
      label = labelInput,
      model = modelInput,
      baseUrl = baseUrlInput
    )
    if (added > 0) {
      keyInput = ""
      labelInput = ""
      refreshKeys()
    }
    return added
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = Icons.Rounded.AutoAwesome,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(8.dp))
        Text("Cấu hình AI Lyrics (${keys.size} Key)")
      }
    },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(max = 480.dp)
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Text(
          text = "Hỗ trợ nạp nhiều API Key (mã hóa AES-256) và tự xoay vòng dự phòng khi hết quota. Với Google Gemini để model là \"auto\", app tự động chọn model Flash mới nhất mà Key của bạn hỗ trợ.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (keys.isNotEmpty()) {
          Text(
            text = "Danh sách Key đã lưu (${keys.count { it.enabled }}/${keys.size} đang bật)",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
          )

          keys.forEach { item ->
            AiKeyRowCard(
              item = item,
              isTesting = testingKeyId == item.id,
              status = keyStatuses[item.id],
              onToggleEnabled = { enabled ->
                aiLyricsService.setKeyEnabled(item.id, enabled)
                refreshKeys()
              },
              onTest = {
                scope.launch {
                  testingKeyId = item.id
                  aiLyricsService.testKey(item.id)
                    .onSuccess { msg ->
                      keyStatuses = keyStatuses + (item.id to (true to "✓ $msg"))
                      refreshKeys()
                    }
                    .onFailure { err ->
                      keyStatuses = keyStatuses + (
                        item.id to (false to (err.localizedMessage ?: "Lỗi kết nối API"))
                        )
                    }
                  testingKeyId = null
                }
              },
              onDelete = {
                aiLyricsService.removeApiKey(item.id)
                keyStatuses = keyStatuses - item.id
                refreshKeys()
                onShowMessage("Đã xóa ${item.label}")
              }
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            FilledTonalButton(
              onClick = {
                scope.launch {
                  addPendingKeys()
                  isTestingAll = true
                  globalStatus = null
                  aiLyricsService.testConnection()
                    .onSuccess { msg ->
                      globalStatus = true to "✓ $msg"
                      refreshKeys()
                    }
                    .onFailure { err ->
                      globalStatus = false to (err.localizedMessage ?: "Không thể kết nối AI API")
                    }
                  isTestingAll = false
                }
              },
              enabled = !isTestingAll && testingKeyId == null && keys.any { it.enabled },
              modifier = Modifier.weight(1f)
            ) {
              if (isTestingAll) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(6.dp))
                Text("Đang kiểm tra...")
              } else {
                Text("Kiểm tra tất cả")
              }
            }

            OutlinedButton(
              onClick = {
                aiLyricsService.clearApiKey()
                keyStatuses = emptyMap()
                globalStatus = true to "Đã xóa toàn bộ API Key khỏi bộ nhớ bảo mật."
                refreshKeys()
                onShowMessage("Đã xóa toàn bộ AI API Key")
              },
              enabled = !isTestingAll && testingKeyId == null
            ) {
              Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Xóa hết")
            }
          }

          HorizontalDivider()
        }

        Text(
          text = "Thêm API Key mới",
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.SemiBold
        )

        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          AiProviderType.entries.forEach { provider ->
            FilterChip(
              selected = selectedProvider == provider,
              onClick = {
                selectedProvider = provider
                modelInput = provider.defaultModel
                baseUrlInput = provider.defaultBaseUrl
              },
              label = { Text(provider.displayName) }
            )
          }
        }

        OutlinedTextField(
          value = keyInput,
          onValueChange = { keyInput = it },
          label = { Text("Dán 1 hoặc nhiều API Key (mỗi dòng 1 Key)") },
          placeholder = {
            Text(
              if (selectedProvider == AiProviderType.GEMINI) "AIzaSy...\nAIzaSy..."
              else "sk-..."
            )
          },
          minLines = 2,
          maxLines = 4,
          modifier = Modifier.fillMaxWidth()
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          OutlinedTextField(
            value = labelInput,
            onValueChange = { labelInput = it },
            label = { Text("Tên gợi nhớ") },
            placeholder = { Text("VD: Key 1") },
            singleLine = true,
            modifier = Modifier.weight(1f)
          )
          OutlinedTextField(
            value = modelInput,
            onValueChange = { modelInput = it },
            label = { Text("Model") },
            placeholder = { Text(selectedProvider.defaultModel) },
            singleLine = true,
            modifier = Modifier.weight(1.2f)
          )
        }

        if (selectedProvider == AiProviderType.OPENAI_COMPATIBLE) {
          OutlinedTextField(
            value = baseUrlInput,
            onValueChange = { baseUrlInput = it },
            label = { Text("Base URL (OpenAI API)") },
            placeholder = { Text("https://api.deepseek.com/v1") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
          )
        }

        FilledTonalButton(
          onClick = {
            if (selectedProvider == AiProviderType.OPENAI_COMPATIBLE && baseUrlInput.isBlank()) {
              globalStatus = false to "Vui lòng nhập Base URL cho nhà cung cấp OpenAI-Compatible."
              return@FilledTonalButton
            }
            val added = addPendingKeys()
            if (added > 0) {
              globalStatus = true to "✓ Đã thêm $added API Key (${selectedProvider.displayName})."
              onShowMessage("Đã lưu mã hóa $added API Key")
            }
          },
          enabled = keyInput.isNotBlank() && !isTestingAll && testingKeyId == null,
          modifier = Modifier.fillMaxWidth()
        ) {
          Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Thêm vào danh sách Key")
        }

        globalStatus?.let { (ok, msg) ->
          Text(
            text = msg,
            style = MaterialTheme.typography.bodySmall,
            color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          if (keyInput.isNotBlank()) {
            if (selectedProvider == AiProviderType.OPENAI_COMPATIBLE && baseUrlInput.isBlank()) {
              globalStatus = false to "Vui lòng nhập Base URL cho nhà cung cấp OpenAI-Compatible."
              return@Button
            }
            val added = addPendingKeys()
            if (added > 0) {
              onShowMessage("Đã lưu mã hóa $added AI API Key")
            }
          }
          onDismiss()
        }
      ) {
        Text(if (keyInput.isNotBlank()) "Lưu & Đóng" else "Xong")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Đóng") }
    }
  )
}

@Composable
private fun AiKeyRowCard(
  item: AiApiKeySummary,
  isTesting: Boolean,
  status: Pair<Boolean, String>?,
  onToggleEnabled: (Boolean) -> Unit,
  onTest: () -> Unit,
  onDelete: () -> Unit
) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(
      containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    )
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            if (item.enabled) {
              Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(15.dp)
              )
              Spacer(Modifier.width(4.dp))
            }
            Text(
              text = item.label,
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.SemiBold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
          val modelDisplay = if (
            item.model.equals(AiProviderType.AUTO_MODEL, ignoreCase = true) &&
            !item.resolvedModel.isNullOrBlank()
          ) {
            "auto → ${item.resolvedModel}"
          } else {
            item.model
          }
          Text(
            text = "${item.maskedKey} • $modelDisplay",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
          )
        }

        IconButton(
          onClick = onTest,
          enabled = !isTesting
        ) {
          if (isTesting) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          } else {
            Icon(
              imageVector = Icons.Rounded.PlayArrow,
              contentDescription = "Kiểm tra Key này",
              tint = MaterialTheme.colorScheme.primary
            )
          }
        }

        Switch(
          checked = item.enabled,
          onCheckedChange = onToggleEnabled
        )

        IconButton(onClick = onDelete, enabled = !isTesting) {
          Icon(
            imageVector = Icons.Rounded.DeleteOutline,
            contentDescription = "Xóa Key",
            tint = MaterialTheme.colorScheme.error
          )
        }
      }

      status?.let { (ok, msg) ->
        Text(
          text = msg,
          style = MaterialTheme.typography.labelSmall,
          color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
        )
      }
    }
  }
}
