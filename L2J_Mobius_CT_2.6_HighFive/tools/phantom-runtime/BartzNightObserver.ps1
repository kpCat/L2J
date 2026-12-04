#requires -Version 7.5
[CmdletBinding()]
param(
    [ValidateSet('Run','Status','Stop','Library')][string]$Action = 'Status',
    [string]$RunRoot,
    [switch]$Acceptance
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$nightZone = [TimeZoneInfo]::FindSystemTimeZoneById('Europe/Chisinau')
$invariant = [Globalization.CultureInfo]::InvariantCulture
$schema = 'l2jmobiush5_phantom_test_131'
$task = 'PHANTOM-BARTZ-NIGHT-OBSERVABILITY-031'
$utf8 = [Text.UTF8Encoding]::new($false, $true)
$scoutGauges = 'requested','reserved','active','materialized','moving','idle','stuck','dead','missing_physical_slots',
    'ordinary_occupied','ordinary_target','physical_occupied','physical_ceiling','world_players','heap_used_bytes',
    'heap_committed_bytes','heap_max_bytes','process_cpu','path_workers','path_workers_max','path_queue','path_queue_peak'
$scoutCounters = 'native_legs_started','native_legs_completed','new_proven','walked_units','physical_frontiers_completed',
    'failures','gc_count','selected_total','materialized_total','stored_total','candidates_verified','candidates_rejected'
$trainerCounters = 'PROVEN','full_journeys_completed','full_journeys_failed','cross_region_completed'
$admissionCounters = 'queuedStore','noEligibleOrReadyStore','ordinaryDeferred','granted','handoverGranted','expired','dormantReplaced','queueFull'
$supplyCounters = 'requested','noQuote','acceptedIntent','completedMaintenanceChildren'
$farmCounters = foreach ($tier in 'NORMAL','BLUE','RED') {
    foreach ($counter in 'VICTORY','AVOIDED','INTERRUPTED','PARTIAL','DEFEAT','EXP','SP','ADENA','CREDITED_UNITS','LOST_UNITS','SETTLEMENT_FAILED') {
        "$tier.$counter"
    }
}
$farmCounters += @('COMMITTED','MINUTES','HP','MP','SAME_REQUEST_FARM_MINUTES',
    'REFUSED.MANDATORY_ITEMS','REFUSED.UNSUPPORTED_ENCOUNTER','REFUSED.UNATTESTED','REFUSED.NO_GAIN',
    'REFUSED.ADMISSION','REFUSED.TRANSACTION','ATTEMPTS','REFUSED.PHASE','REFUSED.MISSING_FACTS',
    'REFUSED.FACTS_MISMATCH','REFUSED.STALE_RULES','REFUSED.STALE_RATES','REFUSED.NATIVE_OBLIGATION',
    'REFUSED.POSITION_OR_ZONE') | ForEach-Object { "HISTORICAL_REST.$_" }
$farmCounters += @('WINDOWS','PHASES','TICKS','MS','HP','MP','NEXT_NORMAL_WINS','TERMINAL_TAILS','ATTEMPTS',
    'REFUSED.ADMISSION','REFUSED.TRANSACTION') | ForEach-Object { "HISTORICAL_FARM.REST_IN_WINDOW.$_" }
$farmCounters += @('REQUESTED','ADMITTED','SUCCESS','NATIVE_STATS_UNSUPPORTED','NATIVE_STATS_STALE','SAME_REQUEST_FARM_MINUTES') |
    ForEach-Object { "NATIVE_STATS.REST.$_" }
$farmCounters += foreach ($farmAction in 'FARM','HISTORICAL_FARM') {
    foreach ($counter in 'BATCHES','BUDGET_MS','MODEL_MS','COMBAT_MS','AVOIDANCE_MS','INTERRUPT_DISENGAGE_MS',
        'SEARCH_MS','CARRIED_MS','UNUSED_MS','CALENDAR_MS','COMMIT_RECOVERED',
        'ALTERNATIVE.SELECTED','ALTERNATIVE.NORMAL','ALTERNATIVE.BLUE','ALTERNATIVE.RED','ALTERNATIVE.SETTLED',
        'CONTINUATION.BATCHES','CONTINUATION.NORMAL_WINS','CONTINUATION.MODEL_MS') {
        "$farmAction.$counter"
    }
    foreach ($reason in 'TIME_BUDGET','ENCOUNTER_LIMIT','NO_FRESH_OPPORTUNITY','ALTERNATIVE_LIMIT','LEVEL_UP','DEAD',
        'CHAMPION_TERMINAL','RESOURCE_RESERVE','STATE_OR_CAPACITY') {
        "$farmAction.STOP.$reason"
        "$farmAction.UNUSED.${reason}_MS"
    }
    foreach ($cause in 'HP','MP','HP_AND_MP','MANDATORY_ITEMS','UNSUPPORTED_ENCOUNTER','OTHER') {
        "$farmAction.RESERVE.$cause"
    }
}

function Convert-NightValues([string]$Body, [string[]]$Keys) {
    $values = [ordered]@{}
    foreach ($key in $Keys) { $values[$key] = $null }
    foreach ($pair in [regex]::Matches($Body, '(?:^|[\s,{])([A-Za-z][A-Za-z0-9_.]*)=([^\s,}]+)')) {
        $key, $raw = $pair.Groups[1].Value, $pair.Groups[2].Value
        if (!$values.Contains($key) -or $null -ne $values[$key]) { continue }
        if ($raw -cmatch '^\d{1,19}$') {
            $number = 0L
            if ([long]::TryParse($raw, [ref]$number)) { $values[$key] = $number }
        } elseif ($key -ceq 'process_cpu' -and $raw -cmatch '^\d(?:\.\d+)?(?:[Ee]-\d{1,3})?$') {
            $number = [double]::Parse($raw, $invariant)
            if ($number -le 1) { $values[$key] = $number }
        } elseif ($raw -cin 'true','false') { $values[$key] = $raw -ceq 'true' }
    }
    return $values
}

function Convert-NightLog([string[]]$Lines, [datetimeoffset]$Now, [datetimeoffset]$GameStart) {
    $fields = @{
        farm = $farmCounters
        capacity = @('waiting','oldestProfile','oldestWaitMillis','needsOrdinaryPermit','offerMillis','ordinaryTurn') + $admissionCounters
        supply = @('pending') + $supplyCounters
    }
    $source = @{ farm = 'Phantom virtual farm JVM totals '; capacity = 'phantom.historical.capacity '; supply = 'Phantom farm supply JVM totals ' }
    $result = @{}
    foreach ($name in $fields.Keys) {
        $result[$name] = @{ quality = 'missing'; sourceUtc = $null; values = (Convert-NightValues '' $fields[$name]) }
    }
    for ($index = $Lines.Count - 1; $index -ge 0; $index--) {
        $line = $Lines[$index]
        foreach ($name in $source.Keys) {
            if ($null -ne $result[$name].sourceUtc) { continue }
            $offset = $line.IndexOf("`t$($source[$name])", [StringComparison]::Ordinal)
            if ($offset -lt 0 -or $line.Length -lt 24) { continue }
            $local = [datetime]::MinValue
            if (![datetime]::TryParseExact($line.Substring(0,23), 'yyyy.MM.dd HH:mm:ss,fff', $invariant,
                    [Globalization.DateTimeStyles]::None, [ref]$local)) { continue }
            if ($nightZone.IsAmbiguousTime($local) -or $nightZone.IsInvalidTime($local)) { continue }
            $utc = [datetimeoffset]::new([TimeZoneInfo]::ConvertTimeToUtc($local, $nightZone))
            if ($utc -lt $GameStart -or $utc -gt $Now.AddSeconds(5)) { continue }
            $result[$name].sourceUtc = $utc
            $result[$name].quality = 'stale'
            if (($Now - $utc).TotalSeconds -le 150) {
                $body = $line.Substring($offset + 1 + $source[$name].Length)
                $result[$name].values = Convert-NightValues $body $fields[$name]
                if (@($result[$name].values.Values | Where-Object { $null -ne $_ }).Count) {
                    $result[$name].quality = 'observed'
                } else { $result[$name].quality = 'invalid' }
            }
        }
        if ($result.farm.sourceUtc -and $result.capacity.sourceUtc -and $result.supply.sourceUtc) { break }
    }
    return $result
}

function Get-NightLogBoundary($Before, $After) {
    if (!$Before) { return 'baseline' }
    if (!$After) { return 'gap' }
    if ($Before.signature -cne $After.signature -or $Before.length -gt $After.length) { return 'rotation' }
    return 'continuous'
}

function Get-NightCounterDelta($Before, $After, [string[]]$Keys, [string]$Boundary) {
    $result = @{ quality = $Boundary; values = [ordered]@{}; reset = @(); previousSourceUtc = $null }
    if ($Boundary -cne 'continuous') { return $result }
    if (!$Before -or !$After -or $Before.quality -cne 'observed' -or $After.quality -cne 'observed') {
        $result.quality = 'unknown'; return $result
    }
    $result.previousSourceUtc = $Before.sourceUtc
    if ($Before.sourceUtc -ge $After.sourceUtc) { $result.quality = 'duplicate'; return $result }
    foreach ($key in $Keys) {
        $result.values[$key] = $null
        if ($null -eq $Before.values[$key] -or $null -eq $After.values[$key]) { continue }
        if ($After.values[$key] -lt $Before.values[$key]) { $result.reset += $key; continue }
        $result.values[$key] = $After.values[$key] - $Before.values[$key]
    }
    $result.quality = if ($result.reset.Count) { 'counter_reset' } else { 'observed' }
    return $result
}

function Convert-NightScout([string[]]$Lines, [datetimeoffset]$Modified, [datetimeoffset]$Now, [datetimeoffset]$GameStart) {
    $quality = 'observed'
    $session = $null
    $lastProgress = $null
    foreach ($line in $Lines) {
        if ($line -cmatch '^server_session=([0-9a-f-]{36})$') { $session = $Matches[1] }
        if ($line -cmatch '^last_progress=(\d{4}-\d\d-\d\dT[0-9:.]+Z)$') { $lastProgress = $Matches[1] }
    }
    $safe = $Lines | Where-Object { $_ -cnotmatch '^scout=' }
    $values = Convert-NightValues ($safe -join ' ') ($scoutGauges + $scoutCounters)
    if ($Modified -lt $GameStart -or ($Now - $Modified).TotalSeconds -gt 25 -or $Modified -gt $Now.AddSeconds(5)) {
        $quality = 'stale'
    } elseif (!$session -or $null -eq $values.active -or $null -eq $values.materialized -or $null -eq $values.moving) {
        $quality = 'invalid'
    }
    if ($quality -cne 'observed') { $values = Convert-NightValues '' ($scoutGauges + $scoutCounters) }
    return @{ sourceUtc = $Modified; quality = $quality; session = $session; lastProgress = $lastProgress; values = $values }
}

function Read-NightStatusFile([string]$Path) {
    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) { return @{ quality = 'missing' } }
    for ($try = 0; $try -lt 2; $try++) {
        try {
            $before = Get-Item -LiteralPath $Path
            $modified = $before.LastWriteTimeUtc
            $length = $before.Length
            if ($length -gt 65536 -or ($before.Attributes -band [IO.FileAttributes]::ReparsePoint)) { return @{ quality = 'invalid' } }
            $stream = [IO.File]::Open($Path, 'Open','Read', ([IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete))
            try {
                $bytes = [byte[]]::new($length)
                $stream.ReadExactly($bytes, 0, $bytes.Length)
            } finally { $stream.Dispose() }
            $after = Get-Item -LiteralPath $Path
            if ($modified -eq $after.LastWriteTimeUtc -and $length -eq $after.Length -and $length -gt 0 -and $bytes[-1] -eq 10) {
                return @{ quality = 'observed'; modified = [datetimeoffset]$modified; lines = ($utf8.GetString($bytes) -split '\r?\n') }
            }
        } catch { }
    }
    return @{ quality = 'unavailable' }
}

function Read-NightLogTail([string]$Path) {
    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) { return $null }
    if ((Get-Item -LiteralPath $Path).Attributes -band [IO.FileAttributes]::ReparsePoint) { return $null }
    try { $stream = [IO.File]::Open($Path, 'Open','Read', ([IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete)) }
    catch { return $null }
    try {
        $length = $stream.Length
        $head = [byte[]]::new([Math]::Min(24, $length))
        $stream.ReadExactly($head, 0, $head.Length)
        $size = [Math]::Min(196608, $length)
        $stream.Position = $length - $size
        $tail = [byte[]]::new($size)
        $stream.ReadExactly($tail, 0, $tail.Length)
        $lines = [Text.Encoding]::UTF8.GetString($tail).Split("`n")
        # An open file can start/end mid UTF-8 record. Only parse complete LF-delimited lines.
        $first = [int]($size -lt $length)
        $last = $lines.Count - 2
        return @{ signature = [Convert]::ToHexString($head); length = $length; lines = if ($last -ge $first) { $lines[$first..$last] } else { @() } }
    } catch [IO.IOException] { return $null }
    finally { $stream.Dispose() }
}

function Assert-NightPath([string]$Path) {
    $item = Get-Item -LiteralPath $Path -Force
    while ($item) {
        if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'REPARSE_PATH' }
        $item = if ($item -is [IO.DirectoryInfo]) { $item.Parent } else { $item.Directory }
    }
}

function Write-NightJson([string]$Path, $Data) {
    $json = ConvertTo-Json -InputObject $Data -Depth 16 -Compress
    if (Test-Path -LiteralPath $Path) { Assert-NightPath $Path }
    $temp = Join-Path (Split-Path -Parent $Path) ([IO.Path]::GetRandomFileName())
    $file = [IO.File]::Open($temp, 'CreateNew','Write','None')
    try { $file.Write($utf8.GetBytes("$json`n")) } finally { $file.Dispose() }
    [IO.File]::Move($temp, $Path, $true)
}

function Read-NightJson([string]$Path) {
    Assert-NightPath $Path
    $file = [IO.File]::Open($Path, 'Open','Read', ([IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete))
    $reader = [IO.StreamReader]::new($file, $utf8)
    try { return ConvertFrom-Json -AsHashtable -DateKind String ($reader.ReadToEnd()) }
    finally { $reader.Dispose() }
}

function Get-NightSharedHash([string]$Path) {
    $in = [IO.File]::Open($Path, 'Open','Read', ([IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete))
    try { return [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($in)) }
    finally { $in.Dispose() }
}

function Copy-NightReaderJar([string]$Name, [string]$ExpectedHash) {
    $source = Join-Path $runtime "libs/$Name"
    Assert-NightPath $source
    $dest = Join-Path $RunRoot "reader-$Name"
    if (Test-Path -LiteralPath $dest) { Assert-NightPath $dest }
    $temp = Join-Path $RunRoot ([IO.Path]::GetRandomFileName())
    $in = [IO.File]::Open($source, 'Open','Read', ([IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete))
    try {
        if ($in.Length -gt 24MB) { throw 'READER_JAR_BOUND' }
        $out = [IO.File]::Open($temp, 'CreateNew','Write','None')
        try { $in.CopyTo($out) } finally { $out.Dispose() }
    } finally { $in.Dispose() }
    if ((Get-Item -LiteralPath $temp).Length -gt 24MB -or (Get-NightSharedHash $temp) -cne $ExpectedHash) {
        [IO.File]::Delete($temp)
        throw 'READER_JAR_HASH_MISMATCH'
    }
    [IO.File]::Move($temp, $dest, $true)
    return $dest
}

function Get-NightIdentity {
    $build = Read-NightJson (Join-Path $runtime 'BUILD_INFO.json')
    if ($build.owner -cne 'PHANTOM-OWNER-PLAY-002' -or [IO.Path]::GetFullPath($build.runtimeRoot) -ine $runtime -or
        $build.codeCommit -cnotmatch '^[a-f0-9]{40}$' -or $build.gameJarSha256 -cnotmatch '^[A-F0-9]{64}$' -or
        $build.jdbcConfigSha256 -cnotmatch '^[A-F0-9]{64}$') { throw 'BUILD_IDENTITY' }
    $listeners = @(Get-NetTCPConnection -State Listen -LocalPort 7777,2106,9014,33331)
    $ports = @{}
    foreach ($listener in $listeners) {
        if ($listener.LocalAddress -cne '127.0.0.1' -or $ports.ContainsKey([int]$listener.LocalPort)) { throw 'LISTENER_IDENTITY' }
        $ports[[int]$listener.LocalPort] = [int]$listener.OwningProcess
    }
    $processes = @(Get-LocalPlayProcesses $runtimeId)
    $gameRole = Resolve-LocalPlayOwnership 'GameServer' $runtimeId 'GameServer.jar' @(7777) `
        (Read-LocalPlayRecord (Join-Path $operator 'GameServer.json')) $processes $ports
    $loginRole = Resolve-LocalPlayOwnership 'LoginServer' $runtimeId 'LoginServer.jar' @(2106,9014) `
        (Read-LocalPlayRecord (Join-Path $operator 'LoginServer.json')) $processes $ports
    if ($gameRole.state -cne 'RUNNING' -or !$gameRole.recordVerified) { throw 'GS_NOT_ATTESTED' }
    if ($loginRole.state -cne 'RUNNING' -or !$loginRole.recordVerified) { throw 'LS_NOT_ATTESTED' }
    $proof = Read-NightJson $sqlProofPath
    if ($proof.lane -cne 'owner-play-002' -or $proof.foreignTableDenied -ne $true -or
        $proof.schemaSealSha256 -cne $build.sqlSealSha256 -or $proof.query.host -cne '127.0.0.1' -or
        $proof.query.schema -cne $schema -or $proof.query.port -ne 33331 -or $proof.os.Port -ne 33331 -or
        $proof.os.PID -ne $ports[33331]) { throw 'SQL_NOT_ATTESTED' }
    $sql = Get-Process -Id $proof.os.PID
    $sqlStart = $sql.StartTime.ToUniversalTime()
    if ($sqlStart.Ticks -ne ([datetime]$proof.os.Created).ToUniversalTime().Ticks) { throw 'SQL_PID_REUSED' }

    $jar = Get-Item -LiteralPath (Join-Path $runtime 'libs/GameServer.jar')
    $segment = "$($gameRole.pid):$($gameRole.startTimeUtcTicks):$($build.gameJarSha256)"
    $jarKey = "$segment/$($jar.Length)/$($jar.LastWriteTimeUtc.Ticks)"
    if ($jarKey -cne $script:verifiedJarKey) {
        Assert-NightPath $jar.FullName
        if ((Get-NightSharedHash $jar.FullName) -cne $build.gameJarSha256) { throw 'JAR_HASH_MISMATCH' }
        $script:verifiedJarKey = $jarKey
    }
    return @{
        segment = $segment; gsPid = $gameRole.pid; gsStartUtc = [datetimeoffset][datetime]::new($gameRole.startTimeUtcTicks, 'Utc')
        lsPid = $loginRole.pid; lsStartUtc = [datetimeoffset][datetime]::new($loginRole.startTimeUtcTicks, 'Utc')
        sqlPid = $sql.Id; sqlStartUtc = [datetimeoffset]$sqlStart; sourceCommit = $build.codeCommit; gameJarSha256 = $build.gameJarSha256
        jdbcHash = $build.jdbcConfigSha256; datadir = $proof.query.dataDirectory
    }
}

function Get-NightLearnedRoot {
    $ini = Join-Path $game 'config/Custom/PhantomGeoTrainer.ini'
    Assert-NightPath $ini
    $lines = [regex]::Matches([IO.File]::ReadAllText($ini, $utf8), '(?m)^\s*GeoTrainerDataPath\s*=\s*([^\r\n]+)')
    if ($lines.Count -ne 1) { throw 'LEARNED_ROOT_NOT_ATTESTED' }
    $root = [IO.Path]::GetFullPath($lines[0].Groups[1].Value.Trim(), $game)
    if ($root -ine (Join-Path $game 'data\phantoms\travel\learned')) { throw 'LEARNED_ROOT_NOT_ATTESTED' }
    Assert-NightPath $root
    return $root
}

function Read-NightRuntime($Identity, [datetimeoffset]$Now) {
    $learned = Get-NightLearnedRoot
    $scoutFile = Read-NightStatusFile (Join-Path $learned 'physical-scout-status.txt')
    $trainerFile = Read-NightStatusFile (Join-Path $learned 'trainer-status.txt')
    $scout = @{ quality = $scoutFile.quality; sourceUtc = $null; session = $null; values = (Convert-NightValues '' ($scoutGauges + $scoutCounters)) }
    if ($scoutFile.quality -ceq 'observed') { $scout = Convert-NightScout $scoutFile.lines $scoutFile.modified $Now $Identity.gsStartUtc }
    $trainer = @{ quality = $trainerFile.quality; sourceUtc = $null; values = (Convert-NightValues '' $trainerCounters) }
    if ($trainerFile.quality -ceq 'observed') {
        $trainer.sourceUtc = $trainerFile.modified
        if ($trainerFile.modified -lt $Identity.gsStartUtc -or ($Now - $trainerFile.modified).TotalSeconds -gt 150 -or
            $trainerFile.modified -gt $Now.AddSeconds(5)) { $trainer.quality = 'stale' }
        else { $trainer.values = Convert-NightValues ($trainerFile.lines -join ' ') $trainerCounters }
    }
    $tail = Read-NightLogTail (Join-Path $game 'log/java0.log')
    $lines = if ($tail) { $tail.lines } else { @() }
    return @{ scout = $scout; trainer = $trainer; log = (Convert-NightLog $lines $Now $Identity.gsStartUtc); logHead = $tail }
}

function Invoke-NightCensus($Identity, [bool]$Economy) {
    if ($script:outstandingHelper) {
        if (!$script:outstandingHelper.HasExited) { throw 'CENSUS_STILL_EXITING' }
        $script:outstandingHelper.Dispose()
        $script:outstandingHelper = $null
    }
    $config = Join-Path $game 'config/Database.ini'
    Assert-NightPath $config
    $java = (Get-Command java.exe -CommandType Application).Source
    $info = [Diagnostics.ProcessStartInfo]::new($java)
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    $info.WorkingDirectory = $RunRoot
    foreach ($key in 'JDK_JAVA_OPTIONS','JAVA_TOOL_OPTIONS','_JAVA_OPTIONS') { [void]$info.Environment.Remove($key) }
    $mode = if ($Economy) { 'economy' } else { 'progress' }
    if ($script:readerGameHash -cne $Identity.gameJarSha256) {
        $script:readerGameJar = Copy-NightReaderJar 'GameServer.jar' $Identity.gameJarSha256
        $script:readerGameHash = $Identity.gameJarSha256
    }
    if (!$script:readerJdbcJar) {
        $driverJar = 'mysql-connector-j-9.5.0.jar'
        $driverHash = Get-NightSharedHash (Join-Path $runtime "libs/$driverJar")
        $script:readerJdbcJar = Copy-NightReaderJar $driverJar $driverHash
    }
    $classpath = $script:readerGameJar + ';' + $script:readerJdbcJar
    foreach ($arg in '-Xmx192m','-XX:ActiveProcessorCount=1','-XX:-UsePerfData','-cp',$classpath,
        (Join-Path $PSScriptRoot 'BartzNightCensus.java'),$game,$Identity.jdbcHash,$Identity.datadir,$mode) { $info.ArgumentList.Add($arg) }
    $helper = [Diagnostics.Process]::Start($info)
    try {
        $stdout = $helper.StandardOutput.ReadToEndAsync()
        $stderr = $helper.StandardError.ReadToEndAsync()
        if (!$helper.WaitForExit(35000)) {
            $script:outstandingHelper = $helper
            throw 'CENSUS_PROCESS_TIMEOUT'
        }
        $body = $stdout.GetAwaiter().GetResult().Trim()
        $diagnostic = $stderr.GetAwaiter().GetResult()
        if ($helper.ExitCode -ne 0) {
            if ($body -cmatch '^(?:SQL|CENSUS)_[A-Za-z0-9_-]+$') { throw $body }
            if ($diagnostic -match '\.java:\d+: error:') { throw 'CENSUS_COMPILATION' }
            throw 'CENSUS_PROCESS_FAILURE'
        }
        if ($body.Length -gt 4MB) { throw 'CENSUS_OUTPUT_BOUND' }
        $census = ConvertFrom-Json -AsHashtable -DateKind String $body
        if ($census.schema -cne $schema -or $census.port -ne 33331 -or !$census.profiles.Count) { throw 'CENSUS_RESULT_IDENTITY' }
        $after = Get-NightIdentity
        if ($Identity.segment -cne $after.segment -or $Identity.sqlStartUtc -ne $after.sqlStartUtc -or
            $Identity.lsStartUtc -ne $after.lsStartUtc) { throw 'CENSUS_IDENTITY_CHANGED' }
        return $census
    } finally { if ($script:outstandingHelper -ne $helper) { $helper.Dispose() } }
}

function Get-NightProgress([object[]]$Profiles) {
    $groups = @{}
    foreach ($name in 'ready','online','offline') {
        $groups[$name] = @{ profiles = 0; exp = 0L; sp = 0L; hp0 = 0; levels = @{}; debtAlive = 0; debtDead = 0
            debtMinutes = 0L; debtObserved = 0; historyObserved = 0; pending = 0; pendingMinutes = 0L; historyStatus = @{}; lastReceipt = @{} }
    }
    foreach ($p in $Profiles) {
        $name = if ($p[5] -eq 1) { 'online' } else { 'offline' }
        foreach ($group in $groups.ready,$groups[$name]) {
            $group.profiles++; $group.exp += $p[2]; $group.sp += $p[3]; $group.hp0 += [int]($p[4] -eq 0)
            $group.levels[[string]$p[1]]++
            if ($null -ne $p[6]) {
                $group.debtObserved++; $group.debtMinutes += $p[6]
                $group.debtAlive += [int]($p[6] -gt 0 -and $p[4] -gt 0)
                $group.debtDead += [int]($p[6] -gt 0 -and $p[4] -eq 0)
            }
            if ($p[8]) {
                $group.historyObserved++; $group.historyStatus[[string]$p[12]]++
                if ($p[11] -gt $p[10]) { $group.pending++; $group.pendingMinutes += $p[11] - $p[10] }
            }
            if ($p[15]) { $group.lastReceipt[[string]$p[15]]++ }
        }
    }
    return $groups
}

function Compare-NightCensus($Before, $After, [bool]$Economy) {
    if (!$Before) { return @{ quality = 'baseline' } }
    $prior = [Collections.Generic.Dictionary[long,object]]::new()
    foreach ($p in $Before.profiles) { $prior.Add([long]$p[0], $p) }
    $report = @{ quality = 'observed'; previousSourceUtc = $Before.sourceUtc; joined = 0; left = 0; intersection = 0
        sameRequest = 0; sameRequestAdvanced = 0; cursorMinutes = 0L; cursorRegression = 0; changedRequest = 0
        requestFirstObserved = 0; requestNoLongerObserved = 0; receiptChanged = 0; receiptFirstSeen = 0; receiptActions = @{}; cohorts = @{}; controls = @() }
    $changed = [Collections.Generic.List[object]]::new()
    $stalled = [Collections.Generic.List[object]]::new()
    $advancing = [Collections.Generic.List[object]]::new()
    $topExp = [Collections.Generic.List[object]]::new()
    $topDebt = [Collections.Generic.List[object]]::new()
    foreach ($name in 'intersection','stableOffline','stableOnline','wentOnline','wentOffline') {
        $report.cohorts[$name] = @{ profiles = 0; exp = 0L; sp = 0L; leveledUp = 0; died = 0; revived = 0; advanced = 0
            adena = $(if ($Economy) { 0L }); inventoryObjects = $(if ($Economy) { 0L }); paperdollObjects = $(if ($Economy) { 0L }) }
    }
    foreach ($p in $After.profiles) {
        $q = $null
        if (!$prior.Remove([long]$p[0], [ref]$q)) { $report.joined++; continue }
        $report.intersection++
        $name = if ($p[5] -eq $q[5]) { if ($p[5]) { 'stableOnline' } else { 'stableOffline' } }
                elseif ($p[5]) { 'wentOnline' } else { 'wentOffline' }
        foreach ($group in $report.cohorts.intersection,$report.cohorts[$name]) {
            $group.profiles++; $group.exp += $p[2] - $q[2]; $group.sp += $p[3] - $q[3]
            $group.leveledUp += [int]($p[1] -gt $q[1]); $group.advanced += [int]($p[2] -gt $q[2] -or $p[3] -gt $q[3])
            $group.died += [int]($q[4] -gt 0 -and $p[4] -eq 0); $group.revived += [int]($q[4] -eq 0 -and $p[4] -gt 0)
            if ($Economy) {
                $group.adena += $p[16] - $q[16]; $group.inventoryObjects += $p[17] - $q[17]; $group.paperdollObjects += $p[18] - $q[18]
            }
        }
        if ($p[14] -and ($p[14] -cne $q[14] -or $p[13] -ne $q[13])) {
            if ($q[14]) { $report.receiptChanged++ } else { $report.receiptFirstSeen++ }
            $report.receiptActions[[string]$p[15]]++
        }
        $bucket = $null
        if ($p[8] -and $p[8] -ceq $q[8]) {
            $report.sameRequest++
            if ($p[10] -gt $q[10] -and $p[9] -ge $q[9]) {
                $report.sameRequestAdvanced++; $report.cursorMinutes += $p[10] - $q[10]; $bucket = $advancing
            } elseif ($p[10] -lt $q[10] -or $p[9] -lt $q[9]) { $report.cursorRegression++ }
            elseif ($p[11] -gt $p[10]) { $bucket = $stalled }
        } elseif ($p[8] -and $q[8]) { $report.changedRequest++; $bucket = $changed }
        elseif ($p[8]) { $report.requestFirstObserved++; $bucket = $changed }
        elseif ($q[8]) { $report.requestNoLongerObserved++; $bucket = $changed }
        if ($Economy) { continue }
        $gained = [long]($p[2] - $q[2])
        $stagnantDebt = $name -ceq 'stableOffline' -and $p[4] -gt 0 -and $gained -eq 0 -and $p[3] -eq $q[3] -and $p[6] -gt 0
        if (($null -ne $bucket -and $bucket.Count -lt 6) -or $gained -gt 0 -or $stagnantDebt) {
            $control = @{ profile = $p[0]; cohort = $name; gained = $gained; debt = $p[6]
                before = @($q[1],$q[2],$q[3],$q[4],$q[6],$q[7],$q[8],$q[9],$q[10],$q[11])
                after = @($p[1],$p[2],$p[3],$p[4],$p[6],$p[7],$p[8],$p[9],$p[10],$p[11]) }
            if ($null -ne $bucket -and $bucket.Count -lt 6) { $bucket.Add($control) }
            if ($gained -gt 0) { $topExp.Add($control) }
            if ($stagnantDebt) { $topDebt.Add($control) }
        }
    }
    $report.left = $prior.Count
    if (!$Economy) {
        $report.controls = @{
            columns = 'level','exp','sp','hp','initialDebt','ecologyRevision','request','catchupRevision','cursor','target'
            sameRequestAdvancing = $advancing.ToArray(); sameRequestWaiting = $stalled.ToArray(); requestChanged = $changed.ToArray()
            topExpGain = @($topExp | Sort-Object -Property @{Expression={$_.gained};Descending=$true}, @{Expression={$_.profile}} | Select-Object -First 6)
            topStableOfflineDebtWithoutProgress = @($topDebt | Sort-Object -Property @{Expression={$_.debt};Descending=$true}, @{Expression={$_.profile}} | Select-Object -First 6)
        }
    }
    return $report
}

function Get-NightReason($Failure) {
    $message = $Failure.Exception.Message
    if ($message -cmatch '^[A-Z][A-Z0-9_]{3,50}$|^(?:CENSUS|SQL)_[A-Za-z0-9_-]{3,64}$') { return $message }
    return $Failure.Exception.GetType().Name
}

function Format-NightTime([datetimeoffset]$Time) {
    [TimeZoneInfo]::ConvertTime($Time, $nightZone).ToString('o')
}

if ($Action -ceq 'Library') { return }

if (!$RunRoot) { throw 'Supply -RunRoot for the exact observer run.' }
$RunRoot = [IO.Path]::GetFullPath($RunRoot).TrimEnd('\')
$drive = [regex]::Escape([IO.Path]::GetPathRoot($PSScriptRoot))
if ($RunRoot -notmatch ("^${drive}" + 'Temp\\Codex\\PhantomWorld\\Bartz-NightObserver\\[a-z0-9][a-z0-9-]{2,47}$')) {
    throw 'Run path must end in Temp\Codex\PhantomWorld\Bartz-NightObserver\<run>.'
}
$run = Split-Path -Leaf $RunRoot
$markerPath = Join-Path $RunRoot '.codex-owned.json'
$statusPath = Join-Path $RunRoot 'status.json'
$stopPath = Join-Path $RunRoot 'stop.json'
if ($Action -cne 'Run') {
    $marker = Read-NightJson $markerPath
    if ($marker.project -cne 'PhantomWorld' -or $marker.task -cne $task -or $marker.run -cne $run -or $marker.absolute_root -ine $RunRoot) {
        throw 'RUN_OWNER_MISMATCH'
    }
    $ownerProcess = Get-Process -Id $marker.pid -ErrorAction SilentlyContinue
    $alive = $null -ne $ownerProcess -and $ownerProcess.StartTime.ToUniversalTime().Ticks -eq $marker.startTimeUtcTicks
    if ($Action -ceq 'Stop') {
        if (!$alive) { throw 'OBSERVER_PROCESS_NOT_CURRENT' }
        if (Test-Path -LiteralPath $stopPath) { Assert-NightPath $stopPath }
        Write-NightJson $stopPath @{ run = $run; pid = $marker.pid; startTimeUtcTicks = $marker.startTimeUtcTicks }
        "Stop requested for observer $($marker.pid)."
    } else {
        $status = if (Test-Path -LiteralPath $statusPath) { Read-NightJson $statusPath }
        ConvertTo-Json -Depth 10 -InputObject @{ processAlive = $alive; owner = $marker; status = $status }
    }
    return
}

$runtime = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../../dist')).Path
$repo = Split-Path (Split-Path $runtime -Parent) -Parent
$game = Join-Path $runtime 'game'
$operator = Join-Path $repo '.phantom-local/owner-play-002/operator'
$sqlProofPath = Join-Path $repo '.phantom-local/logs/TASK131/sql-lanes/owner-play-002/sql-task131/attestation.json'
Assert-NightPath $runtime
Assert-NightPath $operator
$ownerHelper = Join-Path $runtime 'tools/LocalPlay-Ownership.ps1'
Assert-NightPath $ownerHelper
. $ownerHelper
$runtimeId = Get-LocalPlayRuntimeId $runtime
$verifiedJarKey = ''
$readerGameHash = ''
$readerGameJar = $null
$readerJdbcJar = $null
$outstandingHelper = $null

$mutex = [Threading.Mutex]::new($false, 'Global\PhantomWorld-Bartz-NightObserver-031')
$locked = $false
$ownsRun = $false
$state = $null
try {
    try { $locked = $mutex.WaitOne(0) }
    catch [Threading.AbandonedMutexException] { $locked = $true }
    if (!$locked) { throw 'OBSERVER_ALREADY_RUNNING' }
    if (Test-Path -LiteralPath $RunRoot) { throw 'RUN_ALREADY_EXISTS' }
    $parent = Split-Path -Parent $RunRoot
    Assert-NightPath (Split-Path -Parent $parent)
    [void][IO.Directory]::CreateDirectory($parent)
    Assert-NightPath $parent
    [void][IO.Directory]::CreateDirectory($RunRoot)
    Assert-NightPath $RunRoot
    $selfStarted = (Get-Process -Id $PID).StartTime.ToUniversalTime()
    $start = [datetimeoffset]::UtcNow
    $local = [TimeZoneInfo]::ConvertTime($start, $nightZone)
    $morning = $local.Date.AddHours(7)
    if ($morning -le $local.DateTime) { $morning = $morning.AddDays(1) }
    $end = [datetimeoffset]::new([TimeZoneInfo]::ConvertTimeToUtc($morning, $nightZone))
    if ($end -gt $start.AddHours(16)) { $end = $start.AddHours(16) }
    $owner = @{ project = 'PhantomWorld'; task = $task; run = $run; created_at = $start.ToString('o'); absolute_root = $RunRoot
        pid = $PID; startTimeUtcTicks = $selfStarted.Ticks; processStartUtc = $selfStarted.ToString('o'); deadlineLocal = (Format-NightTime $end) }
    Write-NightJson $markerPath $owner
    $ownsRun = $true
    $samplePath = Join-Path $RunRoot 'samples.jsonl'
    $nextFast = $start
    $nextProgress = $start
    $nextEconomy = $start
    $previousRuntime = $null
    $previousProgress = $null
    $previousEconomy = $null
    $lastSegment = $null
    $firstCensus = $false
    $acceptanceDone = !$Acceptance
    $state = @{ state = 'running'; validCycles = 0; samples = 0; deadlineLocal = (Format-NightTime $end); nextSampleLocal = (Format-NightTime $nextFast) }
    Write-NightJson $statusPath $state
    while ([datetimeoffset]::UtcNow -lt $end) {
        if (Test-Path -LiteralPath $stopPath -PathType Leaf) {
            $request = Read-NightJson $stopPath
            if ($request.run -ceq $run -and $request.pid -eq $PID -and $request.startTimeUtcTicks -eq $selfStarted.Ticks) {
                $state.state = 'stopped_by_request'; break
            }
        }
        $now = [datetimeoffset]::UtcNow
        if ($now -lt $nextFast) { Start-Sleep -Seconds 2; continue }
        $row = @{ formatVersion = 1; type = 'runtime'; utc = $now.ToString('o'); local = (Format-NightTime $now)
            elapsedSeconds = [int]($now - $start).TotalSeconds; quality = 'gap'; port = 33331; schema = $schema; census = $null; reason = $null }
        try {
            $identity = Get-NightIdentity
            $now = [datetimeoffset]::UtcNow
            $runtimeSample = Read-NightRuntime $identity $now
            $row.identity = @{}
            foreach ($name in 'segment','gsPid','gsStartUtc','lsPid','lsStartUtc','sqlPid','sqlStartUtc','sourceCommit','gameJarSha256') {
                $row.identity[$name] = $identity[$name]
            }
            $row.runtimeSourceUtc = $now.ToString('o')
            $row.quality = 'observed'
            $row.scout = $runtimeSample.scout
            $row.trainer = $runtimeSample.trainer
            $row.log = $runtimeSample.log
            $newSegment = $lastSegment -cne $identity.segment
            if ($newSegment) { $previousProgress = $null; $previousEconomy = $null }
            $logBoundary = if ($newSegment) { 'new_jvm' }
                elseif (!$previousRuntime) { 'gap' }
                else { Get-NightLogBoundary $previousRuntime.logHead $runtimeSample.logHead }
            $scoutBoundary = if ($newSegment) { 'new_jvm' }
                elseif (!$previousRuntime) { 'gap' }
                elseif ($runtimeSample.scout.session -cne $previousRuntime.scout.session) { 'scout_session_changed' }
                else { 'continuous' }
            $row.delta = @{ boundary = $logBoundary }
            if ($previousRuntime) {
                $row.delta.scout = Get-NightCounterDelta $previousRuntime.scout $row.scout $scoutCounters $scoutBoundary
                $row.delta.trainer = Get-NightCounterDelta $previousRuntime.trainer $row.trainer $trainerCounters $scoutBoundary
                $row.delta.capacity = Get-NightCounterDelta $previousRuntime.log.capacity $row.log.capacity $admissionCounters $logBoundary
                $row.delta.supply = Get-NightCounterDelta $previousRuntime.log.supply $row.log.supply $supplyCounters $logBoundary
                $row.delta.farm = Get-NightCounterDelta $previousRuntime.log.farm $row.log.farm $farmCounters $logBoundary
            }
            $previousRuntime = $runtimeSample
            $lastSegment = $identity.segment
            $takeEconomy = ($newSegment -or $now -ge $nextEconomy -or (!$acceptanceDone -and $state.validCycles -eq 1))
            $takeProgress = ($takeEconomy -or $now -ge $nextProgress)
            if ($takeProgress -and $now.AddSeconds(45) -lt $end) {
                $row.type = if ($takeEconomy) { 'economy' } else { 'progress' }
                try {
                    $census = Invoke-NightCensus $identity $takeEconomy
                    $row.census = @{ quality = 'observed'; reason = $null; sourceUtc = $census.sourceUtc; finishedUtc = $census.finishedUtc
                        consistency = $census.consistency; population = $census.population; unknownComponents = $census.unknownComponents
                        progression = (Get-NightProgress $census.profiles); progressionDelta = (Compare-NightCensus $previousProgress $census $false) }
                    if ($takeEconomy) {
                        $row.census.economy = $census.economy
                        $row.census.economyDelta = Compare-NightCensus $previousEconomy $census $true
                        $previousEconomy = $census
                        $nextEconomy = $now.AddMinutes(30)
                    }
                    $nextProgress = $now.AddMinutes(10)
                    $previousProgress = $census
                    $compact = @{ formatVersion = 1; segment = $identity.segment; sourceUtc = $census.sourceUtc
                        columns = 'id','level','exp','sp','hp','online','initialDebt','ecologyRevision','request','catchupRevision','cursor','target',
                                  'catchupStatus','receiptRevision','receiptKey','receiptOutcome','adena','inventoryObjects','paperdollObjects'
                        profiles = $census.profiles }
                    if (!$firstCensus) {
                        Write-NightJson (Join-Path $RunRoot 'baseline-private.json') $compact
                        $firstCensus = $true
                    }
                    if ($takeEconomy) { Write-NightJson (Join-Path $RunRoot 'latest-economy-private.json') $compact }
                    else { Write-NightJson (Join-Path $RunRoot 'latest-progress-private.json') $compact }
                } catch {
                    $row.census = @{ quality = 'unknown'; reason = (Get-NightReason $_) }
                    # A failed/slow sample backs off to the next minute. No immediate retry or parallel connections.
                    $nextProgress = $now.AddSeconds(60)
                    if ($takeEconomy) { $nextEconomy = $nextProgress }
                }
            }
        } catch {
            $row.quality = 'gap'; $row.reason = Get-NightReason $_; $previousRuntime = $null
        }
        if (Test-Path -LiteralPath $samplePath) {
            $size = (Get-ChildItem -LiteralPath $RunRoot -File -Force | Where-Object Name -notmatch '^reader-.+\.jar$' |
                Measure-Object -Property Length -Sum).Sum
            if ($size -ge 19MB) { $state.state = 'retention_limit'; break }
        }
        [IO.File]::AppendAllText($samplePath, (ConvertTo-Json -InputObject $row -Compress -Depth 16) + "`n", $utf8)
        if ($row.quality -ceq 'observed' -and $row.scout.quality -ceq 'observed' -and
            $row.log.capacity.quality -ceq 'observed' -and
            $row.census -and $row.census.quality -ceq 'observed') {
            $state.validCycles++
            if ($state.validCycles -ge 2) { $acceptanceDone = $true }
        }
        $nextFast = $now.AddSeconds($(if (!$acceptanceDone -and $state.validCycles -eq 1) { 70 } else { 60 }))
        if ($nextFast -le [datetimeoffset]::UtcNow) { $nextFast = [datetimeoffset]::UtcNow.AddSeconds(60) }
        $state.samples++
        $state.latestUtc = $row.utc
        $state.latestLocal = $row.local
        $state.latestQuality = $row.quality
        $state.latestReason = $row.reason
        $state.censusQuality = if ($row.census) { $row.census.quality } else { 'not_due' }
        $state.censusReason = if ($row.census) { $row.census.reason }
        $state.nextSampleLocal = Format-NightTime $nextFast
        Write-NightJson $statusPath $state
    }
    if ($state.state -ceq 'running') { $state.state = 'finished_at_deadline' }
} catch {
    if (!$ownsRun -or !$state) { throw }
    $state.state = 'error'; $state.error = Get-NightReason $_
    $state.errorLine = $_.InvocationInfo.ScriptLineNumber
    throw ('Observer stopped: ' + $state.error)
} finally {
    if ($ownsRun -and $state) {
        if (!$outstandingHelper -or $outstandingHelper.HasExited) {
            foreach ($cache in $readerGameJar,$readerJdbcJar) {
                if ($cache -and (Test-Path -LiteralPath $cache)) { Assert-NightPath $cache; [IO.File]::Delete($cache) }
            }
        }
        if ($outstandingHelper) { $outstandingHelper.Dispose() }
        $state.finishedUtc = [datetimeoffset]::UtcNow.ToString('o')
        Write-NightJson $statusPath $state
    }
    if ($locked) { $mutex.ReleaseMutex() }
    $mutex.Dispose()
}
