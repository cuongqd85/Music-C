package com.cloudpulse.music.ui.eq

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudpulse.music.audio.AudioDecoderMode
import com.cloudpulse.music.audio.AudioDeviceCategory
import com.cloudpulse.music.audio.AudioEqController
import com.cloudpulse.music.audio.AudioEqDefaults
import com.cloudpulse.music.audio.AudioOutputMode
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerScreen(
  audioEqController: AudioEqController,
  onClose: () -> Unit,
  onShowMessage: (String) -> Unit
) {
  val eqState by audioEqController.state.collectAsStateWithLifecycle()
  val presets by audioEqController.presets.collectAsStateWithLifecycle(initialValue = emptyList())
  val scope = rememberCoroutineScope()

  var showSavePresetDialog by remember { mutableStateOf(false) }

  val effectiveCurve = remember(eqState.bandsDb, eqState.bassBoostDb, eqState.trebleDb) {
    AudioEqDefaults.computeEffectiveBandGains(
      bandsDb = eqState.bandsDb,
      bassBoostDb = eqState.bassBoostDb,
      trebleDb = eqState.trebleDb
    )
  }

  val assignedToCurrentDevice = remember(presets, eqState.activeDevice.key, eqState.activeDevice.scopedKey) {
    presets.firstOrNull {
      it.assignedDeviceKey == eqState.activeDevice.scopedKey || it.assignedDeviceKey == eqState.activeDevice.key
    }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(
              text = "Bộ tinh chỉnh âm thanh",
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.Bold
            )
            Text(
              text = eqState.engineLabel,
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary
            )
          }
        },
        navigationIcon = {
          IconButton(onClick = onClose) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Quay lại")
          }
        },
        actions = {
          Switch(
            checked = eqState.enabled,
            onCheckedChange = audioEqController::setEnabled,
            modifier = Modifier.padding(end = 12.dp)
          )
        }
      )
    }
  ) { innerPadding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
      // 1. Active Output Device & Auto-EQ card
      item {
        val deviceIcon = when (eqState.activeDevice.category) {
          AudioDeviceCategory.BLUETOOTH -> Icons.Rounded.BluetoothAudio
          AudioDeviceCategory.WIRED -> Icons.Rounded.Headphones
          AudioDeviceCategory.USB -> Icons.Rounded.Usb
          AudioDeviceCategory.HDMI_OPTICAL -> Icons.Rounded.Tv
          AudioDeviceCategory.SPEAKER, AudioDeviceCategory.OTHER -> Icons.Rounded.Speaker
        }

        Card(
          modifier = Modifier.fillMaxWidth(),
          colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
          )
        ) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically
            ) {
              Icon(
                imageVector = deviceIcon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
              )
              Spacer(Modifier.width(10.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "${eqState.activeDevice.displayName} (${eqState.activeDevice.capabilities.formatSummary()})",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.SemiBold
                )
                Text(
                  text = eqState.signalPath.compactLine(),
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.primary
                )
                Text(
                  text = if (assignedToCurrentDevice != null) {
                    "Auto-EQ đang gán: ${assignedToCurrentDevice.name}"
                  } else {
                    "Tự nhớ hồ sơ riêng cho ${eqState.activeDevice.routeType.label}"
                  },
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
              Switch(
                checked = eqState.autoEqEnabled,
                onCheckedChange = audioEqController::setAutoEqEnabled
              )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              FilledTonalButton(
                onClick = {
                  scope.launch {
                    audioEqController.assignActiveToCurrentDevice()
                      .onSuccess(onShowMessage)
                      .onFailure { onShowMessage(it.localizedMessage ?: "Không thể gán Auto-EQ") }
                  }
                },
                modifier = Modifier.weight(1f)
              ) {
                Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Gán cho thiết bị này", maxLines = 1)
              }

              if (assignedToCurrentDevice != null) {
                OutlinedButton(
                  onClick = {
                    scope.launch {
                      audioEqController.clearCurrentDeviceAssignment()
                      onShowMessage("Đã bỏ gán Auto-EQ cho ${eqState.activeDevice.displayName}")
                    }
                  }
                ) {
                  Text("Bỏ gán")
                }
              }
            }

            // Adaptive Output Mode & Decoder selector (synced per route!)
            Text(
              text = "Chế độ xuất âm thanh (${eqState.activeDevice.routeType.label})",
              style = MaterialTheme.typography.labelMedium,
              fontWeight = FontWeight.SemiBold
            )
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              AudioOutputMode.entries.forEach { mode ->
                FilterChip(
                  selected = eqState.outputMode == mode,
                  onClick = { audioEqController.setOutputMode(mode) },
                  label = { Text(mode.shortLabel) }
                )
              }
            }
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              AudioDecoderMode.entries.forEach { dec ->
                FilterChip(
                  selected = eqState.decoderMode == dec,
                  onClick = { audioEqController.setDecoderMode(dec) },
                  label = { Text(dec.label) }
                )
              }
            }
            if (!eqState.signalPath.advisoryNote.isNullOrBlank()) {
              Text(
                text = "💡 ${eqState.signalPath.advisoryNote}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
          }
        }
      }

      // 2. Preset selector & actions
      item {
        Card(modifier = Modifier.fillMaxWidth()) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                  imageVector = Icons.Rounded.Equalizer,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Text(
                  text = "Preset: ${eqState.activePresetName}",
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.SemiBold
                )
              }
            }

            Row(
              modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              presets.forEach { preset ->
                val selected = eqState.activePresetId == preset.id
                FilterChip(
                  selected = selected,
                  onClick = { audioEqController.selectPreset(preset) },
                  label = { Text(preset.name) },
                  trailingIcon = if (!preset.isSystem) {
                    {
                      IconButton(
                        onClick = {
                          scope.launch {
                            audioEqController.deleteCustomPreset(preset.id)
                            onShowMessage("Đã xóa preset \"${preset.name}\"")
                          }
                        },
                        modifier = Modifier.size(18.dp)
                      ) {
                        Icon(
                          imageVector = Icons.Rounded.Close,
                          contentDescription = "Xóa preset",
                          modifier = Modifier.size(14.dp)
                        )
                      }
                    }
                  } else {
                    null
                  }
                )
              }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              FilledTonalButton(
                onClick = { showSavePresetDialog = true },
                modifier = Modifier.weight(1f)
              ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Lưu Preset")
              }
              OutlinedButton(
                onClick = {
                  audioEqController.resetFlat()
                  onShowMessage("Đã đặt lại EQ về phẳng (0 dB)")
                },
                modifier = Modifier.weight(1f)
              ) {
                Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Đặt lại 0 dB")
              }
            }
          }
        }
      }

      // 3. Tone & Dynamics: Bass Boost, Treble, Preamp & Limiter
      item {
        Card(modifier = Modifier.fillMaxWidth()) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
              )
              Spacer(Modifier.width(8.dp))
              Text(
                text = "Bass / Treble, Preamp & Limiter",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
              )
            }

            ToneSliderRow(
              label = "Bass Boost",
              valueDb = eqState.bassBoostDb,
              valueRange = AudioEqDefaults.MIN_BASS_DB..AudioEqDefaults.MAX_BASS_DB,
              enabled = eqState.enabled,
              onValueChange = audioEqController::setBassBoost
            )

            ToneSliderRow(
              label = "Treble (Âm cao)",
              valueDb = eqState.trebleDb,
              valueRange = AudioEqDefaults.MIN_TREBLE_DB..AudioEqDefaults.MAX_TREBLE_DB,
              enabled = eqState.enabled,
              onValueChange = audioEqController::setTreble
            )

            ToneSliderRow(
              label = "Preamp (Đầu vào)",
              valueDb = eqState.preampDb,
              valueRange = AudioEqDefaults.MIN_BAND_DB..AudioEqDefaults.MAX_BAND_DB,
              enabled = eqState.enabled,
              onValueChange = audioEqController::setPreamp
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
              ) {
                Icon(
                  imageVector = Icons.Rounded.Shield,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column {
                  Text(
                    text = "Limiter chống rè (-0.5 dB)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                  )
                  Text(
                    text = "Chống vỡ tiếng khi tăng mạnh Bass hoặc các dải tần.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
              }
              Switch(
                checked = eqState.limiterEnabled,
                onCheckedChange = audioEqController::setLimiterEnabled,
                enabled = eqState.enabled
              )
            }
          }
        }
      }

      // 4. 10-Band Frequency Curve & Interactive Sliders
      item {
        Card(modifier = Modifier.fillMaxWidth()) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Text(
              text = "Cân bằng 10 băng tần (31 Hz – 16 kHz)",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.SemiBold
            )

            FrequencyCurveCanvas(
              gainsDb = effectiveCurve,
              enabled = eqState.enabled,
              modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
            )

            Spacer(Modifier.height(4.dp))

            AudioEqDefaults.BAND_LABELS.forEachIndexed { index, bandLabel ->
              val bandGain = eqState.bandsDb.getOrElse(index) { 0f }
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Text(
                  text = "${bandLabel}Hz",
                  style = MaterialTheme.typography.labelMedium,
                  fontWeight = FontWeight.SemiBold,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.width(46.dp)
                )
                Slider(
                  value = bandGain,
                  onValueChange = { audioEqController.setBandGain(index, it) },
                  valueRange = AudioEqDefaults.MIN_BAND_DB..AudioEqDefaults.MAX_BAND_DB,
                  enabled = eqState.enabled,
                  modifier = Modifier.weight(1f)
                )
                Text(
                  text = AudioEqDefaults.formatDb(bandGain),
                  style = MaterialTheme.typography.labelSmall,
                  textAlign = TextAlign.End,
                  color = if (bandGain != 0f && eqState.enabled) {
                    MaterialTheme.colorScheme.primary
                  } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                  },
                  modifier = Modifier.width(56.dp)
                )
              }
            }
          }
        }
      }
    }
  }

  if (showSavePresetDialog) {
    SaveEqPresetDialog(
      onDismiss = { showSavePresetDialog = false },
      onConfirm = { name ->
        showSavePresetDialog = false
        scope.launch {
          audioEqController.saveCustomPreset(name)
            .onSuccess { onShowMessage("Đã lưu preset EQ \"${it.name}\"") }
            .onFailure { onShowMessage(it.localizedMessage ?: "Không thể lưu preset") }
        }
      }
    )
  }
}

@Composable
private fun ToneSliderRow(
  label: String,
  valueDb: Float,
  valueRange: ClosedFloatingPointRange<Float>,
  enabled: Boolean,
  onValueChange: (Float) -> Unit
) {
  Column(modifier = Modifier.fillMaxWidth()) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Medium
      )
      Text(
        text = AudioEqDefaults.formatDb(valueDb),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
      )
    }
    Slider(
      value = valueDb,
      onValueChange = onValueChange,
      valueRange = valueRange,
      enabled = enabled,
      modifier = Modifier.fillMaxWidth()
    )
  }
}

@Composable
private fun FrequencyCurveCanvas(
  gainsDb: List<Float>,
  enabled: Boolean,
  modifier: Modifier = Modifier
) {
  val lineColor = if (enabled) {
    MaterialTheme.colorScheme.primary
  } else {
    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
  }
  val gridColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.18f)

  Canvas(modifier = modifier) {
    val w = size.width
    val h = size.height
    val midY = h / 2f

    // Horizontal reference lines (+15, 0, -15 dB)
    drawLine(gridColor, Offset(0f, h * 0.15f), Offset(w, h * 0.15f), strokeWidth = 1f)
    drawLine(gridColor, Offset(0f, midY), Offset(w, midY), strokeWidth = 2f)
    drawLine(gridColor, Offset(0f, h * 0.85f), Offset(w, h * 0.85f), strokeWidth = 1f)

    if (gainsDb.size < 2) return@Canvas
    val stepX = w / (gainsDb.size - 1).toFloat()
    val points = gainsDb.mapIndexed { idx, db ->
      val normalized = (db / AudioEqDefaults.MAX_EFFECTIVE_DB).coerceIn(-1f, 1f)
      val x = idx * stepX
      val y = midY - normalized * (h * 0.42f)
      Offset(x, y)
    }

    val curvePath = Path().apply {
      moveTo(points.first().x, points.first().y)
      for (i in 0 until points.lastIndex) {
        val p0 = points[i]
        val p1 = points[i + 1]
        val ctrlX = (p0.x + p1.x) / 2f
        cubicTo(ctrlX, p0.y, ctrlX, p1.y, p1.x, p1.y)
      }
    }

    val fillPath = Path().apply {
      addPath(curvePath)
      lineTo(points.last().x, midY)
      lineTo(points.first().x, midY)
      close()
    }

    drawPath(
      path = fillPath,
      brush = Brush.verticalGradient(
        colors = listOf(lineColor.copy(alpha = 0.28f), lineColor.copy(alpha = 0.02f))
      )
    )
    drawPath(
      path = curvePath,
      color = lineColor,
      style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
    )

    points.forEach { pt ->
      drawCircle(color = lineColor, radius = 3.5.dp.toPx(), center = pt)
    }
  }
}

@Composable
private fun SaveEqPresetDialog(
  onDismiss: () -> Unit,
  onConfirm: (String) -> Unit
) {
  var name by rememberSaveable { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Lưu Preset EQ mới") },
    text = {
      OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        label = { Text("Tên Preset (VD: Tai nghe Sony, Nhạc Acoustic)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
      )
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(name) },
        enabled = name.isNotBlank()
      ) {
        Text("Lưu")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Hủy") }
    }
  )
}
