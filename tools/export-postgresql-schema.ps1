# Run in repository root on Windows PowerShell.
# This is schema-only; no rows, account credentials, or passwords are exported.
# Export is local and is NOT committed automatically.
$ErrorActionPreference = "Stop"
if (-not (Test-Path "compose.postgresql.yml")) { throw "Run this from the S-care repository root." }
New-Item -ItemType Directory -Force "database" | Out-Null
$out = "database/schema-review.sql"
if (Test-Path $out) { throw "$out already exists. Review or move it before re-running." }
# Redirect to a UTF-8 file (avoid PowerShell 5 UTF-16 output).
$bytes = & docker compose -f compose.postgresql.yml exec -T postgres pg_dump --schema-only --no-owner --no-privileges -U scare_user -d scare_db
if ($LASTEXITCODE -ne 0) { throw "pg_dump failed; no schema is approved." }
[System.IO.File]::WriteAllLines((Join-Path (Get-Location).Path $out), [string[]]$bytes, [System.Text.UTF8Encoding]::new($false))
Write-Host "Wrote $out for HUMAN REVIEW only. Do not commit before review."
