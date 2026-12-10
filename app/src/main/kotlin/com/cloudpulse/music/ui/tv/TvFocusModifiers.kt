package com.cloudpulse.music.ui.tv

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * TV D-Pad focusable card modifier:
 * - Animates scale up to [focusedScale] (default `1.04f`) when focused via Remote D-Pad.
 * - Draws a crisp `2.5.dp` `primary` border and soft glow ONLY when focused.
 */
fun Modifier.tvFocusableCard(
  onClick: () -> Unit,
  enabled: Boolean = true,
  shape: Shape = RoundedCornerShape(16.dp),
  focusedScale: Float = 1.04f,
  borderWidth: Dp = 2.5.dp,
  unfocusedBorderColor: Color = Color.Transparent,
  focusedBorderColor: Color? = null
): Modifier = composed {
  val interactionSource = remember { MutableInteractionSource() }
  val isFocused by interactionSource.collectIsFocusedAsState()
  val scale by animateFloatAsState(
    targetValue = if (isFocused && enabled) focusedScale else 1f,
    animationSpec = tween(durationMillis = 120),
    label = "tvCardScale"
  )
  val activeBorderColor = focusedBorderColor ?: MaterialTheme.colorScheme.primary
  val borderColor by animateColorAsState(
    targetValue = if (isFocused && enabled) activeBorderColor else unfocusedBorderColor,
    animationSpec = tween(durationMillis = 120),
    label = "tvCardBorder"
  )

  this
    .graphicsLayer {
      scaleX = scale
      scaleY = scale
    }
    .then(
      if (isFocused && enabled) {
        Modifier.shadow(
          elevation = 10.dp,
          shape = shape,
          ambientColor = activeBorderColor.copy(alpha = 0.4f),
          spotColor = activeBorderColor.copy(alpha = 0.5f)
        )
      } else {
        Modifier
      }
    )
    .clip(shape)
    .border(
      width = if (isFocused && enabled) borderWidth else if (unfocusedBorderColor != Color.Transparent) 1.dp else 0.dp,
      color = borderColor,
      shape = shape
    )
    .clickable(
      interactionSource = interactionSource,
      indication = LocalIndication.current,
      enabled = enabled,
      role = Role.Button,
      onClick = onClick
    )
}

/**
 * Focus-aware TV Surface Card with clean container tint shift when highlighted by Remote D-Pad.
 * Never draws opaque shadow artifacts on transparent containers.
 */
@Composable
fun TvFocusableSurface(
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  shape: Shape = RoundedCornerShape(16.dp),
  containerColor: Color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.52f),
  focusedContainerColor: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.44f),
  unfocusedBorderColor: Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f),
  focusedScale: Float = 1.03f,
  content: @Composable BoxScope.(isFocused: Boolean) -> Unit
) {
  val interactionSource = remember { MutableInteractionSource() }
  val isFocused by interactionSource.collectIsFocusedAsState()
  val scale by animateFloatAsState(
    targetValue = if (isFocused && enabled) focusedScale else 1f,
    animationSpec = tween(durationMillis = 120),
    label = "tvSurfaceScale"
  )
  val primaryColor = MaterialTheme.colorScheme.primary
  val bgColor by animateColorAsState(
    targetValue = if (isFocused && enabled) focusedContainerColor else containerColor,
    animationSpec = tween(durationMillis = 120),
    label = "tvSurfaceBg"
  )
  val borderColor by animateColorAsState(
    targetValue = if (isFocused && enabled) primaryColor else unfocusedBorderColor,
    animationSpec = tween(durationMillis = 120),
    label = "tvSurfaceBorder"
  )
  val showBorder = (isFocused && enabled) || unfocusedBorderColor.alpha > 0.01f

  Surface(
    modifier = modifier
      .graphicsLayer {
        scaleX = scale
        scaleY = scale
      }
      .then(
        if (isFocused && enabled && bgColor.alpha > 0.1f) {
          Modifier.shadow(
            elevation = 10.dp,
            shape = shape,
            ambientColor = primaryColor.copy(alpha = 0.35f),
            spotColor = primaryColor.copy(alpha = 0.45f)
          )
        } else {
          Modifier
        }
      )
      .clip(shape)
      .clickable(
        interactionSource = interactionSource,
        indication = LocalIndication.current,
        enabled = enabled,
        role = Role.Button,
        onClick = onClick
      ),
    shape = shape,
    color = bgColor,
    border = if (showBorder) BorderStroke(if (isFocused && enabled) 2.5.dp else 1.dp, borderColor) else null
  ) {
    Box(content = { content(isFocused) })
  }
}

/**
 * Compact 10-foot pill button designed for TV D-Pad navigation with crisp focus ring.
 */
@Composable
fun TvActionButton(
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  primary: Boolean = false,
  selected: Boolean = false,
  contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
  content: @Composable RowScope.() -> Unit
) {
  val interactionSource = remember { MutableInteractionSource() }
  val isFocused by interactionSource.collectIsFocusedAsState()
  val scale by animateFloatAsState(
    targetValue = if (isFocused && enabled) 1.05f else 1f,
    animationSpec = tween(durationMillis = 110),
    label = "tvBtnScale"
  )

  val scheme = MaterialTheme.colorScheme
  val bgColor = when {
    !enabled -> scheme.surfaceVariant.copy(alpha = 0.28f)
    primary -> if (isFocused) scheme.primary else scheme.primary.copy(alpha = 0.9f)
    selected -> scheme.primaryContainer
    isFocused -> scheme.primaryContainer.copy(alpha = 0.72f)
    else -> scheme.surfaceVariant.copy(alpha = 0.62f)
  }
  val borderColor = when {
    isFocused && enabled -> if (primary) Color.White else scheme.primary
    selected -> scheme.primary.copy(alpha = 0.68f)
    else -> scheme.outlineVariant.copy(alpha = 0.28f)
  }
  val shape = RoundedCornerShape(12.dp)

  Row(
    modifier = modifier
      .graphicsLayer {
        scaleX = scale
        scaleY = scale
      }
      .clip(shape)
      .background(bgColor)
      .border(if (isFocused && enabled) 2.5.dp else 1.dp, borderColor, shape)
      .clickable(
        interactionSource = interactionSource,
        indication = LocalIndication.current,
        enabled = enabled,
        role = Role.Button,
        onClick = onClick
      )
      .padding(contentPadding),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    content = content
  )
}
