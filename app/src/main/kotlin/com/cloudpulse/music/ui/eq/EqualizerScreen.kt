package com.cloudpulse.music.ui.eq

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudpulse.music.audio.AudioDecoderMode
import com.cloudpulse.music.audio.AudioDeviceCategory
import com.cloudpulse.music.audio.AudioEqController
import com.cloudpulse.music.audio.AudioEqDefaults
import com.cloudpulse.music.audio.AudioOutputMode
import com.cloudpulse.music.audio.AudiophileDspSettings
import com.cloudpulse.music.audio.AutoEqExporter
import com.cloudpulse.music.audio.AutoEqParser
import com.cloudpulse.music.audio.AutoEqProfile
import com.cloudpulse.music.audio.BalanceMath
import com.cloudpulse.music.audio.BuiltInAutoEqCatalog
import com.cloudpulse.music.audio.BuiltInAutoEqEntry
import com.cloudpulse.music.audio.CrossfeedLevel
import com.cloudpulse.music.audio.HeadphoneFormFactor
import com.cloudpulse.music.audio.HiFiDspCore
import com.cloudpulse.music.audio.PeqBand
import com.cloudpulse.music.audio.PeqFilterType
import com.cloudpulse.music.audio.ReplayGainMode
import com.cloudpulse.music.audio.ReplayGainResolver
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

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
  val context = LocalContext.current
  val clipboard = LocalClipboard.current

  var showSavePresetDialog by remember { mutableStateOf(false) }
  var showAutoEqImportDialog by remember { mutableStateOf(false) }
  var showAutoEqCatalogDialog by remember { mutableStateOf(false) }
  // null = closed, -1 = adding new PEQ band, >= 0 = editing band at index
  var editingPeqBandIndex by remember { mutableStateOf<Int?>(null) }

  val exportPeqFileLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("text/plain")
  ) { uri: Uri? ->
    if (uri == null) return@rememberLauncherForActivityResult
    runCatching {
      val content = AutoEqExporter.exportToText(
        presetName = eqState.activePresetName,
        preampDb = eqState.preampDb,
        bands = eqState.peqBands
      )
      context.contentResolver.openOutputStream(uri)?.use { out ->
        out.write(content.toByteArray(Charsets.UTF_8))
      } ?: throw IllegalStateException("Không thể ghi file .txt")
    }.onSuccess {
      onShowMessage("Đã xuất file AutoEq .txt thành công!")
    }.onFailure { err ->
      onShowMessage(err.localizedMessage ?: "Xuất file .txt thất bại")
    }
  }

  val isPeqMode = eqState.peqBands.isNotEmpty()

  val peqSampleFreqs = remember {
    // 32 log-spaced points from 20 Hz to 20 kHz for smooth real PEQ curve visualization
    List(32) { idx ->
      20.0 * (20_000.0 / 20.0).pow(idx / 31.0)
    }
  }

  val effectiveCurve = remember(eqState.bandsDb, eqState.bassBoostDb, eqState.trebleDb, eqState.peqBands) {
    if (eqState.peqBands.isNotEmpty()) {
      HiFiDspCore.samplePeqCurveDb(
        peqBands = eqState.peqBands,
        frequenciesHz = peqSampleFreqs,
        sampleRateHz = 48_000.0,
        preampDb = 0f
      )
    } else {
      AudioEqDefaults.computeEffectiveBandGains(
        bandsDb = eqState.bandsDb,
        bassBoostDb = eqState.bassBoostDb,
        trebleDb = eqState.trebleDb
      )
    }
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
                val isPeqPreset = !preset.peqBandsJson.isNullOrBlank()
                FilterChip(
                  selected = selected,
                  onClick = { audioEqController.selectPreset(preset) },
                  label = {
                    Text(if (isPeqPreset) "PEQ • ${preset.name}" else preset.name)
                  },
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

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              FilledTonalButton(
                onClick = { showAutoEqImportDialog = true },
                modifier = Modifier.weight(1f)
              ) {
                Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Nhập AutoEq", maxLines = 1)
              }
              FilledTonalButton(
                onClick = { showAutoEqCatalogDialog = true },
                modifier = Modifier.weight(1f)
              ) {
                Icon(Icons.Rounded.Headphones, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Kho tai nghe", maxLines = 1)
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
              valueRange = if (isPeqMode) PeqBand.MIN_PREAMP_DB..PeqBand.MAX_PREAMP_DB else AudioEqDefaults.MIN_BAND_DB..AudioEqDefaults.MAX_BAND_DB,
              enabled = eqState.enabled,
              exactDecimal = isPeqMode,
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
        AudiophileDspCard(
          settings = eqState.audiophile,
          replayGainLabel = eqState.replayGain.formatLabel(),
          onReplayGainModeChange = audioEqController::setReplayGainMode,
          onPreampWithoutRgChange = audioEqController::setPreampWithoutRg,
          onPreventClippingChange = audioEqController::setPreventClipping,
          onBalanceChange = audioEqController::setBalance,
          onMonoDownmixChange = audioEqController::setMonoDownmix,
          onCrossfeedEnabledChange = audioEqController::setCrossfeedEnabled,
          onCrossfeedLevelChange = audioEqController::setCrossfeedLevel
        )
      }

      // 5. Parametric EQ (AutoEq) OR 10-Band Graphic EQ Frequency Curve & Sliders
      item {
        Card(modifier = Modifier.fillMaxWidth()) {
          Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween
            ) {
              Text(
                text = if (isPeqMode) {
                  "Parametric EQ (${eqState.peqBands.count { it.enabled }}/${eqState.peqBands.size} filter)"
                } else {
                  "Cân bằng 10 băng tần (31 Hz – 16 kHz)"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
              )
              if (isPeqMode) {
                TextButton(onClick = audioEqController::clearPeqMode) {
                  Text("Về 10-band")
                }
              } else {
                TextButton(onClick = { editingPeqBandIndex = -1 }) {
                  Text("Tạo PEQ")
                }
              }
            }

            FrequencyCurveCanvas(
              gainsDb = effectiveCurve,
              enabled = eqState.enabled,
              drawNodeDots = !isPeqMode,
              modifier = Modifier
                .fillMaxWidth()
                .height(110.dp)
            )

            Spacer(Modifier.height(4.dp))

            if (isPeqMode) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
              ) {
                Text(
                  text = "Đang chạy Biquad 64-bit trực tiếp (PK / LS / HS) • Preamp ${formatExactDb(eqState.preampDb)}",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                  onClick = {
                    val rec = audioEqController.applyAutoPeqPreamp()
                    onShowMessage("Đã tự tính Preamp chống clipping: ${formatExactDb(rec)}")
                  },
                  enabled = eqState.enabled,
                  contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                  Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(14.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Auto Preamp", style = MaterialTheme.typography.labelSmall)
                }
              }
              eqState.peqBands.forEachIndexed { index, band ->
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = eqState.enabled) { editingPeqBandIndex = index }
                    .padding(vertical = 4.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                  ) {
                    Surface(
                      shape = RoundedCornerShape(6.dp),
                      color = if (band.enabled && eqState.enabled) {
                        MaterialTheme.colorScheme.primaryContainer
                      } else {
                        MaterialTheme.colorScheme.surfaceVariant
                      }
                    ) {
                      Text(
                        text = "#${index + 1} ${band.filterType.code}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (band.enabled && eqState.enabled) {
                          MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                          MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                      )
                    }
                    Text(
                      text = band.formatSummary().substringAfter(" • "),
                      style = MaterialTheme.typography.bodySmall,
                      color = if (band.enabled && eqState.enabled) {
                        MaterialTheme.colorScheme.onSurface
                      } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                      },
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis
                    )
                  }
                  IconButton(
                    onClick = { editingPeqBandIndex = index },
                    enabled = eqState.enabled,
                    modifier = Modifier.size(32.dp)
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.Edit,
                      contentDescription = "Chỉnh band #${index + 1}",
                      modifier = Modifier.size(16.dp)
                    )
                  }
                  Switch(
                    checked = band.enabled,
                    onCheckedChange = { audioEqController.togglePeqBandEnabled(index) },
                    enabled = eqState.enabled
                  )
                }
              }

              if (eqState.peqBands.size < PeqBand.MAX_BANDS) {
                OutlinedButton(
                  onClick = { editingPeqBandIndex = -1 },
                  enabled = eqState.enabled,
                  modifier = Modifier.fillMaxWidth()
                ) {
                  Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Thêm Filter PEQ (${eqState.peqBands.size}/${PeqBand.MAX_BANDS})")
                }
              }

              // Export / Share active PEQ as standard AutoEq .txt
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
              ) {
                OutlinedButton(
                  onClick = {
                    val fileName = AutoEqExporter.suggestExportFileName(eqState.activePresetName)
                    exportPeqFileLauncher.launch(fileName)
                  },
                  modifier = Modifier.weight(1f)
                ) {
                  Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Lưu .txt", maxLines = 1)
                }
                OutlinedButton(
                  onClick = {
                    val txt = AutoEqExporter.exportToText(
                      presetName = eqState.activePresetName,
                      preampDb = eqState.preampDb,
                      bands = eqState.peqBands
                    )
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                      type = "text/plain"
                      putExtra(Intent.EXTRA_SUBJECT, AutoEqExporter.suggestExportFileName(eqState.activePresetName))
                      putExtra(Intent.EXTRA_TEXT, txt)
                    }
                    runCatching {
                      context.startActivity(Intent.createChooser(sendIntent, "Chia sẻ hồ sơ AutoEq (.txt)"))
                    }.onFailure {
                      scope.launch {
                        clipboard.setClipEntry(ClipData.newPlainText("AutoEq PEQ", txt).toClipEntry())
                        onShowMessage("Đã chép hồ sơ AutoEq (.txt) vào bộ nhớ tạm")
                      }
                    }
                  },
                  modifier = Modifier.weight(1f)
                ) {
                  Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("Chia sẻ PEQ", maxLines = 1)
                }
              }
            } else {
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

  if (showAutoEqImportDialog) {
    AutoEqImportDialog(
      activeDeviceName = eqState.activeDevice.displayName,
      onDismiss = { showAutoEqImportDialog = false },
      onImport = { name, profile, assignToDevice ->
        showAutoEqImportDialog = false
        scope.launch {
          audioEqController.importAutoEqPreset(
            name = name,
            profile = profile,
            assignToCurrentDevice = assignToDevice
          ).onSuccess { saved ->
            val extra = if (assignToDevice) " & gán cho ${eqState.activeDevice.displayName}" else ""
            onShowMessage("Đã nhập AutoEq \"${saved.name}\" (${profile.bands.size} filter)$extra")
          }.onFailure { err ->
            onShowMessage(err.localizedMessage ?: "Không thể nhập hồ sơ AutoEq")
          }
        }
      }
    )
  }

  if (showAutoEqCatalogDialog) {
    BuiltInAutoEqCatalogDialog(
      activeDeviceName = eqState.activeDevice.displayName,
      onDismiss = { showAutoEqCatalogDialog = false },
      onSelectEntry = { entry, assignToDevice ->
        showAutoEqCatalogDialog = false
        scope.launch {
          val profile = entry.toAutoEqProfile()
          val name = "${entry.brand} ${entry.modelName}"
          audioEqController.importAutoEqPreset(
            name = name,
            profile = profile,
            assignToCurrentDevice = assignToDevice
          ).onSuccess { saved ->
            val extra = if (assignToDevice) " & gán cho ${eqState.activeDevice.displayName}" else ""
            onShowMessage("Đã áp dụng AutoEq \"${saved.name}\" (${profile.bands.size} filter)$extra")
          }.onFailure { err ->
            onShowMessage(err.localizedMessage ?: "Không thể áp dụng hồ sơ AutoEq")
          }
        }
      }
    )
  }

  editingPeqBandIndex?.let { editIdx ->
    val initialBand = if (editIdx >= 0) {
      eqState.peqBands.getOrNull(editIdx)
    } else {
      PeqBand(freqHz = 1_000f, gainDb = 0f, q = PeqBand.DEFAULT_PEAK_Q, filterType = PeqFilterType.PEAK)
    }
    if (initialBand != null) {
      PeqBandEditorDialog(
        bandIndex = editIdx,
        initialBand = initialBand,
        onDismiss = { editingPeqBandIndex = null },
        onSave = { savedBand ->
          editingPeqBandIndex = null
          if (editIdx >= 0) {
            audioEqController.updatePeqBand(editIdx, savedBand)
          } else {
            audioEqController.addPeqBand(savedBand)
          }
        },
        onDelete = if (editIdx >= 0) {
          {
            editingPeqBandIndex = null
            audioEqController.removePeqBand(editIdx)
          }
        } else null
      )
    }
  }
}

@Composable
private fun AudiophileDspCard(
  settings: AudiophileDspSettings,
  replayGainLabel: String,
  onReplayGainModeChange: (ReplayGainMode) -> Unit,
  onPreampWithoutRgChange: (Float) -> Unit,
  onPreventClippingChange: (Boolean) -> Unit,
  onBalanceChange: (Float) -> Unit,
  onMonoDownmixChange: (Boolean) -> Unit,
  onCrossfeedEnabledChange: (Boolean) -> Unit,
  onCrossfeedLevelChange: (CrossfeedLevel) -> Unit
) {
  Card(modifier = Modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier.padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          imageVector = Icons.Rounded.Tune,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(8.dp))
        Text(
          text = "Audiophile: ReplayGain, Balance & Crossfeed",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.SemiBold
        )
      }

      // ReplayGain
      Text(
        text = "Cân bằng âm lượng (ReplayGain)",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold
      )
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        ReplayGainMode.entries.forEach { mode ->
          FilterChip(
            selected = settings.replayGainMode == mode,
            onClick = { onReplayGainModeChange(mode) },
            label = { Text(mode.label) }
          )
        }
      }
      Text(
        text = "Đang áp dụng: $replayGainLabel",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
      val rgEnabled = settings.replayGainMode != ReplayGainMode.OFF
      ToneSliderRow(
        label = "Preamp khi không có tag RG",
        valueDb = settings.preampWithoutRgDb,
        valueRange = ReplayGainResolver.MIN_PREAMP_DB..ReplayGainResolver.MAX_PREAMP_DB,
        enabled = rgEnabled,
        onValueChange = onPreampWithoutRgChange
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Chống clipping",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
          )
          Text(
            text = "Hạ gain theo peak & bật Limiter khi gain dương.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
        Switch(
          checked = settings.preventClipping,
          onCheckedChange = onPreventClippingChange,
          enabled = rgEnabled
        )
      }

      // Balance
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        Text(
          text = "Balance L / R",
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.SemiBold
        )
        Text(
          text = BalanceMath.formatLabel(settings.balance),
          style = MaterialTheme.typography.labelMedium,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.primary
        )
      }
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text("L", style = MaterialTheme.typography.labelMedium)
        Slider(
          value = settings.balance,
          onValueChange = onBalanceChange,
          valueRange = -1f..1f,
          modifier = Modifier
            .weight(1f)
            .padding(horizontal = 8.dp)
        )
        Text("R", style = MaterialTheme.typography.labelMedium)
        TextButton(onClick = { onBalanceChange(0f) }, enabled = settings.balance != 0f) {
          Text("Giữa")
        }
      }

      // Mono downmix toggle
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Chế độ Mono (Gộp L + R)",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
          )
          Text(
            text = "Gộp 2 kênh thành Mono trước khi chỉnh Balance L/R (hữu ích khi nghe 1 bên tai nghe).",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
        Switch(
          checked = settings.monoDownmix,
          onCheckedChange = onMonoDownmixChange
        )
      }

      // BS2B Headphone Crossfeed
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
      ) {
        Icon(
          imageVector = Icons.Rounded.Headphones,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = "Crossfeed tai nghe (BS2B 64-bit)",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
          )
          Text(
            text = if (settings.monoDownmix) {
              "Tạm bỏ qua khi đang bật chế độ Mono."
            } else {
              "Bauer Stereophonic-to-Binaural (không phồng bass mono): ${settings.crossfeedLevel.bs2bName}."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
        Switch(
          checked = settings.crossfeedEnabled,
          onCheckedChange = onCrossfeedEnabledChange,
          enabled = !settings.monoDownmix
        )
      }
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        CrossfeedLevel.entries.forEach { level ->
          FilterChip(
            selected = settings.crossfeedLevel == level,
            onClick = { onCrossfeedLevelChange(level) },
            enabled = settings.crossfeedEnabled && !settings.monoDownmix,
            label = { Text("${level.label} · ${level.bs2bName.substringBefore(" (")}") }
          )
        }
      }
    }
  }
}

@Composable
private fun ToneSliderRow(
  label: String,
  valueDb: Float,
  valueRange: ClosedFloatingPointRange<Float>,
  enabled: Boolean,
  exactDecimal: Boolean = false,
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
        text = if (exactDecimal) formatExactDb(valueDb) else AudioEqDefaults.formatDb(valueDb),
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
      )
    }
    Slider(
      value = valueDb.coerceIn(valueRange.start, valueRange.endInclusive),
      onValueChange = onValueChange,
      valueRange = valueRange,
      enabled = enabled,
      modifier = Modifier.fillMaxWidth()
    )
  }
}

private fun formatExactDb(db: Float): String {
  val sign = if (db > 0.04f) "+" else ""
  return String.format(Locale.US, "%s%.1f dB", sign, db)
}

@Composable
private fun FrequencyCurveCanvas(
  gainsDb: List<Float>,
  enabled: Boolean,
  drawNodeDots: Boolean = true,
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

    if (drawNodeDots) {
      points.forEach { pt ->
        drawCircle(color = lineColor, radius = 3.5.dp.toPx(), center = pt)
      }
    }
  }
}

@Composable
private fun AutoEqImportDialog(
  activeDeviceName: String,
  onDismiss: () -> Unit,
  onImport: (presetName: String, profile: AutoEqProfile, assignToDevice: Boolean) -> Unit
) {
  val context = LocalContext.current
  val clipboard = LocalClipboard.current
  val dialogScope = rememberCoroutineScope()

  var rawText by rememberSaveable { mutableStateOf("") }
  var presetName by rememberSaveable { mutableStateOf("") }
  var fileNameHint by rememberSaveable { mutableStateOf<String?>(null) }
  var assignToDevice by rememberSaveable { mutableStateOf(true) }
  var fileReadError by remember { mutableStateOf<String?>(null) }

  val parsedResult = remember(rawText, fileNameHint) {
    if (rawText.isBlank()) null else AutoEqParser.parse(rawText, fileNameHint)
  }
  val parsedProfile = parsedResult?.getOrNull()

  val filePickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument()
  ) { uri: Uri? ->
    if (uri == null) return@rememberLauncherForActivityResult
    fileReadError = null
    runCatching {
      val displayName = queryDisplayName(context, uri)
      val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        ?: throw IllegalStateException("Không đọc được nội dung file đã chọn.")
      val text = AutoEqParser.decodeTextBytes(bytes)
      fileNameHint = displayName
      rawText = text
      if (presetName.isBlank()) {
        presetName = AutoEqParser.suggestPresetNameFromFileName(displayName)
          ?: AutoEqParser.parse(text, displayName).getOrNull()?.suggestedName
          ?: ""
      }
    }.onFailure { err ->
      fileReadError = err.localizedMessage ?: "Không thể đọc file .txt"
    }
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Nhập hồ sơ AutoEq (PEQ)") },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(max = 460.dp)
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Text(
          text = "Chọn file .txt chuẩn AutoEq / Equalizer APO hoặc dán trực tiếp nội dung Preamp + Filter (tối đa 10 band PK / LS / HS).",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          FilledTonalButton(
            onClick = { filePickerLauncher.launch(arrayOf("text/plain", "text/*", "*/*")) },
            modifier = Modifier.weight(1f)
          ) {
            Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Chọn file .txt", maxLines = 1)
          }
          OutlinedButton(
            onClick = {
              dialogScope.launch {
                val clipEntry = clipboard.getClipEntry()
                val pasted = clipEntry?.clipData?.takeIf { it.itemCount > 0 }
                  ?.getItemAt(0)
                  ?.coerceToText(context)
                  ?.toString()
                  .orEmpty()
                if (pasted.isNotBlank()) {
                  rawText = pasted
                  if (presetName.isBlank()) {
                    AutoEqParser.parse(pasted).getOrNull()?.suggestedName?.let { presetName = it }
                  }
                }
              }
            }
          ) {
            Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Dán")
          }
        }

        OutlinedTextField(
          value = presetName,
          onValueChange = { presetName = it },
          label = { Text("Tên Preset (VD: Sony WH-1000XM5)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
          value = rawText,
          onValueChange = { next ->
            rawText = next
            if (presetName.isBlank()) {
              AutoEqParser.parse(next, fileNameHint).getOrNull()?.suggestedName?.let { presetName = it }
            }
          },
          label = { Text("Nội dung AutoEq (.txt)") },
          placeholder = {
            Text("Preamp: -6.2 dB\nFilter 1: ON LSC Fc 105 Hz Gain 4.5 dB Q 0.70\nFilter 2: ON PK Fc 2500 Hz Gain -3.0 dB Q 1.80")
          },
          minLines = 4,
          maxLines = 7,
          modifier = Modifier.fillMaxWidth()
        )

        if (!fileReadError.isNullOrBlank()) {
          Text(
            text = fileReadError!!,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
          )
        } else if (parsedResult?.isFailure == true) {
          Text(
            text = parsedResult.exceptionOrNull()?.localizedMessage ?: "Nội dung chưa đúng chuẩn AutoEq.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
          )
        }

        if (parsedProfile != null) {
          Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
              containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
            )
          ) {
            Column(
              modifier = Modifier.padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
              Text(
                text = "Xem trước: Preamp ${formatExactDb(parsedProfile.preampDb)} • ${parsedProfile.bands.size} filter hoạt động",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
              )
              if (parsedProfile.truncatedFilterCount > 0) {
                Text(
                  text = "Lưu ý: đã giữ 10 filter đầu tiên (bỏ qua ${parsedProfile.truncatedFilterCount} filter vượt giới hạn).",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
              HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
              parsedProfile.bands.forEachIndexed { idx, band ->
                Text(
                  text = "${idx + 1}. ${band.formatSummary()}",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurface
                )
              }
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Checkbox(
            checked = assignToDevice,
            onCheckedChange = { assignToDevice = it }
          )
          Text(
            text = "Gán tự động cho $activeDeviceName",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f)
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val profile = parsedProfile ?: return@Button
          val finalName = presetName.trim().ifBlank { profile.suggestedName ?: "AutoEq PEQ" }
          onImport(finalName, profile, assignToDevice)
        },
        enabled = parsedProfile != null && (presetName.isNotBlank() || !parsedProfile.suggestedName.isNullOrBlank())
      ) {
        Text("Lưu & Áp dụng")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Hủy") }
    }
  )
}

private fun queryDisplayName(context: android.content.Context, uri: Uri): String? = runCatching {
  context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
    if (c.moveToFirst()) c.getString(0) else null
  }
}.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

@Composable
private fun PeqBandEditorDialog(
  bandIndex: Int,
  initialBand: PeqBand,
  onDismiss: () -> Unit,
  onSave: (PeqBand) -> Unit,
  onDelete: (() -> Unit)?
) {
  var filterType by remember { mutableStateOf(initialBand.filterType) }
  var freqHz by remember { mutableStateOf(initialBand.freqHz.coerceIn(PeqBand.MIN_FREQ_HZ, PeqBand.MAX_FREQ_HZ)) }
  var freqInput by remember { mutableStateOf(freqHz.roundToInt().toString()) }
  var gainDb by remember { mutableStateOf(initialBand.gainDb.coerceIn(-18f, 18f)) }
  var qValue by remember { mutableStateOf(initialBand.q.coerceIn(0.2f, 12.0f)) }

  val minLog = remember { ln(20.0) }
  val maxLog = remember { ln(20_000.0) }
  val freqSliderPos = ((ln(freqHz.toDouble().coerceIn(20.0, 20_000.0)) - minLog) / (maxLog - minLog))
    .toFloat()
    .coerceIn(0f, 1f)

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(if (bandIndex >= 0) "Chỉnh Filter PEQ #${bandIndex + 1}" else "Thêm Filter PEQ mới")
    },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        Text(
          text = "Loại bộ lọc",
          style = MaterialTheme.typography.labelLarge,
          fontWeight = FontWeight.SemiBold
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          PeqFilterType.entries.forEach { type ->
            FilterChip(
              selected = filterType == type,
              onClick = {
                filterType = type
                if (type != PeqFilterType.PEAK && qValue > 2.0f) {
                  qValue = PeqBand.DEFAULT_SHELF_Q
                }
              },
              label = { Text("${type.code} (${type.label})") }
            )
          }
        }

        // Frequency (Hz) with log slider + exact input
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          Text("Tần số (Fc)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
          OutlinedTextField(
            value = freqInput,
            onValueChange = { txt ->
              freqInput = txt.filter { it.isDigit() || it == '.' }
              freqInput.toFloatOrNull()?.let { parsed ->
                if (parsed in PeqBand.MIN_FREQ_HZ..PeqBand.MAX_FREQ_HZ) {
                  freqHz = parsed
                }
              }
            },
            suffix = { Text("Hz") },
            singleLine = true,
            modifier = Modifier.width(126.dp)
          )
        }
        Slider(
          value = freqSliderPos,
          onValueChange = { pos ->
            val hz = kotlin.math.exp(minLog + pos * (maxLog - minLog)).toFloat()
            val rounded = if (hz >= 1000f) (hz / 10f).roundToInt() * 10f else hz.roundToInt().toFloat()
            freqHz = rounded.coerceIn(PeqBand.MIN_FREQ_HZ, PeqBand.MAX_FREQ_HZ)
            freqInput = freqHz.roundToInt().toString()
          },
          modifier = Modifier.fillMaxWidth()
        )

        // Gain (dB)
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          Text("Độ lợi (Gain)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
          Text(
            text = formatExactDb(gainDb),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
          )
        }
        Slider(
          value = gainDb,
          onValueChange = { raw -> gainDb = (raw * 10f).roundToInt() / 10f },
          valueRange = -18f..18f,
          modifier = Modifier.fillMaxWidth()
        )

        // Q factor
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween
        ) {
          Text("Hệ số Q (Độ dốc / Rộng)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
          Text(
            text = String.format(Locale.US, "Q %.2f", qValue),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
          )
        }
        Slider(
          value = qValue,
          onValueChange = { raw -> qValue = (raw * 20f).roundToInt() / 20f },
          valueRange = 0.2f..12.0f,
          modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf(0.71f, 1.41f, 2.50f, 4.00f).forEach { presetQ ->
            FilterChip(
              selected = kotlin.math.abs(qValue - presetQ) < 0.04f,
              onClick = { qValue = presetQ },
              label = { Text(String.format(Locale.US, "%.2f", presetQ), style = MaterialTheme.typography.labelSmall) }
            )
          }
        }

        if (onDelete != null) {
          TextButton(onClick = onDelete) {
            Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.width(4.dp))
            Text("Xóa filter này", color = MaterialTheme.colorScheme.error)
          }
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSave(
            initialBand.copy(
              freqHz = freqHz,
              gainDb = gainDb,
              q = qValue,
              filterType = filterType,
              enabled = true
            ).sanitized()
          )
        }
      ) {
        Text("Áp dụng")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Hủy") }
    }
  )
}

@Composable
private fun BuiltInAutoEqCatalogDialog(
  activeDeviceName: String,
  onDismiss: () -> Unit,
  onSelectEntry: (entry: BuiltInAutoEqEntry, assignToDevice: Boolean) -> Unit
) {
  var searchQuery by rememberSaveable { mutableStateOf("") }
  var selectedForm by remember { mutableStateOf<HeadphoneFormFactor?>(null) }
  var assignToDevice by rememberSaveable { mutableStateOf(true) }

  val filtered = remember(searchQuery, selectedForm) {
    BuiltInAutoEqCatalog.filter(searchQuery, selectedForm)
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Kho tai nghe AutoEq (Harman)") },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(max = 460.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        OutlinedTextField(
          value = searchQuery,
          onValueChange = { searchQuery = it },
          label = { Text("Tìm hãng hoặc model (VD: Sony, HD 600, AirPods)") },
          leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
          singleLine = true,
          modifier = Modifier.fillMaxWidth()
        )

        Row(
          modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          FilterChip(
            selected = selectedForm == null,
            onClick = { selectedForm = null },
            label = { Text("Tất cả", style = MaterialTheme.typography.labelSmall) }
          )
          HeadphoneFormFactor.entries.forEach { form ->
            FilterChip(
              selected = selectedForm == form,
              onClick = { selectedForm = if (selectedForm == form) null else form },
              label = { Text(form.label, style = MaterialTheme.typography.labelSmall) }
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Checkbox(
            checked = assignToDevice,
            onCheckedChange = { assignToDevice = it }
          )
          Text(
            text = "Gán tự động cho $activeDeviceName",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f)
          )
        }

        Column(
          modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          if (filtered.isEmpty()) {
            Text(
              text = "Không tìm thấy tai nghe khớp từ khóa. Bạn có thể tải file .txt từ autoeq.app và dùng nút \"Nhập AutoEq\".",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
          } else {
            filtered.forEach { entry ->
              Card(
                modifier = Modifier
                  .fillMaxWidth()
                  .clickable { onSelectEntry(entry, assignToDevice) },
                colors = CardDefaults.cardColors(
                  containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                )
              ) {
                Column(
                  modifier = Modifier.padding(10.dp),
                  verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Text(
                      text = "${entry.brand} ${entry.modelName}",
                      style = MaterialTheme.typography.titleSmall,
                      fontWeight = FontWeight.SemiBold,
                      modifier = Modifier.weight(1f)
                    )
                    Surface(
                      shape = RoundedCornerShape(6.dp),
                      color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                      Text(
                        text = entry.formFactor.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                      )
                    }
                  }
                  Text(
                    text = "${entry.targetCurve} • Preamp ${formatExactDb(entry.preampDb)} • ${entry.bands.size} filter PEQ",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                  )
                }
              }
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("Đóng") }
    }
  )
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
