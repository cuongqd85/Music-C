package com.cloudpulse.music.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.RemoteViews
import com.cloudpulse.music.MainActivity
import com.cloudpulse.music.R
import com.cloudpulse.music.playback.MusicPlaybackService
import java.io.File

/**
 * Lightweight 4x1 / 4x2 Android Home Screen Mini-Player AppWidget for Music-C.
 * Shows current track artwork, title, artist, and Previous / Play-Pause / Next controls.
 */
class MusicWidgetProvider : AppWidgetProvider() {

  override fun onUpdate(
    context: Context,
    appWidgetManager: AppWidgetManager,
    appWidgetIds: IntArray
  ) {
    val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    val title = prefs.getString(KEY_TITLE, null)
    val artist = prefs.getString(KEY_ARTIST, null)
    val artworkUri = prefs.getString(KEY_ARTWORK_URI, null)
    val isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false)

    for (widgetId in appWidgetIds) {
      val views = buildRemoteViews(context, title, artist, artworkUri, isPlaying)
      appWidgetManager.updateAppWidget(widgetId, views)
    }
  }

  override fun onReceive(context: Context, intent: Intent) {
    super.onReceive(context, intent)
    val action = intent.action ?: return
    if (action == ACTION_PREV || action == ACTION_PLAY_PAUSE || action == ACTION_NEXT) {
      val serviceIntent = Intent(context, MusicPlaybackService::class.java).apply {
        this.action = action
      }
      runCatching {
        context.startService(serviceIntent)
      }.onFailure {
        // Fallback: open app if OS background launch restriction prevents starting service while idle
        val launchIntent = Intent(context, MainActivity::class.java).apply {
          flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        runCatching { context.startActivity(launchIntent) }
      }
    }
  }

  companion object {
    const val ACTION_PREV = "com.cloudpulse.music.widget.ACTION_PREV"
    const val ACTION_PLAY_PAUSE = "com.cloudpulse.music.widget.ACTION_PLAY_PAUSE"
    const val ACTION_NEXT = "com.cloudpulse.music.widget.ACTION_NEXT"

    private const val PREFS_NAME = "music_c_widget_state"
    private const val KEY_TITLE = "title"
    private const val KEY_ARTIST = "artist"
    private const val KEY_ARTWORK_URI = "artwork_uri"
    private const val KEY_IS_PLAYING = "is_playing"

    fun updateAllWidgets(
      context: Context,
      title: String?,
      artist: String?,
      artworkUri: String?,
      isPlaying: Boolean
    ) {
      val appContext = context.applicationContext
      appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_TITLE, title)
        .putString(KEY_ARTIST, artist)
        .putString(KEY_ARTWORK_URI, artworkUri)
        .putBoolean(KEY_IS_PLAYING, isPlaying)
        .apply()

      val manager = AppWidgetManager.getInstance(appContext)
      val component = ComponentName(appContext, MusicWidgetProvider::class.java)
      val ids = runCatching { manager.getAppWidgetIds(component) }.getOrDefault(IntArray(0))
      if (ids.isEmpty()) return

      val views = buildRemoteViews(appContext, title, artist, artworkUri, isPlaying)
      for (id in ids) {
        runCatching { manager.updateAppWidget(id, views) }
      }
    }

    private fun buildRemoteViews(
      context: Context,
      title: String?,
      artist: String?,
      artworkUri: String?,
      isPlaying: Boolean
    ): RemoteViews {
      val views = RemoteViews(context.packageName, R.layout.widget_music_player)
      views.setTextViewText(R.id.widget_title, title?.takeIf { it.isNotBlank() } ?: context.getString(R.string.app_name))
      views.setTextViewText(
        R.id.widget_artist,
        artist?.takeIf { it.isNotBlank() } ?: "Chạm để mở trình phát nhạc"
      )
      views.setImageViewResource(
        R.id.widget_btn_play_pause,
        if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
      )

      val bitmap = decodeCompactArtwork(context, artworkUri)
      if (bitmap != null) {
        views.setImageViewBitmap(R.id.widget_artwork, bitmap)
      } else {
        views.setImageViewResource(R.id.widget_artwork, R.mipmap.ic_launcher_round)
      }

      val openAppIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
      val openAppPending = PendingIntent.getActivity(
        context,
        100,
        openAppIntent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
      )
      views.setOnClickPendingIntent(R.id.widget_artwork, openAppPending)
      views.setOnClickPendingIntent(R.id.widget_text_container, openAppPending)

      views.setOnClickPendingIntent(R.id.widget_btn_prev, buildActionPendingIntent(context, ACTION_PREV, 101))
      views.setOnClickPendingIntent(R.id.widget_btn_play_pause, buildActionPendingIntent(context, ACTION_PLAY_PAUSE, 102))
      views.setOnClickPendingIntent(R.id.widget_btn_next, buildActionPendingIntent(context, ACTION_NEXT, 103))
      return views
    }

    private fun buildActionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
      val intent = Intent(context, MusicWidgetProvider::class.java).apply {
        this.action = action
      }
      return PendingIntent.getBroadcast(
        context,
        requestCode,
        intent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
      )
    }

    private fun decodeCompactArtwork(context: Context, uriString: String?): Bitmap? {
      if (uriString.isNullOrBlank()) return null
      return runCatching {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val targetPx = 144

        when {
          uriString.startsWith("file://", ignoreCase = true) -> {
            val file = File(Uri.parse(uriString).path ?: return null)
            if (!file.exists()) return null
            BitmapFactory.decodeFile(file.absolutePath, options)
            options.inSampleSize = computeInSampleSize(options.outWidth, options.outHeight, targetPx)
            options.inJustDecodeBounds = false
            BitmapFactory.decodeFile(file.absolutePath, options)
          }
          uriString.startsWith("content://", ignoreCase = true) -> {
            val uri = Uri.parse(uriString)
            context.contentResolver.openInputStream(uri)?.use {
              BitmapFactory.decodeStream(it, null, options)
            }
            options.inSampleSize = computeInSampleSize(options.outWidth, options.outHeight, targetPx)
            options.inJustDecodeBounds = false
            context.contentResolver.openInputStream(uri)?.use {
              BitmapFactory.decodeStream(it, null, options)
            }
          }
          else -> null
        }
      }.getOrNull()
    }

    private fun computeInSampleSize(width: Int, height: Int, reqSize: Int): Int {
      var sample = 1
      if (width > reqSize || height > reqSize) {
        var halfW = width / 2
        var halfH = height / 2
        while (halfW / sample >= reqSize && halfH / sample >= reqSize) {
          sample *= 2
        }
      }
      return sample.coerceAtLeast(1)
    }
  }
}
