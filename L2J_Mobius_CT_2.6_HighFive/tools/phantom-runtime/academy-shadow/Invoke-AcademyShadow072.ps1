#Requires -Version 7.4
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Scratch,
    [ValidateSet('Check','Observe','Repeat')][string]$Action = 'Check',
    [ValidatePattern('^[a-fA-F0-9]{64}$')][string]$ObserverSha256,
    [ValidateRange(30,1800)][int]$Seconds = 240
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
$module = (Resolve-Path "$PSScriptRoot/../../..").ProviderPath
$dist = Join-Path $module 'dist'
$program = Join-Path $dist 'learned/combat-academy/programs/070-full-curriculum'
$owner = Join-Path (Split-Path $module) '.phantom-local/owner-play-002/operator/GameServer.json'
$root = (Resolve-Path -LiteralPath $Scratch).ProviderPath
$marker = Get-Content -LiteralPath "$root/.codex-owned.json" -Raw | ConvertFrom-Json
if ($marker.project -cne 'PhantomWorld' -or $marker.task -cne 'academy-shadow' -or $marker.absolute_root -cne $root -or
    $root.StartsWith((Split-Path $module) + '\', [StringComparison]::OrdinalIgnoreCase) -or $Seconds % 5) { throw 'Invalid scratch or duration' }
for ($item = Get-Item -LiteralPath $root; $item; $item = $item.Parent) {
    if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Scratch alias' }
}
if ($Action -ne 'Repeat' -and (Get-ChildItem -LiteralPath $root -Force | Where-Object Name -ne '.codex-owned.json')) {
    throw 'Use a fresh marked scratch directory'
}

function Assert-ShadowFile([string]$Path, [string]$Hash) {
    if ((Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash -ne $Hash) { throw "Binding mismatch for $Path" }
}

$run = Split-Path (Get-Content -LiteralPath "$program/operation.json" -Raw | ConvertFrom-Json).out
$verifier = '090df352c27e69ea963fec3bf24299bb39fc000f7e6f26cf61d6c16ecb8cd845'
$trainer = Join-Path $run "versions/$verifier/PhantomCombatTrainer.jar"
$academy = Join-Path $run 'GameServer.jar'
$game = Join-Path $dist 'libs/GameServer.jar'
Assert-ShadowFile $trainer $verifier
Assert-ShadowFile $academy '98c60ef3b0e0e2bab8977e37872e054471e6a1dd6708a3b538d3c257e14771ce'
Assert-ShadowFile $game '6584c0767615df85626b6f940ea8285e943ebec68b1ed88e718ab994b03a948c'
$index = (Get-FileHash -LiteralPath "$program/index.tsv").Hash
$pkg = 'org.l2jmobius.gameserver.phantoms.combat'
$offline = "$trainer;$academy;$run\academy-deps\*"
$server = "$game;$dist\libs\*"
$probe = Join-Path $root 'academy-shadow-072.jar'
$compile = @('-J-XX:ActiveProcessorCount=2','-J-XX:-UsePerfData',"-J-Djava.io.tmpdir=$root",'-encoding','UTF-8','--release','25')
$options = @('-XX:ActiveProcessorCount=2','-XX:-UsePerfData','-Xmx512m',"-Djava.io.tmpdir=$root")
$model = Join-Path $PSScriptRoot 'AcademyShadowModel072.java'
if ($Action -eq 'Repeat') {
    # The system loader still owns the original jar. Never replace it or substitute a new build.
    if (!$ObserverSha256 -or (Get-ChildItem -LiteralPath $root -Force -Recurse -Attributes ReparsePoint)) { throw 'Expected original observer and scratch' }
    $hash = $ObserverSha256
    Assert-ShadowFile $probe $hash
    Assert-ShadowFile "$program/index.tsv" '5a3e21c2f56f01cc51b02696ec600cb63c4a0f0b7b1d1066be3b5597708fd7c9'
    $generation = 'a51b86f45d503eb480c7236e75bb9ea5916868c9bc3869ec067949e8debfd7fc'
    Assert-ShadowFile "$root/$generation.academy" $generation
} else {
    javac @compile -cp $offline -d "$root/offline" "$PSScriptRoot/AcademyShadowSnapshot072.java" $model
    java @options -cp "$root/offline;$offline" "$pkg.AcademyShadowSnapshot072" $program "$run/$(Split-Path $module -Leaf)/dist/game" "$dist/game" $root
    javac @compile --add-modules jdk.attach -cp $server -d "$root/bin" "$PSScriptRoot/AcademyShadow072.java" $model "$PSScriptRoot/AcademyShadowObserver072.java"
    @('Manifest-Version: 1.0',"Agent-Class: $pkg.AcademyShadow072",'') | Set-Content "$root/agent.mf" -Encoding ascii
    jar "-J-Djava.io.tmpdir=$root" --create --file $probe --manifest "$root/agent.mf" -C "$root/bin" .
    $hash = (Get-FileHash -LiteralPath $probe).Hash
    javac @compile -cp "$probe;$server" -d "$root/test" "$PSScriptRoot/AcademyShadowChecks072.java"
    java @options -cp "$root/test;$probe;$server" "$pkg.AcademyShadowChecks072" $root
    Write-Output "Observer SHA256 $hash"
    if ($Action -eq 'Check') { return }
}

$record = Get-Content -LiteralPath $owner -Raw | ConvertFrom-Json
$process = Get-Process -Id $record.pid
if ($record.role -cne 'GameServer' -or $record.jar -cne 'GameServer.jar' -or $record.startTimeUtcTicks -ne $process.StartTime.ToUniversalTime().Ticks) {
    throw 'Owner identity mismatch'
}
Assert-ShadowFile "$program/index.tsv" $index
Assert-ShadowFile $probe $hash
$millis = ([DateTimeOffset]$process.StartTime).ToUnixTimeMilliseconds()
if ($Action -eq 'Repeat') {
    $previous = Join-Path $root 'observations'
    $report = Get-Content -LiteralPath "$previous/report.tsv"
    if ($report[0] -cne "state`tDETACHED" -or $report -cnotcontains "pid`t$($record.pid)" -or
        $report -cnotcontains "generation`t$generation" -or $report -cnotcontains "failures`t0" -or
        (Get-ChildItem -LiteralPath $previous -Force | Where-Object Name -notin 'report.tsv','STOP')) { throw 'No clean detached window' }
    $before = (Get-FileHash -LiteralPath "$previous/report.tsv").Hash
    $name = "completed-$before"
    Rename-Item -LiteralPath $previous -NewName $name
    Assert-ShadowFile "$root/$name/report.tsv" $before
}
java @options --add-modules jdk.attach -cp "$probe;$server" "$pkg.AcademyShadow072" $dist $record.pid $millis $record.runtime $Seconds
Write-Output "Observation directory $root\observations"
