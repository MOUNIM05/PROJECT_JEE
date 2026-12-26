# Demarre Keycloak et Kafka, puis attribue un mot de passe local aux comptes de demonstration.
# Les mots de passe sont generes une fois dans .local/demo-accounts.json (ignore par Git).
$ErrorActionPreference = 'Stop'
$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$secretsPath = Join-Path $projectRoot '.local\demo-accounts.json'
$accounts = @('alice', 'bob', 'conseiller')

function New-Secret {
    $bytes = New-Object byte[] 18
    $generator = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $generator.GetBytes($bytes) } finally { $generator.Dispose() }
    return [Convert]::ToBase64String($bytes).Replace('+', 'x').Replace('/', 'y')
}

if (-not (Test-Path -LiteralPath $secretsPath)) {
    New-Item -ItemType Directory -Path (Split-Path $secretsPath) -Force | Out-Null
    $created = [ordered]@{ keycloakAdmin = New-Secret }
    foreach ($name in $accounts) { $created[$name] = New-Secret }
    $created | ConvertTo-Json | Set-Content -LiteralPath $secretsPath -Encoding UTF8
}
$secrets = Get-Content -LiteralPath $secretsPath -Raw | ConvertFrom-Json
$env:KEYCLOAK_ADMIN_PASSWORD = $secrets.keycloakAdmin

& docker compose --project-directory $projectRoot up -d
if ($LASTEXITCODE -ne 0) { throw 'Docker Compose a echoue. Verifier que Docker Desktop est demarre.' }

$base = 'http://localhost:8180'
$ready = $false
for ($attempt = 0; $attempt -lt 120; $attempt++) {
    try { Invoke-RestMethod "$base/realms/ebank/.well-known/openid-configuration" -TimeoutSec 3 | Out-Null; $ready = $true; break } catch { Start-Sleep -Seconds 1 }
}
if (-not $ready) { throw 'Keycloak ne repond pas : docker compose logs keycloak' }

$login = @{ grant_type = 'password'; client_id = 'admin-cli'; username = 'admin'; password = $secrets.keycloakAdmin }
$token = (Invoke-RestMethod -Method Post "$base/realms/master/protocol/openid-connect/token" -Body $login).access_token
$headers = @{ Authorization = "Bearer $token" }
foreach ($name in $accounts) {
    $user = @(Invoke-RestMethod "$base/admin/realms/ebank/users?username=$name&exact=true" -Headers $headers)[0]
    if (-not $user) { throw "Compte $name absent du realm ebank." }
    $credential = @{ type = 'password'; temporary = $false; value = $secrets.$name } | ConvertTo-Json
    Invoke-RestMethod -Method Put "$base/admin/realms/ebank/users/$($user.id)/reset-password" -Headers $headers -ContentType 'application/json' -Body $credential | Out-Null
}
Write-Output 'Keycloak : http://localhost:8180 (realm ebank) ; Kafka : localhost:9092.'
Write-Output "Comptes alice, bob (CLIENT) et conseiller (CONSEILLER). Mots de passe : $secretsPath"
