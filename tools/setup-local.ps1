param([switch]$Start)
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $projectRoot '.env'
if (-not (Test-Path -LiteralPath $envFile)) {
    $bytes = New-Object byte[] 32
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $rng.GetBytes($bytes)
        $dbPassword = [Convert]::ToHexString($bytes).ToLowerInvariant()
        $rng.GetBytes($bytes)
        $jwtSecret = [Convert]::ToBase64String($bytes)
    } finally { $rng.Dispose() }
    @(
        "POSTGRES_PASSWORD=$dbPassword"
        "JWT_SECRET=$jwtSecret"
        'SCARE_PG_PORT=5432'
        'SCARE_API_PORT=8080'
        'SPRING_PROFILES_ACTIVE=postgresql,mailpit-demo'
    ) | Set-Content -LiteralPath $envFile -Encoding ascii
    Write-Host 'Created local .env with random DB password and a stable JWT key.'
} else { Write-Host 'Using existing .env.' }
if ($Start) {
    Push-Location $projectRoot
    try {
        & docker compose up --build -d
        if ($LASTEXITCODE -ne 0) { throw 'Docker Compose failed. Check Docker Desktop and container logs.' }
    } finally { Pop-Location }
}
