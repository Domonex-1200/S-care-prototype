param(
    [string]$EnvironmentFile,
    [Parameter(Mandatory=$true)][string]$PgBin
)
$ErrorActionPreference = 'Stop'
$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
if ([string]::IsNullOrWhiteSpace($EnvironmentFile)) { $EnvironmentFile = Join-Path $projectRoot '.env' }
$aiNames = @('AIPLUS_API_KEY', 'AIPLUS_MODEL', 'AIPLUS_TIMEOUT')
$previousValues = @{}
foreach ($name in $aiNames) { $previousValues[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
try {
    # Read data only; never execute .env contents or echo secrets.
    if (Test-Path -LiteralPath $EnvironmentFile) {
        foreach ($line in Get-Content -LiteralPath $EnvironmentFile) {
            if ($line -match '^\s*(#|$)') { continue }
            $pair = $line.Split('=', 2)
            if ($pair.Length -ne 2 -or $pair[0].Trim() -notin $aiNames) { continue }
            $value = $pair[1].Trim()
            if ($value.Length -ge 2 -and (($value.StartsWith('"') -and $value.EndsWith('"')) -or
                ($value.StartsWith("'") -and $value.EndsWith("'")))) { $value = $value.Substring(1, $value.Length - 2) }
            [Environment]::SetEnvironmentVariable($pair[0].Trim(), $value, 'Process')
        }
    }
    if ([string]::IsNullOrWhiteSpace($env:AIPLUS_API_KEY)) {
        $env:AIPLUS_API_KEY = [Environment]::GetEnvironmentVariable('AIPLUS_API_KEY', 'User')
    }
    if ([string]::IsNullOrWhiteSpace($env:AIPLUS_API_KEY)) { throw 'AIPLUS_API_KEY is missing. Set it in the local .env or server environment; do not pass it as an argument.' }
    if (-not $env:AIPLUS_MODEL) { $env:AIPLUS_MODEL = 'gpt-6-sol' }
    Write-Host 'Verifying the real Tigris gateway using an isolated DB and synthetic workout measurements.'
    & python (Join-Path $projectRoot 'backend\scripts\verify_integrated.py') --pg-bin $PgBin --tigris-live
    if ($LASTEXITCODE -ne 0) { throw 'Tigris verification did not pass. Inspect the sanitized status and local logs.' }
} finally {
    foreach ($name in $aiNames) { [Environment]::SetEnvironmentVariable($name, $previousValues[$name], 'Process') }
}
