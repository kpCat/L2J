#Requires -Version 7.4
[CmdletBinding()]
param(
    [Parameter(Mandatory, Position=0)][ValidateSet('Prepare','Start','Status','Stop','Verify')][string]$Action,
    [string]$RuntimeRoot = (Join-Path $PSScriptRoot '../../dist'),
    [string]$BuildRoot,
    [ValidatePattern('^[a-f0-9]{40}$')][string]$SourceCommit,
    [string]$TestRoot,
    [ValidateRange(1,6)][int]$Workers = 4,
    [ValidateRange(1,6)][int]$MaximumWorkers = 4,
    [ValidateRange(8,8000000)][int]$BlockCap = 8000000
)
$ErrorActionPreference = 'Stop'
$task = 'PHANTOM-SHOT-AWARE-FULL-LEVEL-SIM-COURSE-053'
$javaClass = 'org.l2jmobius.gameserver.phantoms.combat.CombatTraining053Course'
$coreHash = 'ef0ef9e865ff6685ccff3e17fde71552eade41a35effce2a9b85ca9da0180dda'
$buildInfoHash = '97f95af6922af8d9f4992a04ec3962345f5b6f21c35693d994d325ab409d3b82'
$legacyTerminalHash = '46abb4f5b2183a3bd757f6bd6d006eb3ae28e685917a43663133455cb75fa1dd'
$jars = 'HikariCP-7.0.2.jar','PhantomCombatTrainer.jar','TrainerCore.jar','slf4j-api-2.0.17.jar','slf4j-simple-2.0.17.jar'
$textEncoding = [Text.UTF8Encoding]::new($false, $true)

function Plain([string]$Path) {
    $item = Get-Item -LiteralPath $Path -Force
    for ($node = $item; $null -ne $node; $node = $(if ($node.PSIsContainer) { $node.Parent } else { $node.Directory })) {
        if ($node.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'COURSE_REPARSE_POINT' }
    }
    $item.FullName
}

function Text([string]$Path, [int]$Limit = 262144) {
    $stream = [IO.File]::Open((Plain $Path), 'Open', 'Read', 'ReadWrite, Delete')
    try {
        if ($stream.Length -gt $Limit) { throw 'COURSE_CONTROL_FILE_SIZE' }
        $reader = [IO.StreamReader]::new($stream, $textEncoding)
        $reader.ReadToEnd()
    } finally { $stream.Dispose() }
}

function Write-Control([string]$Path, [string]$Value) {
    $temp = "$Path.$([guid]::NewGuid().ToString('N')).new"
    $stream = [IO.File]::Open($temp, 'CreateNew', 'Write', 'None')
    try {
        $stream.Write($textEncoding.GetBytes($Value))
        $stream.Flush($true)
    } finally { $stream.Dispose() }
    [IO.File]::Move($temp, $Path, $true)
}

function Hash([string]$Path) { (Get-FileHash -LiteralPath (Plain $Path) -Algorithm SHA256).Hash.ToLowerInvariant() }

function Owned-Scratch([string]$Path) {
    $root = Plain ([IO.Path]::GetFullPath($Path))
    $marker = Text (Join-Path $root '.codex-owned.json') | ConvertFrom-Json -AsHashtable
    $parent = Split-Path -Parent $root
    if ($marker.task -cne $task -or $marker.project -cne 'PhantomWorld' -or $marker.absolute_root -ine $root -or
        $marker.run -cne (Split-Path -Leaf $root) -or (Split-Path -Leaf $parent) -cne $task) { throw 'COURSE_FOREIGN_SCRATCH' }
    $root
}

$dist = Plain ([IO.Path]::GetFullPath($RuntimeRoot))
if ((Split-Path -Leaf $dist) -cne 'dist' -or (Split-Path -Leaf (Split-Path -Parent $dist)) -cne 'L2J_Mobius_CT_2.6_HighFive') {
    throw 'COURSE_DIST_SCOPE'
}
$legacy = Plain (Join-Path $dist 'tools/combat-training')
$stock = Plain (Join-Path $legacy 'stock')
$learned = Plain (Join-Path $dist 'learned')
$previous = Plain (Join-Path $learned 'combat-training')
if ($TestRoot) {
    $sandbox = Owned-Scratch $TestRoot
    $tool = Join-Path $sandbox 'tool-053'
    $corpus = Join-Path $sandbox 'learned-053'
} else {
    $tool = Join-Path $dist 'tools/combat-training-053'
    $corpus = Join-Path $learned 'combat-training-053'
    if ($Workers -lt 4 -or $MaximumWorkers -lt 4 -or $BlockCap -ne 8000000) { throw 'COURSE_LIVE_LIMITS' }
}
$runner = Join-Path $tool 'runner'
$statusPath = Join-Path $tool 'course-status.properties'
$workerPath = Join-Path $tool 'worker.json'
$stopPath = Join-Path $tool 'stop.request'

function Worker {
    if (!(Test-Path -LiteralPath $workerPath -PathType Leaf)) { return $null }
    $worker = Text $workerPath 8192 | ConvertFrom-Json -AsHashtable
    $process = Get-Process -Id $worker.pid -ErrorAction SilentlyContinue
    $worker.alive = $false
    if ($process -and $process.Path -ieq $worker.exe -and $process.StartTime.ToUniversalTime().Ticks -eq $worker.ticks) {
        $worker.alive = !$process.HasExited
    }
    $worker
}

function Status {
    if (!(Test-Path -LiteralPath $tool -PathType Container)) { return @{ state = 'NOT_PREPARED'; alive = $false } }
    $null = Plain $tool
    $worker = Worker
    $result = [ordered]@{ state = 'PREPARED'; alive = [bool]($worker -and $worker.alive) }
    if (Test-Path -LiteralPath $statusPath -PathType Leaf) {
        foreach ($line in (Text $statusPath 16384) -split "`n" | Where-Object Length) {
            $key, $value = $line -split '=', 2
            $result[$key] = $value
        }
        if (!$result.alive -and $result.state -cin 'SEALING_PLAN','RUNNING','WAITING_HEALTH') { $result.state = 'EXITED_WITHOUT_TERMINAL' }
    } elseif ($worker) { $result.state = if ($worker.alive) { 'STARTING' } else { 'EXITED_WITHOUT_STATUS' } }
    $result.worker = $worker
    $result
}

function Legacy-Pins {
    if ((Hash (Join-Path $previous 'adaptive-049-course/terminal.tsv')) -cne $legacyTerminalHash) { throw 'COURSE_049_TERMINAL_REFUSED' }
    $legacyState = Text (Join-Path $legacy 'trainer-status.json') | ConvertFrom-Json -AsHashtable
    if ($legacyState.state -cne 'COMPLETE' -or $legacyState.reason -cne 'COURSE_COMPLETE' -or $legacyState.pending -or
        $legacyState.fullCourse.fixtureCursor -ne $legacyState.fullCourse.fixtureCount) { throw 'COURSE_049_STATUS_REFUSED' }
}

function Bartz-Health {
    if ((Hash (Join-Path $dist 'libs/GameServer.jar')) -cne $coreHash -or (Hash (Join-Path $dist 'BUILD_INFO.json')) -cne $buildInfoHash) {
        throw 'COURSE_052_DEPLOYMENT_REFUSED'
    }
    $owner = & (Plain (Join-Path $dist 'STATUS.cmd')) | ConvertFrom-Json -AsHashtable
    if ($LASTEXITCODE -or $owner.game.state -cne 'RUNNING' -or !$owner.game.recordVerified -or
        $owner.login.state -cne 'RUNNING' -or !$owner.login.recordVerified -or @($owner.sql).Count -ne 1 -or
        $owner.sql[0].LocalPort -ne 33331 -or $owner.sql[0].LocalAddress -ne '127.0.0.1') { throw 'COURSE_BARTZ_IDENTITIES_REFUSED' }
    $snapshot = Text (Join-Path $learned 'combat-v2/runtime-status.json') | ConvertFrom-Json -AsHashtable -DateKind String
    $age = ([DateTimeOffset]::UtcNow - [DateTimeOffset]::Parse($snapshot.updatedUtc)).TotalSeconds
    $process = Get-Process -Id $owner.game.pid
    if ($snapshot.state -cne 'ACTIVE' -or !$snapshot.decisionAdvisor.shotAware -or $snapshot.decisionAdvisor.matchedSim.followState -cne 'VERIFIED' -or
        $snapshot.pid -ne $owner.game.pid -or $process.StartTime.ToUniversalTime().Ticks -ne $owner.game.startTimeUtcTicks -or
        $age -lt -5 -or $age -gt 150) { throw 'COURSE_BARTZ_052_STATUS_REFUSED' }
    $file = Get-Item -LiteralPath (Plain (Join-Path $dist 'game/data/phantoms/travel/learned/physical-scout-status.txt'))
    $scoutAge = ([DateTime]::UtcNow - $file.LastWriteTimeUtc).TotalSeconds
    $scouts = @{}
    $scoutText = Text $file.FullName 65536
    foreach ($key in 'state','heap_max_bytes','heap_used_bytes','ordinary_target','physical_ceiling','path_queue','process_cpu') {
        $observed = [regex]::Matches($scoutText, "(?m)^${key}=([^\r\n]+)\r?$")
        if ($observed.Count -ne 1) { throw "COURSE_BARTZ_SCOUT_FIELD $key" }
        $scouts[$key] = $observed[0].Groups[1].Value
    }
    if ($scoutAge -lt -5 -or $scoutAge -gt 150 -or $scouts.state -cne 'PHYSICAL_SCOUTS_RUNNING' -or
        [long]$scouts.heap_max_bytes -ne 12GB -or [long]$scouts.heap_used_bytes -le 0 -or [long]$scouts.heap_used_bytes -ge 11.2GB -or
        [int]$scouts.ordinary_target -ne 128 -or [int]$scouts.physical_ceiling -ne 160 -or [int]$scouts.path_queue -gt 16 -or
        ![double]::IsFinite([double]$scouts.process_cpu) -or [double]$scouts.process_cpu -ge .9 -or
        (Get-CimInstance Win32_OperatingSystem).FreePhysicalMemory -lt 2097152) { throw 'COURSE_BARTZ_SCOUT_OR_HOST_PRESSURE' }
    @{ pid = $owner.game.pid; epoch = ([DateTimeOffset]$process.StartTime).ToUnixTimeMilliseconds(); snapshot = $snapshot }
}

function Prepare {
    if (!$BuildRoot -or !$SourceCommit) { throw 'COURSE_BUILD_AND_SOURCE_REQUIRED' }
    if ((Test-Path -LiteralPath $tool) -or (Test-Path -LiteralPath $corpus)) { throw 'COURSE_PREPARE_ALREADY_EXISTS' }
    $build = Plain ([IO.Path]::GetFullPath($BuildRoot))
    $null = Owned-Scratch (Split-Path -Parent $build)
    Legacy-Pins
    $sample = if ($TestRoot) { Text (Join-Path $learned 'combat-v2/runtime-status.json') | ConvertFrom-Json -AsHashtable -DateKind String }
        else { (Bartz-Health).snapshot }
    $artifacts = [ordered]@{}
    foreach ($name in $jars) {
        $path = switch ($name) {
            'PhantomCombatTrainer.jar' { Join-Path $build 'combat-trainer/PhantomCombatTrainer.jar' }
            'TrainerCore.jar' { Join-Path $build 'dist/libs/GameServer.jar' }
            default { Join-Path $dist "libs/$name" }
        }
        $artifacts[$name] = @{ path = (Plain $path); hash = (Hash $path) }
    }
    $null = New-Item -ItemType Directory -Path $tool
    $null = New-Item -ItemType Directory -Path $runner
    $null = New-Item -ItemType Directory -Path $corpus
    $manifest = [Collections.Generic.List[string]]::new()
    $manifest.Add("combat-training-artifacts/053/1`t$SourceCommit")
    foreach ($name in $jars) {
        $destination = Join-Path $runner $name
        [IO.File]::Copy($artifacts[$name].path, $destination, $false)
        if ((Hash $destination) -cne $artifacts[$name].hash) { throw 'COURSE_ARTIFACT_COPY_PIN' }
        $manifest.Add("$name`t$($artifacts[$name].hash)")
    }
    $demand = $sample.decisionAdvisor.matchedSim.demand
    $rows = [Collections.Generic.List[string]]::new()
    foreach ($row in $demand.rows) {
        if ($row.level -in 1..15 -and $row.npc -gt 0 -and $row.item -ge 0 -and $row.count -gt 0) {
            $rows.Add("$($row.class)`t$($row.level)`t$($row.item)`t$($row.npc)`t$($row.count)")
        }
    }
    $demandText = if ($rows.Count) { ($rows -join "`n") + "`n" } else { '' }
    Write-Control (Join-Path $tool 'demand.tsv') $demandText
    Write-Control (Join-Path $tool 'demand-observation.json') (@{ updatedUtc=$sample.updatedUtc; boot=$sample.serverBoot;
        generation=$sample.decisionAdvisor.matchedSim.generation; demand=$demand } | ConvertTo-Json -Depth 9 -Compress)
    Write-Control (Join-Path $tool 'artifacts.tsv') (($manifest -join "`n") + "`n")
    Write-Control (Join-Path $tool 'owner.txt') "$task`n"
    @{ state='PREPARED'; tool=$tool; corpus=$corpus; demandRows=$rows.Count; source=$SourceCommit;
        artifacts=(Hash (Join-Path $tool 'artifacts.tsv')) } | ConvertTo-Json -Compress
}

if ($Action -ceq 'Prepare') { Prepare; return }
if ($Action -ceq 'Status') { Status | ConvertTo-Json -Depth 6 -Compress; return }
$null = Plain $tool
$null = Plain $corpus
if ((Text (Join-Path $tool 'owner.txt') 256).Trim() -cne $task -or $MaximumWorkers -lt $Workers) { throw 'COURSE_OWNER_OR_WORKER_BOUND' }
$operatorPath = Join-Path $tool 'operator.lock'
if (Test-Path -LiteralPath $operatorPath) { $null = Plain $operatorPath }
$operator = [IO.File]::Open($operatorPath, 'OpenOrCreate', 'ReadWrite', 'None')
try {
    $worker = Worker
    if ($Action -ceq 'Stop') {
        if ($worker -and $worker.alive) {
            Write-Control $stopPath "$($worker.pid)`n"
            $until = [DateTimeOffset]::UtcNow.AddSeconds(45)
            do { Start-Sleep -Milliseconds 500; $worker = Worker } while ($worker.alive -and [DateTimeOffset]::UtcNow -lt $until)
        }
        Status | ConvertTo-Json -Depth 6 -Compress
        return
    }
    if ($worker -and $worker.alive) { throw 'COURSE_WRITER_ALREADY_ACTIVE' }
    $health = if ($TestRoot -or $Action -ceq 'Verify') { @{ pid=0; epoch=0 } } else { Bartz-Health }
    Legacy-Pins
    $classpath = ($jars | ForEach-Object { Plain (Join-Path $runner $_) }) -join [IO.Path]::PathSeparator
    $java = (Get-Command java.exe -CommandType Application).Source
    $operation = $Action.ToLowerInvariant()
    if ($operation -ceq 'start') { $operation = 'run' }
    $arguments = @('-Xms128m','-Xmx1536m','-Dfile.encoding=UTF-8','-cp',$classpath,$javaClass,$operation,
        $dist,$tool,$corpus,[string]$health.pid,[string]$health.epoch,[string]$Workers,[string]$MaximumWorkers,[string]$BlockCap)
    if ($Action -ceq 'Verify') {
        Push-Location -LiteralPath $stock
        try { & $java @arguments; $code = $LASTEXITCODE } finally { Pop-Location }
        if ($code -ne 0) { throw "COURSE_VERIFY_EXIT_$code" }
        return
    }
    if (Test-Path -LiteralPath $stopPath) { Remove-Item -LiteralPath (Plain $stopPath) }
    $logs = Join-Path $tool "run-$([guid]::NewGuid().ToString('N'))"
    $null = New-Item -ItemType Directory -Path $logs
    $arguments = @("-Dphantom.course053.runLogs=$logs") + $arguments
    $quoted = $arguments | ForEach-Object { if ($_ -match '"') { throw 'COURSE_PATH_QUOTING' }; '"' + $_ + '"' }
    $process = Start-Process -FilePath $java -ArgumentList $quoted -WorkingDirectory $stock -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $logs 'worker.out.log') -RedirectStandardError (Join-Path $logs 'worker.err.log')
    try { $process.PriorityClass = 'BelowNormal' }
    catch { Write-Control $stopPath "$($process.Id)`n"; throw }
    $identity = @{ pid=$process.Id; ticks=$process.StartTime.ToUniversalTime().Ticks; exe=$java; gsPid=$health.pid; logs=$logs;
        gsEpochMs=$health.epoch; workers=$Workers; maximum=$MaximumWorkers; cap=$BlockCap }
    Write-Control $workerPath (($identity | ConvertTo-Json -Compress) + "`n")
    $identity | ConvertTo-Json -Compress
} finally { $operator.Dispose() }
