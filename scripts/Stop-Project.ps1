param([ValidateSet('all','customer-service','ebank-service','credit-service','notification-service','discovery-service','gateway-service','mcp-server','ai-agent-service')][string]$Service = 'all')
$ErrorActionPreference = 'Stop'
$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$runPath = Join-Path $projectRoot '.run'
if (-not (Test-Path -LiteralPath $runPath)) { return }
$serviceNames = @('customer-service','ebank-service','credit-service','notification-service','discovery-service','gateway-service','mcp-server','ai-agent-service')
$states = Get-ChildItem -LiteralPath $runPath -Filter '*.json' | Where-Object { $_.BaseName -in $serviceNames }
foreach ($file in $states) {
    if ($Service -ne 'all' -and $file.BaseName -ne $Service) { continue }
    $state = Get-Content -LiteralPath $file.FullName -Raw | ConvertFrom-Json
    $process = Get-Process -Id $state.pid -ErrorAction SilentlyContinue
    if ($process) {
        $expectedJar = Join-Path $projectRoot ($file.BaseName + '\target\' + $file.BaseName + '-1.0.0-SNAPSHOT.jar')
        if ($state.jar -ne $expectedJar -or $process.ProcessName -ne 'java' -or
            [Math]::Abs(($process.StartTime.ToUniversalTime() - [DateTime]::Parse($state.startedAtUtc).ToUniversalTime()).TotalSeconds) -gt 2) {
            throw "Le PID $($state.pid) ne correspond plus au service suivi. Aucun arret effectue."
        }
        Stop-Process -Id $state.pid
        Write-Output "$($file.BaseName) arrete."
    }
    Remove-Item -LiteralPath $file.FullName
}
