# Execute le scenario credit complet sur des bases isolees : Keycloak, Kafka, 8 services et Angular reels.
# Seule l'API Telegram est simulee. Prerequis : Docker demarre, JAR construits, npm ci a la racine et dans frontend/.
$ErrorActionPreference = 'Stop'
$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$testRoot = Join-Path $projectRoot ('.run\credit-' + [Guid]::NewGuid().ToString('N'))
$variables = @('APP_DATA_DIR','APP_KEYS_DIR','AI_MODE','TELEGRAM_ENABLED','TELEGRAM_BOT_TOKEN','TELEGRAM_CHAT_ID','TELEGRAM_API_URL')
$saved = @{}
foreach ($name in $variables) { $saved[$name] = [Environment]::GetEnvironmentVariable($name, 'Process') }
if (Get-NetTCPConnection -LocalPort 4200, 8888 -State Listen -ErrorAction SilentlyContinue) { throw 'Arreter Angular (4200) et le projet (Stop-Project.ps1) avant ce test.' }
$angular = $null
Push-Location $projectRoot
try {
    & (Join-Path $PSScriptRoot 'Start-Infra.ps1')
    $env:TELEGRAM_ENABLED = 'true'; $env:TELEGRAM_BOT_TOKEN = 'jeton-factice'; $env:TELEGRAM_CHAT_ID = ''
    $env:TELEGRAM_API_URL = 'http://127.0.0.1:8099'
    & (Join-Path $PSScriptRoot 'Start-Project.ps1') -DemoData -AiMode local -SkipEnvFile -DataDirectory (Join-Path $testRoot 'data') -KeysDirectory (Join-Path $testRoot 'keys')
    $ng = Join-Path $projectRoot 'frontend\node_modules\@angular\cli\bin\ng.js'
    $angular = Start-Process node -ArgumentList ('"' + $ng + '"'), 'serve' -WorkingDirectory (Join-Path $projectRoot 'frontend') -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $projectRoot '.run\angular.log') -RedirectStandardError (Join-Path $projectRoot '.run\angular.err.log')
    # Sortie redirigee : dans une console cachee, Angular CLI attendrait une reponse a ses questions.
    $ready = $false
    for ($attempt = 0; $attempt -lt 90; $attempt++) {
        try { Invoke-WebRequest 'http://localhost:4200' -UseBasicParsing -TimeoutSec 2 | Out-Null; $ready = $true; break } catch { Start-Sleep -Seconds 1 }
    }
    if (-not $ready) { throw 'Angular ne repond pas : voir .run\angular.log.' }
    & node (Join-Path $PSScriptRoot 'test-credit-e2e.cjs')
    if ($LASTEXITCODE -ne 0) { throw 'Le scenario credit a echoue.' }
} finally {
    if ($angular -and -not $angular.HasExited) { & taskkill /PID $angular.Id /T /F | Out-Null }
    & (Join-Path $PSScriptRoot 'Stop-Project.ps1')
    foreach ($name in $variables) { [Environment]::SetEnvironmentVariable($name, $saved[$name], 'Process') }
    Pop-Location
}
