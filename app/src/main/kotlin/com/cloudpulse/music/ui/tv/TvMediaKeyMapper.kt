package com.cloudpulse.music.ui.tv

/**
 * High-level playback commands mapped from physical Android TV remote media keys.
 */
enum class TvMediaAction {
  PLAY_PAUSE,
  PLAY,
  PAUSE,
  NEXT,
  PREVIOUS,
  FAST_FORWARD,
  REWIND
}

/**
 * Pure-Kotlin mapper from Android `KeyEvent` keyCode + action integers to [TvMediaAction].
 * Triggers strictly on `ACTION_DOWN` so key-up never double-fires playback controls.
 * Supports standard media keys plus TV Remote `CH+ / CH-` (`KEYCODE_CHANNEL_UP` / `DOWN`).
 */
object TvMediaKeyMapper {
  const val ACTION_DOWN = 0
  const val ACTION_UP = 1

  // Standard android.view.KeyEvent constants (kept pure-Kotlin for JVM unit tests)
  const val KEYCODE_MEDIA_PLAY_PAUSE = 85
  const val KEYCODE_MEDIA_NEXT = 87
  const val KEYCODE_MEDIA_PREVIOUS = 88
  const val KEYCODE_MEDIA_REWIND = 89
  const val KEYCODE_MEDIA_FAST_FORWARD = 90
  const val KEYCODE_MEDIA_PLAY = 126
  const val KEYCODE_MEDIA_PAUSE = 127
  const val KEYCODE_CHANNEL_UP = 166
  const val KEYCODE_CHANNEL_DOWN = 167

  fun mapKeyEvent(keyCode: Int, action: Int): TvMediaAction? {
    if (action != ACTION_DOWN) return null
    return when (keyCode) {
      KEYCODE_MEDIA_PLAY_PAUSE -> TvMediaAction.PLAY_PAUSE
      KEYCODE_MEDIA_PLAY -> TvMediaAction.PLAY
      KEYCODE_MEDIA_PAUSE -> TvMediaAction.PAUSE
      KEYCODE_MEDIA_NEXT, KEYCODE_CHANNEL_UP -> TvMediaAction.NEXT
      KEYCODE_MEDIA_PREVIOUS, KEYCODE_CHANNEL_DOWN -> TvMediaAction.PREVIOUS
      KEYCODE_MEDIA_FAST_FORWARD -> TvMediaAction.FAST_FORWARD
      KEYCODE_MEDIA_REWIND -> TvMediaAction.REWIND
      else -> null
    }
  }
}
