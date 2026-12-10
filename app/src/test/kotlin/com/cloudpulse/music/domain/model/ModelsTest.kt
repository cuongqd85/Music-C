package com.cloudpulse.music.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ModelsTest {
  @Test
  fun cloudProviderType_mapsDatabaseValuesAccurately() {
    assertEquals(CloudProviderType.GOOGLE_DRIVE, CloudProviderType.fromDb("google_drive"))
    assertEquals(CloudProviderType.ONEDRIVE, CloudProviderType.fromDb("onedrive"))
    assertEquals(CloudProviderType.DROPBOX, CloudProviderType.fromDb("dropbox"))
    assertEquals(CloudProviderType.DIRECT_URL, CloudProviderType.fromDb("unknown_value"))
  }

  @Test
  fun sourceType_mapsDatabaseValuesAccurately() {
    assertEquals(SourceType.FOLDER, SourceType.fromDb("folder"))
    assertEquals(SourceType.DIRECT_URL, SourceType.fromDb("direct_url"))
    assertEquals(SourceType.PLAYLIST_URL, SourceType.fromDb("playlist_url"))
    assertEquals(SourceType.FOLDER, SourceType.fromDb("invalid"))
  }

  @Test
  fun themeMode_resolvesDarkAndAmoledFlagsCorrectly() {
    assertEquals(ThemeMode.SYSTEM, ThemeMode.fromDb("system"))
    assertEquals(ThemeMode.LIGHT, ThemeMode.fromDb("light"))
    assertEquals(ThemeMode.DARK, ThemeMode.fromDb("dark"))
    assertEquals(ThemeMode.AMOLED, ThemeMode.fromDb("amoled"))
    assertEquals(ThemeMode.SYSTEM, ThemeMode.fromDb("unknown"))

    assertEquals(true, ThemeMode.SYSTEM.resolveDarkTheme(systemIsDark = true))
    assertEquals(false, ThemeMode.SYSTEM.resolveDarkTheme(systemIsDark = false))
    assertEquals(false, ThemeMode.LIGHT.resolveDarkTheme(systemIsDark = true))
    assertEquals(true, ThemeMode.DARK.resolveDarkTheme(systemIsDark = false))
    assertEquals(true, ThemeMode.AMOLED.resolveDarkTheme(systemIsDark = false))
    assertEquals(true, ThemeMode.AMOLED.isAmoledBlack)
    assertEquals(false, ThemeMode.DARK.isAmoledBlack)
  }
}
