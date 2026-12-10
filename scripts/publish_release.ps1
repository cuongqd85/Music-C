<#
.SYNOPSIS
  Publishes a CloudPulse Music APK release to Supabase Storage (`app-releases`)
  and inserts/updates the release metadata record in `public.app_releases`.

.DESCRIPTION
  Computes the APK's SHA-256 checksum, auto-reads versionCode/versionName from
  app/build.gradle.kts (unless overridden), uploads the APK to Supabase Storage,
  and registers the release so phones running CloudPulse Music immediately detect
  the in-app update.

.EXAMPLE
  .\scripts\publish_release.ps1 -Changelog "- Khắc phục lỗi`n- Tính năng mới"
  (Mặc định phát hành APK debug — cài đè OTA mượt từ các bản trước.)

.EXAMPLE
  .\scripts\publish_release.ps1 -Release -Changelog "Bản Release tối ưu R8"
  (Phát hành app-release.apk đã thu gọn bằng R8. Nếu chưa cấu hình RELEASE_STORE_FILE,
   APK release được ký bằng debug key nên vẫn cài đè OTA được.)
#>

[CmdletBinding()]
param(
  [string]$ApkPath = "",
  [switch]$Release,
  [int]$VersionCode = 0,
  [string]$VersionName = "",
  [string]$Changelog = "Cập nhật tính năng mới và tối ưu hiệu năng.",
  [switch]$Mandatory,
  [string]$SupabaseUrl = "",
  [string]$ServiceRoleKey = $env:SUPABASE_SERVICE_ROLE_KEY,
  [string]$BucketName = "app-releases"
)

$ErrorActionPreference = "Stop"

$repoRoot = Split-Path -Parent $PSScriptRoot
Push-Location $repoRoot
try {
  if ([string]::IsNullOrWhiteSpace($ApkPath)) {
    $ApkPath = if ($Release.IsPresent) {
      "app\build\outputs\apk\release\app-release.apk"
    } else {
      "app\build\outputs\apk\debug\app-debug.apk"
    }
  }
  $buildHint = if ($Release.IsPresent) { "assembleRelease" } else { "assembleDebug" }
  $resolvedApk = if ([System.IO.Path]::IsPathRooted($ApkPath)) { $ApkPath } else { Join-Path $repoRoot $ApkPath }
  if (-not (Test-Path $resolvedApk)) {
    throw "Không tìm thấy file APK tại: $resolvedApk. Hãy biên dịch bằng .\gradlew.bat $buildHint trước."
  }

  # Auto-read versionCode & versionName from app/build.gradle.kts if not specified
  $gradleFile = Join-Path $repoRoot "app\build.gradle.kts"
  $gradleContent = Get-Content -Path $gradleFile -Raw
  if ($VersionCode -le 0) {
    if ($gradleContent -match 'versionCode\s*=\s*(\d+)') {
      $VersionCode = [int]$matches[1]
    } else {
      throw "Không đọc được versionCode từ app/build.gradle.kts. Hãy truyền -VersionCode."
    }
  }
  if ([string]::IsNullOrWhiteSpace($VersionName)) {
    if ($gradleContent -match 'versionName\s*=\s*"([^"]+)"') {
      $VersionName = $matches[1]
    } else {
      throw "Không đọc được versionName từ app/build.gradle.kts. Hãy truyền -VersionName."
    }
  }

  # Auto-read SUPABASE_URL & SUPABASE_SERVICE_ROLE_KEY from local.properties if not specified
  $localPropsPath = Join-Path $repoRoot "local.properties"
  if (Test-Path $localPropsPath) {
    Get-Content $localPropsPath | ForEach-Object {
      if ([string]::IsNullOrWhiteSpace($SupabaseUrl) -and $_ -match '^SUPABASE_URL=(.+)$') {
        $SupabaseUrl = $matches[1].Trim().TrimEnd('/')
      }
      if ([string]::IsNullOrWhiteSpace($ServiceRoleKey) -and $_ -match '^SUPABASE_SERVICE_ROLE_KEY=(.+)$') {
        $ServiceRoleKey = $matches[1].Trim()
      }
    }
  }
  if (-not [string]::IsNullOrWhiteSpace($SupabaseUrl)) {
    $SupabaseUrl = $SupabaseUrl.Trim().TrimEnd('/')
  }

  if ([string]::IsNullOrWhiteSpace($SupabaseUrl)) {
    throw "Thiếu SUPABASE_URL (không thấy trong local.properties và chưa truyền -SupabaseUrl)."
  }

  $fileInfo = Get-Item $resolvedApk
  $sha256 = (Get-FileHash -Path $resolvedApk -Algorithm SHA256).Hash.ToLowerInvariant()
  $safeVersionName = ($VersionName -replace '[^a-zA-Z0-9._-]', '_')
  $objectName = "cloudpulse-v$safeVersionName-vc$VersionCode.apk"
  $publicApkUrl = "$SupabaseUrl/storage/v1/object/public/$BucketName/$objectName"

  Write-Host "==========================================" -ForegroundColor Cyan
  Write-Host " Music-C Release Publisher" -ForegroundColor Cyan
  Write-Host "==========================================" -ForegroundColor Cyan
  Write-Host "Build Type   : $(if ($Release.IsPresent) { 'release (R8)' } else { 'debug' })"
  Write-Host "APK Path     : $resolvedApk ($([Math]::Round($fileInfo.Length / 1MB, 2)) MB)"
  Write-Host "Version      : $VersionName (versionCode = $VersionCode)"
  Write-Host "SHA-256      : $sha256"
  Write-Host "Storage Path : $BucketName/$objectName"
  Write-Host "Public URL   : $publicApkUrl"
  Write-Host ""

  if ([string]::IsNullOrWhiteSpace($ServiceRoleKey) -or $ServiceRoleKey -like "*<*>*") {
    $escapedChangelog = $Changelog.Replace("'", "''")
    $mandatorySql = if ($Mandatory.IsPresent) { "true" } else { "false" }
    Write-Warning "Chưa có SUPABASE_SERVICE_ROLE_KEY thật (hãy lấy Secret / service_role key từ Supabase Dashboard -> Project Settings -> API Keys)."
    Write-Host "1) Thêm 1 dòng vào local.properties: SUPABASE_SERVICE_ROLE_KEY=<key_cua_ban>, rồi chạy:" -ForegroundColor Yellow
    Write-Host "   cd `"$repoRoot`"" -ForegroundColor Yellow
    Write-Host "   .\scripts\publish_release.ps1 -Changelog `"$Changelog`"" -ForegroundColor Yellow
    Write-Host ""
    Write-Host "2) Hoặc upload thủ công file APK vào bucket '$BucketName' với tên '$objectName' rồi chạy SQL:" -ForegroundColor Yellow
    Write-Host @"
INSERT INTO public.app_releases (version_code, version_name, apk_url, sha256, changelog, is_mandatory)
VALUES ($VersionCode, '$VersionName', '$publicApkUrl', '$sha256', '$escapedChangelog', $mandatorySql)
ON CONFLICT (version_code) DO UPDATE
SET version_name = EXCLUDED.version_name,
    apk_url      = EXCLUDED.apk_url,
    sha256       = EXCLUDED.sha256,
    changelog    = EXCLUDED.changelog,
    is_mandatory = EXCLUDED.is_mandatory;
"@
    exit 0
  }

  # 1. Upload APK to Supabase Storage
  Write-Host "[1/2] Đang tải APK lên Supabase Storage ($BucketName/$objectName)..." -ForegroundColor Green
  $uploadUri = "$SupabaseUrl/storage/v1/object/$BucketName/$objectName"
  $uploadHeaders = @{
    "apikey"     = $ServiceRoleKey
    "x-upsert"   = "true"
    "User-Agent" = "CloudPulseReleaseCLI/1.0"
  }
  if (-not $ServiceRoleKey.StartsWith("sb_secret_")) {
    $uploadHeaders["Authorization"] = "Bearer $ServiceRoleKey"
  }
  Invoke-RestMethod `
    -Method Post `
    -Uri $uploadUri `
    -Headers $uploadHeaders `
    -InFile $resolvedApk `
    -ContentType "application/vnd.android.package-archive" | Out-Null

  Write-Host "      Upload thành công!" -ForegroundColor Green

  # 2. Upsert release row in public.app_releases
  Write-Host "[2/2] Đang cập nhật bản ghi public.app_releases..." -ForegroundColor Green
  $restUri = "$SupabaseUrl/rest/v1/app_releases?on_conflict=version_code"
  $restHeaders = @{
    "apikey"       = $ServiceRoleKey
    "Prefer"       = "resolution=merge-duplicates,return=representation"
    "Content-Type" = "application/json; charset=utf-8"
    "User-Agent"   = "CloudPulseReleaseCLI/1.0"
  }
  if (-not $ServiceRoleKey.StartsWith("sb_secret_")) {
    $restHeaders["Authorization"] = "Bearer $ServiceRoleKey"
  }
  $payloadObj = @{
    version_code = $VersionCode
    version_name = $VersionName
    apk_url      = $publicApkUrl
    sha256       = $sha256
    changelog    = $Changelog
    is_mandatory = [bool]$Mandatory.IsPresent
  }
  $payloadJson = [System.Text.Encoding]::UTF8.GetBytes(($payloadObj | ConvertTo-Json -Compress))

  $result = Invoke-RestMethod `
    -Method Post `
    -Uri $restUri `
    -Headers $restHeaders `
    -Body $payloadJson

  Write-Host ""
  Write-Host "PHÁT HÀNH THÀNH CÔNG!" -ForegroundColor Green
  Write-Host "Điện thoại mở Music-C sẽ tự nhận bản cập nhật v$VersionName (code $VersionCode)." -ForegroundColor Green
  $result | ConvertTo-Json -Depth 4
}
finally {
  Pop-Location
}
