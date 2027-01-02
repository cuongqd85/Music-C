package com.cloudpulse.music.ui.tv

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cloudpulse.music.data.local.TrackEntity
import com.cloudpulse.music.domain.model.AlbumGroup
import com.cloudpulse.music.domain.model.AudioFormatHelper

private enum class TvSearchFilter(val label: String) {
  ALL("Tất cả"),
  ALBUMS("Album"),
  TRACKS("Bài hát"),
  LOSSLESS("Lossless")
}

/**
 * 10-foot Android TV Search screen with TCL Remote Google Assistant Voice Search
 * (`ACTION_RECOGNIZE_SPEECH`) + instant Album / Track / Lossless filtering.
 */
@Composable
fun TvSearchScreen(
  albums: List<AlbumGroup>,
  allTracks: List<TrackEntity>,
  currentTrackId: String?,
  onOpenAlbum: (AlbumGroup) -> Unit,
  onQuickPlayAlbum: (AlbumGroup) -> Unit,
  onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
  onShowMessage: (String) -> Unit,
  modifier: Modifier = Modifier
) {
  var query by rememberSaveable { mutableStateOf("") }
  var filter by rememberSaveable { mutableStateOf(TvSearchFilter.ALL) }

  val voiceLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.StartActivityForResult()
  ) { result ->
    if (result.resultCode == Activity.RESULT_OK) {
      val spoken = result.data
        ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        ?.firstOrNull()
        ?.trim()
      if (!spoken.isNullOrBlank()) {
        query = spoken
      }
    }
  }

  val normalized = query.trim().lowercase()

  val matchedAlbums = remember(albums, normalized, filter) {
    if (filter == TvSearchFilter.TRACKS) emptyList()
    else {
      val base = if (filter == TvSearchFilter.LOSSLESS) {
        albums.filter { alb -> alb.tracks.any { AudioFormatHelper.detectBadge(it.mimeType, it.remoteFileId)?.isLossless == true } }
      } else {
        albums
      }
      if (normalized.isBlank()) base.take(12)
      else base.filter {
        it.name.lowercase().contains(normalized) || it.subtitle.lowercase().contains(normalized)
      }.take(24)
    }
  }

  val matchedTracks = remember(allTracks, normalized, filter) {
    if (filter == TvSearchFilter.ALBUMS) emptyList()
    else {
      val base = if (filter == TvSearchFilter.LOSSLESS) {
        allTracks.filter { AudioFormatHelper.detectBadge(it.mimeType, it.remoteFileId)?.isLossless == true }
      } else {
        allTracks
      }
      if (normalized.isBlank()) base.take(20)
      else base.filter {
        it.title.lowercase().contains(normalized) ||
          it.artist.lowercase().contains(normalized) ||
          it.album.lowercase().contains(normalized)
      }.take(40)
    }
  }

  Column(
    modifier = modifier
      .fillMaxSize()
      .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    Text(
      text = "Tìm kiếm Nhạc & Album",
      fontSize = 26.sp,
      lineHeight = 32.sp,
      fontWeight = FontWeight.Bold
    )

    // Voice Search button + Text field + Clear
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      TvActionButton(
        onClick = {
          runCatching {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
              putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
              putExtra(RecognizerIntent.EXTRA_PROMPT, "Nói tên bài hát, ca sĩ hoặc album...")
            }
            voiceLauncher.launch(intent)
          }.onFailure {
            onShowMessage("TV không hỗ trợ tìm bằng giọng nói — hãy nhập từ khóa trực tiếp.")
          }
        },
        primary = true,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp)
      ) {
        Icon(Icons.Rounded.Mic, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(22.dp))
        Text("Giọng nói", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp)
      }

      OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp),
        placeholder = { Text("Nhập tên bài hát, ca sĩ hoặc album...", fontSize = 18.sp) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.weight(1f)
      )

      if (query.isNotBlank()) {
        TvActionButton(
          onClick = { query = "" },
          contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp)
        ) {
          Icon(Icons.Rounded.Clear, contentDescription = "Xóa", modifier = Modifier.size(20.dp))
          Text("Xóa", fontSize = 18.sp)
        }
      }
    }

    // Filter chips
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      TvSearchFilter.entries.forEach { option ->
        TvActionButton(
          onClick = { filter = option },
          selected = filter == option,
          contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
        ) {
          Text(
            text = option.label,
            fontSize = 18.sp,
            fontWeight = if (filter == option) FontWeight.Bold else FontWeight.Medium
          )
        }
      }
    }

    if (matchedAlbums.isEmpty() && matchedTracks.isEmpty()) {
      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
          text = "Không tìm thấy kết quả khớp với \"$query\".",
          fontSize = 20.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
      ) {
        if (matchedAlbums.isNotEmpty()) {
          item(key = "search_albums_section") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text(
                text = "Album (${matchedAlbums.size}) • OK: Mở • ▶: Phát ngay",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
              )
              LazyRow(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
              ) {
                items(matchedAlbums, key = { "salb_${it.key}" }) { album ->
                  TvAlbumCard(
                    album = album,
                    onClick = { onOpenAlbum(album) },
                    onQuickPlay = { onQuickPlayAlbum(album) }
                  )
                }
              }
            }
          }
        }

        if (matchedTracks.isNotEmpty()) {
          item(key = "search_tracks_header") {
            Text(
              text = "Bài hát (${matchedTracks.size})",
              fontSize = 20.sp,
              fontWeight = FontWeight.Bold
            )
          }
          itemsIndexed(matchedTracks, key = { _, t -> "strk_${t.id}" }) { idx, track ->
            TvTrackListRow(
              index = idx + 1,
              track = track,
              isPlayingTrack = track.id == currentTrackId,
              onClick = { onPlayTrack(track, matchedTracks) }
            )
          }
        }
      }
    }
  }
}
