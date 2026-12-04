#Requires -Version 7.4
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Scratch,
    [Parameter(Mandatory)][string]$BuildRoot,
    [Parameter(Mandatory)][string]$RuntimeRoot,
    [switch]$GuardsOnly
)
$ErrorActionPreference = 'Stop'
$launcher = Join-Path $PSScriptRoot 'BartzCombatTraining.ps1'
if (!(Test-Path -LiteralPath $launcher -PathType Leaf)) { throw 'The standalone Start/Status/Stop entry point is missing' }
$arguments = @{ RuntimeRoot = $RuntimeRoot; TestRoot = $Scratch }

function Wait-Training([scriptblock]$Condition, [string]$ExpectedFault) {
    $deadline = [DateTime]::UtcNow.AddMinutes(12)
    do {
        $status = & $launcher Status @arguments | ConvertFrom-Json -AsHashtable
        if ($status -and (& $Condition $status)) { return $status }
        if ($status.state -like 'EXITED_WITHOUT*' -or $status.state -eq 'FAULT' -and $status.reason -cne $ExpectedFault) {
            throw "Trainer fault: $($status.state) $($status.reason)"
        }
        Start-Sleep -Seconds 2
    } while ([DateTime]::UtcNow -lt $deadline)
    throw 'Timed out waiting for trainer status'
}

function Expect-Refusal([string]$Message, [scriptblock]$Action) {
    try { & $Action | Out-Null } catch {
        if ($_.Exception.Message -match $Message) { return }
        throw
    }
    throw "Expected refusal: $Message"
}

if ($GuardsOnly) {
    $idle = & $launcher Status @arguments | ConvertFrom-Json -AsHashtable
    if ($idle.alive) { throw 'Guard checks require a stopped test worker' }
    $exactBefore = & $launcher Verify @arguments | ConvertFrom-Json -AsHashtable
    $rates = Join-Path $Scratch 'trainer-tools/stock/config/Rates.ini'
    $bytes = [IO.File]::ReadAllBytes($rates)
    try {
        [IO.File]::AppendAllText($rates, "`n")
        Expect-Refusal 'PINNED_STOCK_COPY_CHANGED config/Rates.ini' { & $launcher Start @arguments }
    } finally { [IO.File]::WriteAllBytes($rates, $bytes) }
    Expect-Refusal 'FOREIGN_TRAINER_SCRATCH|Cannot find path' {
        & $launcher Status -RuntimeRoot $RuntimeRoot -TestRoot (Join-Path $Scratch 'trainer-corpus')
    }

    $plan = Join-Path $Scratch ('trainer-corpus/plans/{0:000}.plan' -f $idle.campaignOrdinal)
    if (!(Test-Path -LiteralPath $plan)) { $plan = Join-Path $Scratch ('trainer-corpus/plans/{0:000}.plan' -f ($idle.campaignOrdinal - 1)) }
    $faultReason = 'CAMPAIGN_PLAN_CHECKSUM'
    $bytes = [IO.File]::ReadAllBytes($plan)
    try {
        $text = [Text.Encoding]::UTF8.GetString($bytes)
        $hash = [regex]::Match($text, '(?m)^C\t(?:\d+\t){3}([a-f0-9]{64})$').Groups[1]
        if (!$hash.Success) { throw 'Recipe missing for negative control' }
        $replacement = if ($text[$hash.Index] -eq '0') { '1' } else { '0' }
        [IO.File]::WriteAllText($plan, $text.Remove($hash.Index, 1).Insert($hash.Index, $replacement), [Text.UTF8Encoding]::new($false))
        & $launcher Start @arguments -PairLimit 32 | Out-Null
        $wrongRecipe = Wait-Training { param($s) !$s.alive -and $s.state -eq 'FAULT' -and $s.reason -eq $faultReason } -ExpectedFault $faultReason
    } finally {
        $current = & $launcher Status @arguments | ConvertFrom-Json -AsHashtable
        if ($current.alive) {
            & $launcher Stop @arguments | Out-Null
            $null = Wait-Training { param($s) !$s.alive } -ExpectedFault $faultReason
        }
        [IO.File]::WriteAllBytes($plan, $bytes)
    }

    # Remove the trailing plan(s) temporarily, leaving the underlying SIM receipts and registry intact.
    $lastRegistered = if ($idle.cursor -gt 0) { $idle.campaignOrdinal } else { $idle.campaignOrdinal - 1 }
    $shelved = [ordered]@{}
    try {
        for ($i = $lastRegistered; $i -le $idle.campaignOrdinal; $i++) {
            foreach ($ext in 'plan','done') {
                $name = '{0:000}.{1}' -f $i,$ext
                $path = Join-Path $Scratch "trainer-corpus/plans/$name"
                if (!(Test-Path -LiteralPath $path -PathType Leaf)) { continue }
                $shelf = Join-Path $Scratch "guard-$name"
                if (Test-Path -LiteralPath $shelf) { throw 'Orphan guard shelf already exists' }
                Move-Item -LiteralPath $path -Destination $shelf
                $shelved[$path] = $shelf
            }
        }
        & $launcher Start @arguments -PairLimit 32 | Out-Null
        $orphan = Wait-Training { param($s) !$s.alive -and $s.state -eq 'FAULT' -and $s.reason -eq 'CURRICULUM_ORPHAN_CAMPAIGN' } -ExpectedFault 'CURRICULUM_ORPHAN_CAMPAIGN'
    } finally {
        $current = & $launcher Status @arguments | ConvertFrom-Json -AsHashtable
        if ($current.alive) {
            & $launcher Stop @arguments | Out-Null
            $null = Wait-Training { param($s) !$s.alive } -ExpectedFault 'CURRICULUM_ORPHAN_CAMPAIGN'
        }
        foreach ($path in $shelved.Keys) { Move-Item -LiteralPath $shelved[$path] -Destination $path }
    }

    & $launcher Start @arguments -Seconds 1 -PairLimit 32 | Out-Null
    $bounded = Wait-Training { param($s) !$s.alive -and $s.state -eq 'PAUSED' -and $s.reason -eq 'TIME_BUDGET' }
    if (2 * $exactBefore.bytes + 1MB -lt 8MB) { throw 'Fixture corpus is too small to exercise the disk headroom control' }
    & $launcher Start @arguments -DiskMiB 8 -PairLimit 32 | Out-Null
    $disk = Wait-Training { param($s) !$s.alive -and $s.state -eq 'PAUSED' -and $s.reason -eq 'DISK_BUDGET' }
    $exactAfter = & $launcher Verify @arguments | ConvertFrom-Json -AsHashtable
    if ($exactBefore.pairs -ne $exactAfter.pairs -or $exactBefore.receipts -ne $exactAfter.receipts) { throw 'Negative controls changed the exact counts' }
    foreach ($domain in $exactBefore.domains.Keys) {
        if ($exactBefore.domains[$domain].receiptDigest -cne $exactAfter.domains[$domain].receiptDigest) {
            throw 'Negative controls changed exact receipt membership'
        }
    }
    @{ stock='REFUSED'; foreign='REFUSED'; recipe=$wrongRecipe.reason; orphan=$orphan.reason; time=$bounded.reason; disk=$disk.reason; exact=$exactAfter } | ConvertTo-Json -Depth 8
    return
}

& $launcher Prepare @arguments -BuildRoot $BuildRoot | Out-Null
try {
    & $launcher Start @arguments -Fault RENAMED -CampaignPairs 384 -PairLimit 16384 -PaceMilliseconds 60 | Out-Null
    $renamed = Wait-Training { param($s) !$s.alive -and $s.state -eq 'FAULT' -and $s.reason -eq 'TEST_INTERRUPTED_RENAMED' } -ExpectedFault 'TEST_INTERRUPTED_RENAMED'
    Expect-Refusal 'TRAINER_VERIFY_FAILED' { & $launcher Verify @arguments }
    & $launcher Start @arguments -Fault COMMITTED -CampaignPairs 384 -PairLimit 16384 -PaceMilliseconds 60 | Out-Null
    $fault = Wait-Training { param($s) !$s.alive -and $s.state -eq 'FAULT' -and $s.reason -eq 'TEST_INTERRUPTED_COMMITTED' } -ExpectedFault 'TEST_INTERRUPTED_COMMITTED'
    if ($fault.campaign -ne $renamed.campaign) { throw 'Watermark recovery changed the campaign identity' }
    $before = & $launcher Verify @arguments | ConvertFrom-Json -AsHashtable
    if (!$before.pending -or $before.receipts -le 0) { throw 'Published commit did not leave a recoverable pending proof' }

    & $launcher Start @arguments -CampaignPairs 384 -PairLimit 16384 -PaceMilliseconds 100 | Out-Null
    Expect-Refusal 'ALREADY_RUNNING' { & $launcher Start @arguments }
    $resumed = Wait-Training { param($s) $s.replayed -ge $before.receipts -and $s.pairs -ge 32 }
    if ($resumed.pid -eq $fault.pid -or $resumed.lastResumedCampaign -ne $fault.campaign) { throw 'Recovery changed the pinned campaign identity or did not use a new JVM' }
    & $launcher Stop @arguments | Out-Null
    $stopped = Wait-Training { param($s) !$s.alive -and $s.state -eq 'PAUSED' -and $s.reason -eq 'STOP_REQUESTED' }
    $interim = & $launcher Verify @arguments | ConvertFrom-Json -AsHashtable
    if ($interim.pending -or $interim.pairs -ne $stopped.pairs -or $interim.receipts -ne $stopped.receipts) { throw 'Cold exact counts disagree after graceful stop' }

    & $launcher Start @arguments -CampaignPairs 384 -PairLimit 8192 -PaceMilliseconds 8 | Out-Null
    $finished = Wait-Training { param($s) !$s.alive -and $s.state -in 'PAUSED','COMPLETE','SATURATED' }
    $exact = & $launcher Verify @arguments -Compact | ConvertFrom-Json -AsHashtable
    if ($exact.pending -or $exact.pairs -ne $finished.pairs -or $exact.receipts -ne $finished.receipts -or $exact.receipts -lt $interim.receipts) { throw 'Exact receipts disagree after resume and compaction' }
    if ($exact.pairs -lt 8192 -or $finished.executedClasses -lt 32 -or $finished.executedBands -lt 64 -or $finished.attemptedClasses -lt $finished.proposedClasses -or
        $finished.executedGrades.Count -lt 8 -or $finished.executedWeaponFamilies.Count -lt 2 -or $finished.reusedCells -lt 1 -or
        $finished.gradedCampaigns -lt 2 -or $finished.linkedCampaigns -lt 1 -or
        $finished.servitorClasses.Count -lt 2 -or $finished.combatPetContexts -lt 1 -or $finished.buffedContexts -lt 1 -or $finished.unbuffedContexts -lt 1) {
        throw ($finished | ConvertTo-Json -Depth 6 -Compress)
    }
    @{ renamed = $renamed; interrupted = $fault; before = $before; resumed = $resumed; stopped = $stopped; finished = $finished; exact = $exact } | ConvertTo-Json -Depth 10
} finally {
    $state = & $launcher Status @arguments | ConvertFrom-Json -AsHashtable
    if ($state.alive) { & $launcher Stop @arguments | Out-Null }
}
