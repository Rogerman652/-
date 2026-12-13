# Private helpers for local.ps1. Never accept a database URL or dump destination from the caller.
function Get-DemoContainer([string]$Service) {
    $container = Invoke-LocalCompose ps -q $Service
    if (!$container -or @($container).Count -ne 1 -or $container -notmatch '^[a-f0-9]{12,64}$') {
        throw "Expected one running $Service container for $project."
    }
    return $container
}

function Invoke-DumpStream([string]$Path, [switch]$Restore) {
    # Windows PowerShell's native command redirection re-encodes binary data.
    $container = Get-DemoContainer db
    $process = [Diagnostics.Process]::new()
    $process.StartInfo.FileName = 'docker'
    $process.StartInfo.UseShellExecute = $false
    $process.StartInfo.CreateNoWindow = $true
    if ($Restore) {
        if ($project -notmatch '^fishminer-restore-[0-9]{8}t[0-9]{6}z$') { throw 'Unsafe restore target.' }
        $process.StartInfo.Arguments = "exec -i $container pg_restore -U postgres --exit-on-error --single-transaction -d fishminer_dev"
        $process.StartInfo.RedirectStandardInput = $true
        $file = [IO.File]::OpenRead($Path)
    } else {
        $process.StartInfo.Arguments = "exec $container pg_dump -U postgres -Fc fishminer_dev"
        $process.StartInfo.RedirectStandardOutput = $true
        $file = [IO.File]::Open($Path, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write)
    }
    try {
        [void]$process.Start()
        if ($Restore) {
            try { $file.CopyTo($process.StandardInput.BaseStream) } finally { $process.StandardInput.Close() }
        } else {
            $process.StandardOutput.BaseStream.CopyTo($file)
        }
        $process.WaitForExit()
        if ($process.ExitCode -ne 0) { throw "Database copy failed ($($process.ExitCode))." }
    } finally {
        $file.Dispose()
        $process.Dispose()
    }
}

function Get-DemoFingerprint {
    $sql = Get-Content -LiteralPath "$PSScriptRoot/verify.sql" -Raw
    $rows = Invoke-LocalCompose exec -T db psql -U postgres -XAtq -v ON_ERROR_STOP=1 -d fishminer_dev -c $sql
    return $rows -join '|'
}

function Get-LocalChecksums([string]$Directory) {
    $files = Get-ChildItem -LiteralPath $Directory -File -Recurse -Force | Sort-Object FullName
    foreach ($file in $files) {
        $name = $file.FullName.Substring($Directory.Length + 1).Replace('\','/')
        if ($name -eq 'checksums.sha256') { continue }
        $hash = (Get-FileHash -Algorithm SHA256 -LiteralPath $file.FullName).Hash
        "$hash  $name"
    }
}

function New-DemoBackup {
    if ($project -ne 'fishminer-demo') { throw 'Only the demo can be archived.' }
    $id = [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ')
    $folder = Join-Path $PSScriptRoot "backups/$id"
    $imageIds = @{}
    foreach ($service in 'db','api','web') {
        $imageIds[$service] = Invoke-LocalDocker inspect --format '{{.Image}}' (Get-DemoContainer $service)
    }
    [void](New-Item -ItemType Directory -Path $folder)
    Copy-Item -LiteralPath $settings.FM_GAME_CONFIG -Destination "$folder/game-config" -Recurse
    Invoke-LocalCompose stop api
    try {
        $fingerprint = Get-DemoFingerprint
        Invoke-DumpStream "$folder/data.dump"
        if ($fingerprint -cne (Get-DemoFingerprint)) { throw 'Save changed while copying.' }
    } finally {
        Invoke-LocalCompose start api
    }
    @{id=$id; images=$imageIds; fingerprint=$fingerprint} |
        ConvertTo-Json | Set-Content -Encoding UTF8 -LiteralPath "$folder/state.json"
    Get-LocalChecksums $folder | Set-Content -Encoding UTF8 -LiteralPath "$folder/checksums.sha256"
    Write-Host "BackupId $id"
}

function Restore-DemoBackup {
    $timer = [Diagnostics.Stopwatch]::StartNew()
    $folder = Join-Path $PSScriptRoot "backups/$BackupId"
    $checksums = Get-Content -LiteralPath "$folder/checksums.sha256" -Encoding UTF8
    if (!$checksums -or (Compare-Object $checksums @(Get-LocalChecksums $folder) -CaseSensitive)) {
        throw 'Invalid backup checksum.'
    }
    $state = Get-Content -Raw -Encoding UTF8 -LiteralPath "$folder/state.json" | ConvertFrom-Json
    if ($state.id -cne $BackupId) { throw 'BackupId mismatch.' }
    $images = @{db='postgres:17'; api='fishminer-api:local'; web='fishminer-web:local'}
    foreach ($service in $images.Keys) {
        $actual = Invoke-LocalDocker image inspect --format '{{.Id}}' $images[$service]
        if ($state.images.$service -cne $actual) { throw "Image mismatch for $service." }
    }
    $existing = Invoke-LocalDocker volume ls --format '{{.Name}}' --filter "name=^$($project)_pgdata$"
    if ($existing -or (Invoke-LocalCompose ps --all -q)) { throw 'Restore project already exists.' }
    Invoke-LocalCompose up -d --wait --pull never --no-build db
    $check = 'SELECT (to_regclass(''public.game_world'') IS NULL AND to_regclass(''public.web_session'') IS NULL)::int'
    $empty = Invoke-LocalCompose exec -T db psql -U postgres -XAtq -v ON_ERROR_STOP=1 -d fishminer_dev -c $check
    if ($empty -ne '1') { throw 'Refusing to overwrite an initialized schema.' }
    Invoke-DumpStream "$folder/data.dump" -Restore
    Invoke-LocalCompose exec -T db psql -U postgres -XAtq -v ON_ERROR_STOP=1 -d fishminer_dev -c 'DELETE FROM web_session'
    if ($state.fingerprint -cne (Get-DemoFingerprint)) { throw 'Restored save differs from source.' }
    Invoke-LocalCompose up -d --wait --pull never --no-build
    Write-Host "Verified backup $BackupId in $($timer.Elapsed). Open http://localhost:8082"
}
