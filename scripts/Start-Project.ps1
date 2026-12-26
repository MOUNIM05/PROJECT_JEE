param(
    [ValidateSet('local', 'demo', 'mysql')][string]$Profile = 'local',
    [switch]$Build,
    [switch]$DemoData,
    [switch]$SkipEnvFile,
    [string]$DataDirectory,
    [string]$KeysDirectory,
    [ValidateSet('local','openai','demo')][string]$AiMode,
    [Alias('Service')][ValidateSet('all','customer-service','ebank-service','credit-service','notification-service','discovery-service','gateway-service','mcp-server','ai-agent-service')][string]$SelectedService = 'all'
)
$ErrorActionPreference = 'Stop'
$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
if (-not $SkipEnvFile) { . (Join-Path $PSScriptRoot 'Load-Env.ps1') }
if ($DataDirectory) { $env:APP_DATA_DIR = [IO.Path]::GetFullPath($DataDirectory) }
if ($KeysDirectory) { $env:APP_KEYS_DIR = [IO.Path]::GetFullPath($KeysDirectory) }
if ($AiMode) { $env:AI_MODE = $AiMode }
if (-not $env:JAVA_HOME) {
    $jdk = Get-ChildItem 'C:\Program Files\Java' -Directory -Filter 'jdk-21*' -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($jdk) { $env:JAVA_HOME = $jdk.FullName }
}
# Keycloak et Kafka de scripts/Start-Infra.ps1, sauf configuration explicite dans .env.
if ($null -eq $env:OIDC_ISSUER) { $env:OIDC_ISSUER = 'http://localhost:8180/realms/ebank' }
if ($null -eq $env:EVENTS_ENABLED) { $env:EVENTS_ENABLED = 'true' }
$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\java.exe' } else { (Get-Command java).Source }
if (-not $env:APP_KEYS_DIR) { $env:APP_KEYS_DIR = Join-Path $projectRoot '.local\keys' }
if (-not $env:APP_DATA_DIR) { $env:APP_DATA_DIR = Join-Path $projectRoot '.local\data' }
& $java (Join-Path $PSScriptRoot 'GenerateKeys.java') $env:APP_KEYS_DIR
if ($LASTEXITCODE -ne 0) { throw 'Generation des cles impossible.' }
$runPath = Join-Path $projectRoot '.run'
New-Item -ItemType Directory -Path $runPath -Force | Out-Null
if ($Build) {
    Push-Location $projectRoot
    try {
        & .\mvnw.cmd -B -ntp verify
        if ($LASTEXITCODE -ne 0) { throw 'Compilation ou tests en echec.' }
    } finally { Pop-Location }
}
$services = @(
    @{name='discovery-service'; port=8761},
    @{name='customer-service'; port=8081},
    @{name='ebank-service'; port=8082},
    @{name='credit-service'; port=$(if ($env:CREDIT_SERVICE_PORT) { [int]$env:CREDIT_SERVICE_PORT } else { 18085 })},
    @{name='notification-service'; port=$(if ($env:NOTIFICATION_SERVICE_PORT) { [int]$env:NOTIFICATION_SERVICE_PORT } else { 8085 })},
    @{name='mcp-server'; port=8083},
    @{name='ai-agent-service'; port=8084},
    @{name='gateway-service'; port=8888}
)
foreach ($service in $services) {
    if ($SelectedService -ne 'all' -and $service.name -ne $SelectedService) { continue }
    $jar = Join-Path $projectRoot ($service.name + '\target\' + $service.name + '-1.0.0-SNAPSHOT.jar')
    if (-not (Test-Path -LiteralPath $jar)) { throw "JAR absent pour $($service.name). Relancer avec -Build." }
    $statePath = Join-Path $runPath ($service.name + '.json')
    if (Test-Path -LiteralPath $statePath) {
        $state = Get-Content -LiteralPath $statePath -Raw | ConvertFrom-Json
        if (Get-Process -Id $state.pid -ErrorAction SilentlyContinue) { throw "Un processus est deja suivi pour $($service.name). Utiliser Stop-Project.ps1 avant de relancer." }
    }
    $arguments = @('-Xms64m', '-Xmx256m', '-jar', ('"' + $jar + '"'), "--spring.profiles.active=$Profile", '--app.security.enabled=true')
    # Insere les dossiers et comptes fictifs uniquement si les bases sont vides.
    if ($DemoData) { $arguments += '--app.demo.seed=true' }
    $process = Start-Process -FilePath $java -ArgumentList $arguments -WorkingDirectory $projectRoot -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $runPath ($service.name + '.log')) `
        -RedirectStandardError (Join-Path $runPath ($service.name + '.err.log'))
    @{pid=$process.Id; jar=$jar; startedAtUtc=$process.StartTime.ToUniversalTime().ToString('o'); profile=$Profile; dataDirectory=$env:APP_DATA_DIR} | ConvertTo-Json | Set-Content -LiteralPath $statePath -Encoding UTF8
    $ready = $false
    for ($attempt = 0; $attempt -lt 90; $attempt++) {
        if ($process.HasExited) { throw "$($service.name) s'est arrete. Consulter .run\$($service.name).log et .err.log." }
        try {
            $health = Invoke-RestMethod -Uri "http://127.0.0.1:$($service.port)/actuator/health" -TimeoutSec 2
            if ($health.status -eq 'UP') { $ready = $true; break }
        } catch { }
        Start-Sleep -Seconds 1
    }
    if (-not $ready) { throw "Delai de demarrage depasse pour $($service.name). Consulter .run, puis utiliser Stop-Project.ps1." }
    Write-Output "$($service.name) pret sur le port $($service.port) (PID $($process.Id))."
}
Write-Output 'Attendre la propagation Eureka (jusqu''a 60 s). Gateway : http://localhost:8888 ; Eureka : http://localhost:8761'
