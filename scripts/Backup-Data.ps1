param([string]$DataDirectory, [string]$KeysDirectory)
$ErrorActionPreference = 'Stop'
$projectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
. (Join-Path $PSScriptRoot 'Load-Env.ps1')
if (-not $DataDirectory) { $DataDirectory = if ($env:APP_DATA_DIR) { $env:APP_DATA_DIR } else { Join-Path $projectRoot '.local\data' } }
if (-not $KeysDirectory) { $KeysDirectory = if ($env:APP_KEYS_DIR) { $env:APP_KEYS_DIR } else { Join-Path $projectRoot '.local\keys' } }
$DataDirectory = [IO.Path]::GetFullPath($DataDirectory)
$KeysDirectory = [IO.Path]::GetFullPath($KeysDirectory)
foreach ($service in @('customer-service','ebank-service','credit-service','notification-service','gateway-service')) {
    $statePath = Join-Path $projectRoot ('.run\' + $service + '.json')
    if (Test-Path -LiteralPath $statePath) {
        $state = Get-Content -LiteralPath $statePath -Raw | ConvertFrom-Json
        if (Get-Process -Id $state.pid -ErrorAction SilentlyContinue) { throw 'Arreter les services avec Stop-Project.ps1 avant une sauvegarde coherente.' }
    }
}
if (-not (Test-Path -LiteralPath $DataDirectory)) { throw 'Repertoire de donnees absent.' }
if (-not (Test-Path -LiteralPath $KeysDirectory)) { throw 'Repertoire de cles absent.' }
$destination = Join-Path $projectRoot ('.local\backups\' + (Get-Date -Format 'yyyyMMdd-HHmmss-fff'))
New-Item -ItemType Directory -Path $destination -Force | Out-Null
Copy-Item -LiteralPath $DataDirectory -Destination (Join-Path $destination 'data') -Recurse
Copy-Item -LiteralPath $KeysDirectory -Destination (Join-Path $destination 'keys') -Recurse
Write-Output "Sauvegarde creee : $destination. Elle contient des donnees et cles privees : la conserver dans un emplacement protege."
