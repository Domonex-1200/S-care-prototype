param([string]$EnvironmentFile = (Join-Path $PSScriptRoot '..\.env'))
$ErrorActionPreference = 'Stop'
if (Test-Path -LiteralPath $EnvironmentFile) {
    Write-Host 'Existing .env retained.'
    exit 0
}
function New-RandomSecret {
    $bytes = New-Object byte[] 32
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    return [Convert]::ToBase64String($bytes)
}
$password = (New-RandomSecret).Replace('+', 'a').Replace('/', 'b').TrimEnd('=')
$jwt = New-RandomSecret
@"
POSTGRES_PASSWORD=$password
JWT_SECRET=$jwt
SCARE_PG_PORT=5432
SCARE_API_PORT=8080
SPRING_PROFILES_ACTIVE=postgresql,mailpit-demo
"@ | Set-Content -LiteralPath $EnvironmentFile -Encoding ascii
Write-Host 'Created .env with random database and JWT secrets.'
Write-Host 'Run: docker compose up -d --build'
