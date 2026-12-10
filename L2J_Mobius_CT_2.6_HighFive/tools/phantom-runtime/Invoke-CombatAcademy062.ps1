#Requires -Version 7.4
<#
.SYNOPSIS
Prepares or operates one standalone, DB-free Combat Academy course on Windows.
.DESCRIPTION
Prepare takes a fresh absolute run directory under the designated 064, 065 or 066 task directory in D:\Temp\Codex\PhantomWorld.
It exports the selected committed High Five sources and public stock files, verifies the pinned trainer inputs,
copies five geodata tiles and builds only in that directory. An existing prepared BinaryRun at the same revision
can supply the identical candidate JARs for an independent generation-consumption test.
Start and Resume run in the foreground. Use a second PowerShell for Status and cooperative Stop.
In the 065 directory, -Mode curriculum freezes a stock-derived plan; -Strata bounds the selected priorities.
Start -Mode curriculum -Background -Durable -DeadlineSeconds 86400 writes to the run-specific owned course.
Resume -Background reuses the manifest and its original absolute deadline. No process is restarted automatically.
Verify opens the durable receipts and generation. Verify-Applied additionally requires a native settlement
that used the explicitly selected generation. Each run has its own stock, workers and candidate publication.
.EXAMPLE
$run = 'D:\Temp\Codex\PhantomWorld\PHANTOM-ACADEMY-OBJECTIVE-DRIVEN-LEARNING-064\academy-demo'
.\Invoke-CombatAcademy062.ps1 Prepare -RunRoot $run
.\Invoke-CombatAcademy062.ps1 Start -RunRoot $run -Mode objectives -Objectives 'heal,melee,magic,ranged' -Episodes 192 -Workers 4 -EpisodeSeconds 12 -DeadlineSeconds 3000
.\Invoke-CombatAcademy062.ps1 Verify -RunRoot $run
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory,Position=0)][ValidateSet('Prepare','Plan','Check','Start','StartCourse','Status','Pause','Stop','Resume','Verify','Verify-Applied','Evaluate','Publish','InspectGeneration')][string]$Action,
    [Parameter(Mandatory)][string]$RunRoot,
    [ValidatePattern('^(HEAD|[0-9a-f]{40})$')][string]$Revision = 'HEAD',
    [string]$BinaryRun,
    [string]$Generation,
    [ValidateRange(2,32768)][int]$Episodes = 16,
    [ValidateRange(1,8)][int]$Workers = 1,
    [ValidateRange(1,600)][int]$EpisodeSeconds = 12,
    [ValidateRange(1,172800)][int]$DeadlineSeconds = 1800,
    [ValidateRange(8,8192)][int]$StorageMiB = 128,
    [ValidateRange(256,4096)][int]$HeapMiB = 1536,
    [ValidateRange(1,512)][int]$Strata = 2,
    [long]$Seed = 620062,
    [ValidatePattern('^[a-z0-9_,-]{1,256}$')][string]$Arenas = 'coliseum,giran',
    [ValidatePattern('^[a-z0-9_,-]{1,128}$')][string]$Loadouts = 'ordinary,budget',
    [ValidateSet('stock','ordinary','red','blue','raid:stock')][string]$Encounter = 'stock',
    [ValidateSet('auto','off','required')][string]$Servitors = 'auto',
    [ValidateRange(0,2147483647)][int]$PetControl = 0,
    [ValidateSet('broad','objectives','curriculum','adaptive','coverage')][string]$Mode = 'broad',
    [ValidatePattern('^[a-z]+(,[a-z]+){0,3}$')][string]$Objectives = 'heal,melee,magic,ranged',
    [ValidatePattern('^[a-z0-9][a-z0-9-]{0,23}$')][string]$Campaign,
    [switch]$Background,
    [switch]$Durable,
    [string]$RepositoryRun,
    [switch]$NativeAcceptance,
    [string[]]$CandidateSources,
    [ValidateSet('channel','raid','end','compound','supply','elixir','status-sources','linked-status','beast-shots','talismans','agathions','npc-casts','npc-auras','item-forms','support-profiles','mixed-support','status-interactions','reagents','traps','cubics','npc-support','pet-food','pet-call','revival','death-revival','abnormal-slots','npc-hit-procs','npc-reflect','farm','raid-focus','raid-transfer','farm-transfer','attack-absorb','npc-front-area','farm-roles','raid-reflect-level','received-procs','weapon-procs','random-weapon-cost','option-triggers','option-grants','npc-diseases','armor-sets','direct-item-ranks','npc-passives','npc-elements','raid-reinforcements','raid-recovery','field-lure','field-support','kill-support','field-morale','raid-pair','magic-resistance','social-pull','ground-herbs','maguen','foodless-pet','exact-shots','npc-physical-power','raid-stats','stock-combat-items','inventory-runes','recovery-charms','primeval-feeding','undying-auras','undying-debuffs','undying-pressure','restored-npc-control','periodic-raid-wave','summon-owner-threat','restored-npc-strikes','restored-control-chains','restored-agathion-buffs','restored-agathion-taunt','npc-armor-piercing','npc-area-channel','npc-attack-status','npc-sustain-auras','npc-golem-area','npc-stat-pressure','undying-area','ritual-corpse-area','mist-of-oblivion','stock-defence-heal','stock-element-scrolls','seed-consumables','naia-self-destruct','seed-cures','seed-worms','seed-worm-selection','raid-attack-speed','agathion-outsider','stock-item-audit','npc-corpse-summon','npc-monastery','npc-dragon-valley-casts','npc-escalating-bleed','npc-combat-windows','npc-ally-heal','npc-action-seal','accessory-combat','accessory-recovery','npc-received-counter','npc-putrefaction','beast-training','legend-orc-focus','pailaka-castle-support','beast-feeding','zone-efficacy','accessory-masks','zone-hazards','silenos-spear','zone-support','desert-heat','swamp-npc-zone','swamp-npc-forecast','raid-victory-zone','naia-spore-zone','sepulcher-hazards','sepulcher-paired-hazards','received-heal-effect','received-condition','zone-damage-forecast','empty-rank-audit','beast-growth-stages','beast-spice-return','equipped-escape','deferred-imperial-tomb','chest-unlock','door-unlock','option-source-audit','stock-definition-audit','zone-overlap','epic-encounter-scope','treykan-ritual','gustav-window','pagan-keys','monastery-keys','pailaka-key','crystal-keys','disciples-doors','unlock-consumers','epic-subordinates','definition-source-boundary','zone-stat-forecast','pailaka-dragon-anger','service-source-audit','chamber-treasure-phase','raid-pair-recovery','zone-walk-forecast','plains-ranged-forecast','pailaka-powder-keg','empty-passive-source-audit','chamber-treasure-spacing','latana-opening','stock-npc-source-audit','stock-retirement-audit','native-timing','gracia-flight','gracia-combat','gracia-control','ground-mount','intrinsic-source-audit','venom-displacement','full-scope-course','sepulcher-healing-response','active-source-audit')][string]$CoverageCheck
)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$scratchHome = 'D:\Temp\Codex\PhantomWorld'
$task = Split-Path -Leaf (Split-Path -Parent ([IO.Path]::GetFullPath($RunRoot)))
$architectureTask = 'PHANTOM-ACADEMY-COMPLETE-LEARNING-ARCHITECTURE-066'
$productiveTask = 'PHANTOM-ACADEMY-PRODUCTIVE-LEARNING-AND-FUNCTIONAL-QA-067'
$coverageTask = 'PHANTOM-ACADEMY-COMPLETE-COMBAT-COVERAGE-068'
$fullTask = 'PHANTOM-ACADEMY-FIRST-FULL-SCOPE-COURSE-069'
$isProductiveTask = $task -ceq $productiveTask
$isCoverageTask = $task -ceq $coverageTask
$isFullTask = $task -ceq $fullTask
$hasCoverageStock = $isCoverageTask -or $isFullTask
$legacyGeoTiles = @('17_22.l2j','20_18.l2j','20_23.l2j','22_22.l2j','24_19.l2j')
$coverageDoorTile = '21_24.l2j'
$coveragePaganTile = '19_16.l2j'
$coverageMonasteryTile = '23_15.l2j'
$coveragePailakaTile = '22_11.l2j'
$coverageCrystalTile = '24_22.l2j'
$coverageDisciplesTile = '17_24.l2j'
$coverageGraciaTiles = @('13_24.l2j','14_24.l2j')
$coverageVenomTile = '20_16.l2j'
if ($task -cnotin 'PHANTOM-ACADEMY-OBJECTIVE-DRIVEN-LEARNING-064','PHANTOM-ACADEMY-FULL-SKILL-CURRICULUM-065',$architectureTask,$productiveTask,$coverageTask,$fullTask) {
    throw 'Expected a designated Academy task directory.'
}
if ($isCoverageTask -and ($Action -cnotin 'Prepare','Plan','Check' -or $BinaryRun -or $Generation -or $RepositoryRun -or
    $Campaign -or $Background -or $Durable -or $NativeAcceptance)) {
    throw '068 accepts only isolated Prepare, Plan or Check. A durable course requires separate authorization.'
}
if ($CoverageCheck -and (!$isCoverageTask -or $Action -ne 'Check')) { throw 'CoverageCheck requires private 068 Check.' }
$runName = Split-Path -Leaf ([IO.Path]::GetFullPath($RunRoot))
$isFullQA = $isFullTask -and $runName -ceq 'qa069'
if ($isFullTask) {
    if ($runName -cnotin 'course069a','qa069' -or $Campaign -or $CandidateSources -or
        ($Generation -and $Action -ne 'InspectGeneration') -or
        ($BinaryRun -and (!$isFullQA -or $Action -ne 'Prepare')) -or
        $Action -cin 'Start','Verify-Applied' -or ($Action -eq 'Check' -and !$isFullQA)) {
        throw 'Expected the exact 069 course or its private QA operation.'
    }
    if ($Action -eq 'Prepare' -and $Revision -ceq 'HEAD') { throw '069 Prepare requires an explicit committed revision.' }
    if ($Action -eq 'StartCourse' -and (!$Background -or $EpisodeSeconds -ne 600 -or $Workers -gt 4 -or
        $HeapMiB -lt 1536 -or $HeapMiB -gt 2048 -or $DeadlineSeconds -gt 86400 -or
        ($isFullQA -and ($Episodes -lt 4 -or $Episodes -gt 8 -or $DeadlineSeconds -gt 600)))) {
        throw 'Expected finite 069 background coverage bounds.'
    }
} elseif ($Mode -eq 'coverage') { throw 'Durable coverage is reserved for 069.' }
$parent = Join-Path $scratchHome $task
$isArchitectureTask = $task -ceq $architectureTask -or $isProductiveTask -or $isFullTask
$isCurriculumTask = $isArchitectureTask -or $isCoverageTask -or $task -ceq 'PHANTOM-ACADEMY-FULL-SKILL-CURRICULUM-065'
if ($Action -in 'Plan','Check','StartCourse','Evaluate','Publish','InspectGeneration' -and !$isArchitectureTask -and !$isCoverageTask) {
    throw 'Use a prepared 066 run for this operation.'
}
if ($Action -eq 'Pause') { $Action = 'Stop' }
if ($Action -eq 'StartCourse') { $Action = 'Start'; $Mode = 'adaptive'; $Durable = $true }
if ($Action -eq 'Plan' -and !$isCoverageTask) { $Mode = 'adaptive' }
if ($isFullTask -and $Action -in 'Start','Plan') { $Mode = 'coverage' }
if ($Mode -eq 'adaptive' -and !$isArchitectureTask -or $isArchitectureTask -and $Mode -eq 'curriculum') {
    throw 'Use adaptive curriculum for the 066 architecture.'
}
if (($RepositoryRun -or $NativeAcceptance) -and !$isProductiveTask) { throw 'Private 067 repository required.' }
if ($CandidateSources -and ((!$isProductiveTask -and !$isCoverageTask) -or $Action -ne 'Prepare')) { throw 'CandidateSources requires private Prepare.' }
if ($NativeAcceptance -and ($Action -ne 'Start' -or !$Durable -or $Episodes -gt 16 -or $DeadlineSeconds -gt 600)) {
    throw 'NativeAcceptance requires a small finite durable course.'
}
$coursePrefix = if ($isFullTask) { '069-' } elseif ($isProductiveTask) { '067-' } elseif ($isArchitectureTask) { '066-' } else { '065-' }
if ($isCurriculumTask -and @('JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS','_JAVA_OPTIONS' | Where-Object { Test-Path "Env:$_" }).Count) {
    throw 'Inherited JVM injection options are refused for the isolated curriculum.'
}
if (($Background -and (!$isCurriculumTask -or $Action -notin 'Start','Resume')) -or
    ($Campaign -and (!$isCurriculumTask -or ($Durable -and !$isProductiveTask) -or $Action -eq 'Prepare')) -or
    ($Mode -eq 'curriculum' -and !$isCurriculumTask) -or
    ($Durable -and $isArchitectureTask -and ($Action -ne 'Start' -or $Mode -notin 'adaptive','coverage')) -or
    ($Durable -and !$isArchitectureTask -and ($Action -ne 'Start' -or $Mode -ne 'curriculum' -or !$Background -or $DeadlineSeconds -ne 86400 -or
        $Workers -gt 4 -or $Episodes -gt 2880 -or $StorageMiB -gt 1024 -or $HeapMiB -gt 1024))) {
    throw 'Invalid background or durable curriculum bounds.'
}
$module = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$moduleName = Split-Path -Leaf $module
$repo = Split-Path -Parent $module
$encoding = [Text.UTF8Encoding]::new($false)

function Plain([string]$Path, [switch]$MayCreate) {
    $full = [IO.Path]::GetFullPath($Path)
    $part = [IO.Path]::GetPathRoot($full)
    foreach ($name in $full.Substring($part.Length).Split([IO.Path]::DirectorySeparatorChar)) {
        if (!$name) { continue }
        $part = Join-Path $part $name
        $item = Get-Item -LiteralPath $part -Force -ErrorAction SilentlyContinue
        if (!$item) {
            if ($MayCreate -and ![IO.Directory]::Exists($part) -and ![IO.File]::Exists($part)) { continue }
            throw "Required academy input missing: $part"
        }
        if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw "Linked path refused: $part" }
    }
    $full
}

function RunPath([string]$Path) {
    if (!([IO.Path]::IsPathFullyQualified($Path))) { throw 'RunRoot must be absolute.' }
    $full = Plain $Path -MayCreate
    if ((Split-Path -Parent $full) -ine $parent -or (Split-Path -Leaf $full) -cnotmatch '^[A-Za-z0-9][A-Za-z0-9_-]{0,31}$') {
        throw 'Expected one short run name directly inside the designated task scratch directory.'
    }
    $full
}

function CheckOwner([string]$Path) {
    $full = RunPath $Path
    $marker = Get-Content -Raw -Encoding utf8 -LiteralPath (Plain (Join-Path $full '.codex-owned.json')) | ConvertFrom-Json
    if ($marker.project -cne 'PhantomWorld' -or $marker.task -cne $task -or $marker.run -cne (Split-Path -Leaf $full) -or
        $marker.absolute_root -ine $full) { throw 'Foreign academy run marker.' }
    if ($isFullTask -and ($marker.module_root -cne (Plain $module) -or $marker.revision -cnotmatch '^[a-f0-9]{40}$')) {
        throw 'Foreign 069 module or revision binding.'
    }
    $full
}

function Sha([string]$Path) { (Get-FileHash -Algorithm SHA256 -LiteralPath $Path).Hash.ToLowerInvariant() }

function CopyPinned([string]$Source, [string]$Target, [string]$Expected) {
    if ((Sha (Plain $Source)) -cne $Expected) { throw "Source SHA-256 mismatch: $Source" }
    $destination = Plain $Target -MayCreate
    if (!$destination.StartsWith($run + '\', [StringComparison]::OrdinalIgnoreCase)) { throw 'Destination outside run.' }
    [void][IO.Directory]::CreateDirectory((Split-Path -Parent $destination))
    if (![IO.File]::Exists($destination) -or (Sha $destination) -cne $Expected) {
        [IO.File]::Copy($Source, $destination, $true)
    }
    if ((Sha $destination) -cne $Expected) { throw "Staged input SHA-256 mismatch: $destination" }
}

function Java([string[]]$Arguments, [string]$WorkingDirectory) {
    $info = [Diagnostics.ProcessStartInfo]::new()
    $info.FileName = (Get-Command java.exe -CommandType Application).Source
    $info.WorkingDirectory = Plain $WorkingDirectory
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.Environment['TEMP'] = $childTemp
    $info.Environment['TMP'] = $childTemp
    $info.ArgumentList.Add("-Djava.io.tmpdir=$childTemp")
    foreach ($word in $Arguments) { $info.ArgumentList.Add($word) }
    if ($Background) {
        $ownedWorkingDirectory = Plain $WorkingDirectory
        $launchId = [Guid]::NewGuid().ToString('N')
        $safeArguments = @($info.ArgumentList | ForEach-Object {
            if ($_ -match '["\r\n]') { throw 'Unsupported character in background argument.' }
            '"' + $_ + '"'
        })
        $process = Start-Process -FilePath $info.FileName -WorkingDirectory $ownedWorkingDirectory -ArgumentList $safeArguments `
            -WindowStyle Hidden -PassThru -Environment @{TEMP=$childTemp;TMP=$childTemp} `
            -RedirectStandardOutput (Join-Path $run "coordinator-$launchId.out") `
            -RedirectStandardError (Join-Path $run "coordinator-$launchId.err")
        try { Write-Output "ACADEMY_BACKGROUND pid=$($process.Id) launch=$launchId" }
        finally { $process.Dispose() }
        return
    }
    $process = [Diagnostics.Process]::Start($info)
    try { $process.WaitForExit(); if ($process.ExitCode -ne 0) { throw "Academy Java command exited $($process.ExitCode)." } }
    finally { $process.Dispose() }
}

$run = RunPath $RunRoot
$repository = if ($isCoverageTask -or $isFullQA) { Join-Path $run 'academy-repository' } else { Join-Path $module 'dist/learned/combat-academy' }
if ($isFullTask) {
    if (!(Test-Path -LiteralPath (Plain (Join-Path $repo '.git')) -PathType Container) -or $moduleName -cne 'L2J_Mobius_CT_2.6_HighFive') {
        throw '069 requires the approved Git module.'
    }
}
if ($isProductiveTask) {
    $repoRun = if ($RepositoryRun) { RunPath $RepositoryRun } else { $run }
    if ($Action -ne 'Prepare') { $null = CheckOwner $repoRun }
    $repository = Join-Path $repoRun 'academy-repository'
}
$shadow = Join-Path $run $moduleName
$game = Join-Path $shadow 'dist/game'
$buildRoot = Join-Path $run 'build'
$core = Join-Path $buildRoot 'dist/libs/GameServer.jar'
$trainer = Join-Path $buildRoot 'combat-trainer/PhantomCombatTrainer.jar'
$geo = Join-Path $run 'geo'
$childTemp = Join-Path $run 'child-temp'
$deps = Join-Path $run 'academy-deps'
$receipt = Join-Path $run 'academy-prepared.json'
$stockManifest = Join-Path $module 'dist/tools/combat-training/inputs.tsv'
$inputPin = '46e6d54f2d5c7597e93c3ee152e2e491afd61b84a920d832a41c073957ad491b'
$coverageNativePaths = @('data/scripts/handlers/skill/effects/SetSkill.java','data/scripts/handlers/skill/effects/Spoil.java',
    'data/scripts/handlers/EffectMasterHandler.java','data/scripts/ai/areas/BeastFarm/BeastFarm.java','data/stats/skills/08300-08399.xml',
    'data/scripts/ai/areas/CryptsOfDisgrace/LegendOrcBuff.java','data/scripts/quests/Q00727_HopeWithinTheDarkness/Q00727_HopeWithinTheDarkness.java',
    'data/scripts/instances/PailakaInjuredDragon/PailakaInjuredDragon.java',
    'data/scripts/instances/PailakaDevilsLegacy/PailakaDevilsLegacy.java',
    'data/scripts/instances/ChambersOfDelusion/Chamber.java',
    'data/scripts/handlers/skill/effects/MagicalDamage.java',
    'data/scripts/handlers/skill/effects/Petrification.java','data/scripts/handlers/skill/effects/ManaDamOverTime.java',
    'data/scripts/handlers/skill/effects/SummonAgathion.java','data/scripts/handlers/skill/effects/UnsummonAgathion.java',
    'data/scripts/handlers/skill/effects/StealAbnormal.java','data/scripts/handlers/skill/effects/Restoration.java','data/scripts/handlers/skill/effects/MaxHp.java',
    'data/scripts/handlers/skill/effects/TrapDetect.java','data/scripts/handlers/skill/effects/TrapRemove.java',
    'data/scripts/handlers/skill/effects/SummonCubic.java','data/scripts/ai/others/NewbieGuide/NewbieGuide.java',
    'data/scripts/handlers/bypass/npc/SupportMagic.java','data/scripts/handlers/skill/effects/TriggerSkillByDamageDealt.java',
    'data/scripts/handlers/skill/effects/TriggerSkillByDamageReceived.java',
    'data/scripts/handlers/items/SoulShots.java','data/scripts/ai/areas/HotSprings/HotSprings.java',
    'data/scripts/ai/others/BleedingFly.java','data/scripts/ai/others/ShadowSummoner.java','data/scripts/ai/others/Epidos.java',
    'data/scripts/ai/areas/Gracia/instances/HallOfSufferingAttack/HallOfSufferingAttack.java',
    'data/scripts/ai/areas/Gracia/instances/HallOfSufferingDefence/HallOfSufferingDefence.java',
    'data/scripts/ai/areas/Gracia/AI/Maguen.java','data/scripts/ai/areas/Gracia/AI/SeedOfAnnihilation/SeedOfAnnihilation.java',
    'data/scripts/ai/areas/DragonValley/DragonValley.java','data/scripts/ai/areas/PlainsOfLizardman/PlainsOfLizardman.java',
    'data/scripts/ai/areas/Hellbound/AI/Zones/TowerOfNaia/TowerOfNaia.java','data/scripts/ai/bosses/Orfen/Orfen.java',
    'data/scripts/ai/bosses/QueenShyeed/QueenShyeed.java',
    'data/scripts/ai/areas/ImperialTomb/FourSepulchers/FourSepulchers.java',
    'data/scripts/handlers/skill/effects/PhysicalMute.java','data/scripts/handlers/skill/effects/Heal.java',
    'data/stats/items/09700-09799.xml','data/stats/skills/08200-08299.xml',
    'data/stats/skills/05700-05799.xml','data/stats/skills/05600-05699.xml',
    'data/stats/skills/06200-06299.xml','data/stats/skills/06300-06399.xml','data/stats/skills/06400-06499.xml','data/stats/skills/22100-22199.xml',
    'data/scripts/handlers/skill/targets/AreaFriendly.java','data/scripts/handlers/skill/targets/FrontArea.java','data/scripts/handlers/skill/targets/Aura.java',
    'data/scripts/handlers/skill/targets/PcBody.java','data/stats/items/22000-22099.xml','data/stats/skills/22000-22099.xml',
    'data/scripts/handlers/skill/effects/DefenceTrait.java','data/scripts/handlers/skill/effects/MagicalDamageMp.java',
    'data/stats/skills/02600-02699.xml','data/stats/items/13700-13799.xml',
    'data/instances/HallOfSufferingAttack.xml','data/instances/HallOfSufferingDefence.xml','data/instances/HallOfErosionAttack.xml',
    'data/instances/HallOfErosionDefence.xml','data/instances/HeartInfinityAttack.xml','data/instances/HeartInfinityDefence.xml',
    'data/scripts/ai/areas/PrimevalIsle/PrimevalIsle.java','data/stats/skills/05900-05999.xml','data/stats/skills/05800-05899.xml',
    'data/scripts/handlers/skill/effects/TargetMe.java','data/stats/skills/06100-06199.xml','data/stats/skills/06000-06099.xml',
    'data/stats/npcs/18600-18699.xml','data/stats/npcs/20900-20999.xml','data/stats/pets/16025_Great_Wolf.xml',
    'data/stats/skills/05300-05399.xml','data/stats/skills/06500-06599.xml',
    'data/stats/skills/06600-06699.xml','data/stats/skills/06700-06799.xml','data/stats/skills/06900-06999.xml','data/scripts/ai/others/DustRider.java',
    'data/scripts/handlers/skill/effects/CallSkill.java','data/scripts/handlers/skill/effects/ConsumeBody.java',
    'data/scripts/handlers/skill/effects/DamOverTime.java','data/scripts/handlers/skill/effects/Paralyze.java',
    'data/scripts/handlers/skill/effects/Root.java','data/scripts/handlers/skill/effects/DispelBySlot.java',
    'data/stats/skills/23200-23299.xml','data/stats/skills/23100-23199.xml',
    'data/stats/skills/21100-21199.xml','data/stats/skills/21200-21299.xml',
    'data/scripts/handlers/skill/effects/GetAgro.java','data/stats/skills/04600-04699.xml','data/stats/skills/05500-05599.xml','data/xsd/skills.xsd',
    'data/stats/skills/05000-05099.xml','data/stats/npcs/18900-18999.xml','data/stats/skills/06800-06899.xml','data/stats/skills/04900-04999.xml')
$coverageAcquisitionPaths = @('data/buylists/0010004.xml','data/PrimeShop.xml','data/scripts/ai/areas/Rune/RuneCastle/Venom/Venom.java')

if ($Action -eq 'Prepare') {
    if (Test-Path -LiteralPath $run) { throw 'Prepare requires a fresh run name. Use Resume for an existing campaign.' }
    $commit = (& git -C $repo rev-parse --verify ($Revision + '^{commit}')).Trim()
    if ($commit -cnotmatch '^[0-9a-f]{40}$') { throw 'Expected a committed source revision.' }
    $entry = "$moduleName/tools/phantom-runtime/combat-training/org/l2jmobius/gameserver/phantoms/combat/AcademyCampaign.java"
    if ((& git -C $repo ls-tree --name-only -r $commit -- $entry) -cne $entry) { throw 'Selected commit does not contain the Academy entry point.' }
    if ((Sha (Plain $stockManifest)) -cne $inputPin) { throw 'Pinned stock input manifest changed.' }
    [void][IO.Directory]::CreateDirectory((Plain $parent -MayCreate))
    # New-Item without Force fails if another operator acquired this run name concurrently.
    $null = New-Item -ItemType Directory -Path $run
    $owner = [ordered]@{project='PhantomWorld';task=$task;run=(Split-Path -Leaf $run);created_at=[DateTimeOffset]::UtcNow.ToString('o');absolute_root=$run}
    if ($isFullTask) { $owner['module_root'] = $module; $owner['revision'] = $commit }
    [IO.File]::WriteAllText((Join-Path $run '.codex-owned.json'), ($owner | ConvertTo-Json), $encoding)
    $null = CheckOwner $run
    foreach ($path in @($childTemp,$geo,$deps)) { [void][IO.Directory]::CreateDirectory($path) }

    $paths = @('java','test','build.xml','tools/AntBuildPaths.java','tools/OwnerConfig.ps1','tools/phantom-runtime/combat-training',
        'dist/game/config','dist/game/data/stats','dist/game/data/zones','dist/game/data/scripts','dist/game/data/xsd',
        'dist/game/data/instances','dist/game/data/mapregion','dist/game/data/spawns')
    if ($isCurriculumTask) { $paths += 'dist/game/data/phantoms/progression/high-five-capabilities-v1.xml' }
    if ($hasCoverageStock) { $paths += 'dist/game/data/buylists/0010004.xml' }
    $stockXml = @(& git -C $repo ls-tree --name-only "${commit}:$moduleName/dist/game/data" | Where-Object { $_ -cmatch '^[A-Za-z0-9_-]+\.xml$' })
    $archivePaths = @($paths | ForEach-Object { "$moduleName/$_" }) + @($stockXml | ForEach-Object { "$moduleName/dist/game/data/$_" })
    $links = @(& git -C $repo ls-tree -r $commit -- @archivePaths | Where-Object { $_ -cmatch '^(120000|160000) ' })
    if ($links.Count) { throw 'Links and nested repositories are refused in the selected source tree.' }
    $exclude = @('*/dist/learned/*','*/.phantom-local/*','*/dist/game/data/geodata/*','*/Database.ini','*/Server.ini','*/Network.ini','*/ipconfig.xml',
        '*/default-ipconfig.xml','*/hexid.txt','*/SecondaryAuth.xml','*/CustomMailManager.ini','*/PasswordChange.ini','*/LocalPlayPilot.ini',
        '*/PhantomGeoTrainer.ini','*.html','*.htm','*.l2j','*.key','*.pfx')
    $tarArgs = @('-x','-f','-','-C',$run) + @($exclude | ForEach-Object { "--exclude=$_" })
    & git -C $repo archive --format=tar $commit -- @archivePaths | & tar.exe @tarArgs
    if ($LASTEXITCODE -ne 0 -or !(Test-Path -LiteralPath (Join-Path $shadow 'build.xml'))) { throw 'Committed source export failed.' }
    $candidatePins = [ordered]@{}
    foreach ($rel in ($CandidateSources | Sort-Object -Unique)) {
        $candidateScope = if ($isCoverageTask) { '^(java/org/l2jmobius/gameserver/(?:phantoms/combat/Academy[A-Za-z0-9]+|model/actor/(?:AcademyEffectTrace|AcademyImpact|Creature|NpcSupportMagic|Player)|model/actor/holders/creature/EffectList|model/actor/instance/(?:OrfenCombatPhase|DragonRegeneration|Trap|Cubic|Pet)|model/actor/tasks/cubics/CubicAction|model/conditions/Condition(?:Player(?:LevelRange|AgathionId|HasClanHall|Race)|TargetNpcType)|model/effects/AbstractEffect|model/options/OptionSkillHolder|model/item/(?:ItemTemplate|Weapon)|model/skill/(?:Skill|SkillChannelizer)|network/clientpackets/UseItem|taskmanagers/(?:ItemManaTaskManager|AttackStanceTaskManager)|data/AugmentationData|data/xml/(?:EnchantItemOptionsData|ItemData|OptionData))|tools/phantom-runtime/combat-training/org/l2jmobius/gameserver/phantoms/(?:combat|player)/Academy[A-Za-z0-9]+|dist/game/data/scripts/(?:ai/others/NewbieGuide/NewbieGuide|handlers/bypass/npc/SupportMagic|handlers/items/SoulShots|ai/bosses/(?:Orfen/Orfen|Antharas/Antharas|Valakas/Valakas)|handlers/skill/effects/(?:SetSkill|Spoil|SummonAgathion|UnsummonAgathion|StealAbnormal|Restoration|MaxHp|TrapDetect|TrapRemove|SummonCubic|TriggerSkillByDamageDealt|TriggerSkillByDamageReceived)))\.java$' }
            else { '^(java/org/l2jmobius/gameserver/phantoms/combat/Academy[A-Za-z0-9]+|tools/phantom-runtime/combat-training/org/l2jmobius/gameserver/phantoms/(?:combat/Academy[A-Za-z0-9]+|player/AcademyActions))\.java$' }
        $coveragePressureSource = $isCoverageTask -and $rel -cin 'java/org/l2jmobius/gameserver/phantoms/combat/PhantomTacticalDecision.java','java/org/l2jmobius/gameserver/phantoms/combat/PhantomNativeShotContext.java',
            'java/org/l2jmobius/gameserver/phantoms/combat/L2jCombatBackend.java','java/org/l2jmobius/gameserver/model/stats/Formulas.java',
            'java/org/l2jmobius/gameserver/phantoms/combat/PhantomSupportEffectAuthority.java','dist/game/data/scripts/handlers/skill/effects/Heal.java',
            'java/org/l2jmobius/gameserver/model/effects/AbstractEffect.java',
            'java/org/l2jmobius/gameserver/phantoms/player/PhantomNativeWorkScope.java','java/org/l2jmobius/gameserver/ai/AttackableAI.java'
        $coveragePaperdollSource = $isCoverageTask -and $rel -cin 'java/org/l2jmobius/gameserver/model/item/instance/Item.java','java/org/l2jmobius/gameserver/model/itemcontainer/Inventory.java',
            'java/org/l2jmobius/gameserver/managers/MercTicketManager.java','java/org/l2jmobius/gameserver/phantoms/combat/PhantomLearnedEscape.java'
        $coverageDiseaseSource = $isCoverageTask -and $rel -cin 'java/org/l2jmobius/gameserver/model/actor/HotSpringsDisease.java','java/org/l2jmobius/gameserver/model/actor/AcademyImpact.java','dist/game/data/scripts/ai/areas/HotSprings/HotSprings.java'
        $coverageSetSource = $isCoverageTask -and $rel -cin 'java/org/l2jmobius/gameserver/model/conditions/ConditionCategoryType.java',
            'java/org/l2jmobius/gameserver/model/conditions/ConditionPlayerCheckAbnormal.java'
        $coverageRaidSource = $isCoverageTask -and $rel -cin 'java/org/l2jmobius/gameserver/model/actor/instance/RaidReinforcements.java',
            'java/org/l2jmobius/gameserver/phantoms/raid/PhantomRaidThreatFocus.java','java/org/l2jmobius/gameserver/phantoms/raid/L2jPhantomRaidAttemptRuntime.java',
            'java/org/l2jmobius/gameserver/model/actor/instance/EpidosRaidWave.java','java/org/l2jmobius/gameserver/model/actor/holders/npc/MinionList.java',
            'dist/game/data/scripts/ai/others/BleedingFly.java','dist/game/data/scripts/ai/others/ShadowSummoner.java','dist/game/data/scripts/ai/others/Epidos.java',
            'java/org/l2jmobius/gameserver/model/actor/instance/RaidLowHpAttackSpeed.java',
            'java/org/l2jmobius/gameserver/model/zone/ZoneType.java','java/org/l2jmobius/gameserver/model/zone/type/ShyeedVictoryZone.java',
            'dist/game/data/scripts/ai/bosses/QueenShyeed/QueenShyeed.java',
            'dist/game/data/stats/skills/06900-06999.xml','dist/game/data/scripts/ai/others/DustRider.java'
        $coverageLureSource = $isCoverageTask -and $rel -cin 'java/org/l2jmobius/gameserver/model/actor/LizardmenMushroom.java',
            'java/org/l2jmobius/gameserver/model/actor/LizardmenFieldSupport.java',
            'java/org/l2jmobius/gameserver/model/actor/LegendOrcFocus.java','dist/game/data/scripts/ai/areas/CryptsOfDisgrace/LegendOrcBuff.java',
            'java/org/l2jmobius/gameserver/model/actor/PailakaCastleSupport.java','dist/game/data/scripts/quests/Q00727_HopeWithinTheDarkness/Q00727_HopeWithinTheDarkness.java',
            'java/org/l2jmobius/gameserver/model/actor/LizardmenKillSupport.java',
            'dist/game/data/scripts/ai/areas/PlainsOfLizardman/PlainsOfLizardman.java',
            'java/org/l2jmobius/gameserver/model/actor/MaguenPlasma.java','dist/game/data/scripts/ai/areas/Gracia/AI/Maguen.java',
            'dist/game/data/scripts/ai/areas/Gracia/AI/SeedOfAnnihilation/SeedOfAnnihilation.java','java/org/l2jmobius/gameserver/model/actor/TreykanRitual.java',
            'dist/game/data/scripts/conquerablehalls/DevastatedCastle/DevastatedCastle.java','java/org/l2jmobius/gameserver/model/actor/DevastatedCastlePhase.java',
            'dist/game/data/scripts/instances/PailakaInjuredDragon/PailakaInjuredDragon.java','java/org/l2jmobius/gameserver/model/actor/PailakaDragonPhase.java',
            'dist/game/data/scripts/instances/PailakaDevilsLegacy/PailakaDevilsLegacy.java','java/org/l2jmobius/gameserver/model/actor/PailakaPowderKeg.java',
            'dist/game/data/scripts/instances/ChambersOfDelusion/Chamber.java','java/org/l2jmobius/gameserver/model/actor/ChamberTreasurePhase.java',
            'dist/game/data/scripts/handlers/skill/effects/MagicalDamage.java',
            'java/org/l2jmobius/gameserver/model/actor/Npc.java',
            'java/org/l2jmobius/gameserver/model/zone/type/EffectZone.java','java/org/l2jmobius/gameserver/model/zone/type/SeedOfAnnihilationEfficacy.java'
        $coverageMoraleSource = $isCoverageTask -and $rel -cin 'java/org/l2jmobius/gameserver/model/actor/DragonValleyMorale.java',
            'dist/game/data/scripts/ai/areas/DragonValley/DragonValley.java'
        $coveragePairSource = $isCoverageTask -and $rel -cin 'java/org/l2jmobius/gameserver/model/actor/instance/RaidPairPosition.java',
            'java/org/l2jmobius/gameserver/model/actor/instance/RaidPairRecovery.java',
            'dist/game/data/scripts/ai/areas/Gracia/instances/HallOfSufferingAttack/HallOfSufferingAttack.java',
            'dist/game/data/scripts/ai/areas/Gracia/instances/HallOfSufferingDefence/HallOfSufferingDefence.java'
        $coverageSkillSource = $isCoverageTask -and $rel -cin 'dist/game/data/stats/skills/05700-05799.xml','dist/game/data/stats/skills/05600-05699.xml',
            'dist/game/data/stats/skills/08200-08299.xml','dist/game/data/stats/items/09700-09799.xml',
            'dist/game/data/xsd/skills.xsd','dist/game/data/stats/skills/05500-05599.xml',
            'java/org/l2jmobius/gameserver/data/xml/NpcData.java','dist/game/data/stats/skills/05000-05099.xml','dist/game/data/stats/npcs/18900-18999.xml',
            'java/org/l2jmobius/gameserver/util/DocumentBase.java','java/org/l2jmobius/gameserver/model/conditions/ConditionPlayerResourcesBelow.java',
            'dist/game/data/stats/skills/06200-06299.xml','dist/game/data/stats/skills/06300-06399.xml','dist/game/data/stats/skills/06400-06499.xml',
            'dist/game/data/stats/skills/05300-05399.xml','dist/game/data/stats/skills/06500-06599.xml','dist/game/data/stats/skills/06600-06699.xml',
            'dist/game/data/stats/skills/06700-06799.xml',
            'dist/game/data/stats/skills/22100-22199.xml','dist/game/data/stats/skills/23200-23299.xml','dist/game/data/stats/skills/23100-23199.xml',
            'dist/game/data/stats/skills/21100-21199.xml','dist/game/data/stats/skills/21200-21299.xml',
            'dist/game/data/scripts/handlers/skill/effects/GetAgro.java',
            'dist/game/data/scripts/handlers/skill/targets/AreaFriendly.java','dist/game/data/scripts/handlers/skill/targets/FrontArea.java',
            'dist/game/data/scripts/handlers/skill/targets/PcBody.java',
            'dist/game/data/stats/items/22000-22099.xml','dist/game/data/stats/skills/22000-22099.xml',
            'dist/game/data/stats/skills/02600-02699.xml','dist/game/data/scripts/handlers/skill/effects/DefenceTrait.java',
            'dist/game/data/scripts/handlers/skill/effects/MagicalDamageMp.java','dist/game/data/scripts/handlers/skill/effects/Petrification.java',
            'dist/game/data/scripts/handlers/skill/effects/ManaDamOverTime.java','java/org/l2jmobius/gameserver/model/actor/status/PlayerStatus.java'
        $coverageRecoverySource = $isCoverageTask -and $rel -cin 'java/org/l2jmobius/gameserver/model/actor/InventoryRecoveryCharm.java',
            'java/org/l2jmobius/gameserver/model/actor/status/CreatureStatus.java'
        $coverageCorpseSource = $isCoverageTask -and $rel -cin 'java/org/l2jmobius/gameserver/model/actor/instance/CorpseNecromancy.java',
            'dist/game/data/scripts/ai/others/CorpseNecromancers.java','dist/game/data/scripts/handlers/skill/effects/ConsumeBody.java',
            'dist/game/data/stats/skills/04600-04699.xml'
        $coverageSepulcherSource = $isCoverageTask -and $rel -cin 'java/org/l2jmobius/gameserver/model/zone/type/FourSepulcherHazards.java',
            'dist/game/data/scripts/ai/areas/ImperialTomb/FourSepulchers/FourSepulchers.java'
        $coveragePrimevalSource = $isCoverageTask -and $rel -cin 'java/org/l2jmobius/gameserver/model/actor/Npc.java',
            'java/org/l2jmobius/gameserver/model/actor/PrimevalFeeding.java','dist/game/data/scripts/ai/areas/PrimevalIsle/PrimevalIsle.java'
        $coverageNaiaSource = $isCoverageTask -and $rel -cin 'java/org/l2jmobius/gameserver/model/actor/Attackable.java',
            'java/org/l2jmobius/gameserver/model/actor/instance/NaiaSelfDestruct.java',
            'java/org/l2jmobius/gameserver/model/zone/type/NaiaSporeChallenge.java',
            'java/org/l2jmobius/gameserver/model/actor/SeedInfinityWorms.java','dist/game/data/scripts/handlers/skill/targets/Aura.java',
            'dist/game/data/scripts/ai/areas/Hellbound/AI/Zones/TowerOfNaia/TowerOfNaia.java'
        $coverageUndyingAuraSource = $isCoverageTask -and $rel -cin 'java/org/l2jmobius/gameserver/model/effects/EffectFlag.java','dist/game/data/scripts/handlers/skill/effects/PhysicalMute.java','java/org/l2jmobius/gameserver/model/stats/Stat.java',
            'java/org/l2jmobius/gameserver/model/stats/Formulas.java','dist/game/data/stats/skills/05900-05999.xml','dist/game/data/stats/skills/05800-05899.xml',
            'java/org/l2jmobius/gameserver/model/actor/Playable.java','dist/game/data/scripts/handlers/skill/effects/TargetMe.java',
            'dist/game/data/stats/skills/06100-06199.xml','dist/game/data/stats/skills/06800-06899.xml',
            'dist/game/data/scripts/handlers/skill/effects/CallSkill.java','java/org/l2jmobius/gameserver/model/skill/BuffInfo.java',
            'java/org/l2jmobius/gameserver/model/skill/BuffFinishTask.java','java/org/l2jmobius/gameserver/model/skill/enums/SkillFinishType.java',
            'dist/game/data/stats/skills/04900-04999.xml'
        $coverageBeastSource = $isCoverageTask -and $rel -cin 'java/org/l2jmobius/gameserver/model/actor/instance/TamedBeast.java',
            'java/org/l2jmobius/gameserver/model/actor/BeastFarmSpice.java',
            'dist/game/data/scripts/ai/areas/BeastFarm/BeastFarm.java','dist/game/data/scripts/handlers/EffectMasterHandler.java',
            'dist/game/data/scripts/handlers/skill/effects/TrainBeast.java','dist/game/data/stats/skills/08300-08399.xml'
        $coverageVenomSource = $isCoverageTask -and $rel -cin 'java/org/l2jmobius/gameserver/model/actor/instance/VenomRaidDisplacement.java',
            'dist/game/data/scripts/ai/areas/Rune/RuneCastle/Venom/Venom.java'
        if ($rel -cnotmatch $candidateScope -and !$coveragePressureSource -and !$coveragePaperdollSource -and !$coverageDiseaseSource -and !$coverageSetSource -and !$coverageRaidSource -and !$coverageLureSource -and !$coverageMoraleSource -and !$coveragePairSource -and !$coverageSkillSource -and !$coverageRecoverySource -and !$coverageCorpseSource -and !$coverageSepulcherSource -and !$coveragePrimevalSource -and !$coverageNaiaSource -and !$coverageUndyingAuraSource -and !$coverageBeastSource -and !$coverageVenomSource) {
            throw "Candidate source outside the private Academy build scope: $rel"
        }
        $candidateFile = Plain (Join-Path $module $rel)
        $candidatePins[$rel] = Sha $candidateFile
    }
    $installedGame = Plain (Join-Path $module 'dist/game')
    $stock = Plain (Join-Path $module 'dist/tools/combat-training/stock')
    $libs = Plain (Join-Path $module 'dist/libs')
    $pins = [ordered]@{}
    $coverageSources = [ordered]@{}
    foreach ($line in [IO.File]::ReadLines($stockManifest)) {
        $fields = $line.Split("`t")
        if ($fields.Count -ne 3 -or $fields[2] -cnotmatch '^[a-f0-9]{64}$') { throw 'Invalid stock input manifest.' }
        $kind,$rel,$sha = $fields
        if ($kind -eq 'stock') {
            if ($rel -cmatch '\.\.|\\|(^|/)(learned|\.phantom-local|geodata)(/|$)' -or $rel -cnotmatch "^(config|data)/[a-zA-Z0-9_.'/ -]+$") { throw 'Invalid stock path.' }
            $dest = Join-Path $game $rel
            # These private hooks are versioned with the Academy code in the selected revision.
            if ($hasCoverageStock -and $rel -cin $coverageNativePaths) {
                $coverageSources[$rel] = Sha (Plain $dest)
                continue
            }
            # Only the pinned public source row is read from the stock, and only if the committed export differs.
            if (!(Test-Path -LiteralPath $dest -PathType Leaf) -or (Sha $dest) -cne $sha) { CopyPinned (Join-Path $stock $rel) $dest $sha }
        } elseif ($kind -eq 'artifact' -and $rel -cmatch '^(HikariCP|slf4j-api|slf4j-simple)-[0-9.]+\.jar$') {
            CopyPinned (Join-Path $libs $rel) (Join-Path $deps $rel) $sha
            $pins[$rel] = $sha
        }
    }
    if ($pins.Count -ne 3) { throw 'Expected all three pinned runtime support JARs.' }
    foreach ($rel in 'config/GeoEngine.ini','config/General.ini','config/Custom/ChampionMonsters.ini') {
        $source = Plain (Join-Path $installedGame $rel)
        CopyPinned $source (Join-Path $game $rel) (Sha $source)
    }
    $tilePins = [ordered]@{}
    $tiles = if ($hasCoverageStock) {
        $legacyGeoTiles + $coverageDoorTile + $coveragePaganTile + $coverageMonasteryTile + $coveragePailakaTile + $coverageCrystalTile + $coverageDisciplesTile + $coverageGraciaTiles + $coverageVenomTile
    } else { $legacyGeoTiles }
    foreach ($tile in $tiles) {
        $source = Plain (Join-Path $installedGame "data/geodata/$tile")
        $tilePins[$tile] = Sha $source
        CopyPinned $source (Join-Path $geo $tile) $tilePins[$tile]
    }
    foreach ($rel in $candidatePins.Keys) {
        CopyPinned (Plain (Join-Path $module $rel)) (Join-Path $shadow $rel) $candidatePins[$rel]
    }
    if ($hasCoverageStock) {
        if ($coverageSources.Count -ne $coverageNativePaths.Count) { throw 'Coverage sources missing from the stock manifest.' }
        foreach ($rel in ($coverageNativePaths + $coverageAcquisitionPaths)) {
            $coverageSources[$rel] = Sha (Plain (Join-Path $game $rel))
        }
    }
    if ($BinaryRun) {
        $other = CheckOwner $BinaryRun
        $old = Get-Content -Raw -Encoding utf8 -LiteralPath (Plain (Join-Path $other 'academy-prepared.json')) | ConvertFrom-Json
        if ($old.commit -cne $commit -or $old.input -cne $inputPin -or
            ($old.candidateSources | ConvertTo-Json -Compress) -cne ($candidatePins | ConvertTo-Json -Compress) -and
            ($old.candidateSources -or $candidatePins.Count)) { throw 'Prebuilt source or stock binding differs.' }
        CopyPinned (Join-Path $other 'build/dist/libs/GameServer.jar') $core $old.core
        CopyPinned (Join-Path $other 'build/combat-trainer/PhantomCombatTrainer.jar') $trainer $old.trainer
    } else {
        $antHome = Split-Path -Parent (Split-Path -Parent (Get-Command ant.bat -CommandType Application).Source)
        Java @("-Dant.home=$antHome",'-cp',(Plain (Join-Path $antHome 'lib/ant-launcher.jar')),'org.apache.tools.ant.launch.Launcher',
            '-f',(Plain (Join-Path $shadow 'build.xml')),"-Dlibs=$libs","-Dbuild=$buildRoot",'jar','combat-trainer') $shadow
    }
    $record = [ordered]@{schema=1;commit=$commit;candidateSources=$candidatePins;input=$inputPin;core=(Sha (Plain $core));trainer=(Sha (Plain $trainer));dependencies=$pins;tiles=$tilePins}
    if ($hasCoverageStock) { $record['coverageNativeSources'] = $coverageSources }
    [IO.File]::WriteAllText($receipt, ($record | ConvertTo-Json -Depth 4), $encoding)
    Write-Output "PREPARED $receipt"
    return
}

$null = CheckOwner $run
$record = Get-Content -Raw -Encoding utf8 -LiteralPath (Plain $receipt) | ConvertFrom-Json -AsHashtable
if ($record.schema -ne 1 -or (Sha (Plain $core)) -cne $record.core -or (Sha (Plain $trainer)) -cne $record.trainer -or
    $record.input -cne $inputPin -or $record.dependencies.Count -ne 3) { throw 'Prepared binary or stock binding changed.' }
if ($isFullTask) {
    $owner = Get-Content -Raw -Encoding utf8 -LiteralPath (Plain (Join-Path $run '.codex-owned.json')) | ConvertFrom-Json
    if ($record.commit -cne $owner.revision -or $record.candidateSources.Count) { throw '069 prepared revision differs from owner.' }
}
if ($hasCoverageStock) {
    $coverageSources = $coverageNativePaths + $coverageAcquisitionPaths
    if ($record.coverageNativeSources.Count -ne $coverageSources.Count) { throw 'Prepare a run with the 068 native source manifest.' }
    foreach ($rel in $coverageSources) {
        if ((Sha (Plain (Join-Path $game $rel))) -cne $record.coverageNativeSources[$rel]) { throw "Coverage script source changed: $rel" }
    }
    $tiles = $legacyGeoTiles + @((@($coverageDoorTile,$coveragePaganTile,$coverageMonasteryTile,$coveragePailakaTile,$coverageCrystalTile,$coverageDisciplesTile) + $coverageGraciaTiles + $coverageVenomTile) |
        Where-Object { $record.tiles.ContainsKey($_) })
    if ($CoverageCheck -ceq 'door-unlock' -and $coverageDoorTile -cnotin $tiles) { throw 'Prepare a run with geodata tile 21_24.' }
    if ($CoverageCheck -ceq 'pagan-keys' -and $coveragePaganTile -cnotin $tiles) { throw 'Prepare a run with geodata tile 19_16.' }
    if ($CoverageCheck -ceq 'monastery-keys' -and $coverageMonasteryTile -cnotin $tiles) { throw 'Prepare a run with geodata tile 23_15.' }
    if ($CoverageCheck -cin 'pailaka-key','unlock-consumers' -and $coveragePailakaTile -cnotin $tiles) { throw 'Prepare a run with geodata tile 22_11.' }
    if ($CoverageCheck -ceq 'crystal-keys' -and $coverageCrystalTile -cnotin $tiles) { throw 'Prepare a run with geodata tile 24_22.' }
    if ($CoverageCheck -ceq 'disciples-doors' -and $coverageDisciplesTile -cnotin $tiles) { throw 'Prepare a run with geodata tile 17_24.' }
    if ($CoverageCheck -ceq 'venom-displacement' -and $coverageVenomTile -cnotin $tiles) { throw 'Prepare a run with geodata tile 20_16.' }
    if ($CoverageCheck -cin @('gracia-flight','gracia-combat','gracia-control') -and @($coverageGraciaTiles | Where-Object { $_ -cnotin $tiles }).Count) {
        throw 'Prepare a run with Gracia landing and encounter geodata tiles 13_24 and 14_24.'
    }
    foreach ($tile in $tiles) {
        if ((Sha (Plain (Join-Path $geo $tile))) -cne $record.tiles[$tile]) { throw "Coverage geodata binding changed: $tile" }
    }
    if ($isFullTask -and ($tiles.Count -ne 14 -or $record.tiles.Count -ne $tiles.Count)) { throw '069 requires the full physical tile pin.' }
}
$classpath = @($core,$trainer)
foreach ($name in $record.dependencies.Keys) {
    if ($name -cnotmatch '^(HikariCP|slf4j-api|slf4j-simple)-[0-9.]+\.jar$') { throw 'Unexpected runtime dependency.' }
    $jar = Plain (Join-Path $deps $name)
    if ((Sha $jar) -cne $record.dependencies[$name]) { throw "Runtime dependency changed: $name" }
    $classpath += $jar
}
$coordinatorHeap = if ($isFullTask -and $Action -in 'Start','Plan','Check','Resume','Verify','Evaluate','Publish') { '4096m' }
    elseif ($Action -in 'Start','Plan','Check' -and $isCurriculumTask) { '1536m' } else { '512m' }
$argv = @("-Xmx$coordinatorHeap",'-XX:-UsePerfData','-Dphantom.academy.standalone=true',"-Dphantom.academy.root=$run","-Dphantom.academy.geo=$geo")
if ($isCoverageTask) {
    $coverageArgs = if ($Action -eq 'Plan') {
        @('org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign','plan',$run,$game,
            $Episodes,$Workers,$EpisodeSeconds,$DeadlineSeconds,$StorageMiB,$HeapMiB,$Strata,$Seed,$Arenas,$Loadouts,'coverage','auto')
    } else {
        @('org.l2jmobius.gameserver.phantoms.combat.AcademyCoverage068Checks',$game,$run)
    }
    if ($CoverageCheck) { $coverageArgs += $CoverageCheck.ToLowerInvariant() }
    Java ($argv + @('-cp',($classpath -join [IO.Path]::PathSeparator)) + $coverageArgs) $game
    return
}
if ($Action -eq 'InspectGeneration') {
    if (!$Generation) { throw 'Supply the original content-addressed generation using -Generation.' }
    if ($isFullTask) {
        $inspectionCourse = Plain (Join-Path $repository "courses/069-$runName")
        $staged = (Get-Content -Raw -LiteralPath (Plain (Join-Path $inspectionCourse 'staged.tsv'))).Trim()
        if ($staged -cnotmatch '^[a-f0-9]{64}\.academy$' -or (Plain $Generation) -cne (Join-Path $inspectionCourse "generations/$staged")) {
            throw '069 InspectGeneration requires the exact staged course generation.'
        }
    }
    Java ($argv + @('-cp',($classpath -join [IO.Path]::PathSeparator),'org.l2jmobius.gameserver.phantoms.combat.AcademyGenerationInspection',$game,(Plain $Generation))) $game
    return
}
if ($Campaign) { $argv += "-Dphantom.academy.campaign=$Campaign" }
if ($Action -eq 'Plan') {
    if ((Test-Path -LiteralPath (Join-Path $repository 'membership.tsv')) -or (Test-Path -LiteralPath (Join-Path $repository 'native-live'))) {
        $argv += "-Dphantom.academy.planRepository=$(Plain $repository)"
    }
}
$courseName = $coursePrefix + (Split-Path -Leaf $run)
$campaignDir = if ($Campaign) { "academy-campaign-$Campaign" } else { 'academy-campaign' }
if ($isProductiveTask -and $Campaign) {
    $courseName += "-$Campaign"
    if ($courseName -cnotmatch '^067-[A-Za-z0-9][A-Za-z0-9_-]{0,31}$') { throw 'Run and Campaign identifiers exceed the course name bound.' }
}
if ($isCurriculumTask -and (!$Campaign -or $isProductiveTask) -and $Action -ne 'Start') {
    $candidate = Join-Path $repository "courses/$courseName"
    if (Test-Path -LiteralPath $candidate) { $argv += "-Dphantom.academy.recovery=$(Plain $candidate)" }
}
if ($Action -eq 'Start') {
    if ($Mode -in 'objectives','curriculum','adaptive','coverage' -and ($Generation -or $PetControl -ne 0 -or $Encounter -ne 'stock' -or $Servitors -eq 'required')) {
        throw 'Objective mode starts from stock with its own frozen blind generation and bounded trial actors.'
    }
    $argv += @("-Dphantom.academy.encounter=$Encounter","-Dphantom.academy.servitors=$Servitors","-Dphantom.academy.petControl=$PetControl")
    if ($Durable) {
        if ($isFullTask -and [IO.DriveInfo]::new([IO.Path]::GetPathRoot($run)).AvailableFreeSpace -lt (22GB + $StorageMiB * 1MB)) {
            throw '069 requires the storage budget, scratch overhead and 20 GiB of disk headroom.'
        }
        $courses = Plain (Join-Path $repository 'courses') -MayCreate
        $course = Plain (Join-Path $courses $courseName) -MayCreate
        if (Test-Path -LiteralPath (Join-Path $run "$campaignDir/manifest.tsv")) { throw 'Use Resume for an existing course.' }
        [void][IO.Directory]::CreateDirectory($courses)
        $marker = [ordered]@{project='PhantomWorld';task=$task;run=(Split-Path -Leaf $course);created_at=[DateTimeOffset]::UtcNow.ToString('o');absolute_root=$course;worker_root=$run}
        if ($isFullTask) { $marker['prepared_sha256'] = Sha (Plain $receipt) }
        if (Test-Path -LiteralPath $course) {
            $null = Plain $course
            if (!$isArchitectureTask -or (Test-Path -LiteralPath (Join-Path $course 'manifest.tsv'))) { throw 'Use Resume for an existing course.' }
            $existing = Get-Content -Raw -Encoding utf8 -LiteralPath (Plain (Join-Path $course '.codex-owned.json')) | ConvertFrom-Json
            foreach ($field in ($marker.Keys | Where-Object { $_ -cne 'created_at' })) {
                if ($existing.$field -cne $marker[$field]) { throw 'Course preparation owner differs.' }
            }
        } else {
            $pending = Join-Path $courses ('.preparing-' + [Guid]::NewGuid().ToString('N'))
            $null = New-Item -ItemType Directory -Path $pending
            try {
                [IO.File]::WriteAllText((Join-Path $pending '.codex-owned.json'), ($marker | ConvertTo-Json), $encoding)
                [IO.Directory]::Move($pending,$course)
            } finally {
                if (Test-Path -LiteralPath $pending) {
                    $null = Plain $pending
                    [IO.File]::Delete((Join-Path $pending '.codex-owned.json'))
                    [IO.Directory]::Delete($pending)
                }
            }
        }
        $argv += "-Dphantom.academy.durable=$course"
        if ($NativeAcceptance) { $argv += '-Dphantom.academy.nativeAcceptance=true' }
    }
}
if ($Generation) {
    if ($Action -ne 'Start') { throw 'Select a generation once at Start. Resume preserves the frozen selection.' }
    $source = Plain $Generation
    $name = Split-Path -Leaf $source
    if ($name -cnotmatch '^([a-f0-9]{64})\.academy$') { throw 'Expected a content-addressed Academy generation.' }
    $target = Join-Path $run "accepted/$name"
    CopyPinned $source $target $Matches[1]
    $argv += "-Dphantom.academy.generation=$target"
}
$argv += @('-cp',($classpath -join [IO.Path]::PathSeparator),'org.l2jmobius.gameserver.phantoms.combat.AcademyCampaign',$Action.ToLowerInvariant(),$run)
if ($Action -in 'Start','Plan') {
    $selection = if ($Mode -in 'curriculum','adaptive','coverage') { 'auto' } else { $Objectives }
    $argv += @($game,"$Episodes","$Workers","$EpisodeSeconds","$DeadlineSeconds","$StorageMiB","$HeapMiB","$Strata","$Seed",$Arenas,$Loadouts,
        $Mode.ToLowerInvariant(),$selection)
}
if ($Action -in 'Start','Plan','Check','Resume','Verify','Verify-Applied','Evaluate','Publish') {
    foreach ($tile in $legacyGeoTiles) {
        if ((Sha (Plain (Join-Path $geo $tile))) -cne $record.tiles[$tile]) { throw 'Geodata binding changed.' }
    }
}
$workingDirectory = if (($Action -in 'Start','Plan' -and $Mode -in 'curriculum','adaptive','coverage') -or $Action -eq 'Check' -or
    ($isFullTask -and $Action -in 'Resume','Verify','Evaluate','Publish')) { $game } else { $run }
if ($Action -eq 'Check') {
    $jvm = $argv[0..($argv.Length - 4)]
    $check = if ($isFullQA) { 'AcademyCourse069Checks' } else { 'AcademyFunctionalReplay' }
    Java ($jvm + @("org.l2jmobius.gameserver.phantoms.combat.$check",$run,$game,$geo)) $game
    return
}
Java $argv $workingDirectory
