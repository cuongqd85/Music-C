package com.cloudpulse.music.ui.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

private val TvFocusRingBright = Color(0xFF80F4FF)

/**
 * High-FPS 10-foot TV focusable card built specifically for low-RAM / 32-bit Android TV SoCs:
 * - Zero dynamic `Modifier.shadow(...)` (eliminates Skia OpenGL RenderNode stalls on Amlogic/MediaTek).
 * - Fast `80ms` GPU-only `graphicsLayer` scale + crisp bright `3.dp` D-pad focus ring (no relayout).
 * - Optional `onLongClick` and hardware `Play/Pause` key shortcut (e.g. 1-key Play Album).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvFocusableSurface(
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  shape: Shape = RoundedCornerShape(16.dp),
  containerColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.56f),
  focusedContainerColor: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.64f),
  unfocusedBorderColor: Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f),
  focusedScale: Float = 1.035f,
  onLongClick: (() -> Unit)? = null,
  onPlayKeyPressed: (() -> Unit)? = null,
  content: @Composable BoxScope.(isFocused: Boolean) -> Unit
) {
  val interactionSource = remember { MutableInteractionSource() }
  val isFocused by interactionSource.collectIsFocusedAsState()
  val scale by animateFloatAsState(
    targetValue = if (isFocused && enabled) focusedScale else 1f,
    animationSpec = tween(durationMillis = 80),
    label = "tvSurfaceScale"
  )
  val bgColor = if (isFocused && enabled) focusedContainerColor else containerColor
  val borderColor = if (isFocused && enabled) TvFocusRingBright else unfocusedBorderColor
  val showBorder = (isFocused && enabled) || unfocusedBorderColor.alpha > 0.01f

  val keyModifier = if (onPlayKeyPressed != null) {
    Modifier.onPreviewKeyEvent { keyEvent ->
      val native = keyEvent.nativeKeyEvent
      if (
        native.action == TvMediaKeyMapper.ACTION_DOWN &&
        (native.keyCode == TvMediaKeyMapper.KEYCODE_MEDIA_PLAY_PAUSE ||
          native.keyCode == TvMediaKeyMapper.KEYCODE_MEDIA_PLAY)
      ) {
        onPlayKeyPressed()
        true
      } else {
        false
      }
    }
  } else {
    Modifier
  }

  val clickModifier = if (onLongClick != null) {
    Modifier.combinedClickable(
      interactionSource = interactionSource,
      indication = LocalIndication.current,
      enabled = enabled,
      role = Role.Button,
      onClick = onClick,
      onLongClick = onLongClick
    )
  } else {
    Modifier.clickable(
      interactionSource = interactionSource,
      indication = LocalIndication.current,
      enabled = enabled,
      role = Role.Button,
      onClick = onClick
    )
  }

  Surface(
    modifier = modifier
      .graphicsLayer {
        scaleX = scale
        scaleY = scale
      }
      .clip(shape)
      .then(keyModifier)
      .then(clickModifier),
    shape = shape,
    color = bgColor,
    border = if (showBorder) BorderStroke(if (isFocused && enabled) 3.dp else 1.dp, borderColor) else null
  ) {
    Box(content = { content(isFocused) })
  }
}

/**
 * Compact 10-foot pill button designed for TV D-Pad navigation with crisp bright focus ring
 * and zero shadow/relayout overhead.
 */
@Composable
fun TvActionButton(
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  primary: Boolean = false,
  selected: Boolean = false,
  contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
  content: @Composable RowScope.() -> Unit
) {
  val interactionSource = remember { MutableInteractionSource() }
  val isFocused by interactionSource.collectIsFocusedAsState()
  val scale by animateFloatAsState(
    targetValue = if (isFocused && enabled) 1.05f else 1f,
    animationSpec = tween(durationMillis = 80),
    label = "tvBtnScale"
  )

  val scheme = MaterialTheme.colorScheme
  val bgColor = when {
    !enabled -> scheme.surfaceVariant.copy(alpha = 0.28f)
    primary -> if (isFocused) scheme.primary else scheme.primary.copy(alpha = 0.92f)
    selected -> if (isFocused) scheme.primaryContainer else scheme.primaryContainer.copy(alpha = 0.85f)
    isFocused -> scheme.primaryContainer.copy(alpha = 0.78f)
    else -> scheme.surfaceVariant.copy(alpha = 0.66f)
  }
  val borderColor = when {
    isFocused && enabled -> if (primary) Color.White else TvFocusRingBright
    selected -> scheme.primary.copy(alpha = 0.75f)
    else -> scheme.outlineVariant.copy(alpha = 0.34f)
  }
  val shape = RoundedCornerShape(14.dp)

  Row(
    modifier = modifier
      .graphicsLayer {
        scaleX = scale
        scaleY = scale
      }
      .clip(shape)
      .background(bgColor)
      .border(if (isFocused && enabled) 3.dp else 1.dp, borderColor, shape)
      .clickable(
        interactionSource = interactionSource,
        indication = LocalIndication.current,
        enabled = enabled,
        role = Role.Button,
        onClick = onClick
      )
      .padding(contentPadding),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    content = content
  )
}
