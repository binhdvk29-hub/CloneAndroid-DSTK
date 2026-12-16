param(
    [switch]$SkipTests,
    [switch]$Upload,
    [string]$Version = ""
)

$ErrorActionPreference = "Stop"
$Root = $PSScriptRoot
Set-Location $Root

if (-not $Version) {
    $gradleText = Get-Content (Join-Path $Root "app\build.gradle.kts") -Raw
    if ($gradleText -match 'versionName\s*=\s*"([^"]+)"') {
        $Version = $matches[1]
    } else {
        $Version = "1.0.0"
    }
}

Write-Host "=== Clone Android pages.dev v$Version Build ===" -ForegroundColor Cyan

function Invoke-GradleSafe([string[]]$GradleArgs) {
    $needsSubst = $Root -match '[^\x00-\x7F]'
    if (-not $needsSubst) {
        & gradle @GradleArgs --no-daemon
        if ($LASTEXITCODE -ne 0) { throw "gradle $($GradleArgs -join ' ') failed" }
        return
    }
    $usedDrives = (Get-PSDrive -PSProvider FileSystem).Name
    $freeLetter = @('Z','Y','X','W','V','U','T','S') | Where-Object { $usedDrives -notcontains $_ } | Select-Object -First 1
    if (-not $freeLetter) { throw "No free drive letter for ASCII subst mapping" }
    $drv = "${freeLetter}:"
    cmd /c "subst $drv `"$Root`"" | Out-Null
    try {
        Push-Location "$drv\"
        & gradle @GradleArgs --no-daemon
        if ($LASTEXITCODE -ne 0) { throw "gradle $($GradleArgs -join ' ') failed" }
    } finally {
        Pop-Location
        cmd /c "subst $drv /D" | Out-Null
    }
}

if (-not $SkipTests) {
    Write-Host "[1/4] Running JVM unit tests (testDebugUnitTest)..." -ForegroundColor Yellow
    Invoke-GradleSafe @("testDebugUnitTest")
}

Write-Host "[2/4] Building Debug APK (assembleDebug)..." -ForegroundColor Yellow
Invoke-GradleSafe @("assembleDebug")

$DistDir = Join-Path $Root "dist"
New-Item -ItemType Directory -Force -Path $DistDir | Out-Null

$SrcApk = Join-Path $Root "app\build\outputs\apk\debug\app-debug.apk"
if (-not (Test-Path $SrcApk)) { throw "APK not found at $SrcApk" }

$OutApk = Join-Path $DistDir "CloneAndroid-v$Version.apk"
Copy-Item -Path $SrcApk -Destination $OutApk -Force

Write-Host "[3/4] Packaging js-bundle.zip (hot JS update)..." -ForegroundColor Yellow
$JsSrc = Join-Path $Root "app\src\main\assets\js\autopilot-template.js"
$OutZip = Join-Path $DistDir "js-bundle.zip"
if (Test-Path $OutZip) { Remove-Item $OutZip -Force }
Compress-Archive -Path $JsSrc -DestinationPath $OutZip -CompressionLevel Optimal

Write-Host "[4/4] Done!" -ForegroundColor Green
Write-Host "  APK: $OutApk"
Write-Host "  JS Bundle: $OutZip"

if ($Upload) {
    $Tag = "v$Version"
    Write-Host "Publishing GitHub Release $Tag..." -ForegroundColor Cyan
    & gh release create $Tag $OutApk $OutZip --title "Clone Android pages.dev $Tag" --notes "Release $Tag (AutoPilot vlmauto-107, Multi-Process WebView, Dynamic Queue + Boss HK)"
    if ($LASTEXITCODE -ne 0) { throw "gh release create failed" }
}
