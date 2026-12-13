#requires -Version 7.0
[CmdletBinding()]
param([switch]$WaitForHerb,[switch]$WithClient)
$ErrorActionPreference='Stop'
$qa=Join-Path ([IO.Path]::GetTempPath()) ('fishminer-verify-'+[guid]::NewGuid().ToString('N'))
[void][IO.Directory]::CreateDirectory($qa)
$origin='http://127.0.0.1:18082'
$script:server=$null
$script:buildPaths=@()
function Start-VerificationServer {
    $log=Join-Path $qa 'server.log'
    $errors=Join-Path $qa 'error.log'
    $script:server=Start-Process -FilePath 'powershell.exe' -WindowStyle Hidden -PassThru -WorkingDirectory $PSScriptRoot -ArgumentList @('-NoProfile','-ExecutionPolicy','Bypass','-File','.\run.ps1','-Port','18082','-DataDir',('"'+$qa+'"')) -RedirectStandardOutput $log -RedirectStandardError $errors
    $deadline=(Get-Date).AddSeconds(60)
    while ((Get-Date) -lt $deadline -and !$script:server.HasExited) {
        if (Select-String -Path $log -Pattern 'Started LocalDemo in ' -Quiet) {
            $line=(Select-String -Path $log -Pattern 'Starting LocalDemo using Java' | Select-Object -First 1).Line
            if ($line -match 'demo[\\/]target[\\/]([0-9a-f]{32}) ') { $script:buildPaths+=$Matches[1] }
            return
        }
        Start-Sleep -Milliseconds 250
    }
    Get-Content -Tail 8 $errors
    Get-Content -Tail 12 $log
    throw '独立服务未启动，请检查测试端口 18082 和本机依赖。'
}

function Stop-VerificationServer {
    if ($script:server -and !$script:server.HasExited) {
        $script:server.Kill($true)
        $script:server.WaitForExit()
    }
    $script:server=$null
}

try {
    Start-VerificationServer
    . "$PSScriptRoot/smoke.ps1" -WaitForHerb:$WaitForHerb
    if ($WithClient) {
        & node (Join-Path $PSScriptRoot '../frontend/scripts/demo-test.mjs')
        if ($LASTEXITCODE -ne 0) { throw 'Vue 客户端联调失败' }
    }
    $checks.Clear()
    $clients.Clear()
    $clientA=New-SmokeSession
    $html=$clientA.Client.GetStringAsync($origin+'/').GetAwaiter().GetResult()
    $resources=[regex]::Matches($html,'(?:src|href)="(/assets/[a-zA-Z0-9_.-]+)"')
    Assert-Smoke ($resources.Count -ge 2) '首页引用静态文件'
    foreach ($resource in $resources) {
        $file=$clientA.Client.GetByteArrayAsync($origin+$resource.Groups[1].Value).GetAwaiter().GetResult()
        Assert-Smoke ($file.Length -gt 0) '构建文件可读'
    }
    $userA=New-SmokeAccount
    $null=Invoke-SmokeApi $clientA 'auth/session'
    $null=Invoke-SmokeApi $clientA 'auth/register' $userA
    $null=Invoke-SmokeApi $clientA 'auth/login' $userA
    $hero=(Invoke-SmokeApi $clientA 'characters' @{name='星河'} ([guid]::NewGuid())).snapshot
    $key=[guid]::NewGuid()
    $intent=@{type='CULTIVATION';targetCode=$null}
    $start=(Invoke-SmokeApi $clientA 'activities/start' $intent $key).snapshot
    Stop-VerificationServer
    Start-Sleep -Milliseconds 1100
    Start-VerificationServer
    $null=Invoke-SmokeApi $clientA 'characters/me' -Status 401 -Code AUTH_REQUIRED
    $null=Invoke-SmokeApi $clientA 'auth/session'
    $null=Invoke-SmokeApi $clientA 'auth/login' $userA
    $restored=Invoke-SmokeApi $clientA 'game/sync' @{resume=$true}
    Assert-Smoke ($restored.snapshot.characterId -eq $hero.characterId) '重启后角色相同'
    Assert-Smoke ($restored.snapshot.activity.activityId -eq $start.activity.activityId) '重启后活动相同'
    Assert-Smoke ([long]$restored.snapshot.attributes.cultivation -gt 0 -and [double]$restored.offline.totals.'修为' -gt 0) '重启后补算修为和离线报告'
    $replayed=(Invoke-SmokeApi $clientA 'activities/start' $intent $key).snapshot
    Assert-Smoke ($replayed.stateVersion -eq $start.stateVersion) '重启后幂等重放'
    $final=(Invoke-SmokeApi $clientA 'characters/me').snapshot
    Assert-Smoke ($final.stateVersion -eq $restored.snapshot.stateVersion) '幂等重放不修改新存档'
    Write-Output "静态资源及跨进程重启检查通过，共 $($checks.Count) 项断言"
} finally {
    Stop-VerificationServer
    foreach ($entry in $clients) { $entry.Dispose() }
    $base=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot 'target'))
    foreach ($leaf in $script:buildPaths) {
        $build=Join-Path $base $leaf
        if ((Test-Path -LiteralPath $build) -and $leaf -match '^[a-f0-9]{32}$' -and
            [IO.Path]::GetDirectoryName((Resolve-Path -LiteralPath $build).ProviderPath) -eq $base) {
            Remove-Item -LiteralPath $build -Recurse -Force
        }
    }
    $dir=(Resolve-Path -LiteralPath $qa).ProviderPath
    $temp=(Resolve-Path -LiteralPath ([IO.Path]::GetTempPath())).ProviderPath.TrimEnd('\')
    if ([IO.Path]::GetDirectoryName($dir) -eq $temp -and [IO.Path]::GetFileName($dir) -match '^fishminer-verify-[a-f0-9]{32}$') {
        Remove-Item -LiteralPath $dir -Recurse -Force
    }
}
