[CmdletBinding()]
param([switch]$WaitForHerb)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http
$origin = 'http://127.0.0.1:18082'
$checks = [Collections.Generic.List[string]]::new()
$clients = [Collections.Generic.List[System.Net.Http.HttpClient]]::new()

function Assert-Smoke([bool]$passed, [string]$description) {
    if (!$passed) { throw "检查失败 $description" }
    $checks.Add($description)
}

function New-SmokeSession {
    $handler = [System.Net.Http.HttpClientHandler]::new()
    $handler.AllowAutoRedirect = $false
    $handler.UseProxy = $false
    $client = [System.Net.Http.HttpClient]::new($handler)
    $client.Timeout = [TimeSpan]::FromSeconds(20)
    $clients.Add($client)
    return @{ Client=$client; Csrf='' }
}

function Invoke-SmokeApi {
    param(
        $Session, [string]$Path, [hashtable]$Body, [string]$Key,
        [int]$Status=200, [string]$Code='OK', [switch]$WrongOrigin, [switch]$WrongToken
    )
    $method = if ($null -eq $Body) { [Net.Http.HttpMethod]::Get } else { [Net.Http.HttpMethod]::Post }
    $request = [Net.Http.HttpRequestMessage]::new($method, "$origin/api/$Path")
    $response = $null
    try {
        if ($null -ne $Body) {
            $request.Content = [Net.Http.StringContent]::new(($Body | ConvertTo-Json -Depth 8 -Compress), [Text.Encoding]::UTF8, 'application/json')
            $token = if ($WrongToken) { 'invalid' } else { $Session.Csrf }
            $source = if ($WrongOrigin) { 'http://localhost:18082' } else { $origin }
            $request.Headers.Add('Origin', $source)
            $request.Headers.Add('X-CSRF-Token', $token)
            if ($Key) { $request.Headers.Add('Idempotency-Key', $Key) }
        }
        $response = $Session.Client.SendAsync($request).GetAwaiter().GetResult()
        $actual = [int]$response.StatusCode
        Assert-Smoke ($actual -eq $Status) "$Path HTTP $actual / $Status"
        try {
            $parsed = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult() | ConvertFrom-Json
        } catch { throw "$Path 响应格式错误" }
        Assert-Smoke ($parsed.code -ceq $Code) "$Path 预期 $Code"
        Assert-Smoke (![string]::IsNullOrEmpty($parsed.traceId) -and $parsed.serverTimeMs -gt 0) "$Path 响应标识"
        Assert-Smoke ($response.Headers.CacheControl.NoStore -eq $true) "$Path 禁止缓存"
        if ($Code -eq 'OK' -and $Path -in @('auth/session', 'auth/login')) {
            $Session.Csrf = $parsed.data.csrfToken
        }
        return $parsed.data
    } finally {
        if ($response) { $response.Dispose() }
        $request.Dispose()
    }
}

function New-SmokeAccount {
    return @{account=('demo_' + [guid]::NewGuid().ToString('N').Substring(0,16)); password=[guid]::NewGuid().ToString()}
}

try {
    $main = New-SmokeSession
    foreach ($route in @('/', '/inventory')) {
        $page = $main.Client.GetAsync("$origin$route").GetAwaiter().GetResult()
        try {
            Assert-Smoke ([int]$page.StatusCode -eq 200 -and $page.Content.Headers.ContentType.MediaType -eq 'text/html') "页面 $route"
        } finally { $page.Dispose() }
    }
    $user = New-SmokeAccount
    $guest = Invoke-SmokeApi $main 'auth/session'
    Assert-Smoke (!$guest.authenticated -and !!$main.Csrf) '匿名会话'
    $null = Invoke-SmokeApi $main 'characters/me' -Status 401 -Code AUTH_REQUIRED
    $null = Invoke-SmokeApi $main 'auth/register' $user -WrongOrigin -Status 403 -Code CSRF_INVALID
    $null = Invoke-SmokeApi $main 'auth/register' $user -WrongToken -Status 403 -Code CSRF_INVALID
    $first = Invoke-SmokeApi $main 'auth/register' $user
    $null = Invoke-SmokeApi $main 'auth/register' $user -Status 409 -Code ACCOUNT_TAKEN
    $signed = Invoke-SmokeApi $main 'auth/login' $user
    Assert-Smoke ($signed.authenticated -and $guest.csrfToken -cne $main.Csrf) '登录轮换会话'
    Assert-Smoke ($null -eq (Invoke-SmokeApi $main 'characters/me').snapshot) '首次查询无角色'
    $null = Invoke-SmokeApi $main 'characters' @{name='云'} ([guid]::NewGuid()) -Status 400 -Code INVALID_INPUT
    $key = [guid]::NewGuid()
    $created = Invoke-SmokeApi $main 'characters' @{name='青岚'} $key
    $hero = $created.snapshot
    Assert-Smoke ($created.created -and $hero.tools.Count -eq 5 -and !$hero.activity -and $hero.attributes.cultivationPerMinute -eq '66') '建角与初始资产'
    $replay = Invoke-SmokeApi $main 'characters' @{name=' 青岚 '} $key
    Assert-Smoke ($replay.created -and $replay.snapshot.characterId -eq $hero.characterId) '同键同参重放'
    $null = Invoke-SmokeApi $main 'characters' @{name='星河'} $key -Status 409 -Code IDEMPOTENCY_CONFLICT
    $other = Invoke-SmokeApi $main 'characters' @{name='星河'} ([guid]::NewGuid())
    Assert-Smoke (!$other.created -and $other.snapshot.name -eq '青岚') '换键不重置'
    $null = Invoke-SmokeApi $main 'characters/me?worldId=x' -Status 400 -Code INVALID_INPUT
    $null = Invoke-SmokeApi $main 'game/sync' @{quantity='100'} -Status 400 -Code INVALID_INPUT

    $alt = New-SmokeSession
    $altUser = New-SmokeAccount
    $null = Invoke-SmokeApi $alt 'auth/session'
    $null = Invoke-SmokeApi $alt 'auth/register' $altUser
    $null = Invoke-SmokeApi $alt 'auth/login' $altUser
    $same = Invoke-SmokeApi $alt 'characters' @{name='青岚'} $key
    Assert-Smoke ($same.created -and $same.snapshot.characterId -ne $hero.characterId) '同名同键跨账号隔离'
    $null = Invoke-SmokeApi $alt 'auth/logout' @{}
    $null = Invoke-SmokeApi $alt 'auth/session'
    $issued = Invoke-SmokeApi $main 'auth/recovery-code' @{password=$user.password}
    Assert-Smoke ($issued.recoveryCode -and $issued.recoveryCode -cne $first.recoveryCode) '重签'
    $reset = @{account=$user.account; recoveryCode=$first.recoveryCode; newPassword=[guid]::NewGuid().ToString()}
    $null = Invoke-SmokeApi $alt 'auth/recover' $reset -Status 401 -Code INVALID_CREDENTIALS
    $reset.recoveryCode = $issued.recoveryCode
    $rotated = Invoke-SmokeApi $alt 'auth/recover' $reset
    Assert-Smoke ($rotated.recoveryCode -and $rotated.recoveryCode -cne $issued.recoveryCode) '找回后恢复码轮换'
    $null = Invoke-SmokeApi $alt 'auth/recover' $reset -Status 401 -Code INVALID_CREDENTIALS
    $null = Invoke-SmokeApi $main 'characters/me' -Status 401 -Code AUTH_REQUIRED
    $null = Invoke-SmokeApi $main 'auth/session'
    $null = Invoke-SmokeApi $main 'auth/login' $user -Status 401 -Code INVALID_CREDENTIALS
    $user.password = $reset.newPassword
    $null = Invoke-SmokeApi $main 'auth/login' $user
    Assert-Smoke ((Invoke-SmokeApi $main 'characters/me').snapshot.characterId -eq $hero.characterId) '找回原角色'
    Write-Output '身份、建角、重放与账号隔离通过'

    $key = [guid]::NewGuid()
    $target = @{ type='CULTIVATION'; targetCode=$null }
    $start = (Invoke-SmokeApi $main 'activities/start' $target $key).snapshot
    $replay = (Invoke-SmokeApi $main 'activities/start' $target $key).snapshot
    Assert-Smoke ($start.activity.activityId -and $replay.activity.activityId -eq $start.activity.activityId -and $replay.stateVersion -eq $start.stateVersion) '开始活动重放'
    $null = Invoke-SmokeApi $main 'activities/start' @{type='GATHERING';targetCode='凝血草'} $key -Status 409 -Code IDEMPOTENCY_CONFLICT
    $herb = [Uri]::EscapeDataString('凝血草')
    $preview = Invoke-SmokeApi $main "activities/preview?type=GATHERING&targetCode=$herb"
    $inventory = Invoke-SmokeApi $main 'inventory'
    $null = Invoke-SmokeApi $main 'reports?scope=today'
    $view = (Invoke-SmokeApi $main 'characters/me').snapshot
    Assert-Smoke ($preview.available -and $inventory.total -eq 5 -and $view.stateVersion -eq $start.stateVersion -and $view.activity.type -eq 'CULTIVATION') '只读浏览'
    $null = Invoke-SmokeApi $main 'auth/logout' @{}
    $null = Invoke-SmokeApi $main 'auth/session'
    Start-Sleep -Milliseconds 1100
    $null = Invoke-SmokeApi $main 'auth/login' $user
    $sync = (Invoke-SmokeApi $main 'game/sync' @{resume=$true}).snapshot
    Assert-Smoke ([long]$sync.attributes.cultivation -ge 1 -and $sync.activity.activityId -eq $start.activity.activityId) '退出后继续修炼'
    $null = Invoke-SmokeApi $main 'reports?scope=offline'
    $next = (Invoke-SmokeApi $main 'activities/start' @{type='GATHERING';targetCode='凝血草'} ([guid]::NewGuid())).snapshot
    $null = Invoke-SmokeApi $main 'activities/stop' @{activityId=$start.activity.activityId} ([guid]::NewGuid()) -Status 409 -Code ACTIVITY_CHANGED
    Assert-Smoke ($next.activity.type -eq 'GATHERING' -and $next.activity.activityId -ne $start.activity.activityId) '切换活动与拒绝过期停止'
    if ($WaitForHerb) {
        Assert-Smoke ($preview.periodMs -ge 1 -and $preview.periodMs -le 60000) '首轮采药周期'
        Start-Sleep -Milliseconds ([int]$preview.periodMs + 200)
        $null = Invoke-SmokeApi $main 'game/sync' @{}
        $bag = Invoke-SmokeApi $main "inventory?name=$herb"
        Assert-Smoke ($bag.total -eq 1 -and [long]$bag.items[0].quantity -ge 1) '采药后入包'
        Write-Output '真实周期采药入包通过'
    }
    $stop = (Invoke-SmokeApi $main 'activities/stop' @{activityId=$next.activity.activityId} ([guid]::NewGuid())).snapshot
    Assert-Smoke (!$stop.activity) '主动停止保持空闲'
    $null = Invoke-SmokeApi $main 'auth/logout' @{}
    Write-Output "API 冒烟通过，共 $($checks.Count) 项断言"
} finally {
    foreach ($client in $clients) { $client.Dispose() }
}