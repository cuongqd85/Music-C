package com.cloudpulse.music.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.metadata.MetadataField
import com.cloudpulse.music.domain.metadata.MetadataValidationResult
import com.cloudpulse.music.domain.metadata.NormalizedTrackMetadata
import com.cloudpulse.music.domain.metadata.TrackMetadataEdit
import com.cloudpulse.music.domain.metadata.TrackMetadataValidator
import com.cloudpulse.music.domain.model.AudioFormatHelper
import com.cloudpulse.music.domain.model.CloudProviderType
import kotlinx.coroutines.launch

/**
 * App-wide "Chỉnh sửa thông tin" action so every track row menu can open the
 * Metadata Editor without threading a callback through every screen.
 */
val LocalEditTrackAction = staticCompositionLocalOf<((TrackEntity) -> Unit)?> { null }

@Composable
fun TrackMetadataEditorDialog(
  track: TrackEntity,
  isSaving: Boolean,
  onDismiss: () -> Unit,
  onFindItunesArtwork: suspend (title: String, artist: String) -> String?,
  onSave: (NormalizedTrackMetadata) -> Unit
) {
  val scope = rememberCoroutineScope()
  var title by rememberSaveable(track.id) { mutableStateOf(track.title) }
  var artist by rememberSaveable(track.id) { mutableStateOf(track.artist) }
  var album by rememberSaveable(track.id) { mutableStateOf(track.album) }
  var genre by rememberSaveable(track.id) { mutableStateOf(track.genre.orEmpty()) }
  var artworkUrl by rememberSaveable(track.id) { mutableStateOf(track.artworkUrl.orEmpty()) }
  var errors by remember(track.id) { mutableStateOf<Map<MetadataField, String>>(emptyMap()) }
  var isSearchingArt by remember(track.id) { mutableStateOf(false) }
  var artStatus by remember(track.id) { mutableStateOf<String?>(null) }

  AlertDialog(
    onDismissRequest = { if (!isSaving) onDismiss() },
    title = { Text("Chỉnh sửa thông tin") },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        val techSpec = AudioFormatHelper.formatSpecLine(
          mimeType = track.mimeType,
          fileSizeBytes = track.fileSizeBytes,
          bitrateKbps = track.bitrateKbps,
          sampleRateHz = track.sampleRateHz,
          fileHint = track.remoteFileId,
          includeLosslessTag = true
        )
        Card(
          modifier = Modifier.fillMaxWidth(),
          colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
          )
        ) {
          Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
          ) {
            Text(
              text = "Thông tin kỹ thuật file",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.primary
            )
            Text(
              text = techSpec ?: "Chưa có thông tin định dạng / dung lượng (phát bài để tự nhận diện)",
              style = MaterialTheme.typography.bodySmall
            )
            Text(
              text = "Nguồn: ${CloudProviderType.fromDb(track.provider).displayName}" +
                (track.mimeType?.takeIf { it.isNotBlank() }?.let { " • MIME: $it" }.orEmpty()),
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          }
        }

        MetadataInputField(
          value = title,
          onValueChange = { title = it; errors = errors - MetadataField.TITLE },
          label = "Tên bài hát *",
          error = errors[MetadataField.TITLE]
        )
        MetadataInputField(
          value = artist,
          onValueChange = { artist = it; errors = errors - MetadataField.ARTIST },
          label = "Ca sĩ",
          error = errors[MetadataField.ARTIST]
        )
        MetadataInputField(
          value = album,
          onValueChange = { album = it; errors = errors - MetadataField.ALBUM },
          label = "Album",
          error = errors[MetadataField.ALBUM]
        )
        MetadataInputField(
          value = genre,
          onValueChange = { genre = it; errors = errors - MetadataField.GENRE },
          label = "Thể loại",
          error = errors[MetadataField.GENRE]
        )
        MetadataInputField(
          value = artworkUrl,
          onValueChange = { artworkUrl = it; errors = errors - MetadataField.ARTWORK_URL },
          label = "URL ảnh bìa",
          error = errors[MetadataField.ARTWORK_URL],
          singleLine = false
        )

        OutlinedButton(
          onClick = {
            if (title.isBlank()) {
              errors = errors + (MetadataField.TITLE to "Nhập tên bài hát trước khi tìm ảnh bìa")
              return@OutlinedButton
            }
            scope.launch {
              isSearchingArt = true
              artStatus = null
              val found = runCatching { onFindItunesArtwork(title.trim(), artist.trim()) }.getOrNull()
              isSearchingArt = false
              if (found.isNullOrBlank()) {
                artStatus = "Không tìm thấy ảnh bìa phù hợp trên iTunes"
              } else {
                artworkUrl = found
                errors = errors - MetadataField.ARTWORK_URL
                artStatus = "Đã tìm thấy ảnh bìa từ iTunes"
              }
            }
          },
          enabled = !isSearchingArt && !isSaving,
          modifier = Modifier.fillMaxWidth()
        ) {
          if (isSearchingArt) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          } else {
            Icon(Icons.Rounded.ImageSearch, contentDescription = null, modifier = Modifier.size(18.dp))
          }
          Spacer(Modifier.width(8.dp))
          Text("Tự tìm lại ảnh bìa iTunes")
        }

        artStatus?.let {
          Text(
            text = it,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }
    },
    confirmButton = {
      TextButton(
        enabled = !isSaving,
        onClick = {
          when (
            val result = TrackMetadataValidator.validate(
              TrackMetadataEdit(title, artist, album, genre, artworkUrl)
            )
          ) {
            is MetadataValidationResult.Valid -> onSave(result.metadata)
            is MetadataValidationResult.Invalid -> errors = result.errors
          }
        }
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          if (isSaving) {
            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(6.dp))
          }
          Text("Lưu")
        }
      }
    },
    dismissButton = {
      TextButton(enabled = !isSaving, onClick = onDismiss) { Text("Hủy") }
    }
  )
}

@Composable
private fun MetadataInputField(
  value: String,
  onValueChange: (String) -> Unit,
  label: String,
  error: String?,
  singleLine: Boolean = true
) {
  OutlinedTextField(
    value = value,
    onValueChange = onValueChange,
    label = { Text(label) },
    singleLine = singleLine,
    maxLines = if (singleLine) 1 else 3,
    isError = error != null,
    supportingText = error?.let { msg -> { Text(msg) } },
    modifier = Modifier.fillMaxWidth()
  )
}
