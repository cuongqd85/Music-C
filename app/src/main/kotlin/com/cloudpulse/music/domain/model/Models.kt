package com.cloudpulse.music.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class CloudProviderType(val dbValue: String, val displayName: String) {
  GOOGLE_DRIVE("google_drive", "Google Drive"),
  ONEDRIVE("onedrive", "OneDrive"),
  DROPBOX("dropbox", "Dropbox"),
  MEDIAFIRE("mediafire", "MediaFire"),
  MEGA("mega", "MEGA"),
  FSHARE("fshare", "Fshare"),
  YOUTUBE("youtube", "YouTube"),
  WEBDAV("webdav", "WebDAV / NAS"),
  DIRECT_URL("direct_url", "Link trực tiếp"),
  LOCAL("local", "Bộ nhớ máy");

  companion object {
    fun fromDb(value: String): CloudProviderType =
      entries.firstOrNull { it.dbValue == value } ?: DIRECT_URL
  }
}

@Serializable
enum class SourceType(val dbValue: String) {
  FOLDER("folder"),
  DIRECT_URL("direct_url"),
  PLAYLIST_URL("playlist_url"),
  WEBDAV_FOLDER("webdav_folder"),
  LOCAL_FOLDER("local_folder");

  companion object {
    fun fromDb(value: String): SourceType =
      entries.firstOrNull { it.dbValue == value } ?: FOLDER
  }
}

enum class DownloadState {
  NOT_DOWNLOADED,
  QUEUED,
  DOWNLOADING,
  DOWNLOADED,
  FAILED
}

enum class SyncState {
  SYNCED,
  DIRTY,
  PENDING_DELETE
}

enum class RepeatMode {
  OFF,
  ONE,
  ALL
}

enum class ThemeMode(val dbValue: String, val label: String) {
  SYSTEM("system", "Theo hệ thống"),
  LIGHT("light", "Sáng"),
  DARK("dark", "Tối"),
  AMOLED("amoled", "AMOLED Đen thuần");

  fun resolveDarkTheme(systemIsDark: Boolean): Boolean = when (this) {
    SYSTEM -> systemIsDark
    LIGHT -> false
    DARK, AMOLED -> true
  }

  val isAmoledBlack: Boolean
    get() = this == AMOLED

  companion object {
    fun fromDb(value: String?): ThemeMode =
      entries.firstOrNull { it.dbValue.equals(value?.trim(), ignoreCase = true) } ?: SYSTEM
  }
}
