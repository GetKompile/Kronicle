# Kronicle Harness Installer (Windows PowerShell)
# Installs Kronicle into $env:USERPROFILE\.kronicle (never modifying .kompile).
$ErrorActionPreference = 'Stop'

$Repo = if ($env:KRONICLE_GITHUB_REPO) { $env:KRONICLE_GITHUB_REPO } else { 'GetKompile/Kronicle' }
$InstallDir = if ($env:KRONICLE_INSTALL_DIR) { $env:KRONICLE_INSTALL_DIR } else { Join-Path $env:USERPROFILE '.kronicle' }
$BaseUrl = if ($env:KRONICLE_BASE_URL) { $env:KRONICLE_BASE_URL } else { "https://github.com/$Repo/releases/latest/download" }

$Asset = 'kronicle-harness-any.zip'
$TmpDir = Join-Path ([System.IO.Path]::GetTempPath()) ("kronicle-install-" + [System.Guid]::NewGuid().ToString('N').Substring(0, 8))
New-Item -ItemType Directory -Force -Path $TmpDir | Out-Null
New-Item -ItemType Directory -Force -Path $InstallDir | Out-Null

try {
    $ZipPath = Join-Path $TmpDir $Asset
    $ShaPath = Join-Path $TmpDir "$Asset.sha256"
    Write-Host "==> Downloading Kronicle Harness from $BaseUrl/$Asset..."
    Invoke-WebRequest -Uri "$BaseUrl/$Asset" -OutFile $ZipPath
    Invoke-WebRequest -Uri "$BaseUrl/$Asset.sha256" -OutFile $ShaPath

    $ExpectedHash = ((Get-Content $ShaPath -Raw).Trim() -split '\s+')[0].ToLowerInvariant()
    $ActualHash = (Get-FileHash -Algorithm SHA256 $ZipPath).Hash.ToLowerInvariant()
    if ($ExpectedHash -ne $ActualHash) {
        throw "SHA-256 mismatch for ${Asset}: expected $ExpectedHash, got $ActualHash"
    }

    $ExtractDir = Join-Path $TmpDir 'extracted'
    Expand-Archive -Path $ZipPath -DestinationPath $ExtractDir -Force
    $TopDir = Get-ChildItem -Path $ExtractDir -Directory | Select-Object -First 1
    Copy-Item -Path (Join-Path $TopDir.FullName '*') -Destination $InstallDir -Recurse -Force
    Write-Host "==> Installed Kronicle into $InstallDir"
} finally {
    Remove-Item -Recurse -Force $TmpDir -ErrorAction SilentlyContinue
}
