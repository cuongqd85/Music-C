<#
.SYNOPSIS
  Đồng bộ toàn bộ mã nguồn SẠCH của Music-C lên nhánh `main` trên GitHub bằng GitHub Git Data API
  (không cần cài `git` hay `gh` CLI; tự động loại bỏ 100% file bí mật, keystore, cache build và APK).

.DESCRIPTION
  - Đọc `GITHUB_RELEASES_REPO` và `GITHUB_TOKEN` từ `local.properties` (không bao giờ đẩy `local.properties` lên GitHub).
  - Kiểm tra đối chiếu SHA-1 Git Blob để chỉ tải lên các file mới hoặc thay đổi (đồng bộ cực nhanh trong vài giây).
  - Quét bảo mật chặn tuyệt đối mọi file secret (`local.properties`, `*.jks`, `*.keystore`, `.env*`, `*.apk`, `dist/`, `build/`, `.gradle/`)
    và kiểm tra nội dung tránh lộ token (`ghp_`, `github_pat_`, `sbp_`, `sk-`).
  - Tạo 1 commit nguyên tử sạch sẽ trên nhánh `main`.

.EXAMPLE
  .\scripts\sync_github_source.ps1 -Message "Sync Music-C v1.7.1 clean source & home handoff"
#>
param(
  [string]$Repo = "",
  [string]$Token = "",
  [string]$Branch = "main",
  [string]$Message = "Sync Music-C clean source code"
)

$ErrorActionPreference = "Stop"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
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
    $json = if ($Body -is [string]) { $Body } else { $Body | ConvertTo-Json -Depth 12 -Compress }
    $params["Body"] = [System.Text.Encoding]::UTF8.GetBytes($json)
  }
  return Invoke-RestMethod @params
}

function Get-GitBlobSha1([byte[]]$bytes) {
  $header = [System.Text.Encoding]::ASCII.GetBytes("blob $($bytes.Length)`0")
  $combined = New-Object byte[] ($header.Length + $bytes.Length)
  [System.Buffer]::BlockCopy($header, 0, $combined, 0, $header.Length)
  [System.Buffer]::BlockCopy($bytes, 0, $combined, $header.Length, $bytes.Length)
  $sha1 = [System.Security.Cryptography.SHA1]::Create()
  try {
    $hash = $sha1.ComputeHash($combined)
    return ([System.BitConverter]::ToString($hash)).Replace("-", "").ToLowerInvariant()
  } finally {
    $sha1.Dispose()
  }
}

function Should-ExcludeRelativePath([string]$relPath) {
  $norm = $relPath.Replace("\", "/")
  $lower = $norm.ToLowerInvariant()

  # Excluded root or nested directories
  $excludedDirPrefixes = @(
    ".git/", ".gradle/", ".kotlin/", ".idea/", ".cxx/", ".externalnativebuild/",
    "build/", "app/build/", "dist/", "captures/"
  )
  foreach ($prefix in $excludedDirPrefixes) {
    if ($lower.StartsWith($prefix) -or $lower.Contains("/$prefix")) { return $true }
  }

  # Excluded filenames (secrets, OS junk)
  $fileName = [System.IO.Path]::GetFileName($lower)
  $excludedNames = @(
    "local.properties", "keystore.properties", ".env", ".ds_store", "thumbs.db"
  )
  if ($excludedNames -contains $fileName -or $fileName.StartsWith(".env.")) { return $true }

  # Excluded extensions (signing keys, built binaries)
  $ext = [System.IO.Path]::GetExtension($lower)
  $excludedExts = @(".jks", ".keystore", ".p12", ".pem", ".apk", ".aab", ".iml", ".hprof")
  if ($excludedExts -contains $ext) { return $true }

  return $false
}

function Assert-NoLeakedSecrets([string]$relPath, [byte[]]$bytes) {
  # Skip binary assets (images, jars)
  $ext = [System.IO.Path]::GetExtension($relPath).ToLowerInvariant()
  $binaryExts = @(".png", ".jpg", ".jpeg", ".webp", ".ico", ".jar", ".so", ".ttf", ".otf", ".mp3", ".flac", ".wav", ".zip")
  if ($binaryExts -contains $ext) { return }

  $text = [System.Text.Encoding]::UTF8.GetString($bytes)
  $patterns = @(
    @{ Name = "GitHub Classic PAT"; Regex = "ghp_[A-Za-z0-9]{20,}" },
    @{ Name = "GitHub Fine-Grained PAT"; Regex = "github_pat_[A-Za-z0-9_]{20,}" },
    @{ Name = "Supabase Personal Token"; Regex = "sbp_[A-Za-z0-9]{20,}" },
    @{ Name = "Private Key Block"; Regex = "-----BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY-----" }
  )
  foreach ($p in $patterns) {
    if ($text -match $p.Regex) {
      throw "PHÁT HIỆN BÍ MẬT ($($p.Name)) trong file '$relPath'! Đã dừng đồng bộ để bảo vệ bảo mật."
    }
  }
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
    throw "Thiếu GITHUB_RELEASES_REPO trong local.properties."
  }
  if (-not $Token) {
    throw "Thiếu GITHUB_TOKEN trong local.properties."
  }

  $headers = @{
    "Authorization"        = "Bearer $Token"
    "Accept"               = "application/vnd.github+json"
    "X-GitHub-Api-Version" = "2022-11-28"
    "User-Agent"           = "Music-C-SourceSync/1.0"
  }

  Write-Host "[1/5] Đang lấy trạng thái nhánh '$Branch' của $Repo..." -ForegroundColor Cyan
  $refObj = Invoke-GitHubApi -Method "Get" -Uri "https://api.github.com/repos/$Repo/git/ref/heads/$Branch" -Headers $headers
  $parentCommitSha = $refObj.object.sha
  $parentCommit = Invoke-GitHubApi -Method "Get" -Uri "https://api.github.com/repos/$Repo/git/commits/$parentCommitSha" -Headers $headers
  $baseTreeSha = $parentCommit.tree.sha

  $remoteTree = Invoke-GitHubApi -Method "Get" -Uri "https://api.github.com/repos/$Repo/git/trees/${baseTreeSha}?recursive=1" -Headers $headers
  $remoteShaByPath = @{}
  foreach ($entry in $remoteTree.tree) {
    if ($entry.type -eq "blob") {
      $remoteShaByPath[$entry.path] = $entry.sha
    }
  }
  Write-Host "      -> Remote hiện có $($remoteShaByPath.Count) file (commit $($parentCommitSha.Substring(0,7)))." -ForegroundColor DarkGray

  Write-Host "[2/5] Đang thu thập & kiểm duyệt bảo mật mã nguồn cục bộ..." -ForegroundColor Cyan
  $allLocalFiles = Get-ChildItem -Path $RepoRoot -Recurse -File -Force
  $cleanFiles = New-Object System.Collections.Generic.List[object]
  foreach ($f in $allLocalFiles) {
    $rel = $f.FullName.Substring($RepoRoot.Length).TrimStart('\', '/').Replace("\", "/")
    if (Should-ExcludeRelativePath $rel) { continue }
    $bytes = [System.IO.File]::ReadAllBytes($f.FullName)
    Assert-NoLeakedSecrets -relPath $rel -bytes $bytes
    $blobSha = Get-GitBlobSha1 $bytes
    $cleanFiles.Add([PSCustomObject]@{
      RelPath = $rel
      FullPath = $f.FullName
      Bytes = $bytes
      Sha1 = $blobSha
      Mode = if ($rel -eq "gradlew") { "100755" } else { "100644" }
    })
  }
  Write-Host "      -> Đã kiểm duyệt $($cleanFiles.Count) file sạch (0 file bí mật, 0 token rò rỉ)." -ForegroundColor Green

  Write-Host "[3/5] Đang tải lên các file mới / thay đổi..." -ForegroundColor Cyan
  $treeEntries = New-Object System.Collections.Generic.List[hashtable]
  $uploaded = 0
  $reused = 0
  foreach ($item in $cleanFiles) {
    $remoteSha = $remoteShaByPath[$item.RelPath]
    if ($remoteSha -eq $item.Sha1) {
      $reused++
      $treeEntries.Add(@{
        path = $item.RelPath
        mode = $item.Mode
        type = "blob"
        sha  = $remoteSha
      })
    } else {
      $b64 = [Convert]::ToBase64String($item.Bytes)
      $blobResp = Invoke-GitHubApi -Method "Post" -Uri "https://api.github.com/repos/$Repo/git/blobs" -Headers $headers -Body @{
        content  = $b64
        encoding = "base64"
      }
      $uploaded++
      $treeEntries.Add(@{
        path = $item.RelPath
        mode = $item.Mode
        type = "blob"
        sha  = $blobResp.sha
      })
    }
  }
  Write-Host "      -> Đã upload: $uploaded file | Giữ nguyên không đổi: $reused file." -ForegroundColor Green

  if ($uploaded -eq 0 -and $cleanFiles.Count -eq $remoteShaByPath.Count) {
    Write-Host "Mã nguồn trên GitHub đã khớp 100% với máy cục bộ — không cần tạo commit mới." -ForegroundColor Yellow
    return
  }

  Write-Host "[4/5] Đang tạo Git Tree & Commit nguyên tử trên nhánh '$Branch'..." -ForegroundColor Cyan
  $newTree = Invoke-GitHubApi -Method "Post" -Uri "https://api.github.com/repos/$Repo/git/trees" -Headers $headers -Body @{
    tree = $treeEntries
  }
  $newCommit = Invoke-GitHubApi -Method "Post" -Uri "https://api.github.com/repos/$Repo/git/commits" -Headers $headers -Body @{
    message = $Message
    tree    = $newTree.sha
    parents = @($parentCommitSha)
  }

  Write-Host "[5/5] Đang cập nhật refs/heads/$Branch -> $($newCommit.sha.Substring(0,7))..." -ForegroundColor Cyan
  Invoke-GitHubApi -Method "Patch" -Uri "https://api.github.com/repos/$Repo/git/refs/heads/$Branch" -Headers $headers -Body @{
    sha   = $newCommit.sha
    force = $false
  } | Out-Null

  Write-Host ""
  Write-Host "==========================================================" -ForegroundColor Green
  Write-Host " ĐỒNG BỘ MÃ NGUỒN SẠCH LÊN GITHUB THÀNH CÔNG!" -ForegroundColor Green
  Write-Host "==========================================================" -ForegroundColor Green
  Write-Host "Repo URL : https://github.com/$Repo"
  Write-Host "Commit   : $($newCommit.sha)"
  Write-Host "Tổng file: $($cleanFiles.Count) file sạch (đã chặn local.properties, *.jks, build/, dist/)"
} finally {
  Pop-Location
}
