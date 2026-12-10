<#
.SYNOPSIS
  Builds the R8-minified Release APK for Music-C, copies it to dist/Music-C-v<version>.apk,
  computes SHA-256, and generates ready-to-paste GitHub Release Notes compatible with in-app OTA.

.EXAMPLE
  .\scripts\build_github_release.ps1 -Changelog "- Hỗ trợ GitHub Releases OTA`n- Nút quét lại thư mục"
.EXAMPLE
  .\scripts\build_github_release.ps1 -SkipBuild
#>
param(
  [string]$Changelog = "- Cải thiện hiệu năng và sửa lỗi ổn định.",
  [switch]$SkipBuild
)

$ErrorActionPreference = "Stop"

$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot "..")
Push-Location $RepoRoot

try {
  # Auto-locate portable OpenJDK 17 if JAVA_HOME is not set
  if (-not $env:JAVA_HOME) {
    $portableJdk = Join-Path $env:LOCALAPPDATA "Android\jdk-17"
    if (Test-Path $portableJdk) {
      $env:JAVA_HOME = $portableJdk
      $env:Path = "$env:JAVA_HOME\bin;$env:Path"
    }
  }

  # Read versionCode & versionName from app/build.gradle.kts
  $gradleText = Get-Content (Join-Path $RepoRoot "app\build.gradle.kts") -Raw
  $vcMatch = [regex]::Match($gradleText, 'versionCode\s*=\s*(\d+)')
  $vnMatch = [regex]::Match($gradleText, 'versionName\s*=\s*"([^"]+)"')
  if (-not $vcMatch.Success -or -not $vnMatch.Success) {
    throw "Không đọc được versionCode / versionName trong app/build.gradle.kts"
  }
  $versionCode = [int]$vcMatch.Groups[1].Value
  $versionName = $vnMatch.Groups[1].Value

  # Warn if custom release keystore is not configured yet
  $localPropsPath = Join-Path $RepoRoot "local.properties"
  $hasReleaseKey = $false
  if (Test-Path $localPropsPath) {
    $propsText = Get-Content $localPropsPath -Raw
    if ($propsText -match '(?m)^RELEASE_STORE_FILE\s*=\s*\S+') {
      $hasReleaseKey = $true
    }
  }
  if (-not $hasReleaseKey) {
    Write-Warning "Chưa cấu hình RELEASE_STORE_FILE trong local.properties (APK hiện đang ký bằng debug key cục bộ)."
    Write-Host "  Để ký Release cố định cho người dùng công khai trên GitHub, chạy 1 lần lệnh:" -ForegroundColor Yellow
    Write-Host '  keytool -genkeypair -v -keystore music-c-release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias music-c' -ForegroundColor Yellow
    Write-Host ""
  }

  if (-not $SkipBuild) {
    Write-Host "[1/3] Đang biên dịch Release APK (R8 minify + shrinkResources)..." -ForegroundColor Cyan
    & .\gradlew.bat assembleRelease --no-daemon
    if ($LASTEXITCODE -ne 0) {
      throw "Biên dịch assembleRelease thất bại (exit code $LASTEXITCODE)."
    }
  }

  $releaseApk = Join-Path $RepoRoot "app\build\outputs\apk\release\app-release.apk"
  if (-not (Test-Path $releaseApk)) {
    throw "Không tìm thấy $releaseApk. Hãy chạy lại không có -SkipBuild."
  }

  Write-Host "[2/3] Đang đóng gói vào dist/ và tính mã toàn vẹn SHA-256..." -ForegroundColor Cyan
  $distDir = Join-Path $RepoRoot "dist"
  if (-not (Test-Path $distDir)) {
    New-Item -ItemType Directory -Path $distDir | Out-Null
  }

  $outApkName = "Music-C-v$versionName.apk"
  $outApkPath = Join-Path $distDir $outApkName
  Copy-Item -Path $releaseApk -Destination $outApkPath -Force

  $sizeMb = [Math]::Round((Get-Item $outApkPath).Length / 1MB, 2)
  $sha256 = (Get-FileHash -Path $outApkPath -Algorithm SHA256).Hash.ToLowerInvariant()

  $releaseNotes = @"
## Music-C v$versionName (Build $versionCode)

### Có gì mới / What's New
$Changelog

---
### Thông tin xác thực OTA (Giữ nguyên 2 dòng dưới để app tự kiểm tra cập nhật)
versionCode: $versionCode
SHA256: $sha256

### Hướng dẫn cài đặt
1. Tải file **$outApkName** ($sizeMb MB) bên dưới và cài đặt trên Android 8.0+.
2. Các phiên bản sau chỉ cần mở app -> **Cài đặt -> Kiểm tra cập nhật** để tự động cập nhật giữ nguyên dữ liệu.
"@

  $notesPath = Join-Path $distDir "release-notes-v$versionName.md"
  [System.IO.File]::WriteAllText($notesPath, $releaseNotes, [System.Text.UTF8Encoding]::new($false))

  Write-Host ""
  Write-Host "==========================================" -ForegroundColor Green
  Write-Host " ĐÓNG GÓI GITHUB RELEASE THÀNH CÔNG!" -ForegroundColor Green
  Write-Host "==========================================" -ForegroundColor Green
  Write-Host "Tag đề xuất  : v$versionName"
  Write-Host "APK Release  : $outApkPath ($sizeMb MB)"
  Write-Host "SHA-256      : $sha256"
  Write-Host "Release Notes: $notesPath"
  Write-Host ""
  Write-Host "--- Nội dung dán vào GitHub Release Body ---" -ForegroundColor Cyan
  Write-Host $releaseNotes
}
finally {
  Pop-Location
}
