param([Parameter(Mandatory=$true)][string]$BaseUrl)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$parsedUrl = $null
if (-not [Uri]::TryCreate($BaseUrl, [UriKind]::Absolute, [ref]$parsedUrl) -or
    $parsedUrl.Scheme -ne 'https' -or $parsedUrl.IsLoopback -or $parsedUrl.UserInfo -or
    $parsedUrl.Query -or $parsedUrl.Fragment -or $parsedUrl.AbsolutePath -ne '/') {
    throw 'Specify an HTTPS server origin only, for example https://your-service.run.app.'
}
$url = $parsedUrl.GetLeftPart([UriPartial]::Authority)
$health = Invoke-RestMethod -Uri ($url + '/status/live') -TimeoutSec 30
if ($health.status -ne 'UP') { throw 'The HTTPS server health check failed.' }
$cachedSdk = Join-Path $projectRoot '.build-tools\android-sdk'
if (-not $env:ANDROID_HOME -and (Test-Path -LiteralPath $cachedSdk)) { $env:ANDROID_HOME = $cachedSdk }
$cachedGradle = Join-Path $projectRoot '.build-tools\gradle'
if (-not $env:GRADLE_USER_HOME -and (Test-Path -LiteralPath $cachedGradle)) { $env:GRADLE_USER_HOME = $cachedGradle }
Push-Location (Join-Path $projectRoot 'android')
try {
    & .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug "-PSCARE_BACKEND_BASE_URL=$url" --no-daemon --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'Android build failed.' }
    $destination = Join-Path $projectRoot 'dist\S-care-debug-cloud.apk'
    New-Item -ItemType Directory -Path (Split-Path -Parent $destination) -Force | Out-Null
    Copy-Item -LiteralPath 'app\build\outputs\apk\debug\app-debug.apk' -Destination $destination
    Write-Host "Cloud test APK: $destination"
    Write-Host "Backend: $url"
} finally { Pop-Location }
