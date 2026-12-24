# Local review only. Start Docker Desktop, then run from this repo.
$ErrorActionPreference = 'Stop'
function New-LocalSecret {
    $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $bytes=New-Object byte[] 48; $rng.GetBytes($bytes); [Convert]::ToBase64String($bytes) } finally { $rng.Dispose() }
}
Push-Location $PSScriptRoot
try {
    $secretFile=Join-Path $PSScriptRoot '.env.review'
    if (-not (Test-Path -LiteralPath $secretFile)) {
        $lines=@('REVIEW_DB_PASSWORD','REVIEW_JWT_SECRET','REVIEW_HMAC_SECRET') | ForEach-Object { "$_=$(New-LocalSecret)" }
        [IO.File]::WriteAllLines($secretFile,[string[]]$lines)
    }
    docker compose --env-file .env.review -f compose.review.yml up --build -d
    if ($LASTEXITCODE -ne 0) { throw 'Compose failed' }
} finally { Pop-Location }
Write-Host 'Local app: http://localhost:13080 | Local verification mailbox: http://localhost:18025'
Write-Host 'Preserve .env.review privately while using these volumes. Never commit or share it.'
