package com.cloudpulse.music.ui.tv

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration

/**
 * Detects whether the current Android device is an Android TV / Google TV / TV Box
 * (either via [UiModeManager.currentModeType] or [PackageManager.FEATURE_LEANBACK]),
 * with an optional preview override for testing TV mode on phones and tablets.
 */
object TvModeDetector {
  fun isAndroidTvDevice(context: Context): Boolean {
    val uiModeManager = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    val isTelevisionMode = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION
    val hasLeanback = context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
    return isTelevisionMode || hasLeanback
  }

  fun shouldUseTvUi(
    isTelevisionUiMode: Boolean,
    hasLeanbackFeature: Boolean,
    previewTvModeEnabled: Boolean = false
  ): Boolean = isTelevisionUiMode || hasLeanbackFeature || previewTvModeEnabled
}
