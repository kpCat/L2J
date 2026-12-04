#Requires -Version 7.4
[CmdletBinding()]
param(
    [Parameter(Mandatory, Position=0)][ValidateSet('Prepare','Start','Status','Stop','Verify','Upgrade','Export','Replay')][string]$Action,
    [string]$RuntimeRoot = (Join-Path $PSScriptRoot '../../dist'),
    [string]$BuildRoot,
    [string]$BackupRoot,
    [ValidatePattern('^[a-f0-9]{64}$')][string]$ExpectedArtifactPin,
    [string]$TestRoot,
    [ValidateRange(1,7200)][int]$Seconds = 7200,
    [ValidateRange(32,65536)][int]$PairLimit = 65536,
    [ValidateRange(8,256)][int]$DiskMiB = 256,
    [ValidateRange(32,16384)][int]$CampaignPairs = 512,
    [ValidateRange(0,1000)][int]$PaceMilliseconds = 40,
    [ValidateRange(1,6)][int]$Workers = 4,
    [ValidateRange(0,6)][int]$MaximumWorkers = 0,
    [ValidateRange(-1,4333)][int]$AuditFixture = -1,
    [ValidateSet('NONE','PINNED','RENAMED','COMMITTED')][string]$Fault = 'NONE',
    [switch]$Compact,
    [switch]$Recover,
    [switch]$InterruptBeforeActivation
)
$ErrorActionPreference = 'Stop'
$utf8 = [Text.UTF8Encoding]::new($false, $true)
$moduleName = 'L2J_Mobius_CT_2.6_HighFive'
$legacyTask = 'PHANTOM-PERSISTENT-COMBAT-TRAINING-045'
$continuityTask = 'PHANTOM-SIM-TRAINING-CONTINUITY-AND-TRANSFER-048'
$upgradeTask = 'PHANTOM-ADAPTIVE-PARALLEL-COMBAT-TRAINING-049'
$entrypoint = 'org.l2jmobius.gameserver.phantoms.combat.CombatTrainingMain'
$test = [bool]$TestRoot

function Assert-Plain([string]$Path, [switch]$File) {
    $item = Get-Item -Force -LiteralPath $Path
    if ($File -and $item.PSIsContainer) { throw 'EXPECTED_TRAINER_FILE' }
    for ($node = $item; $null -ne $node; $node = $(if ($node.PSIsContainer) { $node.Parent } else { $node.Directory })) {
        if ($node.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'TRAINER_REPARSE_POINT' }
    }
    $item.FullName
}

function Read-Small([string]$Path, [int]$Limit = 65536) {
    $actual = Assert-Plain $Path -File
    $file = [IO.File]::Open($actual, 'Open', 'Read', 'ReadWrite, Delete')
    try {
        if ($file.Length -gt $Limit) { throw 'TRAINER_CONTROL_FILE_BOUND' }
        $reader = [IO.StreamReader]::new($file, $utf8)
        try { $reader.ReadToEnd() } finally { $reader.Dispose() }
    } finally { $file.Dispose() }
}

function Write-Control([string]$Path, [string]$Text) {
    $temporary = "$Path.$([guid]::NewGuid().ToString('n')).new"
    $stream = [IO.File]::Open($temporary, 'CreateNew', 'Write', 'None')
    try { $stream.Write($utf8.GetBytes($Text)); $stream.Flush($true) } finally { $stream.Dispose() }
    [IO.File]::Move($temporary, $Path, $true)
}

function Assert-Scratch([string]$Root, [switch]$ForUpgrade) {
    $rootPath = Assert-Plain $Root
    $marker = Read-Small (Join-Path $rootPath '.codex-owned.json') | ConvertFrom-Json -AsHashtable
    $allowed = if ($ForUpgrade) { @($upgradeTask) } else { $legacyTask,$continuityTask,$upgradeTask }
    if ($marker.task -cnotin $allowed -or $marker.project -cne 'PhantomWorld' -or $marker.absolute_root -ine $rootPath -or
        [IO.Path]::GetFileName($rootPath) -cne $marker.run -or [IO.Path]::GetFileName([IO.Path]::GetDirectoryName($rootPath)) -cne $marker.task) {
        throw 'FOREIGN_TRAINER_SCRATCH'
    }
    $rootPath
}

$runtime = Assert-Plain ([IO.Path]::GetFullPath($RuntimeRoot))
if (!(Test-Path -LiteralPath (Join-Path $runtime 'game/data/stats') -PathType Container) -or
    [IO.Path]::GetFileName($runtime) -ine 'dist' -or [IO.Path]::GetFileName([IO.Path]::GetDirectoryName($runtime)) -ine $moduleName) {
    throw 'UNRECOGNIZED_STOCK_RUNTIME'
}
if ($test) {
    $scratch = Assert-Scratch $TestRoot
    $tool = Join-Path $scratch 'trainer-tools'
    $corpus = Join-Path $scratch 'trainer-corpus'
} else {
    $tool = Join-Path $runtime 'tools/combat-training'
    $corpus = Join-Path $runtime 'learned/combat-training'
}
$tool = [IO.Path]::GetFullPath($tool)
$corpus = [IO.Path]::GetFullPath($corpus)
$stock = Join-Path $tool 'stock'
$game = Join-Path $runtime 'game'
$controlPath = Join-Path $tool 'worker.json'
$statusPath = Join-Path $tool 'trainer-status.json'
$manifestPath = Join-Path $tool 'inputs.tsv'
$activePath = Join-Path $tool 'active-generation.tsv'

function Get-Hash([string]$Path) {
    (Get-FileHash -Algorithm SHA256 -LiteralPath (Assert-Plain $Path -File)).Hash.ToLowerInvariant()
}

function Get-StockPaths {
    $fixed = @('config/AccessLevels.xml','config/AdminCommands.xml','config/IdManager.ini','config/NPC.ini','config/Player.ini','config/Rates.ini','config/Scripts.xml',
        'config/Custom/ClassBalance.ini','config/Custom/ServitorShare.ini','data/CategoryData.xml','data/Doors.xml',
        'data/ElementalAttributeData.xml','data/EnchantItemData.xml','data/EnchantItemGroups.xml','data/EnchantSkillGroups.xml',
        'data/InstanceNames.xml','data/PetSkillData.xml','data/SkillLearn.xml')
    $paths = [Collections.Generic.List[string]]::new()
    foreach ($relative in $fixed) { $paths.Add($relative) }
    foreach ($subtree in 'data/stats','data/xsd','data/scripts','data/zones','data/instances','data/phantoms/progression') {
        $dir = Assert-Plain (Join-Path $game $subtree)
        foreach ($item in Get-ChildItem -Force -LiteralPath $dir -Recurse) {
            if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'STOCK_REPARSE_POINT' }
            if (!$item.PSIsContainer -and $item.Extension -cin @('.xml','.xsd','.java')) {
                $paths.Add([IO.Path]::GetRelativePath($game, $item.FullName).Replace('\','/'))
            }
        }
    }
    $paths.Sort([StringComparer]::Ordinal)
    return $paths
}

function Assert-Owned {
    $null = Assert-Plain $tool
    $null = Assert-Plain $corpus
    $owner = Read-Small (Join-Path $tool 'owner.txt') 128
    if ($owner -cnotmatch '^[a-f0-9-]{36}\n$' -or $owner -cne (Read-Small (Join-Path $corpus 'owner.txt') 128)) {
        throw 'TRAINER_OWNER_MISMATCH'
    }
}

function Read-Worker {
    if (!(Test-Path -LiteralPath $controlPath)) { return $null }
    $worker = Read-Small $controlPath | ConvertFrom-Json -AsHashtable -DateKind String
    if ($worker.schema -ne 1 -or $worker.runId -cnotmatch '^[a-f0-9-]{36}$' -or $worker.pid -le 0 -or $worker.ticks -le 0) {
        throw 'STALE_OR_FOREIGN_WORKER_MARKER'
    }
    $process = Get-Process -Id $worker.pid -ErrorAction SilentlyContinue
    if (!$process) { $worker.alive = $false; return $worker }
    if ($process.StartTime.ToUniversalTime().Ticks -ne $worker.ticks -or $process.Path -ine $worker.java) {
        throw 'STALE_OR_FOREIGN_WORKER_MARKER'
    }
    $fact = Get-CimInstance Win32_Process -Filter "ProcessId=$($worker.pid)"
    if (!$fact.CommandLine -or $fact.CommandLine -notmatch [regex]::Escape($entrypoint) -or
        !$fact.CommandLine.Contains($worker.runId) -or !$fact.CommandLine.Contains($tool) -or !$fact.CommandLine.Contains($corpus)) {
        if ($process.HasExited) { $worker.alive = $false; return $worker }
        throw 'STALE_OR_FOREIGN_WORKER_MARKER'
    }
    $worker.alive = $true
    return $worker
}

function Confirm-Inputs([switch]$CurrentStock) {
    $pin = (Read-Small (Join-Path $tool 'input.sha256') 128).Trim()
    if ($pin -cnotmatch '^[a-f0-9]{64}$' -or (Get-Hash $manifestPath) -cne $pin) { throw 'TRAINER_INPUT_MANIFEST_MISMATCH' }
    $rows = Read-Small $manifestPath 2097152
    $stockPaths = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $artifactPaths = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    $stockRows = [Collections.Generic.List[string]]::new()
    $artifacts = [Collections.Generic.Dictionary[string,string]]::new([StringComparer]::Ordinal)
    foreach ($row in ($rows.TrimEnd() -split '\r?\n')) {
        $type, $relative, $sha = $row -split "`t"
        if ($relative -cnotmatch "^[A-Za-z0-9_+ .'()/-]+$" -or $relative -match '^/|//|(^|/)\.\.?(/|$)' -or $sha -cnotmatch '^[a-f0-9]{64}$') {
            throw 'TRAINER_INPUT_MANIFEST_ROW'
        }
        if ($type -ceq 'stock' -and $stockPaths.Add($relative)) {
            if ((Get-Hash (Join-Path $stock $relative)) -cne $sha) { throw "PINNED_STOCK_COPY_CHANGED $relative" }
            if ($CurrentStock -and (Get-Hash (Join-Path $game $relative)) -cne $sha) { throw "CURRENT_STOCK_CHANGED $relative" }
            $stockRows.Add($row)
        } elseif ($type -ceq 'artifact' -and $artifactPaths.Add($relative) -and $relative -match '^[^/]+\.jar$') {
            if ((Get-Hash (Join-Path $tool "runner/$relative")) -cne $sha) { throw "TRAINER_ARTIFACT_CHANGED $relative" }
            $artifacts.Add($relative, $sha)
        } else { throw 'TRAINER_INPUT_MANIFEST_ROW' }
    }
    if ($CurrentStock -and !$stockPaths.SetEquals([string[]](Get-StockPaths))) { throw 'CURRENT_STOCK_INVENTORY_CHANGED' }
    $actual = [Collections.Generic.List[string]]::new()
    foreach ($file in Get-ChildItem -Force -Recurse -LiteralPath $stock) {
        if ($file.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'TRAINER_STOCK_REPARSE_POINT' }
        if (!$file.PSIsContainer) { $actual.Add([IO.Path]::GetRelativePath($stock, $file.FullName).Replace('\','/')) }
    }
    if (!$stockPaths.SetEquals($actual) -or !$artifactPaths.Contains('PhantomCombatTrainer.jar') -or !$artifactPaths.Contains('TrainerCore.jar')) {
        throw 'TRAINER_INPUT_INVENTORY_CHANGED'
    }
    $runners = Get-ChildItem -LiteralPath (Join-Path $tool 'runner') -Force
    if (@($runners | Where-Object { $_.PSIsContainer -or $_.Attributes -band [IO.FileAttributes]::ReparsePoint }).Count -or
        !$artifactPaths.SetEquals([string[]]$runners.Name) -or (Test-Path -LiteralPath (Join-Path $tool 'libs'))) {
        throw 'TRAINER_ARTIFACT_INVENTORY_CHANGED'
    }
    @{ pin=$pin; stockPin=(Get-TextHash (($stockRows -join "`n") + "`n")); artifacts=$artifacts;
        classpath=(@($artifactPaths | Sort-Object | ForEach-Object { Join-Path $tool "runner/$_" }) -join [IO.Path]::PathSeparator) }
}

function Get-BartzHealth {
    $owner = & (Assert-Plain (Join-Path $runtime 'STATUS.cmd') -File) | ConvertFrom-Json -AsHashtable
    if ($LASTEXITCODE -or $owner.game.state -cne 'RUNNING' -or !$owner.game.recordVerified -or
        $owner.login.state -cne 'RUNNING' -or !$owner.login.recordVerified -or
        @($owner.sql).Count -ne 1 -or $owner.sql[0].LocalPort -ne 33331 -or $owner.sql[0].LocalAddress -ne '127.0.0.1') {
        throw 'BARTZ_OWNER_STATUS_REFUSED'
    }
    $native = Read-Small (Join-Path $runtime 'learned/combat-v2/runtime-status.json') | ConvertFrom-Json -AsHashtable -DateKind String
    $scoutFile = Get-Item -LiteralPath (Join-Path $game 'data/phantoms/travel/learned/physical-scout-status.txt')
    $scoutText = Read-Small $scoutFile.FullName
    $scouts = @{}
    foreach ($field in 'state','heap_max_bytes','heap_used_bytes','path_queue','physical_ceiling','ordinary_target','process_cpu') {
        $entries = [regex]::Matches($scoutText, "(?m)^${field}=([^\r\n]+)\r?$")
        if ($entries.Count -ne 1) { throw "BARTZ_SCOUT_STATUS_FIELD $field" }
        $scouts[$field] = $entries[0].Groups[1].Value
    }
    $gs = Get-Process -Id $native.pid
    $gsStart = [DateTimeOffset]$gs.StartTime
    $nativeAge = ([DateTimeOffset]::UtcNow - [DateTimeOffset]::Parse($native.updatedUtc)).TotalSeconds
    $scoutAge = ([DateTime]::UtcNow - $scoutFile.LastWriteTimeUtc).TotalSeconds
    if ($native.state -cne 'ACTIVE' -or $nativeAge -lt -5 -or $nativeAge -gt 150 -or $scoutAge -lt -5 -or $scoutAge -gt 150 -or
        $native.pid -ne $owner.game.pid -or $gsStart.UtcTicks -ne $owner.game.startTimeUtcTicks -or
        [Math]::Abs(($gsStart - [DateTimeOffset]::Parse($native.processStartedUtc)).TotalSeconds) -ge 1 -or
        $scouts.state -cne 'PHYSICAL_SCOUTS_RUNNING' -or [long]$scouts.heap_max_bytes -ne 12GB -or
        [long]$scouts.heap_used_bytes -le 0 -or [long]$scouts.heap_used_bytes -ge 11.2GB -or [int]$scouts.path_queue -gt 16 -or
        ![double]::IsFinite([double]$scouts.process_cpu) -or [double]$scouts.process_cpu -ge .9 -or
        [int]$scouts.physical_ceiling -ne 160 -or [int]$scouts.ordinary_target -ne 128 -or
        (Get-CimInstance Win32_OperatingSystem).FreePhysicalMemory -lt 2097152) { throw 'BARTZ_PREFLIGHT_REFUSED' }
    @{ pid = $gs.Id; epoch = $gsStart.ToUnixTimeMilliseconds() }
}

. (Join-Path $PSScriptRoot 'BartzCombatTrainingUpgrade.ps1')

function Invoke-Trainer($Inputs, [string]$Operation, $Health) {
    $java = Assert-Plain (Get-Command java.exe -CommandType Application).Source -File
    $runId = [guid]::NewGuid().ToString()
    $mode = if ($test) { 'test' } else { 'pilot' }
    $start = [Diagnostics.ProcessStartInfo]::new()
    $start.FileName = $java
    $start.WorkingDirectory = $stock
    $start.UseShellExecute = $false
    $start.CreateNoWindow = $true
    $start.WindowStyle = 'Hidden'
    $start.RedirectStandardOutput = $Operation -ne 'run'
    $start.RedirectStandardError = $start.RedirectStandardOutput
    foreach ($name in 'JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS','_JAVA_OPTIONS','CLASSPATH') { [void]$start.Environment.Remove($name) }
    if ($Operation -ceq 'replay') { $start.ArgumentList.Add("-Dphantom.course.auditFixture=$AuditFixture") }
    $course = $Operation -ceq 'run' -and $Inputs.generationVersion -ceq $activeVersion
    $adaptive = $Operation -ceq 'run' -and $Inputs.generationVersion -cin @($activeVersion,$pilotActiveVersion)
    $processors = if ($course -and $MaximumWorkers) { $MaximumWorkers } elseif ($adaptive) { $Workers } else { 1 }
    if ($course -and $processors -lt $Workers) { throw 'TRAINER_WORKER_LIMIT' }
    foreach ($arg in @('-Xms128m','-Xmx1400m',"-XX:ActiveProcessorCount=$processors",'-XX:+UseSerialGC','-XX:+DisableAttachMechanism',
        "-Djava.io.tmpdir=$(Join-Path $tool 'tmp')",'-cp',$Inputs.classpath,$entrypoint,$Operation,$tool,$corpus,$runId,$Inputs.pin,
        $mode,$Fault,$Seconds,$PairLimit,($DiskMiB * 1MB),$CampaignPairs,$PaceMilliseconds,$Health.pid,$Health.epoch)) {
        $start.ArgumentList.Add([string]$arg)
    }
    if ($Inputs.artifactPin) { $start.ArgumentList.Add($Inputs.artifactPin) }
    if ($adaptive) { $start.ArgumentList.Add([string]$Workers) }
    if ($course) { $start.ArgumentList.Add([string]$processors) }
    $process = [Diagnostics.Process]::Start($start)
    try {
        if ($Operation -ne 'run') {
            $output = $process.StandardOutput.ReadToEndAsync()
            $errors = $process.StandardError.ReadToEndAsync()
            $process.WaitForExit()
            if ($process.ExitCode) {
                $label = if ($Operation -eq 'compact') { 'VERIFY' } else { $Operation.ToUpperInvariant() }
                throw "TRAINER_${label}_FAILED $($errors.GetAwaiter().GetResult())"
            }
            return $output.GetAwaiter().GetResult().Trim()
        }
        $startTicks = $process.StartTime.ToUniversalTime().Ticks
        $process.PriorityClass = 'BelowNormal'
        Write-Control $controlPath ((@{schema=1; runId=$runId; pid=$process.Id; ticks=$startTicks; java=$java} | ConvertTo-Json -Compress) + "`n")
        Write-Control (Join-Path $tool "ready-$runId") "$runId`n$($process.Id)`n"
        @{ state='STARTING'; pid=$process.Id; runId=$runId; creationTicks=$startTicks; corpus=$corpus; tool=$tool;
            source='SIMULATED'; artifactPin=$Inputs.artifactPin } | ConvertTo-Json -Compress
    } finally { $process.Dispose() }
}

if ((($Recover -or $InterruptBeforeActivation -or $BackupRoot -or $ExpectedArtifactPin) -and $Action -ne 'Upgrade') -or
    ($InterruptBeforeActivation -and !$test) -or ($Compact -and $Action -ne 'Verify') -or
    ($MaximumWorkers -and $Action -ne 'Start') -or (($AuditFixture -ge 0) -ne ($Action -eq 'Replay'))) { throw 'TRAINER_OPERATION_OPTION' }

if ($Action -eq 'Prepare') {
    $parent = Assert-Plain (Split-Path -Parent $tool)
    $installLockPath = Join-Path $parent '.combat-training-install.lock'
    if (Test-Path -LiteralPath $installLockPath) { $null = Assert-Plain $installLockPath -File }
    $install = [IO.File]::Open($installLockPath, 'OpenOrCreate', 'ReadWrite', 'None')
    try {
        if (!(Test-Path -LiteralPath $tool)) {
            if (Test-Path -LiteralPath $corpus) { throw 'FOREIGN_CORPUS_ROOT' }
            if (!$BuildRoot) { throw 'TRAINER_BUILD_ROOT_REQUIRED' }
            $base = Assert-Scratch ([IO.Path]::GetDirectoryName([IO.Path]::GetFullPath($BuildRoot)))
            if ([IO.Path]::GetFullPath($BuildRoot) -ine (Join-Path $base 'build')) { throw 'TRAINER_BUILD_ROOT_MISMATCH' }
            $null = Assert-Plain (Split-Path -Parent $corpus)
            $null = New-Item -ItemType Directory -Path $tool
            $null = New-Item -ItemType Directory -Path $corpus
            $owner = $utf8.GetBytes([guid]::NewGuid().ToString() + "`n")
            foreach ($root in $tool,$corpus) {
                $marker = [IO.File]::Open((Join-Path $root 'owner.txt'), 'CreateNew', 'Write', 'None')
                try { $marker.Write($owner); $marker.Flush($true) } finally { $marker.Dispose() }
            }
            $newInstall = $true
        }
    } finally { $install.Dispose() }
}
if ($Action -eq 'Status' -and !(Test-Path -LiteralPath $tool)) {
    '{"schema":1,"state":"NOT_PREPARED","alive":false}'
    return
}
Assert-Owned
if ($Action -eq 'Status') {
    $worker = Read-Worker
    $status = if (Test-Path -LiteralPath $statusPath) { Read-Small $statusPath | ConvertFrom-Json -AsHashtable -DateKind String }
    if (!$worker -or !$status -or $status.runId -cne $worker.runId) {
        $status = @{ schema=1; state=$(if ($worker.alive) { 'STARTING' } elseif ($worker) { 'EXITED_WITHOUT_STATUS' } else { 'PREPARED' }); runId=$worker.runId }
    } elseif (!$worker.alive -and $status.state -in 'RUNNING','STARTING' -and $status.pid -eq $worker.pid) {
        $status.state = 'EXITED_WITHOUT_CHECKPOINT_STATUS'
    }
    $status.alive = [bool]$worker.alive
    if (Test-Path -LiteralPath $activePath) {
        $selected = Read-ActiveMarker
        $status.artifactPin = $selected.artifactPin
        $status.lineagePin = $selected.lineagePin
    }
    $status | ConvertTo-Json -Depth 10 -Compress
    return
}
$operatorLockPath = Join-Path $tool 'operator.lock'
if (Test-Path -LiteralPath $operatorLockPath) { $null = Assert-Plain $operatorLockPath -File }
$operator = [IO.File]::Open($operatorLockPath, 'OpenOrCreate', 'ReadWrite', 'None')
try {
    $worker = Read-Worker
    if ($Action -eq 'Stop') {
        if ($worker.alive) {
            Write-Control (Join-Path $tool "stop-$($worker.runId)") "$($worker.runId)`n"
            @{ state='STOP_REQUESTED'; pid=$worker.pid; runId=$worker.runId } | ConvertTo-Json -Compress
        } else { '{"state":"STOPPED"}' }
        return
    }
    if ($worker.alive) { throw 'TRAINER_ALREADY_RUNNING' }
    if ($Action -eq 'Prepare') {
        if ($newInstall) {
            $rows = [Collections.Generic.List[string]]::new()
            foreach ($relative in Get-StockPaths) {
                $source = Join-Path $game $relative
                $destination = Join-Path $stock $relative
                $sha = Get-Hash $source
                [void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($destination))
                [IO.File]::Copy($source, $destination)
                if ((Get-Hash $destination) -cne $sha) { throw "STOCK_CHANGED_DURING_COPY $relative" }
                $rows.Add("stock`t$relative`t$sha")
            }
            $artifacts = [ordered]@{
                'PhantomCombatTrainer.jar' = (Join-Path $BuildRoot 'combat-trainer/PhantomCombatTrainer.jar')
                'TrainerCore.jar' = (Join-Path $BuildRoot 'dist/libs/GameServer.jar')
            }
            $libs = Join-Path $base "$moduleName/dist/libs"
            foreach ($library in Get-ChildItem -LiteralPath $libs -File -Filter '*.jar') {
                if ($library.Name -match '^(HikariCP|slf4j-api|slf4j-simple)-[0-9][0-9.]+\.jar$') { $artifacts[$library.Name] = $library.FullName }
            }
            [void][IO.Directory]::CreateDirectory((Join-Path $tool 'runner'))
            [void][IO.Directory]::CreateDirectory((Join-Path $tool 'tmp'))
            foreach ($name in $artifacts.Keys) {
                $destination = Join-Path $tool "runner/$name"
                $sha = Get-Hash $artifacts[$name]
                [IO.File]::Copy($artifacts[$name], $destination)
                if ((Get-Hash $destination) -cne $sha) { throw 'TRAINER_ARTIFACT_COPY_MISMATCH' }
                $rows.Add("artifact`t$name`t$sha")
            }
            Write-Control $manifestPath (($rows -join "`n") + "`n")
            Write-Control (Join-Path $tool 'input.sha256') ((Get-Hash $manifestPath) + "`n")
        }
        Confirm-Inputs -CurrentStock | Select-Object pin | ConvertTo-Json -Compress
        return
    }
    if ((!$test -and $Fault -ne 'NONE') -or $PairLimit % 32 -ne 0 -or $CampaignPairs % 32 -ne 0) { throw 'TRAINER_LIMIT_OR_TEST_FAULT' }
    $inputs = Confirm-Inputs -CurrentStock:($Action -in 'Start','Upgrade','Export')
    if ($Action -eq 'Upgrade') {
        if ($Fault -ne 'NONE') { throw 'TRAINER_OPERATION_OPTION' }
        Install-TrainerUpgrade $inputs
        return
    }
    if (($Action -eq 'Start' -or $Compact) -and !(Test-Path -LiteralPath $activePath) -and
        (Test-Path -LiteralPath (Join-Path $tool 'generations'))) { throw 'TRAINER_UPGRADE_STAGING_REQUIRES_RECOVER' }
    if (Test-Path -LiteralPath $activePath) { $inputs = Get-ActiveGeneration $inputs }
    if ($Action -eq 'Export' -and !$inputs.artifactPin) { throw 'TRAINER_EXPORT_REQUIRES_UPGRADE' }
    $health = if (!$test -and $Action -eq 'Start') { Get-BartzHealth } else { @{ pid=0; epoch=0 } }
    $operation = if ($Action -eq 'Start') { 'run' } elseif ($Action -eq 'Export') { 'export' }
        elseif ($Action -eq 'Replay') { 'replay' } elseif ($Compact) { 'compact' } else { 'verify' }
    Invoke-Trainer $inputs $operation $health
} finally { $operator.Dispose() }
