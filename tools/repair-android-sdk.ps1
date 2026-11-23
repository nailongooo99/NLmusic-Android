# Windows PowerShell 5.1+.
# Repair the machine-specific Android SDK path without changing any app features.
# Usage:
# powershell -NoProfile -ExecutionPolicy Bypass -File ".\tools\repair-android-sdk.ps1"
# powershell -NoProfile -ExecutionPolicy Bypass -File ".\tools\repair-android-sdk.ps1" -InstallMissing -BuildDebug

[CmdletBinding()]
param(
    [string]$SdkPath = "",
    [switch]$InstallMissing,
    [switch]$BuildDebug
)

$ErrorActionPreference = "Stop"
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$localProperties = Join-Path $projectRoot "local.properties"
$ndkVersion = "27.1.12297006"
$cmakeVersion = "3.22.1"

function Test-AndroidSdkDirectory([string]$Candidate) {
    if ([string]::IsNullOrWhiteSpace($Candidate)) { return $false }
    if (-not (Test-Path -LiteralPath $Candidate -PathType Container)) { return $false }
    foreach ($marker in @("platform-tools", "platforms", "cmdline-tools", "build-tools")) {
        if (Test-Path -LiteralPath (Join-Path $Candidate $marker) -PathType Container) {
            return $true
        }
    }
    return $false
}

$choices = New-Object System.Collections.Generic.List[string]
if (-not [string]::IsNullOrWhiteSpace($SdkPath)) { $choices.Add($SdkPath) }
if ($env:ANDROID_HOME) { $choices.Add($env:ANDROID_HOME) }
if ($env:ANDROID_SDK_ROOT) { $choices.Add($env:ANDROID_SDK_ROOT) }
if ($env:LOCALAPPDATA) { $choices.Add((Join-Path $env:LOCALAPPDATA "Android\Sdk")) }

$selected = $null
foreach ($choice in $choices) {
    if (Test-AndroidSdkDirectory $choice) {
        $selected = (Resolve-Path -LiteralPath $choice).Path
        break
    }
}
if (-not $selected) {
    Write-Host "Cannot find Android SDK automatically."
    Write-Host "Open Android Studio > Tools > SDK Manager and copy Android SDK Location."
    $manual = Read-Host "Enter the Android SDK location (not Android Studio installation folder)"
    if (-not (Test-AndroidSdkDirectory $manual)) {
        throw "Android SDK not found at '$manual'. Install/configure Android SDK first."
    }
    $selected = (Resolve-Path -LiteralPath $manual).Path
}

# local.properties is local-machine configuration; do not put it into source control.
# Forward slashes are accepted on Windows and avoid Java properties backslash escaping.
$normalized = $selected.Replace("\", "/")
if ($normalized -match "[`r`n]") { throw "SDK path contains an invalid newline." }
$previous = @()
if (Test-Path -LiteralPath $localProperties) {
    $previous = @([System.IO.File]::ReadAllLines($localProperties))
}
$otherProperties = @($previous | Where-Object { $_ -notmatch '^\s*sdk\.dir\s*[=:]' })
$newLines = @("sdk.dir=$normalized") + $otherProperties
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllLines($localProperties, [string[]]$newLines, $utf8NoBom)

Write-Host ""
Write-Host "Android SDK location saved to: $localProperties"
Write-Host "SDK: $selected"

$ndkOk = Test-Path -LiteralPath (Join-Path $selected "ndk/$ndkVersion/source.properties")
$cmakeOk = Test-Path -LiteralPath (Join-Path $selected "cmake/$cmakeVersion/source.properties")
$platformOk = (
    (Test-Path -LiteralPath (Join-Path $selected "platforms/android-37/source.properties")) -or
    (Test-Path -LiteralPath (Join-Path $selected "platforms/android-37.0/source.properties"))
)

Write-Host "NDK ${ndkVersion}: $(if ($ndkOk) {'installed'} else {'MISSING'})"
Write-Host "CMake ${cmakeVersion}: $(if ($cmakeOk) {'installed'} else {'MISSING'})"
Write-Host "Android SDK Platform 37: $(if ($platformOk) {'installed'} else {'MISSING'})"

$missing = @()
if (-not $ndkOk) { $missing += "ndk;$ndkVersion" }
if (-not $cmakeOk) { $missing += "cmake;$cmakeVersion" }
if (-not $platformOk) { $missing += "platforms;android-37.0" }

if ($missing.Count -gt 0 -and $InstallMissing) {
    $manager = Join-Path $selected "cmdline-tools/latest/bin/sdkmanager.bat"
    if (-not (Test-Path -LiteralPath $manager)) {
        $alternates = @(Get-ChildItem -Path (Join-Path $selected "cmdline-tools") `
            -Filter "sdkmanager.bat" -File -Recurse -ErrorAction SilentlyContinue)
        if ($alternates.Count -gt 0) { $manager = $alternates[0].FullName }
    }
    if (-not (Test-Path -LiteralPath $manager)) {
        throw "SDK Command-line Tools are missing. Install Android SDK Command-line Tools (latest) using Android Studio > SDK Manager > SDK Tools."
    }
    Write-Host ""
    Write-Host "Installing official SDK packages: $($missing -join ', ')"
    & $manager "--sdk_root=$selected" @missing
    if ($LASTEXITCODE -ne 0) {
        throw "sdkmanager failed with exit code $LASTEXITCODE. Check network, Java runtime, and SDK licenses."
    }
    $ndkOk = Test-Path -LiteralPath (Join-Path $selected "ndk/$ndkVersion/source.properties")
    $cmakeOk = Test-Path -LiteralPath (Join-Path $selected "cmake/$cmakeVersion/source.properties")
    $platformOk = (
        (Test-Path -LiteralPath (Join-Path $selected "platforms/android-37/source.properties")) -or
        (Test-Path -LiteralPath (Join-Path $selected "platforms/android-37.0/source.properties"))
    )
}

if (-not ($ndkOk -and $cmakeOk -and $platformOk)) {
    Write-Warning "Some build dependencies are still missing."
    Write-Host "Install SDK Platform 37, NDK (Side by side) $ndkVersion and CMake $cmakeVersion."
    Write-Host "In Android Studio > Tools > SDK Manager > SDK Tools, enable 'Show Package Details'."
    Write-Host "You can rerun with -InstallMissing if SDK Command-line Tools are installed."
    if ($BuildDebug) {
        throw "Cannot assembleDebug until the required SDK packages are installed."
    }
} else {
    Write-Host ""
    Write-Host "Required SDK/NDK/CMake packages are present."
}

if ($BuildDebug) {
    $gradleWrapper = Join-Path $projectRoot "gradlew.bat"
    if (-not (Test-Path -LiteralPath $gradleWrapper)) {
        throw "Missing project Gradle wrapper: $gradleWrapper"
    }
    Push-Location $projectRoot
    try {
        & $gradleWrapper ":app:assembleDebug" "--console=plain"
        if ($LASTEXITCODE -ne 0) { throw "Gradle assembleDebug failed: exit code $LASTEXITCODE" }
        Write-Host "APK: $(Join-Path $projectRoot 'app/build/outputs/apk/debug/app-debug.apk')"
    } finally {
        Pop-Location
    }
} else {
    Write-Host "Next step: run .\gradlew.bat :app:assembleDebug from the project root."
}
