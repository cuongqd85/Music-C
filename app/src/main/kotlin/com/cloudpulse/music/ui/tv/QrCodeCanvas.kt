package com.cloudpulse.music.ui.tv

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Crisp high-contrast QR Code composable powered by ZXing `QRCodeWriter`
 * with quiet zone padding for instant scanning from phone cameras across a living room.
 */
@Composable
fun QrCodeCanvas(
  content: String,
  size: Dp = 200.dp,
  modifier: Modifier = Modifier
) {
  val matrix = remember(content) {
    runCatching {
      val hints = mapOf(
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        EncodeHintType.MARGIN to 1
      )
      QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints)
    }.getOrNull()
  }

  Box(
    modifier = modifier
      .size(size)
      .clip(RoundedCornerShape(16.dp))
      .background(Color.White)
      .padding(10.dp),
    contentAlignment = Alignment.Center
  ) {
    if (matrix != null) {
      Canvas(modifier = Modifier.size(size - 20.dp)) {
        val cols = matrix.width
        val rows = matrix.height
        if (cols <= 0 || rows <= 0) return@Canvas
        val cellW = this.size.width / cols.toFloat()
        val cellH = this.size.height / rows.toFloat()
        for (y in 0 until rows) {
          for (x in 0 until cols) {
            if (matrix.get(x, y)) {
              drawRect(
                color = Color(0xFF0A0F14),
                topLeft = Offset(x * cellW, y * cellH),
                size = Size(cellW + 0.5f, cellH + 0.5f)
              )
            }
          }
        }
      }
    }
  }
}
