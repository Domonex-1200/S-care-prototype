param([string]$EnvironmentFile = (Join-Path $PSScriptRoot '..\.env'))
$ErrorActionPreference = 'Stop'
$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
if (-not (Test-Path -LiteralPath $EnvironmentFile)) { throw 'Run tools/initialize-local.ps1 first.' }
foreach ($line in Get-Content -LiteralPath $EnvironmentFile) {
    if ($line -match '^\s*(#|$)') { continue }
    $pair = $line.Split('=', 2)
    if ($pair.Length -ne 2 -or $pair[0].Trim() -notmatch '^[A-Za-z_][A-Za-z0-9_]*$') { throw 'Invalid .env line.' }
    [Environment]::SetEnvironmentVariable($pair[0].Trim(), $pair[1].Trim(), 'Process')
}
if (-not $env:DB_URL) {
    $pgPort = if ($env:SCARE_PG_PORT) { $env:SCARE_PG_PORT } else { '5432' }
    $env:DB_URL = "jdbc:postgresql://127.0.0.1:$pgPort/scare_db"
}
if (-not $env:DB_USERNAME) { $env:DB_USERNAME = 'scare_user' }
if (-not $env:DB_PASSWORD) { $env:DB_PASSWORD = $env:POSTGRES_PASSWORD }
if (-not $env:SPRING_PROFILES_ACTIVE) { $env:SPRING_PROFILES_ACTIVE = 'postgresql,mailpit-demo' }
if ($env:SCARE_API_PORT) { $env:SERVER_PORT = $env:SCARE_API_PORT }
Push-Location (Join-Path $projectRoot 'backend')
try {
    & .\gradlew.bat bootRun --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'Backend exited with an error.' }
} finally { Pop-Location }
