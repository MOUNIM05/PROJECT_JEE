param([switch]$Build)
$ErrorActionPreference = 'Stop'
$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
foreach ($service in @('customer-service','ebank-service','credit-service','notification-service','gateway-service','discovery-service','mcp-server','ai-agent-service')) {
    $stateFile = Join-Path $projectRoot ('.run\' + $service + '.json')
    if (Test-Path -LiteralPath $stateFile) {
        $state = Get-Content -LiteralPath $stateFile -Raw | ConvertFrom-Json
        if (Get-Process -Id $state.pid -ErrorAction SilentlyContinue) { throw 'Arreter le projet avant les tests isoles : Stop-Project.ps1.' }
    }
}
$testRoot = Join-Path $projectRoot ('.run\acceptance-' + [Guid]::NewGuid().ToString('N'))
$variables = @('OIDC_ISSUER','EVENTS_ENABLED','APP_DATA_DIR','APP_KEYS_DIR','AI_MODE','UI_TEST_EMAIL','UI_TEST_PASSWORD','UI_ALLOW_SETUP')
$saved = @{}
foreach ($name in $variables) { $saved[$name] = [Environment]::GetEnvironmentVariable($name,'Process') }
Push-Location $projectRoot
try {
    $env:UI_TEST_EMAIL = 'acceptance-' + [Guid]::NewGuid().ToString('N') + '@example.test'
    $env:UI_TEST_PASSWORD = [Guid]::NewGuid().ToString('N') + '!Aa8'
    $env:UI_ALLOW_SETUP = 'true'
    # Ces tests portent sur la session locale : ni Keycloak ni Kafka requis.
    $env:OIDC_ISSUER = ' '; $env:EVENTS_ENABLED = 'false'
    $startArguments = @{Profile='local';DataDirectory=(Join-Path $testRoot 'data');KeysDirectory=(Join-Path $testRoot 'keys');AiMode='local'}
    if ($Build) { $startArguments.Build = $true }
    & (Join-Path $PSScriptRoot 'Start-Project.ps1') @startArguments
    & npm.cmd run test:ui
    if ($LASTEXITCODE -ne 0) { throw 'Les tests navigateur ont echoue.' }
    & (Join-Path $PSScriptRoot 'Stop-Project.ps1')
    $startArguments.Remove('Build')
    & (Join-Path $PSScriptRoot 'Start-Project.ps1') @startArguments
    & npm.cmd run test:ui -- --persistence
    if ($LASTEXITCODE -ne 0) { throw 'La verification de persistance a echoue.' }
    Write-Output 'Tests navigateur et conservation des donnees apres redemarrage reussis.'
} finally {
    & (Join-Path $PSScriptRoot 'Stop-Project.ps1')
    foreach ($name in $variables) { [Environment]::SetEnvironmentVariable($name,$saved[$name],'Process') }
    Pop-Location
}
