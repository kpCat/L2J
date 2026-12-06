#Requires -Version 7.4
[CmdletBinding()]
param(
    [Parameter(Mandatory, Position=0)][ValidateSet('Prepare','Arm','Seal','Start','Status','Stop','Verify')][string]$Action,
    [string]$RuntimeRoot = (Join-Path $PSScriptRoot '../../dist'),
    [string]$BuildRoot,
    [ValidatePattern('^[a-f0-9]{40}$')][string]$SourceCommit,
    [ValidatePattern('^[a-f0-9]{64}$')][string]$ApprovedPlan,
    [string]$TestRoot,
    [string]$SourceProofRoot,
    [ValidateRange(1,6)][int]$Workers = 4,
    [ValidateRange(1,6)][int]$MaximumWorkers = 4,
    [switch]$DirectCourse,
    [switch]$UtilityCourse,
    [switch]$ObservedCourse,
    [switch]$OpeningCourse,
    [switch]$Retry060,
    [switch]$StageProduction,
    [ValidateRange(1,256)][int]$FixtureCells = 24
)

$ErrorActionPreference = 'Stop'
if (@($DirectCourse, $UtilityCourse, $ObservedCourse, $OpeningCourse).Where({ $_ }).Count -gt 1) { throw 'COURSE_CONFLICTING_VERSION' }
if ($Retry060 -and !$OpeningCourse) { throw 'COURSE_060_R2_SCOPE' }
$finiteCourse = $ObservedCourse -or $OpeningCourse
$version = if ($Retry060) { '060-r2' } elseif ($OpeningCourse) { '060' } elseif ($ObservedCourse) { '059' } elseif ($UtilityCourse) { '058' } elseif ($DirectCourse) { '057' } else { '056' }
if (($Action -cin 'Arm','Seal' -and !$finiteCourse) -or ($finiteCourse -and ($Action -ceq 'Prepare' -or $StageProduction))) {
    throw "COURSE_${version}_OPERATION_SCOPE"
}
$stagedCourse = $DirectCourse -or $UtilityCourse -or $finiteCourse
$task = switch ($version) {
    '057' { 'PHANTOM-SOLO-RANGED-MAGIC-COVERAGE-057' }
    '058' { 'PHANTOM-SOLO-CLASS-ABILITIES-AND-KNOWLEDGE-COMPATIBILITY-058' }
    '059' { 'PHANTOM-LIVE-TACTICAL-KNOWLEDGE-APPLICABILITY-059' }
    '060' { 'PHANTOM-SOLO-OPENING-AND-LIVE-DEMAND-060' }
    '060-r2' { 'PHANTOM-SOLO-OPENING-AND-LIVE-DEMAND-060' }
    default { 'PHANTOM-FULL-AUTO-RESERVE-COURSE-056' }
}
$implementation = if ($finiteCourse) { '058' } else { $version }
$javaClass = "org.l2jmobius.gameserver.phantoms.combat.CombatTraining${implementation}Course"
if ($StageProduction -and (!$stagedCourse -or !$TestRoot -or $Action -cnotin @('Prepare','Verify'))) {
    throw $(if ($UtilityCourse) { 'COURSE_058_STAGE_SCOPE' } else { 'COURSE_057_STAGE_SCOPE' })
}
if ($stagedCourse -and (($Action -ceq 'Prepare' -and !$TestRoot) -or $SourceProofRoot)) {
    throw "COURSE_${version}_PREPARE_SCOPE"
}
$jars = 'HikariCP-7.0.2.jar','PhantomCombatTrainer.jar','TrainerCore.jar','slf4j-api-2.0.17.jar','slf4j-simple-2.0.17.jar'
$encoding = [Text.UTF8Encoding]::new($false, $true)

function Plain([string]$Path) {
    $item = Get-Item -LiteralPath $Path -Force
    for ($node = $item; $null -ne $node; $node = $(if ($node.PSIsContainer) { $node.Parent } else { $node.Directory })) {
        if ($node.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'COURSE_056_REPARSE_POINT' }
    }
    $item.FullName
}

function Text([string]$Path, [int]$Limit) {
    $stream = [IO.File]::Open((Plain $Path), 'Open', 'Read', 'ReadWrite, Delete')
    try {
        if ($stream.Length -gt $Limit) { throw 'COURSE_056_CONTROL_SIZE' }
        $reader = [IO.StreamReader]::new($stream, $encoding)
        $reader.ReadToEnd()
    } finally { $stream.Dispose() }
}

function Write-Control([string]$Path, [string]$Value) {
    $temporary = "$Path.$([guid]::NewGuid().ToString('N')).new"
    $stream = [IO.File]::Open($temporary, 'CreateNew', 'Write', 'None')
    try {
        $stream.Write($encoding.GetBytes($Value))
        $stream.Flush($true)
    } finally { $stream.Dispose() }
    [IO.File]::Move($temporary, $Path, $true)
}

function Hash([string]$Path) { (Get-FileHash -LiteralPath (Plain $Path) -Algorithm SHA256).Hash.ToLowerInvariant() }

function OperatorSid { [Security.Principal.WindowsIdentity]::GetCurrent().User }

function Protect-ObservedTool([string]$Path) {
    $owner = OperatorSid
    $system = [Security.Principal.SecurityIdentifier]::new('S-1-5-18')
    $acl = [Security.AccessControl.DirectorySecurity]::new()
    $acl.SetOwner($owner)
    $acl.SetAccessRuleProtection($true, $false)
    foreach ($id in @($owner, $system) | Select-Object -Unique) {
        $acl.AddAccessRule([Security.AccessControl.FileSystemAccessRule]::new(
            $id, 'FullControl', 'ContainerInherit, ObjectInherit', 'None', 'Allow'))
    }
    Set-Acl -LiteralPath (Plain $Path) -AclObject $acl
}

function Assert-ObservedPrivate([string]$Path) {
    $owner = OperatorSid
    $acl = Get-Acl -LiteralPath (Plain $Path)
    $allow = $acl.GetAccessRules($true, $true, [Security.Principal.SecurityIdentifier]) |
        Where-Object AccessControlType -eq 'Allow'
    if ($acl.GetOwner([Security.Principal.SecurityIdentifier]) -ne $owner -or
        @($allow | Where-Object { $_.IdentityReference -ne $owner -and $_.IdentityReference.Value -cne 'S-1-5-18' }).Count) {
        throw "COURSE_${version}_SIGNER_ACL"
    }
}

function Owned-Scratch([string]$Path) {
    $root = Plain ([IO.Path]::GetFullPath($Path))
    $marker = Text (Join-Path $root '.codex-owned.json') 4096 | ConvertFrom-Json -AsHashtable
    if ($marker.task -cne $task -or $marker.project -cne 'PhantomWorld' -or $marker.absolute_root -ine $root -or
        $marker.run -cne (Split-Path -Leaf $root) -or (Split-Path -Leaf (Split-Path -Parent $root)) -cne $task) {
        throw 'COURSE_056_FOREIGN_SCRATCH'
    }
    $root
}

$dist = Plain ([IO.Path]::GetFullPath($RuntimeRoot))
if ((Split-Path -Leaf $dist) -cne 'dist' -or (Split-Path -Leaf (Split-Path -Parent $dist)) -cne 'L2J_Mobius_CT_2.6_HighFive') {
    throw 'COURSE_056_DIST_SCOPE'
}
$stock = Plain (Join-Path $dist 'tools/combat-training/stock')
if ($MaximumWorkers -lt $Workers -or (!$TestRoot -and $Workers -lt 4)) { throw 'COURSE_056_WORKER_LIMIT' }
$sandbox = if ($TestRoot) { Owned-Scratch $TestRoot } else { $null }
$tool = if ($sandbox) { Join-Path $sandbox "tools-$version" } else { Join-Path $dist "tools/combat-training-$version" }
$corpus = if ($sandbox) { Join-Path $sandbox "learned-$version" } else { Join-Path $dist "learned/combat-training-$version" }
$runner = Join-Path $tool 'runner'
$workerPath = Join-Path $tool 'worker.json'
$stopPath = Join-Path $tool 'stop.request'
$statusPath = Join-Path $tool 'course-status.properties'
$planPath = Join-Path $corpus 'plan.tsv'
$campaignPath = Join-Path $corpus 'campaign.tsv'
$java = (Get-Command java.exe -CommandType Application).Source

function Worker([string]$Path = $workerPath) {
    if (!(Test-Path -LiteralPath $Path -PathType Leaf)) { return $null }
    $worker = Text $Path 8192 | ConvertFrom-Json -AsHashtable
    $process = Get-Process -Id $worker.pid -ErrorAction SilentlyContinue
    $recordedExe = if ($finiteCourse -and $worker.schema -eq 1) { $worker.java } else { $worker.exe }
    $worker.alive = [bool]($process -and !$process.HasExited -and $process.Path -ieq $recordedExe -and
        $process.StartTime.ToUniversalTime().Ticks -eq $worker.ticks)
    $worker
}

function Status {
    if (!(Test-Path -LiteralPath $tool -PathType Container)) { return @{ state='NOT_PREPARED'; alive=$false } }
    $worker = Worker
    $state = if ($worker -and $worker.alive) { 'STARTING' } elseif (Test-Path -LiteralPath $planPath) { 'PREPARED' } else { 'PREPARE_INCOMPLETE' }
    if ($finiteCourse -and !$worker.alive -and (Test-Path -LiteralPath $campaignPath -PathType Leaf)) {
        $state = if (Test-Path -LiteralPath (Join-Path $corpus 'seal.tsv') -PathType Leaf) { 'SEALED' }
            elseif ($OpeningCourse -and (Test-Path -LiteralPath (Join-Path $corpus 'demand.tsv') -PathType Leaf)) { 'DEMAND_SEALED' }
            else { 'ARMED' }
    }
    $status = [ordered]@{ state=$state; alive=[bool]($worker -and $worker.alive) }
    if (Test-Path -LiteralPath $statusPath -PathType Leaf) {
        foreach ($line in (Text $statusPath 16384) -split "`n" | Where-Object Length) {
            $key, $value = $line -split '=', 2
            $status[$key] = $value
        }
        if (!$status.alive -and $status.state -cin 'STARTING','RUNNING','WAITING_HEALTH') { $status.state = 'EXITED_WITHOUT_TERMINAL' }
    }
    $status.worker = $worker
    if ($finiteCourse -and (Test-Path -LiteralPath $campaignPath -PathType Leaf)) { $status.campaign = Hash $campaignPath }
    if ($OpeningCourse) { $status.lineage = $version }
    $status
}

function Arguments([string]$Classpath, [string]$Operation, [string]$Pin, [long]$GamePid, [long]$GameEpoch) {
    if ($finiteCourse) { "-Dphantom.combat.courseVersion=$version" }
    if ($StageProduction) { "-Dphantom.course${version}.stageProduction=true" }
    elseif ($stagedCourse -and $sandbox -and $Operation -ceq 'prepare') { "-Dphantom.course${version}.fixtureCells=$FixtureCells" }
    @('-Xms128m','-Xmx1536m','-Dfile.encoding=UTF-8','-cp',$Classpath,$javaClass,$Operation,
        $dist,$tool,$corpus,$Pin,[string]$GamePid,[string]$GameEpoch,[string]$Workers,[string]$MaximumWorkers)
}

function Invoke-Worker([string[]]$argv) {
    Push-Location -LiteralPath $stock
    try { & $java @argv; $code = $LASTEXITCODE } finally { Pop-Location }
    if ($code -ne 0) { throw "COURSE_056_JAVA_EXIT_$code" }
}

function Bartz-Identity {
    $owner = & (Plain (Join-Path $dist 'STATUS.cmd')) | ConvertFrom-Json -AsHashtable
    if ($LASTEXITCODE -ne 0 -or !$owner.game.recordVerified -or $owner.game.state -cne 'RUNNING' -or
        !$owner.login.recordVerified -or $owner.login.state -cne 'RUNNING' -or @($owner.sql).Count -ne 1 -or
        $owner.sql[0].LocalPort -ne 33331 -or $owner.sql[0].LocalAddress -ne '127.0.0.1' -or
        (Hash (Join-Path $dist 'libs/GameServer.jar')) -cne (Hash (Join-Path $runner 'TrainerCore.jar'))) {
        throw 'COURSE_056_BARTZ_IDENTITY'
    }
    $runtime = Text (Join-Path $dist 'learned/combat-v2/runtime-status.json') 262144 | ConvertFrom-Json -AsHashtable -DateKind String
    $age = ([DateTimeOffset]::UtcNow - [DateTimeOffset]::Parse($runtime.updatedUtc)).TotalSeconds
    if ($runtime.pid -ne $owner.game.pid -or $age -lt -5 -or $age -gt 150) { throw 'COURSE_056_FOLLOW_IDENTITY' }
    @{ pid=$owner.game.pid; runtime=$runtime; epoch=([DateTimeOffset][datetime]::new($owner.game.startTimeUtcTicks, [DateTimeKind]::Utc)).ToUnixTimeMilliseconds() }
}

function Observed-Identity([string]$Required, [string]$Plan) {
    if ($sandbox) { throw "COURSE_${version}_LIVE_SCOPE" }
    $identity = Bartz-Identity
    $runtime = $identity.runtime
    $advisor = $runtime.decisionAdvisor
    $follow = $advisor["utilitySim$(if ($OpeningCourse) { '060' } else { $version })"]
    if ($runtime.state -cne 'ACTIVE' -or $follow.state -cne $Required -or
        ($Retry060 -and $follow.lineage -cne $version) -or
        $follow.campaign -cne $ApprovedPlan -or ($Plan -and $follow.approvedPlan -cne $Plan) -or
        $advisor.matchedSim.followState -cne 'VERIFIED' -or $advisor.paidSim053.state -cne 'VERIFIED' -or
        $advisor.paidSim055.state -cne 'VERIFIED' -or $advisor.paidSim056.state -cne 'VERIFIED' -or
        $advisor.paidSim057.state -cne 'VERIFIED' -or $advisor.utilitySim058.state -cne 'VERIFIED' -or
        ($OpeningCourse -and $advisor.utilitySim059.state -cne 'VERIFIED')) {
        throw "COURSE_${version}_FOLLOW_IDENTITY"
    }
    $priorCourses = @('combat-training','combat-training-053','combat-training-056','combat-training-057','combat-training-058')
    if ($OpeningCourse) { $priorCourses += 'combat-training-059' }
    if ($Retry060) { $priorCourses += 'combat-training-060' }
    foreach ($prior in $priorCourses) {
        if ((Worker (Join-Path $dist "tools/$prior/worker.json")).alive) { throw "COURSE_${version}_PRIOR_WRITER_ACTIVE" }
    }
    $identity
}

function Source-Verifier([string]$Helper) {
    # The sealed 053 runner predates verifyForExport. Overlay only that verifier;
    # its stock capture, plan, ledger and publication classes must load from sealed 053.
    $root = Join-Path $tool 'source-verifier'
    if (!(Test-Path -LiteralPath $root)) { $null = New-Item -ItemType Directory -Path $root }
    $root = Plain $root
    $archive = [IO.Compression.ZipFile]::OpenRead((Plain $Helper))
    try {
        foreach ($entry in $archive.Entries) {
            if ($entry.FullName -cnotmatch '^org/l2jmobius/gameserver/phantoms/combat/CombatTraining053Course(?:\$[A-Za-z0-9]+)?\.class$') { continue }
            $destination = Join-Path $root $entry.FullName
            $parent = Split-Path -Parent $destination
            if (!(Test-Path -LiteralPath $parent)) { $null = New-Item -ItemType Directory -Path $parent }
            $null = Plain $parent
            $entryStream = $entry.Open()
            $bytes = [IO.MemoryStream]::new()
            try { $entryStream.CopyTo($bytes); $exact = $bytes.ToArray() }
            finally { $entryStream.Dispose(); $bytes.Dispose() }
            if (!(Test-Path -LiteralPath $destination)) { [IO.File]::WriteAllBytes($destination, $exact) }
            $actual = [IO.File]::ReadAllBytes((Plain $destination))
            if ([Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($actual)) -cne
                [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($exact))) { throw 'COURSE_056_SOURCE_VERIFIER_PIN' }
        }
    } finally { $archive.Dispose() }
    $root
}

function Prepare {
    if (!$BuildRoot -or !$SourceCommit -or (Test-Path -LiteralPath $planPath)) {
        throw 'COURSE_056_PREPARE_SCOPE'
    }
    $build = Plain $BuildRoot
    $owned = Owned-Scratch (Split-Path -Parent $build)
    if ($finiteCourse -and (!$sandbox -or $owned -ine $sandbox -or (Test-Path -LiteralPath $campaignPath))) {
        throw "COURSE_${version}_ARM_SCOPE"
    }
    $prior = if ($SourceProofRoot) { Join-Path (Owned-Scratch $SourceProofRoot) 'tools-056' } else { $null }
    $snapshot = Text (Join-Path $dist 'learned/combat-v2/runtime-status.json') 262144 | ConvertFrom-Json -AsHashtable -DateKind String
    $age = ([DateTimeOffset]::UtcNow - [DateTimeOffset]::Parse($snapshot.updatedUtc)).TotalSeconds
    if ($snapshot.state -cne 'ACTIVE' -or !$snapshot.decisionAdvisor.shotAware -or $age -lt -5 -or $age -gt 150 -or
        $snapshot.decisionAdvisor.matchedSim.followState -cne 'VERIFIED' -or
        $snapshot.decisionAdvisor.paidSim053.state -cne 'VERIFIED' -or $snapshot.decisionAdvisor.paidSim055.state -cne 'VERIFIED' -or
        ($stagedCourse -and $snapshot.decisionAdvisor.paidSim056.state -cne 'VERIFIED') -or
        (($UtilityCourse -or $finiteCourse) -and $snapshot.decisionAdvisor.paidSim057.state -cne 'VERIFIED') -or
        ($finiteCourse -and $snapshot.decisionAdvisor.utilitySim058.state -cne 'VERIFIED') -or
        ($OpeningCourse -and $snapshot.decisionAdvisor.utilitySim059.state -cne 'VERIFIED')) {
        throw 'COURSE_056_DEMAND_STATUS'
    }
    if ($OpeningCourse -and (Worker (Join-Path $dist 'tools/combat-training-059/worker.json')).alive) {
        throw 'COURSE_060_PRIOR_WRITER_ACTIVE'
    }
    if ($Retry060) {
        $originalOpening = $snapshot.decisionAdvisor.utilitySim060
        # A rejected signature is latched for this GS. The retry runner still requires the exact closed archive before arming.
        if ($originalOpening.state -cnotin @('DEMAND_SEALED','REFUSED_RESERVE_COURSE_UTILITY_SIGNATURE') -or
            $originalOpening.campaign -cne '908f5cd79048fe30e93cb19aea5df13e22fa621368222e6fb453e93e779d273c' -or
            $null -ne $originalOpening.approvedPlan -or $null -ne $originalOpening.index -or
            $null -ne $originalOpening.terminal -or $originalOpening.rows -ne 0 -or
            (Test-Path -LiteralPath (Join-Path $dist 'tools/combat-training-060/worker.json')) -or
            (Test-Path -LiteralPath (Join-Path $dist 'tools/combat-training-060-r2')) -or
            (Test-Path -LiteralPath (Join-Path $dist 'learned/combat-training-060-r2')) -or
            (Test-Path -LiteralPath (Join-Path $dist 'learned/combat-training-060-r2-follow'))) {
            throw 'COURSE_060_R2_ARM_HISTORY_OR_ALREADY_INSTALLED'
        }
    }
    $ownerFile = Join-Path $tool 'owner.txt'
    if (!(Test-Path -LiteralPath $tool)) {
        $null = New-Item -ItemType Directory -Path $tool
        if ($finiteCourse) { Protect-ObservedTool $tool }
        Write-Control $ownerFile "$task`n"
    }
    if ((Text $ownerFile 256).Trim() -cne $task -or (Worker)) { throw 'COURSE_056_PREPARE_OWNER' }
    foreach ($path in @($runner,$corpus)) {
        if (!(Test-Path -LiteralPath $path)) { $null = New-Item -ItemType Directory -Path $path }
        $null = Plain $path
    }
    $manifest = [Collections.Generic.List[string]]::new()
    $manifest.Add("combat-training-artifacts/$version/1")
    foreach ($jar in $jars) {
        $source = switch ($jar) {
            'PhantomCombatTrainer.jar' { Join-Path $build 'combat-trainer/PhantomCombatTrainer.jar' }
            'TrainerCore.jar' { Join-Path $build 'dist/libs/GameServer.jar' }
            default { Join-Path $dist "libs/$jar" }
        }
        $copy = Join-Path $runner $jar
        if (!(Test-Path -LiteralPath $copy)) { [IO.File]::Copy((Plain $source),$copy,$false) }
        if ((Hash $source) -cne (Hash $copy)) { throw 'COURSE_056_ARTIFACT_COPY' }
        $manifest.Add("$jar`t$(Hash $copy)")
    }
    if ($finiteCourse) {
        Assert-ObservedPrivate $tool
        $artifactPath = Join-Path $tool 'artifacts.tsv'
        $artifactText = ($manifest -join "`n") + "`n"
        if (Test-Path -LiteralPath $artifactPath) {
            if ((Text $artifactPath 4096) -cne $artifactText) { throw "COURSE_${version}_ARTIFACT_PIN" }
        } else { Write-Control $artifactPath $artifactText }
        $classpath = ($jars | ForEach-Object { Plain (Join-Path $runner $_) }) -join [IO.Path]::PathSeparator
        Invoke-Worker (Arguments $classpath 'arm' $SourceCommit 0 0)
        Assert-ObservedPrivate (Join-Path $tool 'publication-signing.key')
        $record = @{ state='ARMED'; campaign=(Hash $campaignPath); tool=$tool; corpus=$corpus; source=$SourceCommit }
        if ($OpeningCourse) {
            $follow = Join-Path $sandbox "learned-$version-follow"
            if (!(Test-Path -LiteralPath $follow)) { $null = New-Item -ItemType Directory -Path $follow }
            $record.follow = Plain $follow
            $record.lineage = $version
            $record.followSetting = $(if ($Retry060) { 'FOLLOW-R2:' } else { 'FOLLOW:' }) + $record.campaign
        }
        $record | ConvertTo-Json -Compress
        return
    }
    $demand = $snapshot.decisionAdvisor.matchedSim.demand
    if ($UtilityCourse -and !$demand.rows) { $demand = $snapshot.decisionAdvisor.paidSim057.demand }
    if ($stagedCourse -and !$demand.rows) { $demand = $snapshot.decisionAdvisor.paidSim056.demand }
    $rows = @($demand.rows | Where-Object { $_.level -in 1..85 -and $_.npc -gt 0 -and $_.item -gt 0 -and $_.count -gt 0 } |
        Select-Object -First 128 | ForEach-Object { "$($_.class)`t$($_.level)`t$($_.item)`t$($_.npc)`t$($_.count)" })
    $demandFile = Join-Path $tool 'demand.tsv'
    $sourceFile = Join-Path $tool 'sources.tsv'
    $contextsFile = Join-Path $tool 'demand-contexts.tsv'
    if ($prior) {
        if ((Text (Join-Path $prior 'owner.txt') 256).Trim() -cne $task) { throw 'COURSE_056_SOURCE_PROOF_OWNER' }
        foreach ($item in @($demandFile,$sourceFile)) {
            $original = Plain (Join-Path $prior (Split-Path -Leaf $item))
            if (!(Test-Path -LiteralPath $item)) { [IO.File]::Copy($original,$item,$false) }
            if ((Hash $original) -cne (Hash $item)) { throw 'COURSE_056_REUSED_SOURCE_PIN' }
        }
        $rows = @((Text $demandFile 65536) -split "`n" | Where-Object Length)
    } elseif (!(Test-Path -LiteralPath $demandFile)) {
        Write-Control $demandFile $(if ($rows.Count) { ($rows -join "`n") + "`n" } else { '' })
    }
    if (!(Test-Path -LiteralPath $contextsFile)) {
        $observed = @($demand.rows | Where-Object { $_.level -in 1..85 -and $_.npc -gt 0 -and $_.item -gt 0 -and
            $_.hp -in 0,1 -and $_.mp -in 0,1 -and $_.eligibility -match '^[A-Z_]{1,64}$' } | Select-Object -First 128 |
            ForEach-Object { "$($_.class)`t$($_.level)`t$($_.item)`t$($_.npc)`t$($_.hp)`t$($_.mp)`t$($_.count)`t$($_.eligibility)`tUNKNOWN_STOCK_FLAGS" })
        $observedSource = if ($stagedCourse) { "observed/$version" } else { 'observed/049' }
        Write-Control $contextsFile (("$observedSource`t$($snapshot.updatedUtc)" + "`n") + $(if ($observed.Count) { ($observed -join "`n") + "`n" } else { '' }))
    }
    $artifactPath = Join-Path $tool 'artifacts.tsv'
    $artifactText = ($manifest -join "`n") + "`n"
    if ($stagedCourse -and (Test-Path -LiteralPath $artifactPath)) {
        if ((Text $artifactPath 4096) -cne $artifactText) { throw "COURSE_${version}_ARTIFACT_PIN" }
    } else { Write-Control $artifactPath $artifactText }
    $newClasspath = @($jars | ForEach-Object { Plain (Join-Path $runner $_) })
    if (!$stagedCourse -and !(Test-Path -LiteralPath $sourceFile)) {
        $sealed = Plain (Join-Path $dist 'tools/combat-training-053/runner')
        $legacyClasspath = @($jars | ForEach-Object { Plain (Join-Path $sealed $_) })
        $sourceClasspath = (@(Source-Verifier (Join-Path $runner 'PhantomCombatTrainer.jar')) + $legacyClasspath + $newClasspath) -join [IO.Path]::PathSeparator
        Invoke-Worker (Arguments $sourceClasspath 'sources' $SourceCommit 0 0)
    }
    Invoke-Worker (Arguments ($newClasspath -join [IO.Path]::PathSeparator) 'prepare' $SourceCommit 0 0)
    @{ state='PREPARED'; plan=(Hash $planPath); tool=$tool; corpus=$corpus; demandRows=$rows.Count; source=$SourceCommit } | ConvertTo-Json -Compress
}

if ($Action -ceq 'Status') { Status | ConvertTo-Json -Depth 6 -Compress; return }
if ($Action -cin 'Prepare','Arm') { Prepare; return }
$tool = Plain $tool
$corpus = Plain $corpus
if ((Text (Join-Path $tool 'owner.txt') 256).Trim() -cne $task) { throw 'COURSE_056_OWNER' }
if ($finiteCourse -and (!$ApprovedPlan -or (Hash $campaignPath) -cne $ApprovedPlan)) { throw "COURSE_${version}_CAMPAIGN_APPROVAL" }
$operatorPath = Join-Path $tool 'operator.lock'
if (Test-Path -LiteralPath $operatorPath) { $null = Plain $operatorPath }
$operator = [IO.File]::Open($operatorPath, 'OpenOrCreate', 'ReadWrite', 'None')
try {
    $worker = Worker
    if ($Action -ceq 'Stop') {
        if ($worker -and $worker.alive) {
            if ($finiteCourse -and ($worker.campaign -cne $ApprovedPlan -or $worker.plan -cne (Hash $planPath))) { throw "COURSE_${version}_STOP_IDENTITY" }
            Write-Control $stopPath "$($worker.pid)`n"
            $until = [DateTimeOffset]::UtcNow.AddSeconds(45)
            do { Start-Sleep -Milliseconds 500; $worker = Worker } while ($worker.alive -and [DateTimeOffset]::UtcNow -lt $until)
            if ($worker.alive) { throw 'COURSE_056_STOP_PENDING' }
        }
        Status | ConvertTo-Json -Depth 6 -Compress
        return
    }
    if ($Action -ceq 'Seal') {
        if ($worker.alive -or (Test-Path -LiteralPath (Join-Path $corpus 'seal.tsv'))) { throw "COURSE_${version}_ALREADY_SEALED" }
        Assert-ObservedPrivate (Join-Path $tool 'publication-signing.key')
        $identity = Observed-Identity 'DEMAND_SEALED' ''
        $classpath = ($jars | ForEach-Object { Plain (Join-Path $runner $_) }) -join [IO.Path]::PathSeparator
        Invoke-Worker (Arguments $classpath 'seal' $ApprovedPlan $identity.pid $identity.epoch)
        @{ state='SEALED'; campaign=$ApprovedPlan; plan=(Hash $planPath) } | ConvertTo-Json -Compress
        return
    }
    if (!$finiteCourse -and (!$ApprovedPlan -or (Hash $planPath) -cne $ApprovedPlan)) { throw 'COURSE_056_PLAN_APPROVAL' }
    $planPin = if ($finiteCourse) { Hash $planPath } else { $ApprovedPlan }
    if ($worker -and $worker.alive) {
        if ($stagedCourse -and $Action -ceq 'Start' -and $worker.plan -ceq $planPin -and (!$finiteCourse -or $worker.campaign -ceq $ApprovedPlan)) {
            Status | ConvertTo-Json -Depth 6 -Compress
            return
        }
        throw 'COURSE_056_WRITER_ACTIVE'
    }
    $classpath = ($jars | ForEach-Object { Plain (Join-Path $runner $_) }) -join [IO.Path]::PathSeparator
    if ($Action -ceq 'Verify' -or (Test-Path -LiteralPath (Join-Path $corpus 'publication.tsv'))) {
        Invoke-Worker (Arguments $classpath 'verify' $ApprovedPlan 0 0)
        return
    }
    $gsPid = 0
    $epoch = 0
    if ($finiteCourse) {
        Assert-ObservedPrivate (Join-Path $tool 'publication-signing.key')
        $identity = Observed-Identity 'WAITING_FOR_APPROVED_COURSE' $planPin
        $gsPid = $identity.pid
        $epoch = $identity.epoch
    } elseif (!$sandbox) {
        $identity = Bartz-Identity
        $runtime = $identity.runtime
        $follow = if ($UtilityCourse) { $runtime.decisionAdvisor.utilitySim058 } else { $runtime.decisionAdvisor["paidSim$version"] }
        if ($follow.approvedPlan -cne $ApprovedPlan -or
            $follow.state -cne 'WAITING_FOR_APPROVED_COURSE' -or $runtime.decisionAdvisor.paidSim055.state -cne 'VERIFIED' -or
            ($stagedCourse -and ($runtime.decisionAdvisor.paidSim056.state -cne 'VERIFIED' -or
                !(Test-Path -LiteralPath (Join-Path $dist 'learned/combat-training-056/publication.tsv') -PathType Leaf)))) {
            throw 'COURSE_056_FOLLOW_IDENTITY'
        }
        if ($UtilityCourse) {
            if ($runtime.state -cne 'ACTIVE' -or $runtime.decisionAdvisor.matchedSim.followState -cne 'VERIFIED' -or
                $runtime.decisionAdvisor.paidSim053.state -cne 'VERIFIED' -or $runtime.decisionAdvisor.paidSim057.state -cne 'VERIFIED' -or
                !(Test-Path -LiteralPath (Join-Path $dist 'learned/combat-training-057/publication.tsv') -PathType Leaf)) {
                throw 'COURSE_058_PRIOR_FOLLOW_IDENTITY'
            }
            foreach ($prior in '056','057') {
                if ((Worker (Join-Path $dist "tools/combat-training-$prior/worker.json")).alive) { throw 'COURSE_058_PRIOR_WRITER_ACTIVE' }
            }
        }
        $gsPid = $identity.pid
        $epoch = $identity.epoch
    }
    if (Test-Path -LiteralPath $stopPath) { Remove-Item -LiteralPath (Plain $stopPath) }
    $logs = Join-Path $tool "run-$([guid]::NewGuid().ToString('N'))"
    $null = New-Item -ItemType Directory -Path $logs
    $operation = if ($UtilityCourse -or $finiteCourse) { 'start' } else { 'run' }
    $argv = (@("-Dphantom.course${version}.runLogs=$logs") + (Arguments $classpath $operation $ApprovedPlan $gsPid $epoch)) | ForEach-Object {
        if ($_ -match '"') { throw 'COURSE_056_ARGUMENT_QUOTING' }
        '"' + $_ + '"'
    }
    $process = Start-Process -FilePath $java -ArgumentList $argv -WorkingDirectory $stock -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput (Join-Path $logs 'worker.out.log') -RedirectStandardError (Join-Path $logs 'worker.err.log')
    try { $process.PriorityClass = 'BelowNormal' }
    catch { Write-Control $stopPath "$($process.Id)`n"; throw }
    $identity = @{ pid=$process.Id; ticks=$process.StartTime.ToUniversalTime().Ticks; exe=$java; gsPid=$gsPid; gsEpochMs=$epoch;
        plan=$planPin; workers=$Workers; maximum=$MaximumWorkers; logs=$logs }
    if ($finiteCourse) { $identity.campaign = $ApprovedPlan }
    Write-Control $workerPath (($identity | ConvertTo-Json -Compress) + "`n")
    $identity | ConvertTo-Json -Compress
} finally { $operator.Dispose() }
