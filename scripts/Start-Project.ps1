param(
    [ValidateSet('demo', 'mysql')][string]$Profile = 'demo',
    [switch]$Build,
    [Alias('Service')][ValidateSet('all','customer-service','ebank-service','discovery-service','gateway-service','mcp-server','ai-agent-service')][string]$SelectedService = 'all'
)
$ErrorActionPreference = 'Stop'
$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
. (Join-Path $PSScriptRoot 'Load-Env.ps1')
if (-not $env:JAVA_HOME -and (Test-Path 'C:\Program Files\Java\jdk-21')) { $env:JAVA_HOME = 'C:\Program Files\Java\jdk-21' }
$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\java.exe' } else { (Get-Command java).Source }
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
    $arguments = @('-Xms64m', '-Xmx256m', '-jar', ('"' + $jar + '"'), "--spring.profiles.active=$Profile")
    $process = Start-Process -FilePath $java -ArgumentList $arguments -WorkingDirectory $projectRoot -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $runPath ($service.name + '.log')) `
        -RedirectStandardError (Join-Path $runPath ($service.name + '.err.log'))
    @{pid=$process.Id; jar=$jar; startedAtUtc=$process.StartTime.ToUniversalTime().ToString('o')} | ConvertTo-Json | Set-Content -LiteralPath $statePath -Encoding UTF8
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
