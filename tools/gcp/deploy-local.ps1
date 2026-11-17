param([Parameter(Mandatory=$true)][string]$Project, [switch]$Execute)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$gcloudBin = Join-Path $projectRoot '.build-tools\google-cloud\google-cloud-sdk\bin'
if (Test-Path -LiteralPath (Join-Path $gcloudBin 'gcloud.cmd')) { $env:PATH = $gcloudBin + ';' + $env:PATH }
if (-not (Get-Command gcloud -ErrorAction SilentlyContinue)) { throw 'Install the official Google Cloud CLI first.' }
$env:CLOUDSDK_CONFIG = Join-Path $projectRoot '.build-tools\gcloud-config'
$env:CLOUDSDK_CORE_DISABLE_USAGE_REPORTING = 'true'
$env:PYTHONUTF8 = '1'
$arguments = @((Join-Path $PSScriptRoot 'deploy.py'), '--project', $Project, '--smtp-host', 'smtp.gmail.com')
if ($Execute) {
    $mailFile = Join-Path $projectRoot '.env.smtp'
    if (-not (Test-Path -LiteralPath $mailFile)) { throw 'Complete the local Gmail setup screen first.' }
    $arguments += @('--secrets-env', (Join-Path $projectRoot '.env'), '--secrets-env', $mailFile, '--execute')
}
$nativePython = Join-Path $projectRoot '.build-tools\google-cloud\google-cloud-sdk\platform\bundledpython\python.exe'
if (Test-Path -LiteralPath $nativePython) { & $nativePython @arguments } else { & python @arguments }
if ($LASTEXITCODE -ne 0) { throw 'Deployment did not complete. Check the selected project and Cloud Console operation status.' }
