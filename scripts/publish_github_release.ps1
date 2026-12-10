<#
.SYNOPSIS
  Publishes Music-C to GitHub Releases AND enables GitHub Pages (/docs) using the official GitHub REST API
  (works directly on Windows PowerShell even without git or gh CLI installed!).

.DESCRIPTION
  Reads GITHUB_RELEASES_REPO ("owner/repo") and GITHUB_TOKEN from local.properties or parameters/env vars:
  1. Ensures the GitHub repository exists (creates a public repo under your account if missing).
  2. Pushes README.md, LICENSE, and the entire docs/ folder (index.html, companion.html, auth-confirmed.html,
     privacy-policy.html, icons/music_c_active.jpg) to branch `main` via GitHub Contents API.
  3. Enables GitHub Pages serving from `main` -> `/docs`.
  4. Creates (or updates) GitHub Release `v<versionName>` with SHA256 release notes and uploads
     `dist/Music-C-v<versionName>.apk` as the downloadable release asset.

.EXAMPLE
  .\scripts\publish_github_release.ps1 -Repo "cuongqd/music-c" -Token "ghp_xxxx"
.EXAMPLE
  .\scripts\publish_github_release.ps1   # reads GITHUB_RELEASES_REPO & GITHUB_TOKEN from local.properties
#>
param(
  [string]$Repo = "",
  [string]$Token = "",
  [string]$Changelog = "- Hỗ trợ 6 kho nhạc Cloud (Google Drive, OneDrive, MEGA AES-128-CTR, MediaFire, Fshare VIP, Dropbox)`n- Đồng bộ Nhẹ & Web Companion (PC) mã hóa E2E AES-256-GCM cho API Keys`n- Tự cập nhật OTA qua GitHub Releases API, Quét lại thư mục (Re-scan) & Thống kê nghe nhạc cá nhân",
  [switch]$SkipBuild,
  [switch]$SkipPagesSync
)

$ErrorActionPreference = "Stop"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$RepoRoot = Resolve-Path (Join-Path $PSScriptRoot "..")
Push-Location $RepoRoot

function Read-LocalProperties([string]$path) {
  $map = @{}
  if (Test-Path $path) {
    Get-Content $path | ForEach-Object {
      $line = $_.Trim()
      if ($line -and -not $line.StartsWith("#") -and $line.Contains("=")) {
        $parts = $line -split "=", 2
        $map[$parts[0].Trim()] = $parts[1].Trim()
      }
    }
  }
  return $map
}

function Invoke-GitHubApi {
  param(
    [string]$Method,
    [string]$Uri,
    [hashtable]$Headers,
    [object]$Body = $null
  )
  $params = @{
    Method      = $Method
    Uri         = $Uri
    Headers     = $Headers
    ContentType = "application/json; charset=utf-8"
  }
  if ($null -ne $Body) {
    $json = if ($Body -is [string]) { $Body } else { $Body | ConvertTo-Json -Depth 10 -Compress }
    $params["Body"] = [System.Text.Encoding]::UTF8.GetBytes($json)
  }
  return Invoke-RestMethod @params
}

function Put-GitHubFile {
  param(
    [string]$OwnerRepo,
    [string]$RepoPath,
    [string]$LocalPath,
    [string]$Message,
    [hashtable]$Headers
  )
  $apiUrl = "https://api.github.com/repos/$OwnerRepo/contents/$RepoPath"
  $existingSha = $null
  try {
    $existing = Invoke-RestMethod -Method Get -Uri $apiUrl -Headers $Headers
    $existingSha = $existing.sha
  } catch {
    # File does not exist yet
  }
  $bytes = [System.IO.File]::ReadAllBytes($LocalPath)
  $b64 = [Convert]::ToBase64String($bytes)
  $payload = @{
    message = $Message
    content = $b64
  }
  if ($existingSha) { $payload["sha"] = $existingSha }
  Invoke-GitHubApi -Method "Put" -Uri $apiUrl -Headers $Headers -Body $payload | Out-Null
}

try {
  $props = Read-LocalProperties (Join-Path $RepoRoot "local.properties")

  if (-not $Repo) { $Repo = $env:GITHUB_RELEASES_REPO }
  if (-not $Repo -and $props.ContainsKey("GITHUB_RELEASES_REPO")) { $Repo = $props["GITHUB_RELEASES_REPO"] }
  $Repo = $Repo.Trim().Replace("https://github.com/", "").Trim("/")

  if (-not $Token) { $Token = $env:GITHUB_TOKEN }
  if (-not $Token -and $props.ContainsKey("GITHUB_TOKEN")) { $Token = $props["GITHUB_TOKEN"] }
  $Token = $Token.Trim()

  if (-not $Repo -or -not $Repo.Contains("/")) {
    throw "Thiếu GITHUB_RELEASES_REPO dạng 'username/ten-repo' (truyền qua -Repo hoặc điền vào local.properties)."
  }
  if (-not $Token) {
    throw "Thiếu GITHUB_TOKEN (Personal Access Token có quyền 'repo'). Truyền qua -Token hoặc điền GITHUB_TOKEN=... vào local.properties."
  }

  $repoParts = $Repo.Split("/")
  $owner = $repoParts[0]
  $repoName = $repoParts[1]

  $headers = @{
    "Authorization"        = "Bearer $Token"
    "Accept"               = "application/vnd.github+json"
    "X-GitHub-Api-Version" = "2022-11-28"
    "User-Agent"           = "Music-C-Publisher/1.4"
  }

  # Read version info
  $gradleText = Get-Content (Join-Path $RepoRoot "app\build.gradle.kts") -Raw
  $versionCode = [int]([regex]::Match($gradleText, 'versionCode\s*=\s*(\d+)').Groups[1].Value)
  $versionName = [regex]::Match($gradleText, 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
  $tagName = "v$versionName"

  # Ensure APK & release notes exist
  $apkPath = Join-Path $RepoRoot "dist\Music-C-v$versionName.apk"
  $notesPath = Join-Path $RepoRoot "dist\release-notes-v$versionName.md"
  if (-not $SkipBuild -or -not (Test-Path $apkPath) -or -not (Test-Path $notesPath)) {
    Write-Host "[1/5] Đang build Release APK (R8) & tính SHA-256..." -ForegroundColor Cyan
    & (Join-Path $PSScriptRoot "build_github_release.ps1") -Changelog $Changelog
    if ($LASTEXITCODE -ne 0) { throw "build_github_release.ps1 thất bại." }
  } else {
    Write-Host "[1/5] Dùng sẵn APK Release tại $apkPath" -ForegroundColor Cyan
  }

  # Step 2: Check or create GitHub repo
  Write-Host "[2/5] Kiểm tra repository github.com/$Repo..." -ForegroundColor Cyan
  $repoExists = $true
  try {
    Invoke-RestMethod -Method Get -Uri "https://api.github.com/repos/$Repo" -Headers $headers | Out-Null
  } catch {
    $repoExists = $false
  }
  if (-not $repoExists) {
    Write-Host "      Chưa có repo '$repoName' -> Đang tạo public repository mới..." -ForegroundColor Yellow
    Invoke-GitHubApi -Method "Post" -Uri "https://api.github.com/user/repos" -Headers $headers -Body @{
      name        = $repoName
      description = "Music-C — Native Android Hi-Res & Multi-Cloud Music Player (Google Drive, OneDrive, MEGA, MediaFire, Fshare, Dropbox)"
      private     = $false
      auto_init   = $true
    } | Out-Null
    Start-Sleep -Seconds 2
  }

  # Step 3: Push docs/ + README + LICENSE & enable GitHub Pages
  if (-not $SkipPagesSync) {
    Write-Host "[3/5] Đang đẩy README.md, LICENSE và thư mục docs/ (GitHub Pages)..." -ForegroundColor Cyan
    $filesToUpload = @(
      @{ Repo = "README.md"; Local = "README.md" },
      @{ Repo = "LICENSE"; Local = "LICENSE" },
      @{ Repo = "docs/index.html"; Local = "docs\index.html" },
      @{ Repo = "docs/companion.html"; Local = "docs\companion.html" },
      @{ Repo = "docs/auth-confirmed.html"; Local = "docs\auth-confirmed.html" },
      @{ Repo = "docs/privacy-policy.html"; Local = "docs\privacy-policy.html" },
      @{ Repo = "docs/icons/music_c_active.jpg"; Local = "docs\icons\music_c_active.jpg" }
    )
    foreach ($f in $filesToUpload) {
      $fullLocal = Join-Path $RepoRoot $f.Local
      if (Test-Path $fullLocal) {
        Write-Host "      -> $($f.Repo)"
        Put-GitHubFile -OwnerRepo $Repo -RepoPath $f.Repo -LocalPath $fullLocal -Message "Publish Music-C ${tagName}: $($f.Repo)" -Headers $headers
      }
    }

    Write-Host "[4/5] Đang kích hoạt GitHub Pages (main -> /docs)..." -ForegroundColor Cyan
    try {
      Invoke-GitHubApi -Method "Post" -Uri "https://api.github.com/repos/$Repo/pages" -Headers $headers -Body @{
        source = @{ branch = "main"; path = "/docs" }
      } | Out-Null
    } catch {
      # Already enabled -> try updating source cleanly
      try {
        Invoke-GitHubApi -Method "Put" -Uri "https://api.github.com/repos/$Repo/pages" -Headers $headers -Body @{
          source = @{ branch = "main"; path = "/docs" }
        } | Out-Null
      } catch {
        Write-Host "      (GitHub Pages đã bật sẵn hoặc sẽ kích hoạt sau vài giây)" -ForegroundColor DarkGray
      }
    }
  } else {
    Write-Host "[3-4/5] Bỏ qua đồng bộ GitHub Pages (-SkipPagesSync)." -ForegroundColor DarkGray
  }

  # Step 5: Create or update GitHub Release and upload APK asset
  Write-Host "[5/5] Đang tạo GitHub Release $tagName và tải lên $apkPath..." -ForegroundColor Cyan
  $releaseNotes = [System.IO.File]::ReadAllText($notesPath, [System.Text.Encoding]::UTF8)

  $release = $null
  try {
    $release = Invoke-RestMethod -Method Get -Uri "https://api.github.com/repos/$Repo/releases/tags/$tagName" -Headers $headers
    $release = Invoke-GitHubApi -Method "Patch" -Uri "https://api.github.com/repos/$Repo/releases/$($release.id)" -Headers $headers -Body @{
      name = "Music-C $tagName"
      body = $releaseNotes
    }
  } catch {
    $release = Invoke-GitHubApi -Method "Post" -Uri "https://api.github.com/repos/$Repo/releases" -Headers $headers -Body @{
      tag_name   = $tagName
      name       = "Music-C $tagName"
      body       = $releaseNotes
      draft      = $false
      prerelease = $false
    }
  }

  $assetName = "Music-C-v$versionName.apk"
  # Delete existing asset with same name if re-uploading
  if ($release.assets) {
    foreach ($old in $release.assets) {
      if ($old.name -eq $assetName) {
        Invoke-RestMethod -Method Delete -Uri "https://api.github.com/repos/$Repo/releases/assets/$($old.id)" -Headers $headers | Out-Null
      }
    }
  }

  $uploadUrl = "https://uploads.github.com/repos/$Repo/releases/$($release.id)/assets?name=$([Uri]::EscapeDataString($assetName))"
  $apkBytes = [System.IO.File]::ReadAllBytes($apkPath)
  $assetRes = Invoke-RestMethod -Method Post -Uri $uploadUrl -Headers $headers -ContentType "application/vnd.android.package-archive" -Body $apkBytes

  Write-Host ""
  Write-Host "==========================================================" -ForegroundColor Green
  Write-Host " PHÁT HÀNH GITHUB RELEASE & GITHUB PAGES THÀNH CÔNG!" -ForegroundColor Green
  Write-Host "==========================================================" -ForegroundColor Green
  Write-Host "Release Page  : $($release.html_url)"
  Write-Host "APK Direct URL: $($assetRes.browser_download_url)"
  Write-Host "Trang chủ Web : https://$owner.github.io/$repoName/"
  Write-Host "Web Companion : https://$owner.github.io/$repoName/companion.html"
  Write-Host "Auth Redirect : https://$owner.github.io/$repoName/auth-confirmed.html"
  Write-Host "Privacy Policy: https://$owner.github.io/$repoName/privacy-policy.html"
}
finally {
  Pop-Location
}
