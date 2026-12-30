package com.cloudpulse.music

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cloudpulse.music.cloud.ShareLinkResolver
import com.cloudpulse.music.data.remote.SupabaseClientProvider
import com.cloudpulse.music.domain.model.ThemeMode
import com.cloudpulse.music.ui.CloudPulseApp
import com.cloudpulse.music.ui.theme.CloudPulseMusicTheme
import com.cloudpulse.music.ui.tv.MusicCTvApp
import com.cloudpulse.music.ui.tv.TvModeDetector
import io.github.jan.supabase.auth.handleDeeplinks
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    val appContainer = (application as CloudPulseApplication).appContainer
    handleIncomingIntent(intent, appContainer)

    enableEdgeToEdge()
    setContent {
      val themeMode by appContainer.playbackPreferences.themeModeFlow
        .collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
      val dynamicColor by appContainer.playbackPreferences.dynamicColorFlow
        .collectAsStateWithLifecycle(initialValue = true)
      val tvPreviewMode by appContainer.playbackPreferences.tvPreviewModeFlow
        .collectAsStateWithLifecycle(initialValue = false)
      val isHardwareTv = remember { TvModeDetector.isAndroidTvDevice(this@MainActivity) }
      val isTvUi = TvModeDetector.shouldUseTvUi(
        isTelevisionUiMode = isHardwareTv,
        hasLeanbackFeature = false,
        previewTvModeEnabled = tvPreviewMode
      )
      val scope = rememberCoroutineScope()
      val systemDark = isSystemInDarkTheme()
      val isDark = if (isTvUi) true else themeMode.resolveDarkTheme(systemDark)

      DisposableEffect(isDark) {
        enableEdgeToEdge(
          statusBarStyle = if (isDark) {
            SystemBarStyle.dark(Color.TRANSPARENT)
          } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
          },
          navigationBarStyle = if (isDark) {
            SystemBarStyle.dark(Color.TRANSPARENT)
          } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
          }
        )
        onDispose {}
      }

      CloudPulseMusicTheme(
        darkTheme = isDark,
        amoledBlack = themeMode.isAmoledBlack,
        dynamicColor = if (isTvUi) false else dynamicColor
      ) {
        Surface(
          modifier = Modifier.fillMaxSize(),
          color = MaterialTheme.colorScheme.background
        ) {
          if (isTvUi) {
            MusicCTvApp(
              appContainer = appContainer,
              isPreviewMode = !isHardwareTv,
              onExitPreviewMode = {
                scope.launch { appContainer.playbackPreferences.saveTvPreviewMode(false) }
              }
            )
          } else {
            CloudPulseApp(appContainer = appContainer)
          }
        }
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    val appContainer = (application as CloudPulseApplication).appContainer
    handleIncomingIntent(intent, appContainer)
  }

  private fun handleIncomingIntent(intent: Intent?, appContainer: com.cloudpulse.music.di.AppContainer) {
    if (intent == null) return

    // Handle "Share" (ACTION_SEND) links from YouTube app, YouTube Music, or browsers
    if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/", ignoreCase = true) == true) {
      val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
      val extractedUrl = ShareLinkResolver.extractFirstUrlFromSharedText(sharedText)
      if (!extractedUrl.isNullOrBlank()) {
        appContainer.offerSharedUrl(extractedUrl)
      }
      intent.removeExtra(Intent.EXTRA_TEXT)
      intent.action = null
      return
    }

    val dataUri = intent.data ?: return
    if (appContainer.googleDriveProvider.onOAuthRedirect(dataUri)) {
      // Prevent re-processing the same OAuth redirect on configuration changes
      intent.data = null
      return
    }
    if (
      dataUri.scheme.equals(SupabaseClientProvider.AUTH_REDIRECT_SCHEME, ignoreCase = true) &&
      dataUri.host.equals(SupabaseClientProvider.AUTH_REDIRECT_HOST, ignoreCase = true)
    ) {
      runCatching { appContainer.supabaseClient?.handleDeeplinks(intent) }
      intent.data = null
    }
  }
}
