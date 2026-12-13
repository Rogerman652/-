#requires -Version 5.1
[CmdletBinding()]
param(
    [Parameter(Position=0, Mandatory)]
    [ValidateSet('init','config','env','up','down','backup','restore')]
    [string]$Action,
    [ValidateSet('dev','test','demo')]
    [string]$Mode = 'demo',
    [ValidatePattern('^[0-9]{8}T[0-9]{6}Z$')]
    [string]$BackupId
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
if ($BackupId -and ($Mode -ne 'demo' -or $Action -notin 'restore','down')) {
    throw 'BackupId is only valid for demo restore or for stopping a restored project.'
}
if ($Action -in 'backup','restore' -and $Mode -ne 'demo') { throw 'Only the demo can be archived.' }
if ($Action -eq 'restore' -and !$BackupId) { throw 'Supply -BackupId from a demo backup.' }
if ($Action -eq 'env' -and $Mode -eq 'demo') { throw 'The demo database is internal.' }

function New-LocalSecret {
    $bytes = [byte[]]::new(32)
    $generator = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $generator.GetBytes($bytes) } finally { $generator.Dispose() }
    return [BitConverter]::ToString($bytes).Replace('-','').ToLowerInvariant()
}

function Invoke-LocalDocker {
    & docker @args
    if ($LASTEXITCODE -ne 0) { throw "Docker failed ($LASTEXITCODE)." }
}

function Invoke-LocalCompose {
    Invoke-LocalDocker compose -p $project -f "$PSScriptRoot/compose.yaml" -f $overlay @args
}

function Test-LocalCompose {
    # This branch uses temporary secrets. Do not print the expanded Compose document.
    $model = (Invoke-LocalCompose config --format json) -join [Environment]::NewLine | ConvertFrom-Json
    $services = $model.services
    if ($model.name -ne $project -or $model.volumes.pgdata.name -ne "$($project)_pgdata" -or
        $services.db.environment.POSTGRES_DB -ne $settings.FM_DB -or
        !($services.db.volumes | Where-Object { $_.source -eq 'pgdata' -and $_.target -eq '/var/lib/postgresql/data' }) -or
        !($services.db.volumes | Where-Object { $_.type -eq 'bind' -and $_.read_only -and $_.target -like '*01-roles.sql' })) {
        throw 'Invalid data volume, role initialization or database name.'
    }
    $published = @($services.PSObject.Properties | Where-Object { $_.Value.PSObject.Properties['ports'] })
    if ($published.Count -ne 1) { throw 'Unexpected service exposure.' }
    $ports = @($published[0].Value.ports)
    if ($ports.Count -ne 1 -or $ports[0].host_ip -ne '127.0.0.1') { throw 'Unexpected host binding.' }
    if ($Mode -eq 'demo') {
        $api = $services.api
        if ($published[0].Name -ne 'web' -or $ports[0].published -ne $settings.FM_WEB_PORT -or $ports[0].target -ne 80 -or
            $api.environment.DB_URL -ne 'jdbc:postgresql://db:5432/fishminer_dev' -or
            $api.environment.DB_USERNAME -eq $api.environment.DB_MIGRATION_USERNAME -or
            $api.environment.PSObject.Properties['POSTGRES_PASSWORD'] -or
            !($api.volumes | Where-Object { $_.target -eq '/game-config' -and $_.read_only })) {
            throw 'Unexpected demo route, database identity or configuration mount.'
        }
    } elseif ($published[0].Name -ne 'db' -or $ports[0].published -ne $settings.FM_DB_PORT -or $ports[0].target -ne 5432) {
        throw 'Unexpected database route.'
    }
    Write-Host "$project config OK"
}

$modeKey = $Mode.ToLowerInvariant()
$project = "fishminer-$modeKey"
$secretPath = Join-Path $PSScriptRoot ".env.$modeKey"
$secretNames = @('FM_ADMIN_SECRET','FM_APP_SECRET','FM_MIGRATION_SECRET','FM_CSRF_SECRET')
$settings = @{}
if ($Action -in 'init','config') {
    foreach ($key in $secretNames) { $settings[$key] = New-LocalSecret }
    if ($Action -eq 'init') {
        $lines = foreach ($key in $secretNames) { "$key=$($settings[$key])" }
        $stream = [IO.File]::Open($secretPath, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write)
        try {
            $bytes = [Text.Encoding]::ASCII.GetBytes(($lines -join [Environment]::NewLine))
            $stream.Write($bytes, 0, $bytes.Length)
        } finally { $stream.Dispose() }
        Write-Host "Created $secretPath. Keep this file private."
        return
    }
} else {
    if (!(Test-Path -LiteralPath $secretPath -PathType Leaf)) { throw "Run init -Mode $modeKey first." }
    foreach ($line in [IO.File]::ReadAllLines($secretPath)) {
        if ($line -cnotmatch '^(FM_[A-Z_]+)=([a-f0-9]{64})$' -or $Matches[1] -notin $secretNames) {
            throw 'Invalid local secret file.'
        }
        $settings[$Matches[1]] = $Matches[2]
    }
    if ($settings.Count -ne $secretNames.Count) { throw 'Incomplete local secret file.' }
}

$settings.FM_DB = if ($Mode -eq 'test') { 'fishminer_test' } else { 'fishminer_dev' }
$settings.FM_DB_PORT = if ($Mode -eq 'test') { '5433' } else { '5432' }
$settings.FM_WEB_PORT = '8081'
$settings.FM_GAME_CONFIG = [IO.Path]::GetFullPath("$PSScriptRoot/../game-config")
$overlay = if ($Mode -eq 'demo') { "$PSScriptRoot/compose.web.yaml" } else { "$PSScriptRoot/compose.host.yaml" }
if ($BackupId) {
    $project = "fishminer-restore-$($BackupId.ToLowerInvariant())"
    $settings.FM_WEB_PORT = '8082'
    $settings.FM_GAME_CONFIG = Join-Path $PSScriptRoot "backups/$BackupId/game-config"
}
if ($Action -eq 'env') {
    $env:SPRING_PROFILES_ACTIVE = $modeKey
    $env:DB_URL = "jdbc:postgresql://127.0.0.1:$($settings.FM_DB_PORT)/$($settings.FM_DB)"
    $env:DB_USERNAME = 'fishminer_app'
    $env:DB_PASSWORD = $settings.FM_APP_SECRET
    $env:DB_MIGRATION_USERNAME = 'fishminer_migrator'
    $env:DB_MIGRATION_PASSWORD = $settings.FM_MIGRATION_SECRET
    $env:CSRF_SECRET = $settings.FM_CSRF_SECRET
    $env:GAME_CONFIG_DIR = $settings.FM_GAME_CONFIG
    $env:PUBLIC_ORIGIN = 'http://localhost:5173'
    Write-Host "Selected $($settings.FM_DB) in this process."
    return
}

# Compose prioritizes the shell over .env. Scope all interpolated values to this invocation.
$previous = @{}
try {
    foreach ($key in $settings.Keys) {
        $previous[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
        [Environment]::SetEnvironmentVariable($key, $settings[$key], 'Process')
    }
    switch ($Action) {
        'config' { Test-LocalCompose }
        'up' {
            if ($Mode -eq 'demo') {
                Invoke-LocalCompose up -d --build --wait
                Write-Host 'Open http://localhost:8081'
            } else {
                Invoke-LocalCompose up -d --wait db
            }
        }
        'down' { Invoke-LocalCompose down }
        'backup' { . "$PSScriptRoot/archive.ps1"; New-DemoBackup }
        'restore' { . "$PSScriptRoot/archive.ps1"; Restore-DemoBackup }
    }
} finally {
    foreach ($key in $previous.Keys) {
        [Environment]::SetEnvironmentVariable($key, $previous[$key], 'Process')
    }
}
