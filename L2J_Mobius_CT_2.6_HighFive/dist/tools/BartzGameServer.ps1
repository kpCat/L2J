[CmdletBinding()]
param([Parameter(Mandatory)][ValidateSet('Start', 'Stop')][string]$Action)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$runtime = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$allowed = 'D:\Codex\repos\L2J-phantom-world\L2J_Mobius_CT_2.6_HighFive\dist'
if ($runtime.TrimEnd('\') -ine $allowed) { throw 'BARTZ_GS_EXACT_DIST_REQUIRED' }
if ($PSVersionTable.PSEdition -eq 'Desktop') {
    foreach ($module in 'Microsoft.PowerShell.Utility','Microsoft.PowerShell.Management','CimCmdlets','NetTCPIP') {
        Import-Module (Join-Path $PSHOME "Modules/$module/$module.psd1") -ErrorAction Stop
    }
}
$repo = Split-Path (Split-Path $runtime -Parent) -Parent
$operator = Join-Path $repo '.phantom-local/owner-play-002/operator'
$sqlProof = Join-Path $repo '.phantom-local/logs/TASK131/sql-lanes/owner-play-002/sql-task131/attestation.json'
$owner = 'PHANTOM-OWNER-PLAY-002'
$java = (Get-Command java.exe -ErrorAction Stop).Source
$javaGui = Join-Path (Split-Path $java -Parent) 'javaw.exe'
$game = Join-Path $runtime 'game'
$ports = @{ GameServer = @(7777); LoginServer = @(2106, 9014) }

function Assert-RegularPath([string]$Path, [switch]$Directory) {
    $item = Get-Item -LiteralPath $Path -Force
    if (($item -is [IO.DirectoryInfo]) -ne [bool]$Directory) { throw 'BARTZ_GS_UNEXPECTED_PATH_TYPE' }
    while ($null -ne $item) {
        if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'BARTZ_GS_REPARSE_PATH' }
        $item = if ($item -is [IO.DirectoryInfo]) { $item.Parent } else { $item.Directory }
    }
}

Assert-RegularPath $runtime -Directory
Assert-RegularPath $operator -Directory
Assert-RegularPath (Join-Path $PSScriptRoot 'LocalPlay-Ownership.ps1')
. (Join-Path $PSScriptRoot 'LocalPlay-Ownership.ps1')
$runtimeId = Get-LocalPlayRuntimeId $runtime

function Read-Arguments([string]$Role) {
    $subdir = if ($Role -ceq 'GameServer') { 'game' } else { 'login' }
    $options = [IO.File]::ReadAllText((Join-Path $runtime "$subdir/java.cfg")).Trim()
    if ($options -match '(?i)-javaagent:|-agentlib:|-agentpath:|phantom\.localplay\.|[\r\n]') { throw 'BARTZ_GS_JAVA_OPTIONS' }
    # Match the legacy STATUS/START owner command line, including its existing JVM options.
    return "$options -Djava.net.preferIPv4Stack=true -XX:+EnableDynamicAgentLoading -Dphantom.localplay.runtime=$runtimeId -Dphantom.localplay.role=$Role -jar ..\libs\$Role.jar"
}

function Get-Listeners([int[]]$Ports) {
    @(Get-NetTCPConnection -State Listen -ErrorAction Stop | Where-Object LocalPort -In $Ports)
}

function Read-OwnerState([string]$Role) {
    $recordPath = Join-Path $operator "$Role.json"
    if (Test-Path -LiteralPath $recordPath) { Assert-RegularPath $recordPath }
    $record = Read-LocalPlayRecord $recordPath
    $listeners = @(Get-Listeners $ports[$Role])
    $owners = @{}
    foreach ($listener in $listeners) {
        if ($listener.LocalAddress -cne '127.0.0.1' -or $owners.ContainsKey([int]$listener.LocalPort)) { throw "BARTZ_GS_LISTENER_IDENTITY: $Role" }
        $owners[[int]$listener.LocalPort] = [int]$listener.OwningProcess
    }
    $state = Resolve-LocalPlayOwnership $Role $runtimeId "$Role.jar" $ports[$Role] $record @(Get-LocalPlayProcesses $runtimeId) $owners
    if ($state.recordVerified) {
        $fact = Get-CimInstance Win32_Process -Filter "ProcessId=$($state.pid)"
        if (!$fact -or ($fact.ExecutablePath -ine $java -and $fact.ExecutablePath -ine $javaGui) -or
            !$fact.CommandLine.TrimEnd().EndsWith(' ' + (Read-Arguments $Role), [StringComparison]::Ordinal)) {
            throw "BARTZ_GS_COMMAND_IDENTITY: $Role"
        }
    } elseif ($record -and $record.PSObject.Properties['pid'] -and $record.PSObject.Properties['startTimeUtcTicks']) {
        $process = Get-Process -Id $record.pid -ErrorAction SilentlyContinue
        if ($process -and $process.StartTime.ToUniversalTime().Ticks -eq [long]$record.startTimeUtcTicks) { throw "BARTZ_GS_OWNER_NOT_ATTESTED: $Role" }
    }
    return $state
}

function Read-Peers {
    $login = Read-OwnerState 'LoginServer'
    if ($login.state -cne 'RUNNING' -or !$login.recordVerified) { throw 'BARTZ_GS_LOGIN_NOT_ATTESTED' }
    Assert-RegularPath $sqlProof
    $proof = Get-Content -LiteralPath $sqlProof -Raw | ConvertFrom-Json
    $listen = @(Get-Listeners @(33331))
    if ($proof.lane -cne 'owner-play-002' -or !$proof.foreignTableDenied -or $proof.schemaSealSha256 -cne $build.sqlSealSha256 -or
        $listen.Count -ne 1 -or $listen[0].LocalAddress -cne '127.0.0.1' -or $listen[0].OwningProcess -ne $proof.os.PID) { throw 'BARTZ_GS_SQL_NOT_ATTESTED' }
    $sql = Get-Process -Id $proof.os.PID
    if ($sql.StartTime.ToUniversalTime().Ticks -ne ([datetime]$proof.os.Created).ToUniversalTime().Ticks) { throw 'BARTZ_GS_SQL_PID_REUSED' }
    return "$($login.pid):$($login.startTimeUtcTicks)/$($sql.Id):$($sql.StartTime.ToUniversalTime().Ticks)"
}

function Read-Control([string]$Phase, $State) {
    $path = Join-Path $operator "$Phase-GameServer.properties"
    if (!(Test-Path -LiteralPath $path)) { return $null }
    Assert-RegularPath $path
    if ((Get-Item -LiteralPath $path).Length -gt 4096) { throw 'BARTZ_GS_CONTROL_SIZE' }
    $fields = Get-Content -LiteralPath $path -Raw | ConvertFrom-StringData
    if ($fields.version -ne '1' -or $fields.owner -cne $owner -or $fields.role -cne 'GameServer' -or
        $fields.runtime -cne $runtimeId -or $fields.pid -cne [string]$State.pid -or
        $fields.startTimeUtcTicks -cne [string]$State.startTimeUtcTicks -or $fields.nonce -cnotmatch '^[0-9a-f]{32}$') { return $null }
    return $fields
}

function Send-Stop($State, [string]$Nonce) {
    $path = Join-Path $operator 'stop-GameServer.properties'
    if (Test-Path -LiteralPath $path) {
        $pending = Read-Control 'stop' $State
        if ($pending -and $pending.nonce -ceq $Nonce -and [long]$pending.deadlineUtcMillis -ge [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()) { return }
        Remove-Item -LiteralPath $path -ErrorAction SilentlyContinue
    }
    $deadline = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds() + 90000
    $temp = Join-Path $operator ("bartz-stop-" + [guid]::NewGuid().ToString('N') + '.tmp')
    try {
        [IO.File]::WriteAllLines($temp, @('version=1', "owner=$owner", 'role=GameServer', "runtime=$runtimeId",
            "pid=$($State.pid)", "startTimeUtcTicks=$($State.startTimeUtcTicks)", "nonce=$Nonce", "deadlineUtcMillis=$deadline"), [Text.Encoding]::ASCII)
        [IO.File]::Move($temp, $path)
    } finally {
        if (Test-Path -LiteralPath $temp) { Remove-Item -LiteralPath $temp }
    }
}

$lockPath = Join-Path $operator 'operator.lock'
if (Test-Path -LiteralPath $lockPath) { Assert-RegularPath $lockPath }
$lock = [IO.File]::Open($lockPath, 'OpenOrCreate', 'ReadWrite', 'None')
try {
    $buildPath = Join-Path $runtime 'BUILD_INFO.json'
    Assert-RegularPath $buildPath
    $build = Get-Content -LiteralPath $buildPath -Raw | ConvertFrom-Json
    $gameJar = Join-Path $runtime 'libs/GameServer.jar'
    $loginJar = Join-Path $runtime 'libs/LoginServer.jar'
    $jdbc = Join-Path $game 'config/Database.ini'
    $loginJdbc = Join-Path $runtime 'login/config/Database.ini'
    Assert-RegularPath $gameJar
    Assert-RegularPath $loginJar
    Assert-RegularPath $jdbc
    Assert-RegularPath $loginJdbc
    $url = @([IO.File]::ReadAllLines($jdbc) | Where-Object { $_ -match '^\s*URL\s*=' })
    if ($build.owner -cne $owner -or $build.runtimeRoot -ine $runtime -or
        (Get-FileHash -LiteralPath $gameJar).Hash -cne $build.gameJarSha256 -or
        (Get-FileHash -LiteralPath $loginJar).Hash -cne $build.loginJarSha256 -or
        (Get-FileHash -LiteralPath $jdbc).Hash -cne $build.jdbcConfigSha256 -or
        (Get-FileHash -LiteralPath $loginJdbc).Hash -cne $build.jdbcConfigSha256 -or
        $url.Count -ne 1 -or ($url[0] -replace '^\s*URL\s*=\s*', '').Trim() -cnotmatch
            '^jdbc:(mysql|mariadb)://127\.0\.0\.1:33331/l2jmobiush5_phantom_test_131\?useSSL=false(&allowPublicKeyRetrieval=true)?(&serverTimezone=UTC)?(&connectTimeout=10000)?$') { throw 'BARTZ_GS_BUILD_OR_DATABASE_IDENTITY' }
    $peers = Read-Peers
    $state = Read-OwnerState 'GameServer'
    if ($Action -ceq 'Start') {
        if ($state.state -cnotin @('STOPPED', 'STALE_RECORD')) { throw "BARTZ_GS_START_REQUIRES_FREE_PORT: $($state.state)" }
        if (![Environment]::UserInteractive -or [Diagnostics.Process]::GetCurrentProcess().SessionId -eq 0 -or
            !(Test-Path -LiteralPath $javaGui -PathType Leaf) -or [IO.File]::ReadAllText((Join-Path $game 'config/Interface.ini')) -notmatch '(?im)^\s*EnableGUI\s*=\s*True\s*$') { throw 'BARTZ_GS_VISIBLE_WINDOW_REQUIRED' }
        $arguments = Read-Arguments 'GameServer'
        if ($arguments -match '(?i)-Djava\.awt\.headless=true') { throw 'BARTZ_GS_HEADLESS_FORBIDDEN' }
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        $jar = [IO.Compression.ZipFile]::OpenRead($gameJar)
        try {
            if ($null -eq $jar.GetEntry('org/l2jmobius/commons/util/LocalRuntimeShutdown$BartzControl.class')) { throw 'BARTZ_GS_PLANNED_JAR_REQUIRED' }
        } finally { $jar.Dispose() }
        $process = Start-Process -FilePath $javaGui -ArgumentList $arguments -WorkingDirectory $game -WindowStyle Normal -PassThru
        try {
            Save-LocalPlayRecord (Join-Path $operator 'GameServer.json') 'GameServer' ([pscustomobject]@{
                pid = $process.Id; startTimeUtcTicks = $process.StartTime.ToUniversalTime().Ticks
            }) 'GameServer.jar' $runtimeId
            $timer = [Diagnostics.Stopwatch]::StartNew()
            do {
                if ($process.HasExited) { throw "BARTZ_GS_START_EXIT: $($process.ExitCode)" }
                $current = Read-OwnerState 'GameServer'
                if ($current.state -ceq 'FOREIGN_PORT_OWNER') { throw 'BARTZ_GS_FOREIGN_PORT_7777' }
                if ($current.state -ceq 'RUNNING' -and $current.recordVerified -and $current.pid -eq $process.Id -and
                    (Read-Control 'ready' $current)) {
                    if ((Read-Peers) -cne $peers) { throw 'BARTZ_GS_PEERS_CHANGED' }
                    "GameServer RUNNING pid=$($current.pid) port=7777"
                    return
                }
                Start-Sleep -Milliseconds 500
            } while ($timer.Elapsed.TotalSeconds -lt 300)
            throw 'BARTZ_GS_START_TIMEOUT'
        } finally { $process.Dispose() }
    }

    if ($state.state -cin @('STOPPED', 'STALE_RECORD')) { 'GameServer already stopped'; return }
    if (!$state.recordVerified -or $state.state -cnotin @('RUNNING', 'INCONSISTENT')) { throw 'BARTZ_GS_STOP_IDENTITY' }
    $ready = Read-Control 'ready' $state
    if (!$ready) { throw 'BARTZ_GS_CURRENT_PROCESS_HAS_NO_SHUTDOWN_MAILBOX: planned JAR restart required' }
    $process = [Diagnostics.Process]::GetProcessById($state.pid)
    try {
        if ($process.Handle -eq [IntPtr]::Zero -or $process.StartTime.ToUniversalTime().Ticks -ne $state.startTimeUtcTicks) { throw 'BARTZ_GS_STOP_PID_REUSED' }
        Send-Stop $state $ready.nonce
        if (!$process.WaitForExit(300000)) { throw 'BARTZ_GS_STOP_TIMEOUT: process preserved; inspect stock STORE/drain diagnostics' }
        $done = Read-Control 'done' $state
        if ($process.ExitCode -ne 0 -or !$done -or $done.nonce -cne $ready.nonce -or $done.knowledgeSaved -cne 'true' -or @(Get-Listeners @(7777)).Count) {
            throw 'BARTZ_GS_STOP_RESULT_UNCONFIRMED'
        }
        if ((Read-Peers) -cne $peers) { throw 'BARTZ_GS_PEERS_CHANGED' }
        "GameServer STOPPED pid=$($state.pid) STORE and knowledge flush confirmed"
    } finally { $process.Dispose() }
} finally { $lock.Dispose() }
