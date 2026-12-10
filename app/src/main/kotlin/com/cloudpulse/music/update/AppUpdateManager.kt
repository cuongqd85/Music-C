package com.cloudpulse.music.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.cloudpulse.music.BuildConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale

@Serializable
data class AppReleaseInfo(
  val id: String = "",
  @SerialName("version_code") val versionCode: Int,
  @SerialName("version_name") val versionName: String,
  @SerialName("apk_url") val apkUrl: String,
  val sha256: String? = null,
  val changelog: String = "",
  @SerialName("is_mandatory") val isMandatory: Boolean = false,
  @SerialName("created_at") val createdAt: String? = null
)

@Serializable
data class GitHubReleaseAssetDto(
  val name: String = "",
  @SerialName("browser_download_url") val browserDownloadUrl: String = ""
)

@Serializable
data class GitHubReleaseDto(
  val id: Long = 0L,
  @SerialName("tag_name") val tagName: String = "",
  val name: String = "",
  val body: String = "",
  val draft: Boolean = false,
  @SerialName("published_at") val publishedAt: String? = null,
  val assets: List<GitHubReleaseAssetDto> = emptyList()
)

/**
 * Pure-Kotlin version comparison, GitHub Releases JSON parsing & SHA-256 verification helpers
 * (unit-testable on JVM).
 */
object UpdateVerificationHelper {
  private val githubJson = Json { ignoreUnknownKeys = true }
  private val SHA256_LINE_REGEX = Regex("""SHA-?256\s*[:=]\s*([a-fA-F0-9]{64})""", RegexOption.IGNORE_CASE)
  private val VERSION_CODE_REGEX = Regex("""(?:versionCode|version_code|Build)\s*[:=#]?\s*(\d+)""", RegexOption.IGNORE_CASE)

  fun isNewerRelease(currentVersionCode: Int, remote: AppReleaseInfo?): Boolean {
    if (remote == null) return false
    if (remote.apkUrl.isBlank()) return false
    return remote.versionCode > currentVersionCode
  }

  fun isNewerRelease(
    currentVersionCode: Int,
    currentVersionName: String,
    remote: AppReleaseInfo?
  ): Boolean {
    if (remote == null || remote.apkUrl.isBlank()) return false
    if (remote.versionCode > 0) {
      return remote.versionCode > currentVersionCode
    }
    return compareSemanticVersions(remote.versionName, currentVersionName) > 0
  }

  /**
   * Compares two semantic version strings (e.g. `"1.4.0"` vs `"1.3.1"` or `"1.4.0"` vs `"1.4.0-beta"`).
   * Returns positive if [a] > [b], negative if [a] < [b], `0` if equal.
   */
  fun compareSemanticVersions(a: String, b: String): Int {
    val cleanA = a.trim().removePrefix("v").removePrefix("V")
    val cleanB = b.trim().removePrefix("v").removePrefix("V")
    val coreA = cleanA.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val coreB = cleanB.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val maxLen = maxOf(coreA.size, coreB.size)
    for (i in 0 until maxLen) {
      val partA = coreA.getOrElse(i) { 0 }
      val partB = coreB.getOrElse(i) { 0 }
      if (partA != partB) return partA.compareTo(partB)
    }
    val preA = cleanA.substringAfter('-', "")
    val preB = cleanB.substringAfter('-', "")
    return when {
      preA.isEmpty() && preB.isNotEmpty() -> 1
      preA.isNotEmpty() && preB.isEmpty() -> -1
      else -> preA.compareTo(preB, ignoreCase = true)
    }
  }

  /**
   * Parses JSON returned by `GET https://api.github.com/repos/{owner}/{repo}/releases/latest`
   * into an [AppReleaseInfo] by finding the first `.apk` asset and optional `SHA256: ...` / `versionCode: ...`
   * metadata inside the release body.
   */
  fun parseGitHubReleaseJson(rawJson: String): AppReleaseInfo? {
    val dto = runCatching { githubJson.decodeFromString<GitHubReleaseDto>(rawJson) }.getOrNull()
      ?: return null
    if (dto.draft) return null

    val apkAsset = dto.assets.firstOrNull { asset ->
      asset.name.endsWith(".apk", ignoreCase = true) &&
        asset.browserDownloadUrl.startsWith("http", ignoreCase = true)
    } ?: return null

    val cleanVersion = dto.tagName.trim().removePrefix("v").removePrefix("V")
      .ifBlank { dto.name.trim().removePrefix("v").removePrefix("V") }
      .ifBlank { return null }

    val extractedSha = SHA256_LINE_REGEX.find(dto.body)?.groupValues?.getOrNull(1)?.lowercase()
    val extractedCode = VERSION_CODE_REGEX.find(dto.body)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

    return AppReleaseInfo(
      id = "github-${dto.id}",
      versionCode = extractedCode,
      versionName = cleanVersion,
      apkUrl = apkAsset.browserDownloadUrl,
      sha256 = extractedSha,
      changelog = dto.body.trim(),
      isMandatory = false,
      createdAt = dto.publishedAt
    )
  }

  fun computeSha256Hex(bytes: ByteArray): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
    return digest.joinToString("") { "%02x".format(it) }
  }

  fun computeSha256Hex(file: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    FileInputStream(file).use { input ->
      val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
      while (true) {
        val read = input.read(buffer)
        if (read <= 0) break
        md.update(buffer, 0, read)
      }
    }
    return md.digest().joinToString("") { "%02x".format(it) }
  }

  fun verifySha256(actualHex: String, expectedHex: String?): Boolean {
    val expected = expectedHex?.trim().orEmpty()
    if (expected.isBlank()) return true
    return actualHex.trim().equals(expected, ignoreCase = true)
  }

  /**
   * Formats APK download progress without interpolating a raw `%` sign into `String.format`,
   * avoiding `UnknownFormatConversionException` crashes on Android.
   */
  fun formatDownloadProgress(
    progressPercent: Int,
    downloadedBytes: Long,
    totalBytes: Long
  ): String {
    val safePercent = progressPercent.coerceIn(0, 100)
    val dlMb = downloadedBytes.coerceAtLeast(0L) / (1024.0 * 1024.0)
    return if (totalBytes > 0L) {
      val totalMb = totalBytes / (1024.0 * 1024.0)
      val mbPart = String.format(Locale.US, "%.1f / %.1f MB", dlMb, totalMb)
      "$safePercent% ($mbPart)"
    } else {
      val mbPart = String.format(Locale.US, "%.1f MB", dlMb)
      "Đang tải... $mbPart"
    }
  }
}

sealed interface AppUpdateState {
  data object Idle : AppUpdateState
  data object Checking : AppUpdateState
  data class UpToDate(
    val currentVersionName: String,
    val currentVersionCode: Int,
    val remoteVersionName: String? = null,
    val remoteVersionCode: Int? = null,
    val checkedAtEpochMs: Long = System.currentTimeMillis()
  ) : AppUpdateState
  data class UpdateAvailable(val release: AppReleaseInfo) : AppUpdateState
  data class Downloading(
    val release: AppReleaseInfo,
    val progressPercent: Int,
    val downloadedBytes: Long,
    val totalBytes: Long
  ) : AppUpdateState
  data class ReadyToInstall(val release: AppReleaseInfo, val apkFile: File) : AppUpdateState
  data class InstallPermissionRequired(val release: AppReleaseInfo, val apkFile: File) : AppUpdateState
  data class Error(val message: String, val release: AppReleaseInfo? = null) : AppUpdateState
}

/**
 * Handles in-app self-update checks against GitHub Releases API (when `GITHUB_RELEASES_REPO` is configured)
 * with automatic fallback to Supabase `public.app_releases`, streaming APK download with real progress,
 * SHA-256 verification, and FileProvider installation preserving 100% of user data.
 */
class AppUpdateManager(
  context: Context,
  private val supabaseClient: SupabaseClient?,
  private val okHttpClient: OkHttpClient,
  private val currentVersionCode: Int = BuildConfig.VERSION_CODE,
  private val currentVersionName: String = BuildConfig.VERSION_NAME,
  private val githubReleasesRepo: String = BuildConfig.GITHUB_RELEASES_REPO
) {
  private val appContext = context.applicationContext
  private val json = Json { ignoreUnknownKeys = true }
  private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
  val state: StateFlow<AppUpdateState> = _state.asStateFlow()

  private var autoCheckPerformed = false

  suspend fun checkForUpdates(silent: Boolean = false): Result<AppReleaseInfo?> = withContext(Dispatchers.IO) {
    if (silent && autoCheckPerformed) {
      return@withContext Result.success(null)
    }
    autoCheckPerformed = true

    val hasGitHubRepo = githubReleasesRepo.trim().contains("/")
    val hasRestConfig = BuildConfig.SUPABASE_URL.isNotBlank() && BuildConfig.SUPABASE_PUBLISHABLE_KEY.isNotBlank()
    if (!hasGitHubRepo && supabaseClient == null && !hasRestConfig) {
      if (!silent) {
        _state.value = AppUpdateState.Error("Chưa cấu hình GITHUB_RELEASES_REPO hoặc SUPABASE_URL trong local.properties.")
      }
      return@withContext Result.failure(IllegalStateException("Update source is not configured"))
    }

    if (!silent) {
      _state.value = AppUpdateState.Checking
    }

    runCatching {
      val latest = fetchLatestReleaseWithFallback()

      if (UpdateVerificationHelper.isNewerRelease(currentVersionCode, currentVersionName, latest)) {
        val release = requireNotNull(latest)
        _state.value = AppUpdateState.UpdateAvailable(release)
        release
      } else {
        if (!silent) {
          _state.value = AppUpdateState.UpToDate(
            currentVersionName = currentVersionName,
            currentVersionCode = currentVersionCode,
            remoteVersionName = latest?.versionName,
            remoteVersionCode = latest?.versionCode?.takeIf { it > 0 },
            checkedAtEpochMs = System.currentTimeMillis()
          )
        }
        null
      }
    }.onFailure { err ->
      if (!silent) {
        _state.value = AppUpdateState.Error(
          message = "Không thể kiểm tra cập nhật: ${err.localizedMessage ?: "Lỗi mạng hoặc máy chủ phát hành"}"
        )
      }
    }
  }

  private suspend fun fetchLatestReleaseWithFallback(): AppReleaseInfo? {
    // 1. Prefer GitHub Releases API when GITHUB_RELEASES_REPO ("owner/repo") is configured (unlimited free bandwidth)
    val cleanRepo = githubReleasesRepo.trim().removePrefix("https://github.com/").trim('/')
    var githubFailure: Throwable? = null
    if (cleanRepo.contains("/")) {
      val ghResult = runCatching { fetchLatestGitHubRelease(cleanRepo) }
      if (ghResult.isSuccess && ghResult.getOrNull() != null) {
        return ghResult.getOrNull()
      }
      githubFailure = ghResult.exceptionOrNull()
    }

    // 2. Fallback to Supabase `public.app_releases` (SDK first, then direct REST)
    val sdkResult = supabaseClient?.let { client ->
      runCatching {
        client
          .from("app_releases")
          .select {
            order(column = "version_code", order = Order.DESCENDING)
            limit(1)
          }
          .decodeList<AppReleaseInfo>()
          .firstOrNull()
      }
    }
    if (sdkResult != null && sdkResult.isSuccess) {
      return sdkResult.getOrNull()
    }

    // Direct REST fallback via OkHttp (bypasses any SDK/Ktor cache or publishable-key quirks)
    val baseUrl = BuildConfig.SUPABASE_URL.trim().trimEnd('/')
    val apiKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim()
    if (baseUrl.isBlank() || apiKey.isBlank()) {
      (githubFailure ?: sdkResult?.exceptionOrNull())?.let { throw it }
      return null
    }

    val restUrl = "$baseUrl/rest/v1/app_releases?select=*&order=version_code.desc&limit=1"
    val request = Request.Builder()
      .url(restUrl)
      .header("apikey", apiKey)
      .header("Accept", "application/json")
      .header("Cache-Control", "no-cache")
      .apply {
        if (!apiKey.startsWith("sb_publishable_")) {
          header("Authorization", "Bearer $apiKey")
        }
      }
      .get()
      .build()

    okHttpClient.newCall(request).execute().use { response ->
      if (!response.isSuccessful) {
        throw IOException("Máy chủ cập nhật trả về HTTP ${response.code}")
      }
      val body = response.body?.string().orEmpty()
      if (body.isBlank()) return null
      return json.decodeFromString<List<AppReleaseInfo>>(body).firstOrNull()
    }
  }

  private fun fetchLatestGitHubRelease(ownerAndRepo: String): AppReleaseInfo? {
    val request = Request.Builder()
      .url("https://api.github.com/repos/$ownerAndRepo/releases/latest")
      .header("Accept", "application/vnd.github+json")
      .header("User-Agent", "Music-C/$currentVersionName (Android)")
      .header("Cache-Control", "no-cache")
      .get()
      .build()

    okHttpClient.newCall(request).execute().use { response ->
      if (response.code == 404) return null
      if (!response.isSuccessful) {
        throw IOException("GitHub Releases trả về HTTP ${response.code}")
      }
      val body = response.body?.string().orEmpty()
      if (body.isBlank()) return null
      return UpdateVerificationHelper.parseGitHubReleaseJson(body)
    }
  }

  suspend fun downloadAndVerifyApk(release: AppReleaseInfo): Result<File> = withContext(Dispatchers.IO) {
    runCatching {
      val updatesDir = File(appContext.cacheDir, UPDATES_DIR).apply { mkdirs() }
      // Clean stale APKs before starting a new download.
      updatesDir.listFiles()?.forEach { oldFile ->
        runCatching { oldFile.delete() }
      }

      val partFile = File(updatesDir, "cloudpulse-v${release.versionCode}.apk.part")
      val finalFile = File(updatesDir, "cloudpulse-v${release.versionCode}.apk")

      _state.value = AppUpdateState.Downloading(
        release = release,
        progressPercent = 0,
        downloadedBytes = 0L,
        totalBytes = -1L
      )

      val request = Request.Builder()
        .url(release.apkUrl)
        .get()
        .build()

      okHttpClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) {
          throw IOException("Tải bản cập nhật thất bại (HTTP ${response.code})")
        }
        val body = response.body ?: throw IOException("Phản hồi tải APK trống")
        val totalBytes = body.contentLength()
        var downloadedBytes = 0L
        var lastPercent = -1

        body.byteStream().use { input ->
          FileOutputStream(partFile).use { output ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
              val read = input.read(buffer)
              if (read <= 0) break
              output.write(buffer, 0, read)
              downloadedBytes += read
              val percent = if (totalBytes > 0L) {
                ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
              } else {
                0
              }
              if (percent != lastPercent) {
                lastPercent = percent
                _state.value = AppUpdateState.Downloading(
                  release = release,
                  progressPercent = percent,
                  downloadedBytes = downloadedBytes,
                  totalBytes = totalBytes
                )
              }
            }
            output.flush()
          }
        }
      }

      val actualSha = UpdateVerificationHelper.computeSha256Hex(partFile)
      if (!UpdateVerificationHelper.verifySha256(actualSha, release.sha256)) {
        runCatching { partFile.delete() }
        throw IOException(
          "Kiểm tra toàn vẹn SHA-256 không khớp. File tải về có thể bị hỏng, vui lòng thử lại."
        )
      }

      if (finalFile.exists()) finalFile.delete()
      if (!partFile.renameTo(finalFile)) {
        partFile.copyTo(finalFile, overwrite = true)
        partFile.delete()
      }

      if (canInstallPackages()) {
        _state.value = AppUpdateState.ReadyToInstall(release, finalFile)
      } else {
        _state.value = AppUpdateState.InstallPermissionRequired(release, finalFile)
      }
      finalFile
    }.onFailure { err ->
      _state.value = AppUpdateState.Error(
        message = err.localizedMessage ?: "Không thể tải bản cập nhật APK",
        release = release
      )
    }
  }

  fun canInstallPackages(): Boolean = appContext.packageManager.canRequestPackageInstalls()

  fun buildUnknownSourcesSettingsIntent(): Intent =
    Intent(
      Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
      Uri.parse("package:${appContext.packageName}")
    ).apply {
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

  fun launchInstaller(activityContext: Context, release: AppReleaseInfo, apkFile: File): Result<Unit> =
    runCatching {
      if (!canInstallPackages()) {
        _state.value = AppUpdateState.InstallPermissionRequired(release, apkFile)
        activityContext.startActivity(buildUnknownSourcesSettingsIntent())
        return@runCatching
      }

      val contentUri = FileProvider.getUriForFile(
        appContext,
        "${appContext.packageName}.fileprovider",
        apkFile
      )
      val installIntent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(contentUri, APK_MIME_TYPE)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
      activityContext.startActivity(installIntent)
    }.onFailure { err ->
      _state.value = AppUpdateState.Error(
        message = "Không mở được trình cài đặt APK: ${err.localizedMessage}",
        release = release
      )
    }

  fun dismissDialog() {
    val current = _state.value
    if (current is AppUpdateState.UpdateAvailable && current.release.isMandatory) return
    _state.value = AppUpdateState.Idle
  }

  companion object {
    private const val UPDATES_DIR = "updates"
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
  }
}
