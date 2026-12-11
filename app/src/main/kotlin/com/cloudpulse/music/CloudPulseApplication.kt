package com.cloudpulse.music

import android.app.Application
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.cloudpulse.music.di.AppContainer
import java.io.File

class CloudPulseApplication : Application(), ImageLoaderFactory {
  lateinit var appContainer: AppContainer
    private set

  override fun onCreate() {
    super.onCreate()
    appContainer = AppContainer(this)
  }

  /**
   * Memory-disciplined Coil ImageLoader tuned for 2GB-RAM Android TVs & Phones:
   * - `RGB_565` halves decoded cover-art RAM with zero visible quality loss on album squares.
   * - Caps MemoryCache at 12% on TV (20% on Phone) to avoid GC pauses & LMK background kills.
   * - Ignores short cloud cache headers so album art stays smoothly cached on disk.
   */
  override fun newImageLoader(): ImageLoader {
    val isTv = (getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)?.currentModeType ==
      Configuration.UI_MODE_TYPE_TELEVISION
    return ImageLoader.Builder(this)
      .okHttpClient { appContainer.okHttpClient }
      .allowRgb565(true)
      .crossfade(if (isTv) 100 else 150)
      .respectCacheHeaders(false)
      .memoryCache {
        MemoryCache.Builder(this)
          .maxSizePercent(if (isTv) 0.12 else 0.20)
          .build()
      }
      .diskCache {
        DiskCache.Builder()
          .directory(File(cacheDir, "artwork_disk_cache"))
          .maxSizeBytes(if (isTv) 64L * 1024L * 1024L else 100L * 1024L * 1024L)
          .build()
      }
      .build()
  }
}
