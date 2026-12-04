$ErrorActionPreference = 'Stop'
$observer = Join-Path $PSScriptRoot 'BartzNightObserver.ps1'
if (!(Test-Path -LiteralPath $observer)) { throw 'Observer parser is missing' }
. $observer -Action Library

function Assert-Equal($Actual, $Expected, [string]$Label) {
    if ($Actual -cne $Expected) { throw "$Label expected $Expected, got $Actual" }
}

$now = [datetimeoffset]'2026-12-02T20:20:00+02:00'
$started = $now.AddMinutes(-5)
$fixture = @"
2026.12.02 20:19:29,000`tINFO`t132`tPhantomBackgroundService`tPhantom virtual farm JVM totals {NORMAL.VICTORY=17, NORMAL.EXP=390, BLUE.AVOIDED=2, HISTORICAL_REST.COMMITTED=3, HISTORICAL_REST.MP=28, FARM.BATCHES=2, FARM.STOP.RESOURCE_RESERVE=1, FARM.UNUSED.RESOURCE_RESERVE_MS=1200, HISTORICAL_FARM.CALENDAR_MS=60000, HISTORICAL_FARM.ALTERNATIVE.NORMAL=1, HISTORICAL_FARM.CONTINUATION.NORMAL_WINS=2, FARM.STOP.UNBOUNDED=99}
2026.12.02 20:19:30,000`tINFO`t181`tPhantomMaterializationService`tphantom.historical.capacity waiting=64 granted=22 oldestProfile=55 needsOrdinaryPermit=true
2026.12.02 20:19:31,000`tINFO`t113`tL2jPhantomSupplyJourney`tPhantom farm supply JVM totals requested=4 pending=2 completedMaintenanceChildren=1
"@
$log = Convert-NightLog ($fixture -split '\r?\n') $now $started
Assert-Equal $log.farm.values['NORMAL.VICTORY'] 17 'farm victory'
Assert-Equal $log.capacity.values.granted 22 'historical grants'
Assert-Equal $log.supply.values.pending 2 'supply pending'
Assert-Equal $log.farm.values['RED.VICTORY'] $null 'absent counter'
Assert-Equal $log.farm.values['HISTORICAL_REST.COMMITTED'] 3 'committed REST'
Assert-Equal $log.farm.values['HISTORICAL_REST.MP'] 28 'canonical MP recovery'
Assert-Equal $log.farm.values['HISTORICAL_REST.SAME_REQUEST_FARM_MINUTES'] $null 'unavailable REST transition counter'
Assert-Equal $log.farm.values['FARM.BATCHES'] 2 'current FARM batches'
Assert-Equal $log.farm.values['FARM.STOP.RESOURCE_RESERVE'] 1 'FARM stop'
Assert-Equal $log.farm.values['FARM.UNUSED.RESOURCE_RESERVE_MS'] 1200 'unused by reason'
Assert-Equal $log.farm.values['HISTORICAL_FARM.CALENDAR_MS'] 60000 'historical calendar'
Assert-Equal $log.farm.values['HISTORICAL_FARM.ALTERNATIVE.NORMAL'] 1 'selected alternative'
Assert-Equal $log.farm.values['HISTORICAL_FARM.CONTINUATION.NORMAL_WINS'] 2 'paid continuation wins'
Assert-Equal $log.farm.values['FARM.MODEL_MS'] $null 'missing model time'
Assert-Equal ($log.farm.values.Keys -contains 'FARM.STOP.UNBOUNDED') $false 'unlisted stop'
Assert-Equal (Convert-NightLog ($fixture -split '\r?\n') $now.AddMinutes(9) $started).farm.quality 'stale' 'log freshness'
Assert-Equal (Convert-NightLog ($fixture -split '\r?\n') $now $now.AddSeconds(-3)).farm.quality 'missing' 'previous JVM'

$before = @{ sourceUtc = $now; quality = 'observed'; values = @{ granted = 12; expired = 4 } }
$after = @{ sourceUtc = $now.AddMinutes(1); quality = 'observed'; values = @{ granted = 17; expired = 2; queueFull = 1 } }
$delta = Get-NightCounterDelta $before $after @('granted','expired','queueFull') 'continuous'
Assert-Equal $delta.values.granted 5 'monotone delta'
Assert-Equal $delta.values.queueFull $null 'unknown delta'
Assert-Equal ($delta.reset -join ',') 'expired' 'per-counter reset'
Assert-Equal (Get-NightCounterDelta $before $before @('granted') 'continuous').quality 'duplicate' 'duplicate record'
$prior = @{ signature = 'before'; length = 900 }
Assert-Equal (Get-NightLogBoundary $prior @{ signature = 'after'; length = 1200 }) 'rotation' 'replaced log'
Assert-Equal (Get-NightLogBoundary $prior @{ signature = 'before'; length = 100 }) 'rotation' 'truncated log'
Assert-Equal (Get-NightCounterDelta $before $after @('granted') 'rotation').quality 'rotation' 'no delta across rotation'
Assert-Equal (Get-NightCounterDelta $before $after @('granted') 'new_jvm').quality 'new_jvm' 'no delta across JVMs'
$laterFarm = (Convert-NightLog @("2026.12.02 20:20:29,000`tINFO`t132`tPhantomBackgroundService`tPhantom virtual farm JVM totals {FARM.BATCHES=1, FARM.MODEL_MS=800, HISTORICAL_FARM.CONTINUATION.NORMAL_WINS=5}") $now.AddMinutes(1) $started).farm
$farmDelta = Get-NightCounterDelta $log.farm $laterFarm $farmCounters 'continuous'
Assert-Equal ($farmDelta.reset -join ',') 'FARM.BATCHES' 'FARM counter reset'
Assert-Equal $farmDelta.values['FARM.MODEL_MS'] $null 'absent prior FARM counter'
Assert-Equal $farmDelta.values['HISTORICAL_FARM.CONTINUATION.NORMAL_WINS'] 3 'continued fights delta'
$mixedFarm = (Convert-NightLog @("2026.12.02 20:21:29,000`tINFO`t132`tPhantomBackgroundService`tPhantom virtual farm JVM totals {HISTORICAL_FARM.REST_IN_WINDOW.WINDOWS=2, HISTORICAL_FARM.REST_IN_WINDOW.MS=9000, HISTORICAL_FARM.REST_IN_WINDOW.TICKS=3, HISTORICAL_FARM.RESERVE.MP=4, HISTORICAL_REST.REFUSED.MISSING_FACTS=1}") $now.AddMinutes(2) $started).farm
Assert-Equal $mixedFarm.values['HISTORICAL_FARM.REST_IN_WINDOW.MS'] 9000 'paid FARM recovery duration'
Assert-Equal $mixedFarm.values['HISTORICAL_FARM.REST_IN_WINDOW.TICKS'] 3 'paid FARM recovery ticks'
Assert-Equal $mixedFarm.values['HISTORICAL_FARM.RESERVE.MP'] 4 'typed mana reserve'
Assert-Equal $mixedFarm.values['HISTORICAL_REST.REFUSED.MISSING_FACTS'] 1 'typed missing native facts'
Assert-Equal $log.farm.values['HISTORICAL_FARM.REST_IN_WINDOW.MS'] $null 'missing previous FARM recovery duration'
Assert-Equal (Get-NightCounterDelta $log.farm $laterFarm $farmCounters 'rotation').values.Count 0 'no FARM delta across rotation'

$scouts = @('server_session=a818759b-41a0-4462-9038-3f56e48be774','requested=32','active=31','materialized=31','moving=26')
$fresh = Convert-NightScout $scouts $now.AddSeconds(-1) $now $started
Assert-Equal $fresh.values.active 31 'active independent of requested'
Assert-Equal $fresh.values.materialized 31 'actual materialized'
Assert-Equal (Convert-NightScout $scouts $now.AddSeconds(-60) $now $started).quality 'stale' 'scout freshness'
Assert-Equal (Convert-NightScout $scouts $now.AddSeconds(-6) $now $now.AddSeconds(-5)).quality 'stale' 'scout JVM freshness'

$oldProfiles = @(
    @(101,2,100,10,0,0,11,50,'same',8,500,515,'RUNNING',12,'key-a','NORMAL.VICTORY',5000,3,1),
    @(102,3,200,20,25,0,10,50,'other',8,510,515,'RUNNING',5,'key-b','BLUE.VICTORY',6000,4,2)
)
$newProfiles = @(
    @(101,2,103,11,12,0,11,50,'same',9,504,515,'RUNNING',13,'key-a','NORMAL.VICTORY',5002,3,1),
    @(102,3,200,20,25,1,10,50,'new',9,600,615,'RUNNING',5,'key-b','BLUE.VICTORY',6000,4,2)
)
$comparison = Compare-NightCensus @{ profiles = $oldProfiles; sourceUtc = $now } @{ profiles = $newProfiles } $true
Assert-Equal $comparison.sameRequestAdvanced 1 'same request advance'
Assert-Equal $comparison.cursorMinutes 4 'same request minutes'
Assert-Equal $comparison.changedRequest 1 'separate replacement request'
Assert-Equal $comparison.cohorts.stableOffline.revived 1 'revival'
Assert-Equal $comparison.cohorts.stableOffline.adena 2 'Adena delta'
Assert-Equal $comparison.cohorts.wentOnline.profiles 1 'online transition'
Assert-Equal $comparison.receiptChanged 1 'receipt revision changed'

'PASS: night log/scout freshness, unknown, duplicate, rotation, reset and cohort deltas'
