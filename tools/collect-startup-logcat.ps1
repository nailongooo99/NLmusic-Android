# 奶龙音乐启动闪退日志收集器：在已启用 USB 调试的设备上执行。
# 只读取 Android 日志，不清除应用数据。日志可能包含其他应用的信息，分享前请先检查。
param(
    [string]$Package = 'com.apple.android.music',
    [int]$CaptureSeconds = 7
)
$ErrorActionPreference = 'Stop'
if (-not (Get-Command adb -ErrorAction SilentlyContinue)) {
    throw '未发现 adb，请先安装 Android SDK platform-tools 并添加到 PATH。'
}
$stamp = Get-Date -Format 'yyyyMMdd_HHmmss'
$folder = Join-Path $PWD "nailong-crash-$stamp"
New-Item -Path $folder -ItemType Directory -Force | Out-Null
& adb devices
& adb logcat -c
& adb shell am force-stop $Package
& adb shell am start -n "$Package/.MainActivity"
Start-Sleep -Seconds ([Math]::Max(1, [Math]::Min(30, $CaptureSeconds)))
& adb logcat -d -v threadtime | Out-File -FilePath (Join-Path $folder 'startup-logcat.txt') -Encoding utf8
& adb logcat -b crash -d -v threadtime | Out-File -FilePath (Join-Path $folder 'crash-buffer.txt') -Encoding utf8
Write-Host "日志已生成：$folder。分享前请检查并去除个人信息。"
