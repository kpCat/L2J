#Requires -Version 7.4
[CmdletBinding()]
param(
    [Parameter(Mandatory,Position=0)]
    [ValidateSet('Prepare','StartProgram','ResumeProgram','StopProgram','PauseProgram','DrainProgram','Status','Verify','Evaluate','Watch','Check','CheckFamilyBoundary','InspectRelease','InspectAcceptedRelease','InspectReleasePartial','ApplyRelease','Inspect071Boundary','Inspect071Paused','Inspect071Trainer','Prepare071Benchmark','Benchmark071','Verify071Benchmark','Apply071Executor','SelectBaselineTrainer','ApplyBaselineTrainer','RefreshCoverage')]
    [string]$Action,
    [ValidatePattern('^[a-f0-9]{32}$')][string]$WatchToken,
    [switch]$Standby,
    [ValidatePattern('^[a-f0-9]{64}$')][string]$CandidateSha,
    [ValidatePattern('^[a-f0-9]{64}$')][string]$ExpectedStopSha,
    [string]$CandidateStage,
    [ValidatePattern('^[a-f0-9]{64}$')][string]$WorkloadSha,
    [ValidatePattern('^[a-f0-9]{64}$')][string]$AcceptanceSha,
    [ValidatePattern('^[a-f0-9]{64}$')][string]$ExpectedBenchmarkSha,
    [ValidatePattern('^[a-f0-9]{64}$')][string]$PartialProofSha,
    [ValidatePattern('^[a-f0-9]{64}$')][string]$PartialCheckpointSha,
    [ValidatePattern('^[a-f0-9]{64}$')][string]$ReleaseAuthoritySha,
    [ValidatePattern('^[a-f0-9]{64}$')][string]$ReleaseVerifierSha,
    [ValidatePattern('^[a-f0-9]{64}$')][string]$ReleaseIntentSha,
    [ValidatePattern('^[a-f0-9]{64}$')][string]$FamilyPoolSha,
    [ValidateRange(1,16)][int]$FamilyWorkers = 4,
    [ValidatePattern('^[a-f0-9]{64},[a-f0-9]{64},[a-f0-9]{64}$')][string]$FamilyCleanup,
    [ValidatePattern('^[a-f0-9]{64}$')][string]$FamilyRefusalUnit,
    [string]$ReleasePartialStage,
    [ValidatePattern('^seg(?:[0-9]{6}|[1-9][0-9]{6,17})$')][string]$ReleaseSegment
)

$ErrorActionPreference = 'Stop'
$interval = 20
$mask = 255L
$normal = 'COURSE_DEADLINE','COURSE_WORK_BUDGET','COURSE_CONVERGED'

function Next-Action($Observation) {
    if ($Observation.Stop) { return 'Stop' }
    if ($Observation.Child) { return 'Observe' }
    if ($Observation.Phase -ceq 'Waiting') {
        if ($Observation.Live -or $Observation.Monitor) { return 'Observe' }
        if ($Observation.State -cin $normal -and $Observation.Terminal) { return 'Adopt' }
        if ($Observation.State -ceq 'RUNNING' -and !$Observation.Stale) { return 'Observe' }
        return 'Block'
    }
    if ($Observation.State -ceq 'READY_SEGMENT') { return 'Start' }
    if ($Observation.State -ceq 'PAUSED_RESOURCES') {
        if ($Observation.Low -ge 4) { return 'Resume' }
        return 'Observe'
    }
    if ($Observation.State -cin $normal -and $Observation.Terminal) { return 'Evaluate' }
    if ($Observation.State -ceq 'RUNNING' -and !$Observation.Stale) { return 'Observe' }
    'Block'
}

function Count-Low([int]$Prior, [Nullable[double]]$Load) {
    if ($null -eq $Load -or $Load -ge 80 -or $Load -lt 0) { return 0 }
    $Prior + 1
}

function Can-StopSupervisor([bool]$Waiting, [bool]$HasChild, [bool]$HasCoordinator, [bool]$HasWriter) {
    !$HasChild -and ($Waiting -or (!$HasCoordinator -and !$HasWriter))
}

function Heartbeat-Age($Timestamp, [DateTimeOffset]$Now) {
    $beat = if ($Timestamp -is [DateTime]) { [DateTimeOffset]::new($Timestamp) }
        else { [DateTimeOffset]::ParseExact([string]$Timestamp, 'o', [Globalization.CultureInfo]::InvariantCulture) }
    ($Now - $beat).TotalSeconds
}

function Test-FamilyOwner($Launch,$View,$Child) {
    $Launch.operation -ceq 'ResumeProgram' -and $Launch.familyPool.sha -cmatch '^[a-f0-9]{64}$' -and
        $View.state -ceq 'FAMILY_RUNNING' -and $View.segment -ceq 'families' -and
        $Launch.identity.pid -eq $View.identity.pid -and $Launch.identity.started -eq $View.identity.started -and
        $Child.operation -ceq 'family072' -and !$Child.pending -and !$Child.finished -and
        $Child.identity.pid -gt 0 -and $Child.identity.pid -eq $View.activePid -and
        $Child.family.scheduler -ceq $Launch.familyPool.sha -and $Child.family.workers -eq $Launch.familyPool.workers -and
        $Child.releaseSelection -cmatch '^[a-f0-9]{64}$' -and $Child.releaseSelection -ceq $View.releaseSelection -and
        $Child.releaseSelection -ceq $Launch.release.selection -and $Child.releaseSelection -ceq $Launch.familyPool.selection
}

function Advance-Handoff($Current, [string]$Operation, [string]$Proof, [string]$Output, $Terminal, $Adoption) {
    if ($Current.phase -cne $Operation -or $Terminal['state'] -cnotin $normal -or
        $Terminal['checkpoint'] -cnotmatch '^[a-f0-9]{64}$' -or
        ($Current.checkpoint -and $Current.checkpoint -cne $Terminal['checkpoint'])) {
        throw 'Исходный checkpoint 069 не подтверждён.'
    }
    switch -CaseSensitive ($Operation) {
        'verify069' {
            $expected = '(?m)^ACADEMY_VERIFIED completed=' + $Terminal['completed'] + ' .*terminal=' + $Terminal['state'] + '\r?$'
            if ($Output -notmatch $expected) { throw 'Verify 069 не подтвердил терминальный журнал.' }
            @{phase='evaluate069'; verify=$Proof; checkpoint=$Terminal['checkpoint']}
        }
        'evaluate069' {
            if ($Output -notmatch '(?m)^ACADEMY_EVALUATED members=') { throw 'Evaluate 069 не зарегистрировал исходный вклад.' }
            $Current.phase = 'adopt'
            $Current.evaluate = $Proof
            $Current
        }
        'adopt' {
            if ($Adoption['lastSegment'] -cne '0' -or $Adoption['verifiedProof'] -cne $Terminal['checkpoint']) {
                throw 'В начальном индексе 070 нет подтверждённого вклада 069.'
            }
            $Current.phase = 'done'
            $Current.adopted = [DateTimeOffset]::UtcNow.ToString('o')
            $Current
        }
        default { throw 'Некорректная стадия передачи 069.' }
    }
}

function Boundary071($Observation) {
    if ($Observation.stop) { return 'OPERATOR_STOP' }
    if (!$Observation.owner) { return 'OWNER_UNPROVEN' }
    if ($Observation.state -cnotin $normal) { return 'WAIT_SEGMENT' }
    if ($Observation.writer -or $Observation.inFlight -cne '0') { return 'WAIT_WRITERS' }
    if (!$Observation.accepted -or $Observation.number -cnotmatch '^[1-9][0-9]{0,17}$' -or
        $Observation.acceptedNumber -cne $Observation.number -or $Observation.indexNumber -cne $Observation.number -or
        $Observation.terminal -cnotmatch '^[0-9a-f]{64}$' -or $Observation.checkpoint -cne $Observation.terminal -or
        $Observation.verified -cne $Observation.terminal -or $Observation.published -cne $Observation.terminal -or
        $Observation.committed -cne $Observation.terminal -or $Observation.baseline -cnotmatch '^[0-9a-f]{64}\.academy$' -or
        $Observation.completed -cnotmatch '^[1-9][0-9]{0,8}$' -or $Observation.jobs -cne $Observation.completed) {
        return 'WAIT_VERIFIED_COMMIT'
    }
    if ($Observation.evaluated -cnotmatch ('(?m)^ACADEMY_070_EVALUATED segment=' + $Observation.number +
        ' shard=[0-9]+ jobs=' + $Observation.completed + ' rows=[0-9]+ terminal=' + $Observation.state + '\r?$')) {
        return 'WAIT_VERIFIED_COMMIT'
    }
    if ($Observation.disposition -cne 'READY_SEGMENT') { return 'NO_NEXT_SEGMENT' }
    'BOUNDARY_VERIFIED'
}

function Segment-TrainerPin([string]$Manifest, $Expected) {
    $fields = $Manifest.Split("`n")
    if ($fields.Count -ne 17 -or $fields[0] -cne 'ACADEMY_CAMPAIGN/069/1' -or $fields[16] -cne '' -or
        $fields[1] -cne $Expected.stock -or $fields[2] -cne $Expected.geo -or
        $fields[5] -cne $Expected.engine -or $fields[6] -cnotmatch '^[a-f0-9]{64}$' -or
        $fields[7] -cne $Expected.datapack -or $fields[13] -cne $Expected.course -or
        $fields[14] -cnotmatch '^[a-f0-9]{64}$' -or $fields[15] -cne $Expected.preparation) {
        throw 'Манифест сегмента не совпал с закреплённой средой.'
    }
    $fields[6]
}

function Read-ReleaseExecution([string[]]$Output, [string]$Segment, [string]$Index) {
    if ($Output.Count -lt 1 -or $Output.Count -gt 4) { throw 'Проверяющий процесс вернул неизвестный набор записей запуска.' }
    $fields = $Output[0].Split([char]9)
    if ($fields.Count -ne 11 -or $fields[0] -cne 'ACADEMY_RELEASE_EXECUTION/3' -or $fields[6] -cne $Index -or
        $fields[7] -cne $Segment -or $fields[10] -cnotmatch '^[1-9][0-9]{0,18}$' -or
        @($fields[1,8] | Where-Object {$_ -cnotmatch '^(0|[1-9][0-9]{0,18})$'}).Count -or
        @($fields[2,3,4,5,6,9] | Where-Object {$_ -cnotmatch '^[a-f0-9]{64}$'}).Count) {
        throw 'Проверяющий процесс вернул незакреплённую запись выбора.'
    }
    $execution = @{record=$Output[0]; release=$fields[2]; trainer=$fields[3]; evaluator=$fields[4]; selection=$fields[9]; ordinal=$fields[10]; modelPlan=$null; familySchedule=$null}
    if ($Output.Count -ge 2) {
        $model = $Output[1].Split([char]9)
        $measured = $model.Count -eq 24 -and $model[0] -ceq 'ACADEMY_RELEASE_INITIAL_PLAN/2'
        $initial = $measured -or ($model.Count -eq 19 -and $model[0] -ceq 'ACADEMY_RELEASE_INITIAL_PLAN/1')
        if ($Segment -cne '-' -or (!$initial -and ($model.Count -ne 17 -or $model[0] -cne 'ACADEMY_RELEASE_MODEL_PLAN/1')) -or
            ($initial -and ($Output.Count -lt 3 -or $model[17] -cnotmatch '^[1-9][0-9]{0,7}$' -or $model[18] -cne 'QUALIFIED_ETA_UNAVAILABLE')) -or
            @($model[1..5] | Where-Object {$_ -cnotmatch '^[a-f0-9]{64}$'}).Count -or
            $model[6] -cnotmatch '^ACADEMY_MECHANISTIC_MODEL/[1-9][0-9]{0,7}$' -or
            @($model[7..16] | Where-Object {$_ -cnotmatch '^(0|[1-9][0-9]{0,18})$'}).Count) {
            throw 'Проверяющий процесс вернул незакреплённый план модели.'
        }
        $values = [long[]]$model[7..16]
        if ($values[1] -gt 319108 -or $values[2] -gt 319108 -or $values[3] -le 0 -or $values[4] -lt 1 -or $values[4] -gt 100 -or
            $values[5] -gt $values[6] -or $values[8] -gt $values[9]) {
            throw 'Некорректные границы плана модели.'
        }
        $execution.modelPlan = @{pin=$model[1]; engine=$model[2]; trainer=$model[3]; stock=$model[4]; baseline=$model[5]; schema=$model[6];
            candidates=$values[0]; acceptedAtPlan=$values[1]; modelCovered=$values[2]; rate=$values[3]; utilization=$values[4];
            nativeLow=$values[5]; nativeHigh=$values[6]; modelHigh=$values[7]; etaLow=$values[8]; etaHigh=$values[9]}
        if ($initial) {
            if ($values[7] -ne 310397 -or $values[5] -gt [long]$model[17] -or [long]$model[17] -gt $values[6]) {
                throw 'Нарушен охват или бюджет начального прохода.'
            }
            $execution.modelPlan.phaseHigh = [long]$model[17]
            if ($measured) {
                if (@($model[19..23] | Where-Object {$_ -cnotmatch '^[1-9][0-9]{0,8}$'}).Count -or
                    [int]$model[19] -gt 24 -or [long]$model[22] -ne [Math]::Min($values[3],[long][Math]::Floor(3600000.0 * [int]$model[19] / [int]$model[20])) -or
                    [long]$model[23] -ne [Math]::Ceiling(100.0 * $values[6] / $values[4] / [long]$model[22])) {
                    throw 'Стоимость фазовой пробы не согласуется с резервом.'
                }
                $execution.modelPlan.sample = @{attempts=$model[19]; wall=$model[20]; cpu=$model[21]; rate=$model[22]; hours=$model[23]}
            }
        }
    }
    if ($Output.Count -ge 3) {
        $execution.familySchedule = Read-FamilySchedule $Output[2]
        if ($initial -ne ($execution.familySchedule.recipeIndex -cne $execution.familySchedule.index)) { throw 'Не совпадает версия плана и очередь.' }
        if ($execution.familySchedule.index -cne $execution.modelPlan.baseline) { throw 'Семейная очередь закреплена за другой границей плана.' }
    }
    if ($Output.Count -eq 4) {
        $origin = $Output[3].Split([char]9)
        if (!$measured -or $origin.Count -ne 3 -or $origin[0] -cne 'ACADEMY_COMPLETED_FAMILY/1' -or
            $origin[1] -cnotmatch '^[a-f0-9]{64}$' -or $origin[2] -cnotmatch '^[a-f0-9]{64}$' -or
            $origin[1] -ceq $execution.selection -or $origin[2] -ceq $execution.trainer) {
            throw 'Не подтверждён источник завершённой семейной очереди.'
        }
        $execution.completedFamily = @{selection=$origin[1]; consumer=$origin[2]}
    }
    $execution
}

function Read-FamilySchedule([string]$Record) {
    $f = $Record.Split([char]9)
    $successor = $f.Count -eq 13 -and $f[0] -ceq 'ACADEMY_RELEASE_FAMILY_EXECUTION/2'
    if ((!$successor -and ($f.Count -ne 12 -or $f[0] -cne 'ACADEMY_RELEASE_FAMILY_EXECUTION/1')) -or
        ($successor -and ($f[12] -cnotmatch '^[a-f0-9]{64}$' -or $f[12] -ceq $f[1])) -or
        @($f[1..6] | Where-Object { $_ -cnotmatch '^[a-f0-9]{64}$' }).Count -or
        @($f[7..9] | Where-Object { $_ -cnotmatch '^[a-z][a-z0-9-]{0,39}$' }).Count -or $f[8] -ceq $f[9] -or
        $f[10] -cnotmatch '^(?:[2-9]|1[0-9]|2[0-4])$' -or $f[11] -cnotmatch '^[1-9][0-9]{0,3}$') { throw 'Некорректная запись запуска семейной очереди.' }
    @{index=$f[1]; plan=$f[2]; agenda=$f[3]; orders=$f[4]; engine=$f[5]; trainer=$f[6]; owner=$f[7]; planDir=$f[8]; agendaDir=$f[9];
        page=[int]$f[10]; budget=[int]$f[11]; recipeIndex=if ($successor) { $f[12] } else { $f[1] }}
}

function Render-ReleaseModelPlan($Plan) {
    if (!$Plan) { return '' }
    $model = [Net.WebUtility]::HtmlEncode([string]$Plan.schema)
    $baseline = [Net.WebUtility]::HtmlEncode([string]$Plan.baseline)
    $engine = [Net.WebUtility]::HtmlEncode([string]$Plan.engine)
    $pin = [Net.WebUtility]::HtmlEncode([string]$Plan.pin)
    $scope = if ($Plan.phaseHigh) {
        "<p>Сценарий совместных фаз до $($Plan.phaseHigh) попыток. Верхняя смета включает раздельные фазы и все резервы. Повторные открытия и новые компоненты считаются отдельно. Срок полной квалификации неизвестен.</p>"
    } else { '' }
    if ($Plan.sample) {
        $sample = $Plan.sample
        $scope += "<p>Смешанная проба FIT с загрузкой выполнила $($sample.attempts) попыток за $($sample.wall) мс, CPU $($sample.cpu) мс. При темпе $($sample.rate) попыток/ч и том же запасе времени раздельный сценарий займёт около $($sample.hours) ч. Длительный темп всех фаз пока неизвестен.</p>"
    }
    @"
<article id="model-plan"><h2>План модели</h2>
<dl><dt>Версия модели</dt><dd>$model</dd>
<dt>Фактически закрыто на границе плана</dt><dd>$($Plan.acceptedAtPlan)</dd>
<dt>Модельное покрытие / диагностические кандидаты</dt><dd>$($Plan.modelCovered) / $($Plan.candidates)</dd>
<dt>Оценка нативной работы на границе плана</dt><dd>$($Plan.nativeLow)–$($Plan.nativeHigh) заданий</dd>
<dt>Оценка модельной работы на границе плана</dt><dd>до $($Plan.modelHigh) проверок</dd>
<dt>Оценка времени на границе плана</dt><dd>$($Plan.etaLow)–$($Plan.etaHigh) ч</dd></dl>
<p>Расчёт использует $($Plan.rate) нативных заданий в час и $($Plan.utilization)% полезного времени.</p>
$scope
<p><small>Индекс плана <code>$baseline</code><br>Движок модели <code>$engine</code><br>SHA плана <code>$pin</code></small></p></article>
"@
}

function Confirm-ReleaseLaunch($Pins, $Execution) {
    if ($Pins.selection -cnotmatch '^[a-f0-9]{64}$' -or $Pins.selection -cne $Execution.selection) {
        throw 'Супервизор получил другой выбор версии.'
    }
}

function Confirm-ReleaseStop([string]$Expected, [string]$Observed) {
    if ($Expected -cnotmatch '^(-|[a-f0-9]{64})$' -or $Expected -cne $Observed) {
        throw 'Флаг остановки изменился после допуска версии.'
    }
}

function Confirm-NoReleaseIntent([bool]$Pending) {
    if ($Pending) { throw 'Передача Академии не завершена. Возобновите тот же ApplyRelease.' }
}

function Accepted-Gates071([string]$Report, [string]$Trainer, [string]$Benchmark) {
    if ($Trainer -cnotmatch '^[a-f0-9]{64}$' -or $Benchmark -cnotmatch '^[a-f0-9]{64}$' -or
        !$Report.Contains($Trainer, [StringComparison]::Ordinal) -or !$Report.Contains($Benchmark, [StringComparison]::Ordinal)) { return $false }
    foreach ($gate in 0..6) {
        $row = [regex]::Matches($Report, "(?m)^\|[ `t]*K$gate[ `t]*\|[ `t]*([A-Z_]+)[ `t]*\|")
        if ($row.Count -ne 1 -or $row[0].Groups[1].Value -cne 'PASS') { return $false }
    }
    return $true
}

function Test-AcademyOperator {
    foreach ($operation in 'start070','resume070','verify070','evaluate070','family072','adopt') {
        $options = @{ArgumentList='"example.Main"'}
        Set-CourseWorkerJit $options $operation $true $false
        if ($operation -cin 'start070','resume070') {
            if ($options.Environment.JDK_JAVA_OPTIONS -cne '-XX:TieredStopAtLevel=1' -or
                $options.ArgumentList -cne '-XX:TieredStopAtLevel=4 "example.Main"') { throw 'Course worker JIT scope' }
        } elseif ($options.ContainsKey('Environment') -or $options.ArgumentList -cne '"example.Main"') {
            throw 'Non-training JVM options changed'
        }
    }
    $untouched = @{ArgumentList='"example.Main"'}
    Set-CourseWorkerJit $untouched 'resume070' $false $false
    Set-CourseWorkerJit $untouched 'resume070' $true $true
    if ($untouched.ContainsKey('Environment') -or $untouched.ArgumentList -cne '"example.Main"') { throw 'Inherited JVM configuration changed' }
    if (!(Can-StopSupervisor $true $false $true $true) -or (Can-StopSupervisor $false $false $true $true)) {
        throw 'An independent predecessor writer controlled the supervisor stop'
    }
    $clock = [DateTimeOffset]::Parse('2026-12-11T20:06:30+02:00', [Globalization.CultureInfo]::InvariantCulture)
    $stamp = $clock.AddSeconds(-20)
    if ((Heartbeat-Age $stamp.ToString('o') $clock) -ne 20 -or (Heartbeat-Age $stamp.LocalDateTime $clock) -ne 20) {
        throw 'A fresh heartbeat became stale after JSON date conversion'
    }
    $fixture = @{Phase='Waiting'; State='RUNNING'; Live=$true; Monitor=$true; Terminal=$false; Low=0; Stop=$false; Child=$false; Stale=$false}
    if ((Next-Action $fixture) -cne 'Observe') { throw 'Active predecessor admitted' }
    $fixture.Live = $false
    $fixture.State = 'COURSE_DEADLINE'
    $fixture.Terminal = $true
    if ((Next-Action $fixture) -cne 'Observe') { throw 'Old monitor still owns the course' }
    $fixture.Monitor = $false
    if ((Next-Action $fixture) -cne 'Adopt') { throw 'Terminal predecessor not admitted' }
    $terminal = @{state='COURSE_DEADLINE'; completed='7'; checkpoint=('b' * 64)}
    $handoff = Advance-Handoff @{phase='verify069'} 'verify069' ('a' * 64) 'ACADEMY_VERIFIED completed=7 receipts=7 terminal=COURSE_DEADLINE' $terminal @{}
    $handoff = Advance-Handoff $handoff 'evaluate069' ('c' * 64) 'ACADEMY_EVALUATED members=1' $terminal @{}
    $handoff = Advance-Handoff $handoff 'adopt' ('d' * 64) '' $terminal @{lastSegment='0'; verifiedProof=$terminal.checkpoint}
    if ($handoff.phase -cne 'done' -or $handoff.verify -cne ('a' * 64) -or $handoff.evaluate -cne ('c' * 64)) {
        throw 'The source evidence was not carried through Verify/Evaluate/adopt'
    }
    $fixture.Phase = 'Program'
    foreach ($iteration in 1..2) {
        $fixture.State = 'READY_SEGMENT'
        if ((Next-Action $fixture) -cne 'Start') { throw 'Segment did not start' }
        $fixture.State = 'COURSE_WORK_BUDGET'
        if ((Next-Action $fixture) -cne 'Evaluate') { throw 'Segment not evaluated' }
    }
    $fixture.State = 'PAUSED_RESOURCES'
    $fixture.Terminal = $false
    foreach ($load in 70,74,80,79,79,79) { $fixture.Low = Count-Low $fixture.Low $load }
    if ((Next-Action $fixture) -cne 'Observe') { throw 'Started before four low samples' }
    $fixture.Low = Count-Low $fixture.Low 79
    if ((Next-Action $fixture) -cne 'Resume') { throw 'Resource pause was not resumed' }
    $fixture.Stop = $true
    if ((Next-Action $fixture) -cne 'Stop') { throw 'Manual stop overridden' }
    $fixture.Stop = $false
    $fixture.State = 'RUNNING'
    $fixture.Stale = $true
    if ((Next-Action $fixture) -cne 'Block') { throw 'Stale coordinator reused' }
    $fixture.State = 'COURSE_STORAGE_BUDGET'
    $fixture.Terminal = $true
    if ((Next-Action $fixture) -cne 'Block') { throw 'Disk blocker was restarted' }
    $boundary = @{
        stop=$false; owner=$true; accepted=$true; segment='seg000012'; number='12'; verified=('a' * 64)
        state='COURSE_WORK_BUDGET'; completed='72'; inFlight='0'; writer=$false
        terminal=('a' * 64); checkpoint=('a' * 64); published=('a' * 64); committed=('a' * 64)
        disposition='READY_SEGMENT'; evaluated='ACADEMY_070_EVALUATED segment=12 shard=3 jobs=72 rows=1 terminal=COURSE_WORK_BUDGET'
        jobs='72'; acceptedNumber='12'; indexNumber='12'; baseline=(('b' * 64) + '.academy')
    }
    if ((Boundary071 $boundary) -cne 'BOUNDARY_VERIFIED') { throw 'A committed verified segment was refused' }
    $mutations = @(
        @('stop',$true,'OPERATOR_STOP'), @('owner',$false,'OWNER_UNPROVEN'),
        @('state','PAUSED_RESOURCES','WAIT_SEGMENT'), @('writer',$true,'WAIT_WRITERS'),
        @('inFlight','1','WAIT_WRITERS'), @('verified',('f' * 64),'WAIT_VERIFIED_COMMIT'),
        @('jobs','71','WAIT_VERIFIED_COMMIT'), @('committed',('f' * 64),'WAIT_VERIFIED_COMMIT'),
        @('acceptedNumber','11','WAIT_VERIFIED_COMMIT'), @('evaluated','','WAIT_VERIFIED_COMMIT'),
        @('disposition','FULL','NO_NEXT_SEGMENT')
    )
    foreach ($case in $mutations) {
        $changed = $boundary.Clone()
        $changed[$case[0]] = $case[1]
        if ((Boundary071 $changed) -cne $case[2]) { throw "Invalid 071 boundary classification for $($case[0])" }
    }
    $envPin = @{stock='D:\stock';geo='D:\geo';engine=('e' * 64);datapack=('d' * 64);course='D:\course';preparation=('c' * 64)}
    $manifest = @('ACADEMY_CAMPAIGN/069/1',$envPin.stock,$envPin.geo,'-','1',$envPin.engine,('a' * 64),$envPin.datapack,
        '-','stock','auto','0','limits',$envPin.course,('b' * 64),$envPin.preparation,'')
    foreach ($trainer in 'a','f') {
        $manifest[6] = $trainer * 64
        if ((Segment-TrainerPin ($manifest -join "`n") $envPin) -cne $manifest[6]) { throw 'Exact trainer was replaced by the default' }
    }
    foreach ($field in 5,6,7,13,15) {
        $altered = $manifest.Clone()
        $altered[$field] = 'changed'
        $refused = $false
        try { $null = Segment-TrainerPin ($altered -join "`n") $envPin }
        catch { $refused = $_.Exception.Message -ceq 'Манифест сегмента не совпал с закреплённой средой.' }
        if (!$refused) { throw "A changed segment pin was admitted at field $field" }
    }
    'ACADEMY_071_SEGMENT_TRAINER_CHECK_OK exactVersions=2 driftRejected=5'
    $record = @('ACADEMY_RELEASE_EXECUTION/3','2',('a' * 64),('b' * 64),('c' * 64),('d' * 64),('e' * 64),
        'seg000002','1',('f' * 64),'72') -join "`t"
    $parsed = Read-ReleaseExecution @($record) 'seg000002' ('e' * 64)
    if ($parsed.trainer -cne ('b' * 64) -or $parsed.evaluator -cne ('c' * 64) -or $parsed.selection -cne ('f' * 64)) {
        throw 'Exact roles were lost in the release verifier response.'
    }
    foreach ($bad in @('seg000003','seg000001')) {
        $refused = $false
        try { $null = Read-ReleaseExecution @($record) $bad ('e' * 64) }
        catch { $refused = $_.Exception.Message -ceq 'Проверяющий процесс вернул незакреплённую запись выбора.' }
        if (!$refused) { throw 'An evaluator response from a different segment was accepted.' }
    }
    'ACADEMY_072_EXECUTION_RECORD_CHECK_OK exactRoles=2 wrongSegmentRejected=2'
    $trainingRecord = $record.Replace('seg000002', '-')
    $modelFields = @('ACADEMY_RELEASE_MODEL_PLAN/1',('1' * 64),('2' * 64),('3' * 64),('4' * 64),('5' * 64),
        'ACADEMY_MECHANISTIC_MODEL/8','6222','27','120','206','80','1000','1400','6200','48','62')
    $withPlan = Read-ReleaseExecution @($trainingRecord,($modelFields -join "`t")) '-' ('e' * 64)
    $preview = Render-ReleaseModelPlan $withPlan.modelPlan
    if ($withPlan.evaluator -cne ('c' * 64) -or $withPlan.modelPlan.engine -cne ('2' * 64) -or
        !$preview.Contains('1000–1400 заданий') -or !$preview.Contains('120 / 6222') -or (Render-ReleaseModelPlan $parsed.modelPlan)) {
        throw 'Model plan or historical evaluator data was lost in the existing progress page.'
    }
    foreach ($field in 2,12,16) {
        $invalid = $modelFields.Clone()
        $invalid[$field] = '-'
        $refused = $false
        try { $null = Read-ReleaseExecution @($trainingRecord,($invalid -join "`t")) '-' ('e' * 64) }
        catch { $refused = $_.Exception.Message -ceq 'Проверяющий процесс вернул незакреплённый план модели.' }
        if (!$refused) { throw "An incomplete plan field was accepted at $field" }
    }
    'ACADEMY_072_MODEL_PROGRESS_CHECK_OK exactRoles=3 boundedPlan=true openPlanRejected=true'
    $declaredFamily = @('ACADEMY_RELEASE_FAMILY_EXECUTION/1',('5' * 64),('6' * 64),('7' * 64),('8' * 64),('2' * 64),('3' * 64),
        'owned-family','initial-plan','reduced-agenda','12','48')
    $successor = $declaredFamily + @('9' * 64)
    $successor[0] = 'ACADEMY_RELEASE_FAMILY_EXECUTION/2'
    if ((Read-FamilySchedule ($successor -join [char]9)).recipeIndex -cne ('9' * 64)) { throw 'Потеряна граница рецептов.' }
    $initialFields = $modelFields + @('1200', 'QUALIFIED_ETA_UNAVAILABLE')
    $initialFields[0] = 'ACADEMY_RELEASE_INITIAL_PLAN/1'
    $initialFields[14] = '310397'
    $initialPlan = Read-ReleaseExecution @($trainingRecord,($initialFields -join [char]9),($successor -join [char]9)) '-' ('e' * 64)
    $initialHtml = Render-ReleaseModelPlan $initialPlan.modelPlan
    if (!$initialHtml.Contains('1200 попыток') -or !$initialHtml.Contains('Срок полной квалификации неизвестен.')) {
        throw 'Сценарий первого прохода потерял границу применимости.'
    }
    $mixedFields = $initialFields + @('10','200000','50000','180','10')
    $mixedFields[0] = 'ACADEMY_RELEASE_INITIAL_PLAN/2'
    $mixedPlan = Read-ReleaseExecution @($trainingRecord,($mixedFields -join [char]9),($successor -join [char]9)) '-' ('e' * 64)
    $previous = @('ACADEMY_COMPLETED_FAMILY/1',('1' * 64),('2' * 64)) -join [char]9
    $carried = Read-ReleaseExecution @($trainingRecord,($mixedFields -join [char]9),($successor -join [char]9),$previous) '-' ('e' * 64)
    if ($carried.completedFamily.selection -cne ('1' * 64) -or $carried.selection -cne $mixedPlan.selection) {
        throw 'Выбор исходной семейной очереди изменил исполнителя курса.'
    }
    $rejected = $false
    try {
        $self = @('ACADEMY_COMPLETED_FAMILY/1',$mixedPlan.selection,('2' * 64)) -join [char]9
        $null = Read-ReleaseExecution @($trainingRecord,($mixedFields -join [char]9),($successor -join [char]9),$self) '-' ('e' * 64)
    } catch { $rejected = $true }
    if (!$rejected) { throw 'Новый исполнитель не может ссылаться на себя как на прежнего владельца.' }
    if (!(Render-ReleaseModelPlan $mixedPlan.modelPlan).Contains('180 попыток/ч')) { throw 'Потеряна цена фазовой пробы.' }
    $script:releasePlan = $mixedPlan.modelPlan
    $script:releasePlan.initialJobs = 100
    $script:familyProgress = @{phase='FIT'; attempts=12L}
    $example = @{baseTotal=319108; direct=41; jobs=103; lastSegment=3}
    $page = Write-Progress 'FAMILY_RUNNING' 'FIT' 'families' @{} $example $null 10 0 -PreviewOnly
    if (!$page.Contains("Комбинаций без полного подтверждения</dt><dd>$(Display-Number 319067)</dd>") -or
        !$page.Contains('В раздельном резерве осталось 1385 попыток.') -or (Display-Number 0L) -cne '0') {
        throw 'Перепутаны остаток исходных целей и резерв нативных попыток.'
    }
    'ACADEMY_072_FAMILY_PROGRESS_OK remaining=319067 reserve=1385 writes=0'
    $who = @{pid=131; started=70}
    $lease = @{identity=$who; operation='ResumeProgram'; release=@{selection='b'*64}; familyPool=@{sha='a'*64; workers=16; selection='b'*64}}
    $view = @{identity=$who; state='FAMILY_RUNNING'; segment='families'; activePid='17'; releaseSelection='b'*64}
    $child = @{identity=@{pid=17}; operation='family072'; family=@{scheduler='a'*64; workers=16}; releaseSelection='b'*64}
    if (!(Test-FamilyOwner $lease $view $child)) { throw 'Не найден действующий владелец выдачи.' }
    foreach ($change in @(@{pending=$true},@{finished=$true},@{identity=@{pid=18}},@{releaseSelection='c'*64})) {
        $bad = $child.Clone()
        foreach ($k in $change.Keys) { $bad[$k] = $change[$k] }
        if (Test-FamilyOwner $lease $view $bad) { throw 'Подмена владельца выдачи.' }
    }
    $view.state = 'STOPPING'
    if (Test-FamilyOwner $lease $view $child) { throw 'Нельзя возобновлять остановленную выдачу.' }
    'ACADEMY_072_FAMILY_OWNER_OK rejected=5'
    if (!$page.Contains('Нативная работа') -or $page.IndexOf('Нативная работа') -gt $page.IndexOf('Удовлетворено исходных') -or
        !$page.Contains('1,07%') -or !$page.Contains('Текущий темп')) { throw 'Потеряна сводка первого прохода.' }
    $blocked = Write-Progress 'BLOCKED_ERROR' 'Ошибка' 'families' @{} $example $null 10 0 -PreviewOnly
    if (!$blocked.Contains('Прогноз приостановлен')) { throw 'Показан прогноз остановленного курса.' }
    $speedCheck = Render-FamilyProgress 'FAMILY_RUNNING' $clock 103 $mixedPlan.modelPlan $script:familyProgress @{attempts=5; phase='FIT'} @(
        @{at=$clock.ToUnixTimeSeconds()-120; native=10; plan=$mixedPlan.modelPlan.pin})
    if (!$speedCheck.Contains('300 / ч') -or !$speedCheck.Contains('≈ 5 ч') -or !$speedCheck.Contains('1,43%')) {
        throw 'Темп, доля работы или прогноз расходятся с фактическим приростом.'
    }
    $script:releasePlan = $carried.modelPlan
    $starting = Write-Progress 'STARTING' 'Сверка' '' $null $null $null $null 0 -PreviewOnly
    if (!$starting.Contains('<progress') -or $starting.Contains('<progress value=')) { throw 'Нет сводки при загрузке снимков.' }
    $script:familyProgress = @{phase='COMPLETE'; complete=$true; attempts=12L}
    $unknown = Write-Progress 'RUNNING' 'Сверка' 'seg000005' @{} $example $null 10 0 -PreviewOnly
    if (!$unknown.Contains('<progress') -or !$unknown.Contains('Текущий темп') -or !$unknown.Contains('Прогноз первого прохода') -or
        $unknown.Contains('<progress value=') -or $unknown.Contains('≈ ')) { throw 'При сверке исчезла сводка или показан неподтверждённый прогноз.' }
    $spec = $carried.familySchedule
    $slot = @('0') * 26
    $slot[17] = '40'
    $row = "shard`t-`t$($slot -join ',')`n"
    $origin = @{pin=$spec.recipeIndex; bodyPin='a'*64; header=@('ACADEMY_070_INDEX/2','2',('b'*64),'-',('c'*64))
        body="header`n$row$row"}
    $edge = @('ACADEMY_INDEX_EDGE/1','3',$origin.pin,$spec.index,$origin.bodyPin,('d'*64),$origin.header[2],('e'*64),$origin.header[4])
    $receipt = @{pin=$edge[7]; header=@('ACADEMY_071_PARTIAL_ACCEPTANCE/1','3','20',$origin.bodyPin) + @(('f'*64)) * 5}
    $script:releasePlan.initialJobs = Get-InitialJobCount $spec $origin $edge $receipt
    $current = @{baseTotal=319108; direct=41; jobs=103; lastSegment=4}
    $sampleStatus = @{completed=4; inFlight=8; workerLimit=8; qualified=0; 'outcome/TIMEOUT'=3; 'pairs/credited'=2; 'pairs/withTimeout'=1}
    $activePage = Write-Progress 'RUNNING' 'Идёт обучение' 'seg000005' $sampleStatus $current $null 10 0 -PreviewOnly
    if (!$activePage.Contains('<dd>8 / 8</dd>') -or !$activePage.Contains('TIMEOUT</dt><dd>3</dd>') -or
        !$activePage.Contains('из них с TIMEOUT</dt><dd>2 / 1</dd>') -or
        !$activePage.Contains('сегмента после BLIND</dt><dd>0</dd>')) { throw 'Потеряна статистика текущего сегмента.' }
    $current.jobs = 107
    $current.lastSegment = 5
    $acceptedPage = Write-Progress 'VERIFY070' 'Проверка' 'seg000005' @{completed=4} $current $null 10 0 -PreviewOnly
    foreach ($previewPage in $activePage,$acceptedPage) {
        if (!$previewPage.Contains('<progress value="19" max="1400"') -or !$previewPage.Contains('1,36%') -or
            !$previewPage.Contains("19 / $(Display-Number 1400)") -or $previewPage.IndexOf('<progress') -gt $previewPage.IndexOf('Удовлетворено исходных')) {
            throw 'После смены исполнителя или приёмки сегмента изменён счётчик первого прохода.'
        }
    }
    $terminalIndex = $current.Clone()
    $terminalIndex.baselineRows = 7
    $terminalIndex.baselineConflicts = 2
    $script:familyProgress.panels = @{a=@('BLIND','ACCEPTED'); b=@('BLIND','COHORT_CALIBRATED'); c=@('FIT','PANEL_NOT_ADMITTED')}
    $completed = Write-Progress 'INITIAL_RESERVATIONS_EXHAUSTED' 'Готово' '—' @{} $terminalIndex $null 10 0 -PreviewOnly
    if (!$completed.Contains('Расход верхней сметы <b>1,36%</b>') -or !$completed.Contains('<progress value="19" max="1400"') -or
        !$completed.Contains("Не использовано<b>$(Display-Number 1381)</b>") -or !$completed.Contains('Очередь первого прохода пуста') -or
        !$completed.Contains('Принято семейств — 1 из 3. Откалибровано групп — 1.') -or
        !$completed.Contains('Строк знания в принятой базе — 7. Ключей без принятой строки — 2.') -or
        $completed.Contains('<div>Осталось') -or $completed.Contains('id="forecast">Прогноз приостановлен') -or
        $completed.Contains('Спорных ключей') -or $completed.Contains('Первый проход по смете')) {
        throw 'Итог первого прохода путает резерв с очередью или пропускает результаты.'
    }
    $groups = $terminalIndex.Clone()
    $groups.groupTotal = 32
    $groups.groupDone = 8
    $groups.groupJobs = 52
    $page = Write-Progress 'RUNNING' 'Группа' 'seg000021' @{} $groups $null 10 0 -PreviewOnly
    if (!$page.Contains('Прогресс прохода <b>25,00%</b>') -or !$page.Contains('<progress value="8" max="32"') -or
        !$page.Contains('Прогноз прохода') -or $page.Contains('Попыток по смете')) { throw 'Неверный прогресс группового прохода.' }
    $script:componentPass = $true
    $groups.lastSegment = 20
    $component = @{completed=296; inFlight=4; qualified=6; 'strata/BLIND_VERIFIED'=6; 'components/assignedBlocks'=1169
        'components/donorProposals'=0; 'components/verifiedTransfers'=0; 'components/active/BLIND_EFFECT'=12}
    $page = Write-Progress 'RUNNING' 'Компоненты' 'seg000021' $component $groups $null 10 0 -PreviewOnly
    $now = $clock.ToUnixTimeSeconds()
    $group = @{done=8; pin='a'*64}
    $history = @(
        @{at=$now-8000; jobs=1; groupDone=0; component=$true; pass='b'*64}
        @{at=$now-800; jobs=30; groupDone=0; component=$true}
        @{at=$now-600; jobs=100; groupDone=0; component=$true; pass=$group.pin}
        @{at=$now-120; jobs=180; groupDone=8; component=$true; pass=$group.pin}
        @{at=$now-60; jobs=190; groupDone=8; component=$true; pass=$group.pin})
    $eta = Render-FamilyProgress 'RUNNING' $clock 200 $null $null $null $history 'seg000036' $groups $group
    $expected = $clock.AddSeconds(1320).ToString('dd.MM.yyyy HH:mm')
    if (!$eta.Contains("≈ $expected") -or !$eta.Contains('600 / ч')) { throw 'Темп или прогноз захватил другой проход или время после приёмки.' }
    $overdue = Render-FamilyProgress 'RUNNING' ($clock.AddSeconds(1321)) 201 $null $null $null $history 'seg000036' $groups $group
    if (!$overdue.Contains('Уточнение после приёмки')) { throw 'Показано прошедшее время завершения.' }
    $group.pin = 'c'*64
    $empty = Render-FamilyProgress 'RUNNING' $clock 200 $null $null $null $history 'seg000036' $groups $group
    if ($empty.Contains('≈ ') -or !$empty.Contains('Сбор данных')) { throw 'Новый проход унаследовал старую статистику.' }
    $script:componentPass = $false
    if (!$page.Contains('Строк после BLIND до приёмки<b>6') -or !$page.Contains('BLIND и сравнение 12') -or
        !$page.Contains('предложено 0 · подтверждено 0') -or !$page.Contains('<progress value="8" max="32"') -or
        $page.Contains('Ожидание закрытых целей')) { throw 'Смешаны счётчики целей, строк и переноса.' }
    $coverage = Render-Coverage072 @{direct=4; transfer=2; baseTotal=200; baselineRows=7} @{
        families=10; confirmed=8; partial=130; blocked=100; basic=92; matched=6; sample=6; total=200
    }
    if (!$coverage.Contains('8 / 10') -or !$coverage.Contains('130') -or !$coverage.Contains('6 / 200') -or
        !$coverage.Contains('6 / 6') -or !$coverage.Contains('80,00%') -or
        (Render-Coverage072 @{baseTotal=201} $null).Contains('80,00%')) { throw 'Перенос компонента ошибочно засчитан как полная проверка.' }
    $groups.lastSegment = 20
    $groups.groupAccepted = 2
    $live = @{completed=19; 'strata/FIT_UNATTAINABLE'=2; 'strata/BLIND_VERIFIED'=1; 'strata/RUNNING'=1; 'strata/INCONCLUSIVE_BUDGET'=1
        'objective/gb_example/state'='QUALIFICATION'; 'objective/gb_example/stageEligible'=13; qualified=1}
    $page = Write-Progress 'RUNNING' 'Группа' 'seg000021' $live $groups $null 10 0 -PreviewOnly
    if (!$page.Contains('<progress value="11" max="32"') -or !$page.Contains('Отклонено<b>8</b>') -or !$page.Contains('Принято целей<b>2</b>') -or
        !$page.Contains((Display-Text 'Квалификация · 13 / 24')) -or !$page.Contains('До приёмки<b>1</b>')) { throw 'Потеряны текущие результаты.' }
    $groups.lastSegment = 21
    $page = Write-Progress 'RUNNING' 'Группа' 'seg000021' $live $groups $null 10 0 -PreviewOnly
    if (!$page.Contains('<progress value="8" max="32"') -or $page.Contains((Display-Text 'Квалификация · 13 / 24'))) { throw 'Повторный зачёт сегмента.' }
    'ACADEMY_072_TERMINAL_PROGRESS_OK attempts=19 unused=1381 pending=0 rows=7 withheld=2'
    $receipt.pin = '0'*64
    if ($null -ne (Get-InitialJobCount $spec $origin $edge $receipt)) { throw 'Учтена чужая квитанция.' }
    'ACADEMY_072_PROGRESS_RESUME_OK initial=100 attempts=19 duplicate=0 unverified=indeterminate'
    $mixedFields[23] = '9'
    $stalePrice = $false
    try { $null = Read-ReleaseExecution @($trainingRecord,($mixedFields -join [char]9),($successor -join [char]9)) '-' ('e' * 64) }
    catch { $stalePrice = $_.Exception.Message -ceq 'Стоимость фазовой пробы не согласуется с резервом.' }
    if (!$stalePrice) { throw 'Принята заниженная стоимость пробы.' }
    $successor[12] = $successor[1]
    $sameRejected = $false
    try { $null = Read-FamilySchedule ($successor -join [char]9) } catch { $sameRejected = $true }
    if (!$sameRejected) { throw 'Версия с продолжением требует отдельной границы рецептов.' }
    $familyExecution = Read-ReleaseExecution @($trainingRecord,($modelFields -join "`t"),($declaredFamily -join "`t")) '-' ('e' * 64)
    $declaredFamily[1] = 'd' * 64
    $rejectedFamily = $false
    try { $null = Read-ReleaseExecution @($trainingRecord,($modelFields -join "`t"),($declaredFamily -join "`t")) '-' ('e' * 64) }
    catch { $rejectedFamily = $_.Exception.Message -ceq 'Семейная очередь закреплена за другой границей плана.' }
    if (!$rejectedFamily -or $familyExecution.familySchedule.budget -ne 48 -or $withPlan.familySchedule) {
        throw 'Семейная очередь потеряла версионную привязку.'
    }
    'ACADEMY_072_FAMILY_EXECUTION_RECORD_CHECK_OK exactSchedule=true differentIndexRejected=true compatibleLegacy=true'
    Confirm-ReleaseLaunch @{selection=('f' * 64)} $parsed
    Confirm-ReleaseStop ('a' * 64) ('a' * 64)
    $badSelection = $false
    try { Confirm-ReleaseLaunch @{selection=('d' * 64)} $parsed }
    catch { $badSelection = $_.Exception.Message -ceq 'Супервизор получил другой выбор версии.' }
    $badStop = $false
    try { Confirm-ReleaseStop ('a' * 64) ('b' * 64) }
    catch { $badStop = $_.Exception.Message -ceq 'Флаг остановки изменился после допуска версии.' }
    if (!$badSelection -or !$badStop) { throw 'A changed release choice or stop flag was accepted.' }
    Confirm-NoReleaseIntent $false
    $pendingRejected = $false
    try { Confirm-NoReleaseIntent $true }
    catch { $pendingRejected = $_.Exception.Message -ceq 'Передача Академии не завершена. Возобновите тот же ApplyRelease.' }
    if (!$pendingRejected) { throw 'Training accepted an unfinished release intent.' }
    'ACADEMY_072_RESUME_PINS_CHECK_OK changedSelectionRejected=true changedStopRejected=true pendingRejected=true'
    $trainer = 'a' * 64
    $benchmark = 'b' * 64
    $acceptedReport = "$trainer $benchmark`n" + ((0..6 | ForEach-Object {"| K$_ | PASS | fixture |"}) -join "`n")
    if (!(Accepted-Gates071 $acceptedReport $trainer $benchmark) -or
        (Accepted-Gates071 ($acceptedReport.Replace('K6 | PASS','K6 | NOT_MEASURED')) $trainer $benchmark) -or
        (Accepted-Gates071 ($acceptedReport + "`n| K6 | PASS | duplicate |") $trainer $benchmark) -or
        (Accepted-Gates071 $acceptedReport $trainer ('c' * 64))) { throw '071 acceptance admits an unverified or unrelated benchmark' }
    'ACADEMY_071_EXECUTOR_GATE_CHECK_OK exact=1 rejected=3'
    'ACADEMY_071_BOUNDARY_CHECK_OK verified=1 counterexamples=11'
    'ACADEMY_070_CHECK_OK handoff=1 rollovers=2 resume=1 stopped=1 stale=1'
    return
}

$task = 'PHANTOM-ACADEMY-AUTONOMOUS-FULL-CURRICULUM-070'
$oldTask = 'PHANTOM-ACADEMY-FIRST-FULL-SCOPE-COURSE-069'
$module = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '../..'))
$moduleName = Split-Path -Leaf $module
$scratch = "D:\Temp\Codex\PhantomWorld\$task"
$run = Join-Path $scratch 'run070'
$oldBase = "D:\Temp\Codex\PhantomWorld\$oldTask"
$oldRun = Join-Path $oldBase 'course069a'
$oldOperator = Join-Path $PSScriptRoot 'Invoke-CombatAcademy062.ps1'
$oldOperatorPin = '4da3f3997fddf1a8a36d05ad872a4e68c51c71d89440c5b17e0df8134e07681b'
$oldMonitor = Join-Path $oldBase 'monitor069'
$manifest069 = 'f75a1c96ad067f46f11d073d607067472c6c13562446ee46d9693ba191268a3b'
$engine069 = '98c60ef3b0e0e2bab8977e37872e054471e6a1dd6708a3b538d3c257e14771ce'
$trainer069 = '0df01abee61d7be3bdfb73ef6f982d40905f1d4b37bd9bb61704a84f973f6ebf'
$prepared069 = '9bdc4dde2b74cd974d66b3b238db0a3cba0a7eabac529a15100fd3ec236606d3'
$oldCore = Join-Path $oldRun 'build/dist/libs/GameServer.jar'
$oldTrainer = Join-Path $oldRun 'build/combat-trainer/PhantomCombatTrainer.jar'
$academy = Join-Path $module 'dist/learned/combat-academy'
$oldStore = Join-Path $academy 'courses/069-course069a'
$programName = '070-full-curriculum'
$program = Join-Path $academy "programs/$programName"
$html = Join-Path $academy 'ACADEMY-PROGRESS.html'
$programLock = Join-Path $program 'supervisor.lock'
$commandLock = Join-Path $program 'commands.lock'
$stopFile = Join-Path $program 'STOP.flag'
$runtimeFile = Join-Path $program 'supervisor.json'
$operationFile = Join-Path $program 'operation.json'
$handoffFile = Join-Path $program 'handoff.json'
$executorFile071 = Join-Path $program 'executor071.tsv'
$preparedPath = Join-Path $run 'academy-prepared.json'
$preparedOk = Join-Path $run 'prepare.ok'
$stock = Join-Path $run "$moduleName/dist/game"
$encoding = [Text.UTF8Encoding]::new($false)
$package = 'org.l2jmobius.gameserver.phantoms.combat'

function Plain([string]$Path, [switch]$MayCreate) {
    $full = [IO.Path]::GetFullPath($Path)
    $part = [IO.Path]::GetPathRoot($full)
    foreach ($name in $full.Substring($part.Length).Split([IO.Path]::DirectorySeparatorChar)) {
        if (!$name) { continue }
        $part = Join-Path $part $name
        $item = Get-Item -LiteralPath $part -Force -ErrorAction SilentlyContinue
        if (!$item) {
            if ($MayCreate -and ![IO.Directory]::Exists($part) -and ![IO.File]::Exists($part)) { continue }
            throw "Недоступен путь Академии $part."
        }
        if ($item.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw "Перенаправление пути Академии $part." }
    }
    $full
}

function Read-Text([string]$Path, [int]$Limit = 1048576) {
    $file = [IO.File]::Open((Plain $Path), 'Open', 'Read', ([IO.FileShare]::ReadWrite -bor [IO.FileShare]::Delete))
    try {
        if ($file.Length -gt $Limit) { throw "Превышен предел снимка $Path." }
        $reader = [IO.StreamReader]::new($file, [Text.UTF8Encoding]::new($false, $true))
        try { $reader.ReadToEnd() } finally { $reader.Dispose() }
    } finally { $file.Dispose() }
}

function Write-Atomic([string]$Path, [string]$Text) {
    $target = Plain $Path -MayCreate
    $temporary = "$target.$([Guid]::NewGuid().ToString('N')).new"
    $bytes = $encoding.GetBytes($Text)
    try {
        $file = [IO.File]::Open($temporary, 'CreateNew', 'Write', 'None')
        try { $file.Write($bytes); $file.Flush($true) } finally { $file.Dispose() }
        for ($attempt = 0; ; $attempt++) {
            try { [IO.File]::Move($temporary, $target, $true); break }
            catch [IO.IOException] {
                if ($attempt -ge 2 -or ($_.Exception.HResult -band 0xffff) -notin 32,33) { throw }
                Start-Sleep -Milliseconds 100
            }
        }
    } finally {
        if ([IO.File]::Exists($temporary)) { [IO.File]::Delete($temporary) }
    }
}

function Write-Json([string]$Path, $Value) { Write-Atomic $Path ($Value | ConvertTo-Json -Depth 6 -Compress) }
function Read-Json([string]$Path) { Read-Text $Path 65536 | ConvertFrom-Json -AsHashtable }
function Sha([string]$Path) { (Get-FileHash -LiteralPath (Plain $Path) -Algorithm SHA256).Hash.ToLowerInvariant() }

function Read-Tsv([string]$Path, [switch]$Optional) {
    $map = [Collections.Generic.Dictionary[string,string]]::new([StringComparer]::Ordinal)
    if ($Optional -and ![IO.File]::Exists($Path)) { return $map }
    foreach ($line in ((Read-Text $Path) -split '\r?\n')) {
        if (!$line) { continue }
        $pair = $line -split "`t",2
        if ($pair.Count -ne 2 -or !$map.TryAdd($pair[0], $pair[1])) { throw "Некорректный снимок $Path." }
    }
    $map
}

function Open-Lock([string]$Path) { [IO.File]::Open((Plain $Path -MayCreate), 'OpenOrCreate', 'ReadWrite', 'None') }
function Has-Lock([string]$Path) {
    if (![IO.File]::Exists($Path)) { return $false }
    try { $lock = [IO.File]::Open((Plain $Path), 'Open', 'ReadWrite', 'None'); $lock.Dispose(); $false }
    catch [IO.IOException] {
        if (($_.Exception.HResult -band 0xffff) -notin 32,33) { throw }
        $true
    }
}

function Process-Identity([Diagnostics.Process]$Process) {
    @{pid=$Process.Id; started=[DateTimeOffset]::new($Process.StartTime.ToUniversalTime()).ToUnixTimeMilliseconds(); name=$Process.ProcessName}
}

function Live-Process($Identity) {
    if (!$Identity -or $Identity.pid -notmatch '^[1-9][0-9]{0,8}$' -or $Identity.started -notmatch '^[1-9][0-9]{0,16}$') { return }
    $process = Get-Process -Id $Identity.pid -ErrorAction SilentlyContinue
    if ($process -and !$process.HasExited -and $process.ProcessName -ceq $Identity.name -and
        (Process-Identity $process).started -eq $Identity.started) { $process }
}

function Native-Lease([string]$Control) {
    $path = Join-Path $Control 'lease.tsv'
    if (![IO.File]::Exists($path)) { return }
    $raw = (Read-Text $path 256).TrimEnd()
    $values = $raw -split '	'
    if ($values.Count -ne 3 -or $values[0] -cnotmatch '^[a-f0-9-]{36}$' -or
        $values[1] -cnotmatch '^[1-9][0-9]{0,8}$' -or $values[2] -cnotmatch '^[1-9][0-9]{0,16}$') {
        throw "Некорректный lease $path."
    }
    @{pid=[int]$values[1]; started=[long]$values[2]; name='java'; token=$values[0]; raw=$raw}
}

function Confirm-Owner([string]$Path, [string]$Id, [string]$Name, $Binding) {
    $owner = Read-Json (Join-Path (Plain $Path) '.codex-owned.json')
    if ($owner.project -cne 'PhantomWorld' -or $owner.task -cne $Id -or $owner.run -cne $Name -or
        $owner.absolute_root -cne [IO.Path]::GetFullPath($Path)) { throw "Чужой каталог $Path." }
    foreach ($key in $Binding.Keys) {
        if ($owner[$key] -cne $Binding[$key]) { throw "Не совпадает привязка $key каталога $Path." }
    }
}

function Ensure-Owner([string]$Path, [string]$Name, $Binding) {
    $path = Plain $Path -MayCreate
    if (![IO.Directory]::Exists($path)) {
        [void][IO.Directory]::CreateDirectory($path)
        $record = @{project='PhantomWorld'; task=$task; run=$Name; absolute_root=$path; created_at=[DateTimeOffset]::UtcNow.ToString('o')}
        foreach ($key in $Binding.Keys) { $record[$key] = $Binding[$key] }
        Write-Json (Join-Path $path '.codex-owned.json') $record
    }
    Confirm-Owner $path $task $Name $Binding
}

function Confirm-OldPins {
    Confirm-Owner $oldRun $oldTask 'course069a' @{module_root=$module; revision='a5463284d4f752bc2253edeaf93145ae16e664f3'}
    Confirm-Owner $oldMonitor $oldTask 'monitor069' @{}
    Confirm-Owner $oldStore $oldTask '069-course069a' @{worker_root=$oldRun; prepared_sha256=$prepared069}
    foreach ($pair in @(@($oldOperator,$oldOperatorPin), @($oldCore,$engine069), @($oldTrainer,$trainer069),
        @((Join-Path $oldRun 'academy-prepared.json'),$prepared069), @((Join-Path $oldStore 'manifest.tsv'),$manifest069))) {
        if ((Sha $pair[0]) -cne $pair[1]) { throw "Нарушен исходный pin 069 $($pair[0])." }
    }
}

function Copy-Pinned([string]$InputFile, [string]$OutputFile, [string]$Hash) {
    $inputPath = Plain $InputFile
    $outputPath = Plain $OutputFile -MayCreate
    if ((Sha $inputPath) -cne $Hash) { throw "Изменился вход $inputPath." }
    if (![IO.File]::Exists($outputPath)) { [IO.File]::Copy($inputPath, $outputPath) }
    if ((Sha $outputPath) -cne $Hash) { throw "Изменилась подготовленная копия $outputPath." }
}

function Get-Java {
    (Get-Command java.exe -CommandType Application).Source
}

function Prepare-Run {
    Confirm-OldPins
    if ([IO.DriveInfo]::new('D').AvailableFreeSpace -lt 32GB) { throw 'Для подготовки 070 требуется 32 ГиБ свободного места на D:.' }
    Ensure-Owner $run 'run070' @{module_root=$module}
    Ensure-Owner $program $programName @{worker_root=$run}
    $javaDir = Join-Path $PSScriptRoot 'combat-training/org/l2jmobius/gameserver/phantoms/combat'
    $copies = [ordered]@{}
    foreach ($name in 'AcademyCampaign','AcademyCourseStorage','AcademyRepository','AcademyProgram070','AcademyProgram070Checks',
        'AcademyBaseline070','AcademyBaseline070Checks') {
        $copies["src/$name.java"] = Join-Path $javaDir "$name.java"
    }
    $copies['Academy070Build.xml'] = Join-Path $PSScriptRoot 'Academy070Build.xml'
    if ([IO.File]::Exists($preparedPath)) {
        $previous = Read-Json $preparedPath
        $changed = @($copies.Keys | Where-Object { $previous.sources[(Split-Path -Leaf $_)] -cne (Sha $copies[$_]) })
        if ($changed.Count -eq 0 -and [IO.File]::Exists($preparedOk)) { $null = Confirm-Prepared; return }
        if ([IO.File]::Exists((Join-Path $program 'launch.json')) -or [IO.File]::Exists((Join-Path $program 'index.tsv'))) {
            throw 'Нельзя заменить подготовку действующей программы.'
        }
        foreach ($rel in $changed) {
            $copy = Plain (Join-Path $run $rel)
            if ((Sha $copy) -cne $previous.sources[(Split-Path -Leaf $rel)]) { throw "Изменилась предыдущая подготовка $copy." }
            [IO.File]::Delete($copy)
        }
        foreach ($file in $preparedOk,$preparedPath,(Join-Path $program 'compatibility.tsv')) {
            if ([IO.File]::Exists($file)) { [IO.File]::Delete((Plain $file)) }
        }
    }
    Set-ResourceLimits
    $java = Get-Java
    $ant = Split-Path -Parent (Split-Path -Parent (Get-Command ant.bat -CommandType Application).Source)
    $old = Read-Json (Join-Path $oldRun 'academy-prepared.json')
    foreach ($dir in 'src','academy-deps','geo','child-temp',"$moduleName/dist/game") {
        [void][IO.Directory]::CreateDirectory((Plain (Join-Path $run $dir) -MayCreate))
    }
    Copy-Pinned $oldCore (Join-Path $run 'GameServer.jar') $engine069
    foreach ($name in $old.dependencies.Keys) {
        if ($name -cnotmatch '^(HikariCP|slf4j-api|slf4j-simple)-[0-9.]+\.jar$') { throw 'Неизвестная зависимость Академии.' }
        Copy-Pinned (Join-Path $oldRun "academy-deps/$name") (Join-Path $run "academy-deps/$name") $old.dependencies[$name]
    }
    foreach ($tile in $old.tiles.Keys) {
        if ($tile -cnotmatch '^[0-9]{2}_[0-9]{2}\.l2j$') { throw 'Неизвестная плитка GeoData Академии.' }
        Copy-Pinned (Join-Path $oldRun "geo/$tile") (Join-Path $run "geo/$tile") $old.tiles[$tile]
    }
    $inputStock = Plain (Join-Path $oldRun "$moduleName/dist/game")
    foreach ($base in 'config','data') {
        $source = Plain (Join-Path $inputStock $base)
        if (Get-ChildItem -LiteralPath $source -Force -Recurse -Attributes ReparsePoint | Select-Object -First 1) {
            throw "Перенаправление в исходном stock $source."
        }
        $destination = Plain (Join-Path $stock $base) -MayCreate
        if ([IO.Directory]::Exists($destination) -and
            (Get-ChildItem -LiteralPath $destination -Force -Recurse -Attributes ReparsePoint | Select-Object -First 1)) {
            throw "Перенаправление в stock 070 $destination."
        }
        & robocopy.exe $source $destination /E /XJ /R:0 /W:0 /NFL /NDL /NJH /NJS /NP
        if ($LASTEXITCODE -ge 8) { throw "Копирование stock завершилось с кодом $LASTEXITCODE." }
    }
    $sourcePins = [ordered]@{}
    foreach ($rel in $copies.Keys) {
        $file = $copies[$rel]
        $name = Split-Path -Leaf $rel
        $sourcePins[$name] = Sha $file
        Copy-Pinned $file (Join-Path $run $rel) $sourcePins[$name]
    }
    $antArguments = @("-Djava.io.tmpdir=$run\child-temp",'-XX:-UsePerfData',"-Dant.home=$ant",'-cp',
        (Plain (Join-Path $ant 'lib/ant-launcher.jar')), 'org.apache.tools.ant.launch.Launcher',
        '-f', (Join-Path $run 'Academy070Build.xml'), "-Dacademy.run=$run", "-Dacademy.oldTrainer=$oldTrainer", 'compile')
    & $java @antArguments
    if ($LASTEXITCODE -ne 0) { throw "Изолированная сборка Ant завершилась с кодом $LASTEXITCODE." }
    $record = [ordered]@{
        schema=1; task=$task; core=$engine069; trainer=(Sha (Join-Path $run 'PhantomCombatTrainer.jar')); source069=$manifest069
        tiles=$old.tiles; dependencies=$old.dependencies; sources=$sourcePins
    }
    Write-Json $preparedPath $record
    $prepared = Confirm-Prepared -Building
    $jvm = Java-Arguments $prepared
    Push-Location -LiteralPath (Plain $stock)
    try {
        & $java @jvm "$package.AcademyProgram070" 'catalogue' $run
        if ($LASTEXITCODE -ne 0) { throw "Проверка каталога и границ trainer завершилась с кодом $LASTEXITCODE." }
    } finally { Pop-Location }
    foreach ($check in 'AcademyProgram070Checks','AcademyAdaptiveChecks') {
        & $java @jvm "$package.$check"
        if ($LASTEXITCODE -ne 0) { throw "Проверка $check завершилась с кодом $LASTEXITCODE." }
    }
    & $java @jvm "$package.AcademyBaseline070Checks" (Join-Path $run 'child-temp')
    if ($LASTEXITCODE -ne 0) { throw "Проверка накопительной базы завершилась с кодом $LASTEXITCODE." }
    Write-Atomic $preparedOk ((Sha $preparedPath) + "`n")
    "ACADEMY_070_PREPARED $preparedPath"
}

function Confirm-Prepared([switch]$Building) {
    Confirm-Owner $run $task 'run070' @{module_root=$module}
    Confirm-Owner $program $task $programName @{worker_root=$run}
    if (!$Building -and (Read-Text $preparedOk 128).Trim() -cne (Sha $preparedPath)) { throw 'Подготовка не прошла проверку 070.' }
    $record = Read-Json $preparedPath
    if ($record.schema -ne 1 -or $record.task -cne $task -or $record.source069 -cne $manifest069 -or $record.core -cne $engine069 -or
        $record.trainer -cnotmatch '^[a-f0-9]{64}$' -or $record.dependencies.Count -ne 3 -or $record.tiles.Count -ne 14 -or
        (Sha (Join-Path $run 'GameServer.jar')) -cne $record.core -or (Sha (Trainer-Path $record)) -cne $record.trainer) {
        throw 'Подготовленные pins 070 не совпадают.'
    }
    foreach ($name in $record.dependencies.Keys) {
        if ($name -cnotmatch '^(HikariCP|slf4j-api|slf4j-simple)-[0-9.]+\.jar$' -or
            (Sha (Join-Path $run "academy-deps/$name")) -cne $record.dependencies[$name]) { throw "Нарушен pin зависимости $name." }
    }
    foreach ($tile in $record.tiles.Keys) {
        if ($tile -cnotmatch '^[0-9]{2}_[0-9]{2}\.l2j$' -or (Sha (Join-Path $run "geo/$tile")) -cne $record.tiles[$tile]) {
            throw "Нарушен pin GeoData $tile."
        }
    }
    $record
}

function Trainer-Path($Prepared) {
    if (!$Prepared.trainer_file) { return (Plain (Join-Path $run 'PhantomCombatTrainer.jar')) }
    $expected = "versions/$($Prepared.trainer)/PhantomCombatTrainer.jar"
    if ($Prepared.trainer -cnotmatch '^[a-f0-9]{64}$' -or $Prepared.trainer_file -cne $expected) { throw 'Некорректный путь версии trainer.' }
    Plain (Join-Path $run $expected)
}

function Prepared-ForSegment([string]$Segment, $Prepared) {
    if ($Segment -cnotmatch '^seg(?:[0-9]{6}|[1-9][0-9]{6,17})$' -or $Segment -ceq 'seg000000') {
        throw 'Имя закреплённого сегмента недействительно.'
    }
    $course = Join-Path $academy "courses/070-$Segment"
    $control = Join-Path $run "academy-campaign-$Segment"
    $preparation = Sha $preparedPath
    Confirm-Owner $course $task "070-$Segment" @{worker_root=$run; prepared_sha256=$preparation}
    $manifest = Read-Text (Join-Path $course 'manifest.tsv') 65536
    $localManifest = Join-Path $control 'manifest.tsv'
    if ([IO.File]::Exists($localManifest) -and (Read-Text $localManifest 65536) -cne $manifest) { throw 'Копии манифеста сегмента расходятся.' }
    $pin = Segment-TrainerPin $manifest @{stock=(Plain $stock);geo=(Plain (Join-Path $run 'geo'));engine=$Prepared.core;
        datapack='66294ef8d080699275f711690fc240abede06affbb04a8f97868342372d1f9d5';course=(Plain $course);preparation=$preparation}
    $selected = if ($Prepared.trainer -ceq $pin) { $Prepared } else {
        @{trainer=$pin; trainer_file="versions/$pin/PhantomCombatTrainer.jar"; dependencies=$Prepared.dependencies}
    }
    if ((Sha (Trainer-Path $selected)) -cne $pin) { throw 'Файл trainer не совпадает с закреплённой версией сегмента.' }
    $selected
}

function Java-Arguments($Prepared) {
    $paths = @((Join-Path $run 'GameServer.jar'), (Trainer-Path $Prepared))
    foreach ($name in $Prepared.dependencies.Keys) { $paths += Join-Path $run "academy-deps/$name" }
    if ($Prepared.persistent071) { '-Dphantom.academy.persistent071=true' }
    if ($Prepared.releaseAuthority) {
        "-Dphantom.academy.releaseAuthority=$($Prepared.releaseAuthority)"
        "-Dphantom.academy.releaseSelection=$($Prepared.releaseSelection)"
    }
    @('-Xmx4096m','-XX:-UsePerfData',"-Djava.io.tmpdir=$run\child-temp",'-Dphantom.academy.standalone=true',
        "-Dphantom.academy.root=$run","-Dphantom.academy.geo=$run\geo",'-cp',($paths -join [IO.Path]::PathSeparator))
}

function Select-BaselineTrainer($Previous, [string]$Candidate) {
    if (!$Candidate -or ![IO.File]::Exists($stopFile)) { throw 'Для смены trainer остановите ожидающий супервизор 070.' }
    foreach ($record in 'index.tsv','active.json','operation.json','handoff.json') {
        if ([IO.File]::Exists((Join-Path $program $record))) { throw "Для действующей программы нужна отдельная миграция на границе. Найден $record." }
    }
    if (Get-ChildItem -Directory -LiteralPath (Plain (Join-Path $academy 'courses')) -Filter '070-seg*' | Select-Object -First 1) {
        throw 'Существует сегмент 070. Подготовленный trainer доступен для отдельного перехода.'
    }
    if ($Previous.trainer -ceq $Candidate) { "ACADEMY_070_TRAINER_SELECTED $Candidate"; return }
    $repair = Join-Path $scratch 'baseline-fix'
    Confirm-Owner $repair $task 'baseline-fix' @{}
    Confirm-OldPins
    $oldPin = Sha $preparedPath
    $oldText = Read-Text $preparedPath 65536
    $original = Join-Path $run "versions/$($Previous.trainer)"
    $selected = Join-Path $run "versions/$Candidate"
    foreach ($dir in $original,$selected) { [void][IO.Directory]::CreateDirectory((Plain $dir -MayCreate)) }
    Copy-Pinned $preparedPath (Join-Path $original "academy-prepared-$oldPin.json") $oldPin
    $jar = Join-Path $selected 'PhantomCombatTrainer.jar'
    Copy-Pinned (Join-Path $repair 'PhantomCombatTrainer.jar') $jar $Candidate
    $next = Read-Json $preparedPath
    $next.trainer = $Candidate
    $next.trainer_file = "versions/$Candidate/PhantomCombatTrainer.jar"
    $sources = [ordered]@{}
    $javaDir = Join-Path $PSScriptRoot 'combat-training/org/l2jmobius/gameserver/phantoms/combat'
    foreach ($name in 'AcademyCampaign','AcademyCourseStorage','AcademyRepository','AcademyProgram070','AcademyProgram070Checks',
        'AcademyBaseline070','AcademyBaseline070Checks') {
        $sources["$name.java"] = Sha (Join-Path $repair "src/$name.java")
        if ($sources["$name.java"] -cne (Sha (Join-Path $javaDir "$name.java"))) { throw "Исходник $name изменился после сборки." }
    }
    $sources['Academy070Build.xml'] = Sha (Join-Path $repair 'Academy070Build.xml')
    if ($sources['Academy070Build.xml'] -cne (Sha (Join-Path $PSScriptRoot 'Academy070Build.xml'))) { throw 'Ant-файл изменился после сборки.' }
    $next.sources = $sources
    Set-ResourceLimits
    $jvm = Java-Arguments $next
    & (Get-Java) @jvm "$package.AcademyBaseline070Checks" (Plain (Join-Path $repair 'tmp'))
    if ($LASTEXITCODE -ne 0) { throw 'Кандидат не прошёл проверку накопительной базы.' }
    try {
        Write-Json $preparedPath $next
        $null = Confirm-Prepared -Building
        & (Get-Java) @jvm "$package.AcademyProgram070" 'source' $run
        if ($LASTEXITCODE -ne 0) { throw 'Кандидат не прошёл сверку классов с исходным trainer 069.' }
        Write-Atomic $preparedOk ((Sha $preparedPath) + "`n")
    } catch {
        Write-Atomic $preparedPath $oldText
        Write-Atomic $preparedOk ($oldPin + "`n")
        throw
    }
    "ACADEMY_070_TRAINER_SELECTED $Candidate"
}

function Set-ResourceLimits {
    $self = [Diagnostics.Process]::GetCurrentProcess()
    if (($self.ProcessorAffinity.ToInt64() -band $mask) -ne $mask) { throw 'Маска восьми CPU 069 недоступна.' }
    $self.ProcessorAffinity = [IntPtr]$mask
    $self.PriorityClass = [Diagnostics.ProcessPriorityClass]::BelowNormal
}

function Read-Cpu {
    try {
        $raw = Get-Counter '\Processor Information(_Total)\% Processor Utility' -MaxSamples 1 -ErrorAction Stop
        $value = [double]$raw.CounterSamples[0].CookedValue
        if ([double]::IsFinite($value) -and $value -ge 0) { return [Math]::Min($value, 100) }
    } catch { }
    try {
        $measure = Get-CimInstance Win32_Processor -Property LoadPercentage -ErrorAction Stop | Measure-Object LoadPercentage -Average
        if ($measure.Count -gt 0 -and $null -ne $measure.Average) { return [double]$measure.Average }
    } catch { }
    $null
}

function Set-CourseWorkerJit([hashtable]$Options, [string]$Operation, [bool]$Versioned, [bool]$Configured) {
    if (!$Versioned -or $Configured -or $Operation -cnotin 'start070','resume070') { return }
    # The launcher prepends JDK_JAVA_OPTIONS. Keep full tiering on the coordinator only.
    # Each short-lived worker inherits C1 without changing the supervisor or the machine.
    $Options.Environment = @{JDK_JAVA_OPTIONS='-XX:TieredStopAtLevel=1'}
    $Options.ArgumentList = '-XX:TieredStopAtLevel=4 ' + $Options.ArgumentList
}

function Start-Child([string]$Exe, [string[]]$Arguments, [string]$WorkingDirectory, [string]$Operation, [string]$Segment, $Family = $null) {
    if ($Arguments -match '["\r\n]') { throw 'Недопустимый аргумент процесса Академии.' }
    $token = [Guid]::NewGuid().ToString('N')
    $out = Join-Path $run "$Operation-$token.out"
    $err = Join-Path $run "$Operation-$token.err"
    $record = @{operation=$Operation; segment=$Segment; out=$out; error=$err; token=$token; pending=$true}
    if ($script:releaseSelection) { $record.releaseSelection = $script:releaseSelection }
    if ($Family) { $record.family = $Family }
    Write-Json $operationFile $record
    $commandLine = ($Arguments | ForEach-Object { '"' + $_ + '"' }) -join ' '
    $options = @{FilePath=$Exe; ArgumentList=$commandLine; WorkingDirectory=(Plain $WorkingDirectory); WindowStyle='Hidden';
        RedirectStandardOutput=$out; RedirectStandardError=$err; PassThru=$true}
    Set-CourseWorkerJit $options $Operation ([bool]$script:releaseSelection) ([bool]($env:JDK_JAVA_OPTIONS -or $env:JAVA_TOOL_OPTIONS -or $env:_JAVA_OPTIONS))
    $process = Start-Process @options
    $record.identity = Process-Identity $process
    $record.pending = $false
    Write-Json $operationFile $record
    $expectedMask = $mask
    if ($Operation -ceq 'family072' -and $Family.workers -gt 8 -and !$process.HasExited) {
        $expectedMask = 65535L
        $process.ProcessorAffinity = [IntPtr]$expectedMask
        $process.Refresh()
    }
    if (!$process.HasExited -and ($process.ProcessorAffinity.ToInt64() -ne $expectedMask -or
        $process.PriorityClass -ne [Diagnostics.ProcessPriorityClass]::BelowNormal)) {
        throw "Дочерний процесс $($process.Id) имеет неожиданные пределы ресурсов."
    }
    @{process=$process; record=$record}
}

function Native-Args([string]$Operation, [string]$Segment, $Prepared) {
    $course = Join-Path $academy "courses/070-$Segment"
    $property = if ($Operation -ceq 'start') { 'durable' } else { 'recovery' }
    if ($Prepared.trainingRelease -and $Operation -cin 'verify','evaluate') {
        $Prepared = Prepared-ReleaseEvaluator $Prepared $Segment $Prepared.trainingRelease
    }
    if ($Prepared.evaluatorMode -and $Operation -cnotin 'verify','evaluate') { throw 'Evaluator допущен только к Verify/Evaluate.' }
    $selected = if ($Operation -ceq 'start' -or $Prepared.evaluatorMode) { $Prepared } else { Prepared-ForSegment $Segment $Prepared }
    if ($Prepared.trainingRelease -and $selected.trainer -cne $Prepared.trainer) { throw 'Открытый сегмент принадлежит другому trainer.' }
    $arguments = @("-Dphantom.academy.campaign=$Segment","-Dphantom.academy.$property=$course") +
        (Java-Arguments $selected) + @("$package.AcademyCampaign",$Operation,$run)
    if ($Operation -ceq 'start') {
        $workers = if ($Prepared.courseWorkers) { [string]$Prepared.courseWorkers } else { '4' }
        $arguments += @($stock,'4096',$workers,'600','86400','8192','1536','64','70070','coliseum,giran','ordinary,budget','coverage','auto')
    }
    $arguments
}

function Read-Document([string]$Path) {
    if ([IO.File]::Exists($Path)) { Read-Json $Path }
}

function Read-Sealed071([string]$Path, [int]$Limit) {
    $text = Read-Text $Path $Limit
    $footer = [regex]::Match($text, '\nsha256\t([0-9a-f]{64})\n\z')
    if (!$footer.Success) { throw "Отсутствует контрольная сумма в $Path." }
    $body = $text.Substring(0, $footer.Index + 1)
    $digest = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($encoding.GetBytes($body))).ToLowerInvariant()
    if ($digest -cne $footer.Groups[1].Value) { throw "Нарушена контрольная сумма $Path." }
    @{ header=($body.Split("`n", 2)[0] -split "`t"); body=$body; bodyPin=$digest; pin=[Convert]::ToHexString(
            [Security.Cryptography.SHA256]::HashData($encoding.GetBytes($text))).ToLowerInvariant() }
}

function Inspect-Preparation071([string]$Path, [string]$Trainer) {
    $successorTask = 'PHANTOM-ACADEMY-EFFICIENT-GENERALIZED-LEARNING-071'
    $eligibleParent = Join-Path (Split-Path -Parent $scratch) $successorTask
    $stage = Plain $Path
    $name = Split-Path -Leaf $stage
    if ((Split-Path -Parent $stage) -cne $eligibleParent -or $name -cnotmatch '^[a-zA-Z0-9][a-zA-Z0-9_-]{0,31}$' -or !$Trainer) {
        throw 'Для проверки подготовки 071 нужен собственный stage и точный SHA trainer.'
    }
    Confirm-Owner $stage $successorTask $name @{}
    $record = Read-Sealed071 (Join-Path $stage 'prepared071.tsv') 2048
    $fields = $record.header
    $previous = Read-Json $preparedPath
    $preparedSha = Sha $preparedPath
    if ($fields.Count -ne 7 -or $fields[0] -cne 'ACADEMY_071_PREPARATION/1' -or
        $fields[1] -cnotmatch '^[a-f0-9]{64}$' -or $fields[1] -cne $previous.trainer -or
        $fields[2] -cne $preparedSha -or (Read-Text $preparedOk 128).Trim() -cne $preparedSha -or
        $fields[3] -cne $Trainer -or (Sha (Join-Path $stage 'PhantomCombatTrainer.jar')) -cne $Trainer -or
        $fields[4] -cne $engine069 -or $fields[4] -cne $previous.core -or
        $fields[5] -cne '66294ef8d080699275f711690fc240abede06affbb04a8f97868342372d1f9d5' -or
        $fields[6] -cnotmatch '^[a-f0-9]{64}$') { throw 'Нарушена привязка отдельной подготовки 071.' }
    @{stage=$stage; receipt=$record.pin; trainer=$Trainer; predecessor=$fields[1]}
}

function Inspect-Boundary071 {
    $activePath = Join-Path $program 'active.json'
    $launch = Read-Document $launchPath
    $view = Read-Document $runtimeFile
    $active = Read-Document $activePath
    $stop = [IO.File]::Exists($stopFile)
    $age = if ($view.heartbeat) { Heartbeat-Age $view.heartbeat ([DateTimeOffset]::UtcNow) } else { [double]::PositiveInfinity }
    $owner = $launch -and $view -and (Live-Process $launch.identity) -and (Has-Lock $programLock) -and
        $launch.token -cmatch '^[a-f0-9]{32}$' -and $launch.identity.pid -eq $view.identity.pid -and
        $launch.identity.started -eq $view.identity.started -and $view.state -cin 'RUNNING','VERIFY070','EVALUATE070' -and
        $age -ge 0 -and $age -le 90
    $observation = @{stop=$stop; owner=$owner; segment=$active.segment; number=[string]$active.number}
    if ($stop -or !$owner -or $active.segment -cnotmatch '^seg(?:[0-9]{6}|[1-9][0-9]{6,17})$' -or
        $observation.number -cnotmatch '^[1-9][0-9]{0,17}$' -or (Segment-Name ([long]$active.number)) -cne $active.segment) {
        return @{decision=(Boundary071 $observation); segment=$active.segment}
    }
    $course = Join-Path $academy "courses/070-$($active.segment)"
    $control = Join-Path $run "academy-campaign-$($active.segment)"
    $status = Read-Tsv (Join-Path $course 'status.tsv') -Optional
    $observation.state = $status['state']
    $observation.completed = $status['completed']
    if ($observation.state -cnotin $normal) {
        return @{decision=(Boundary071 $observation); segment=$active.segment; state=$observation.state; completed=$observation.completed; inFlight=$status['inFlight']}
    }
    $observation.inFlight = $status['inFlight']
    $observation.writer = (Has-Lock (Join-Path $control 'writer.lock')) -or (Live-Process (Native-Lease $control))
    $operation = Read-Document $operationFile
    if (!$operation -or $operation.operation -cne 'evaluate070' -or $operation.segment -cne $active.segment -or
        $operation.finished -cne $true -or $operation.pending -cne $false -or $operation.exit -cne 0 -or
        (Live-Process $operation.identity) -or $operation.token -cnotmatch '^[a-f0-9]{32}$') {
        return @{decision=(Boundary071 $observation); segment=$active.segment; state=$observation.state}
    }
    $terminalPath = Join-Path $course 'terminal.tsv'
    $indexPath = Join-Path $program 'index.tsv'
    $terminal = Read-Sealed071 $terminalPath 1024
    $index = Read-Sealed071 $indexPath 1048576
    $display = Read-Tsv (Join-Path $program 'progress.tsv')
    $manifest = Sha (Join-Path $course 'manifest.tsv')
    $log = Join-Path $run "evaluate070-$($operation.token).out"
    if ($operation.out -cne $log -or $terminal.header.Count -ne 6 -or $index.header.Count -ne 5 -or
        $terminal.header[0] -cne 'combat-trainer/course-ledger/049/1' -or $terminal.header[1] -cne $manifest -or
        $terminal.header[4] -cne '-' -or $terminal.header[5] -cne $observation.state -or
        $index.header[0] -cnotin 'ACADEMY_070_INDEX/1','ACADEMY_070_INDEX/2') { throw 'Нарушена привязка передачи 071.' }
    $observation.verified = $active.verified
    $observation.terminal = $terminal.pin
    $observation.checkpoint = $status['checkpoint']
    $observation.jobs = $terminal.header[2]
    $observation.published = $display['verifiedProof']
    $observation.acceptedNumber = $display['lastSegment']
    $observation.disposition = $display['disposition']
    $observation.indexNumber = $index.header[1]
    $observation.committed = $index.header[2]
    $observation.baseline = $index.header[3]
    $observation.evaluated = Read-Text $log 1048576
    $observation.accepted = $true
    $again = Read-Document $activePath
    if ([IO.File]::Exists($stopFile)) { $observation.stop = $true }
    if ((Read-Document $launchPath).token -cne $launch.token -or (Read-Document $operationFile).token -cne $operation.token -or
        $again.segment -cne $active.segment -or $again.verified -cne $active.verified -or (Sha $indexPath) -cne $index.pin) {
        return @{decision='SNAPSHOT_CHANGED'; segment=$active.segment}
    }
    $decision = Boundary071 $observation
    $result = @{decision=$decision; segment=$active.segment; state=$observation.state; completed=$observation.completed; inFlight=$observation.inFlight}
    if ($decision -ceq 'BOUNDARY_VERIFIED') {
        $generation = Join-Path $program "baselines/$($observation.baseline)"
        if ((Sha $generation) + '.academy' -cne $observation.baseline) { throw 'Не совпадает закреплённая накопительная база.' }
        $result.proof = @{terminal=$terminal.pin; index=$index.pin; manifest=$manifest; baseline=$observation.baseline;
            evaluation=(Sha $log); launch=$launch.token; supervisor=$launch.identity; evaluator=$operation.token}
    }
    $result
}

function Confirm-BenchmarkQuiet071([switch]$LeasesHeld, [switch]$ReleaseRecovery, [switch]$CompletedRelease) {
    $launch = Read-Document $launchPath
    $status = Read-Document $runtimeFile
    $operation = Read-Document $operationFile
    $retired = $ReleaseRecovery -and $status.state -ceq 'BLOCKED_ERROR'
    $completed = $CompletedRelease -and $status.state -cin 'INITIAL_RESERVATIONS_EXHAUSTED','GROUP_PASS_EXHAUSTED'
    if (!$launch -or !$status -or (!$retired -and !$completed -and $status.state -cne 'STOPPED') -or
        $launch.identity.pid -ne $status.identity.pid -or $launch.identity.started -ne $status.identity.started -or
        ![IO.File]::Exists($stopFile) -or (Live-Process $launch.identity) -or (!$LeasesHeld -and (Has-Lock $programLock)) -or
        ($operation -and (!$operation.finished -or $operation.pending -or (Live-Process $operation.identity)))) {
        throw 'Benchmark 071 ожидает штатно остановленную 070 со свободным lease.'
    }
    $active = Read-Document (Join-Path $program 'active.json')
    if ($completed) {
        $snapshot = Read-Tsv (Join-Path $program 'progress.tsv')
        $boundary = if ($status.state -cne 'GROUP_PASS_EXHAUSTED') { 19 }
            elseif ($snapshot['lastSegment'] -ceq '46') { 46 }
            elseif ($snapshot['lastSegment'] -ceq '44') { 44 }
            elseif ($snapshot['lastSegment'] -ceq '42') { 42 }
            elseif ($snapshot['lastSegment'] -ceq '36') { 36 }
            elseif ($snapshot['lastSegment'] -ceq '34') { 34 } else { 31 }
        if (!$active -or $active.segment -cne (Segment-Name $boundary) -or !$operation -or $operation.segment -cne $active.segment -or
            $operation.operation -cne 'evaluate070' -or $operation.exit -ne 0 -or $snapshot['lastSegment'] -cne [string]$boundary -or
            ($boundary -eq 31 -and (Sha (Join-Path $program 'index.tsv')) -cne '8127670ec7c59b623fdc73a55e1268b63433710f4f7a2dffa8e3293a4f25acc5') -or
            ($boundary -eq 34 -and (Sha (Join-Path $program 'index.tsv')) -cne '318216597b7b18e75fce28823c4715aef0f68343c80ca4c423e0f9a425b5b96e') -or
            ($boundary -eq 36 -and (Sha (Join-Path $program 'index.tsv')) -cne 'd09ebfb1e26425a47a0aac0bc19af2d6ce09553728e81c82407d87d925b685f3') -or
            ($boundary -eq 42 -and (Sha (Join-Path $program 'index.tsv')) -cne '5a3e21c2f56f01cc51b02696ec600cb63c4a0f0b7b1d1066be3b5597708fd7c9') -or
            ($boundary -eq 44 -and (Sha (Join-Path $program 'index.tsv')) -cne '047b115812a8ab1eed12d32ccc7189ca8cf1a49ed036510940a1b058c58f38fe') -or
            ($boundary -eq 46 -and (Sha (Join-Path $program 'index.tsv')) -cne '03e77542763468f124ee3d5142dae20c67b75c151c9481cc92022ac6075722ff') -or
            $snapshot['verifiedProof'] -cne $active.verified -or
            !(($snapshot['disposition'] -ceq $status.state -and $snapshot['nextShard'] -ceq '-1') -or
              ($snapshot['disposition'] -ceq 'READY_SEGMENT' -and $snapshot['groupTotal'] -and $snapshot['groupDone'] -ceq '0'))) {
            throw 'Не подтверждена завершённая граница прохода 072.'
        }
    }
    if ($retired -and (!$active -or $active.segment -cne $status.segment -or !$operation -or
        $operation.segment -cne $active.segment -or $operation.exit -ne 0)) { throw 'Не подтверждено завершение прежнего процесса Академии.' }
    if ($active) {
        if ($active.segment -cnotmatch '^seg(?:[0-9]{6}|[1-9][0-9]{6,17})$') { throw 'Не подтверждён текущий сегмент 070.' }
        $control = Join-Path $run "academy-campaign-$($active.segment)"
        $course = Join-Path $academy "courses/070-$($active.segment)"
        $checkpoint = Read-Tsv (Join-Path $course 'status.tsv')
        if ($completed -and ($checkpoint['state'] -cne 'COURSE_CONVERGED' -or $checkpoint['checkpoint'] -cne $active.verified -or
            $active.verified -cne (Sha (Join-Path $course 'terminal.tsv')))) { throw "Не подтверждён журнал сегмента $boundary." }
        if ($retired -and ($checkpoint['state'] -cne 'COURSE_NATIVE_QUARANTINE_LIMIT' -or
            $checkpoint['checkpoint'] -cne (Sha (Join-Path $course 'terminal.tsv')))) {
            throw 'Для восстановления требуется закреплённый завершённый журнал карантина.'
        }
        if ((Live-Process (Native-Lease $control)) -or (!$LeasesHeld -and (Has-Lock (Join-Path $control 'writer.lock'))) -or $checkpoint['inFlight'] -cne '0') {
            throw 'Остались активные задания 070.'
        }
    }
}

function Read-PausedBoundary071([switch]$LeasesHeld) {
    Confirm-BenchmarkQuiet071 -LeasesHeld:$LeasesHeld
    if (!$ExpectedStopSha -or (Sha $stopFile) -cne $ExpectedStopSha) { throw 'Изменился подтверждённый STOP Академии.' }
    $snapshot = Read-Json $runtimeFile
    $active = Read-Json (Join-Path $program 'active.json')
    if ($active.segment -cnotmatch '^seg(?:[0-9]{6}|[1-9][0-9]{6,17})$' -or $active.segment -cne $snapshot.segment) {
        throw 'Приостановленный сегмент не совпадает с активным.'
    }
    $course = Join-Path $academy "courses/070-$($active.segment)"
    $control = Join-Path $run "academy-campaign-$($active.segment)"
    $statusPath = Join-Path $course 'status.tsv'
    $indexPath = Join-Path $program 'index.tsv'
    $status = Read-Tsv $statusPath
    if ($status['state'] -cnotin 'PAUSED_STOP','PAUSED_DRAIN' -or $status['inFlight'] -cne '0' -or
        $status['completed'] -cnotmatch '^[1-9][0-9]{0,4}$' -or $status['checkpoint'] -cnotmatch '^[0-9a-f]{64}$' -or
        [IO.File]::Exists((Join-Path $course 'terminal.tsv')) -or [IO.File]::Exists((Join-Path $course 'frontier.tsv'))) {
        throw 'Нет чистой частичной границы для передачи 071.'
    }
    @{segment=$active.segment; control=$control; status=(Sha $statusPath); index=(Sha $indexPath); checkpoint=$status['checkpoint'];
        completed=$status['completed']; launch=(Sha $launchPath); manifest=(Sha (Join-Path $course 'manifest.tsv'))}
}

function Inspect-PausedPartial071 {
    $null = Read-PausedBoundary071
    $commands = [IO.File]::Open((Plain $commandLock), 'Open', 'ReadWrite', 'None')
    try {
        $prior = Read-PausedBoundary071
        $supervisor = [IO.File]::Open((Plain $programLock), 'Open', 'ReadWrite', 'None')
        try {
            $writerPath = Join-Path $prior.control 'writer.lock'
            $writer = [IO.File]::Open((Plain $writerPath), 'Open', 'ReadWrite', 'None')
            try {
                $stable = Read-PausedBoundary071 -LeasesHeld
                if ($stable.segment -cne $prior.segment -or $stable.launch -cne $prior.launch -or $stable.status -cne $prior.status -or
                    $stable.index -cne $prior.index -or $stable.manifest -cne $prior.manifest) { throw 'Частичная граница изменилась при получении lease.' }
                $candidate = Inspect-Preparation071 $CandidateStage $CandidateSha
                $previous = Confirm-Prepared
                $jars = @((Plain (Join-Path $run 'GameServer.jar')), (Plain (Join-Path $candidate.stage 'PhantomCombatTrainer.jar')))
                foreach ($name in $previous.dependencies.Keys) { $jars += Plain (Join-Path $run "academy-deps/$name") }
                $tmp = Plain (Join-Path $candidate.stage 'child-temp')
                Set-ResourceLimits
                $native = @('-Xmx1024m','-XX:-UsePerfData',"-Djava.io.tmpdir=$tmp",'-Dphantom.academy.standalone=true',
                    '-cp',($jars -join [IO.Path]::PathSeparator),"$package.AcademyProgram070",'inspect-paused-partial',$run,$candidate.stage,$stable.segment)
                Push-Location -LiteralPath (Plain $stock)
                try { & (Get-Java) @native; $result = $LASTEXITCODE }
                finally { Pop-Location }
                if ($result -ne 0) { throw "Сверка приостановленного сегмента завершилась с кодом $result." }
                $after = Read-PausedBoundary071 -LeasesHeld
                if ($after.segment -cne $stable.segment -or $after.launch -cne $stable.launch -or $after.status -cne $stable.status -or
                    $after.index -cne $stable.index -or $after.manifest -cne $stable.manifest) { throw 'Частичная граница изменилась во время сверки.' }
                $proofDir = Join-Path $candidate.stage "paused-prefix-$($stable.checkpoint)"
                $prefix = Read-Sealed071 (Join-Path $proofDir 'partial071.tsv') 4096
                $projection = Read-Sealed071 (Join-Path $proofDir 'index.tsv') 1048576
                if ($prefix.header.Count -ne 11 -or $prefix.header[0] -cne 'ACADEMY_071_COMMITTED_PREFIX/1' -or
                    $prefix.header[1] -cne $stable.segment -or $prefix.header[2] -cne $stable.manifest -or
                    $prefix.header[3] -cne $stable.checkpoint -or $prefix.header[4] -cne $stable.completed -or
                    $projection.header.Count -ne 5 -or $projection.header[0] -cne 'ACADEMY_070_INDEX/2' -or
                    $projection.header[2] -cnotmatch '^[a-f0-9]{64}$') { throw 'Изолированная проекция не соответствует остановленному сегменту.' }
                "ACADEMY_071_PAUSED_CHECKED segment=$($stable.segment) checkpoint=$($stable.checkpoint) index=$($stable.index) projection=$($projection.pin) stop=$ExpectedStopSha"
            } finally { $writer.Dispose() }
        } finally { $supervisor.Dispose() }
    } finally { $commands.Dispose() }
}

function Benchmark-Environment071($Preparation, $Previous) {
    $stage = $Preparation.stage
    if ((Split-Path -Leaf $stage) -cne 'bench071' -or !$WorkloadSha -or
        (Sha (Join-Path $stage 'benchmark-plan.tsv')) -cne $WorkloadSha) { throw 'Не закреплён точный набор сцен benchmark 071.' }
    $core = Plain (Join-Path $stage 'GameServer.jar')
    if ((Sha $core) -cne $Previous.core) { throw 'Движок benchmark не совпадает с 070.' }
    $jars = @($core, (Plain (Join-Path $stage 'PhantomCombatTrainer.jar')))
    foreach ($name in $Previous.dependencies.Keys) {
        $dependency = Plain (Join-Path $stage "academy-deps/$name")
        if ((Sha $dependency) -cne $Previous.dependencies[$name]) { throw 'Нарушен pin зависимости benchmark.' }
        $jars += $dependency
    }
    $geoPath = Plain (Join-Path $stage 'geo')
    $stagedTiles = @(Get-ChildItem -LiteralPath $geoPath -Force)
    if ($stagedTiles.Count -ne $Previous.tiles.Count) { throw 'Нарушен состав GeoData benchmark.' }
    foreach ($tile in $stagedTiles) {
        if ($tile.PSIsContainer -or !$Previous.tiles.ContainsKey($tile.Name) -or (Sha $tile.FullName) -cne $Previous.tiles[$tile.Name]) {
            throw 'Нарушен pin GeoData benchmark.'
        }
    }
    $tmp = Plain (Join-Path $stage 'child-temp')
    @('-XX:-UsePerfData',"-Djava.io.tmpdir=$tmp",'-Dphantom.academy.standalone=true',
        '-cp',($jars -join [IO.Path]::PathSeparator),"$package.AcademyProgram070")
}

function Prepare-Benchmark071 {
    $preparation = Inspect-Preparation071 $CandidateStage $CandidateSha
    $stage = $preparation.stage
    if ((Split-Path -Leaf $stage) -cne 'bench071' -or !$WorkloadSha -or
        (Sha (Join-Path $stage 'benchmark-plan.tsv')) -cne $WorkloadSha) { throw 'Не закреплён точный набор сцен benchmark 071.' }
    if ((Test-Path -LiteralPath (Join-Path $stage 'academy-campaign-bench-cold')) -or
        (Test-Path -LiteralPath (Join-Path $stage 'academy-campaign-bench-warm'))) { throw 'В каталоге уже есть материалы нативного замера.' }
    Set-ResourceLimits
    $previous = Confirm-Prepared
    foreach ($dir in 'academy-deps','child-temp','geo','stock') {
        [void][IO.Directory]::CreateDirectory((Plain (Join-Path $stage $dir) -MayCreate))
    }
    Copy-Pinned (Join-Path $run 'GameServer.jar') (Join-Path $stage 'GameServer.jar') $previous.core
    foreach ($name in $previous.dependencies.Keys) {
        Copy-Pinned (Join-Path $run "academy-deps/$name") (Join-Path $stage "academy-deps/$name") $previous.dependencies[$name]
    }
    foreach ($tile in $previous.tiles.Keys) {
        Copy-Pinned (Join-Path $run "geo/$tile") (Join-Path $stage "geo/$tile") $previous.tiles[$tile]
    }
    foreach ($base in 'config','data') {
        $inputPath = Plain (Join-Path $stock $base)
        $outputPath = Plain (Join-Path $stage "stock/$base") -MayCreate
        foreach ($path in $inputPath,$outputPath) {
            if ([IO.Directory]::Exists($path) -and
                (Get-ChildItem -LiteralPath $path -Force -Recurse -Attributes ReparsePoint | Select-Object -First 1)) {
                throw "Перенаправление в stock benchmark $path."
            }
        }
        & robocopy.exe $inputPath $outputPath /E /XJ /R:0 /W:0 /NFL /NDL /NJH /NJS /NP
        if ($LASTEXITCODE -ge 8) { throw "Копирование stock benchmark завершилось с кодом $LASTEXITCODE." }
    }
    $native = Benchmark-Environment071 $preparation $previous
    & (Get-Java) '-Xmx768m' @native 'benchmark-prepare' $run $stage $WorkloadSha
    if ($LASTEXITCODE -ne 0) { throw "Подготовка benchmark 071 завершилась с кодом $LASTEXITCODE." }
}

function Run-Benchmark071 {
    Confirm-BenchmarkQuiet071
    $commandLease = [IO.File]::Open((Plain $commandLock), 'Open', 'ReadWrite', 'None')
    try {
        Confirm-BenchmarkQuiet071
        $preparation = Inspect-Preparation071 $CandidateStage $CandidateSha
        $native = Benchmark-Environment071 $preparation (Confirm-Prepared)
        Set-ResourceLimits
        & (Get-Java) '-Xmx1536m' '-Dphantom.academy.profile071=true' @native 'benchmark-run' $run $preparation.stage $WorkloadSha
        if ($LASTEXITCODE -ne 0) { throw "Benchmark 071 завершился с кодом $LASTEXITCODE." }
        & (Get-Java) '-Xmx768m' @native 'benchmark-verify' $run $preparation.stage $WorkloadSha
        if ($LASTEXITCODE -ne 0) { throw "Независимая сверка результатов benchmark 071 завершилась с кодом $LASTEXITCODE." }
    } finally { $commandLease.Dispose() }
}

function Verify-Benchmark071 {
    $preparation = Inspect-Preparation071 $CandidateStage $CandidateSha
    $native = Benchmark-Environment071 $preparation (Confirm-Prepared)
    Set-ResourceLimits
    & (Get-Java) '-Xmx768m' @native 'benchmark-verify' $run $preparation.stage $WorkloadSha
    if ($LASTEXITCODE -ne 0) { throw "Сверка парного benchmark 071 завершилась с кодом $LASTEXITCODE." }
}

function Read-AcceptedTerminal071($Prepared) {
    $index = Read-Sealed071 (Join-Path $program 'index.tsv') 1048576
    $fields = $index.header
    if ($fields.Count -ne 5 -or $fields[0] -cnotin 'ACADEMY_070_INDEX/1','ACADEMY_070_INDEX/2' -or
        $fields[1] -cnotmatch '^[1-9][0-9]{0,17}$' -or $fields[2] -cnotmatch '^[a-f0-9]{64}$' -or
        $fields[3] -cnotmatch '^[a-f0-9]{64}\.academy$' -or $fields[4] -cnotmatch '^[a-f0-9]{64}$') {
        throw 'Для смены исполнителя нужен принятый индекс с завершённым сегментом.'
    }
    $number = [long]$fields[1]
    $segment = Segment-Name $number
    $active = Read-Json (Join-Path $program 'active.json')
    if ($active.segment -cne $segment -or [long]$active.number -ne $number) { throw 'Прежний исполнитель уже выбрал другой сегмент.' }
    $course = Join-Path $academy "courses/070-$segment"
    $control = Join-Path $run "academy-campaign-$segment"
    if ((Has-Lock (Join-Path $control 'writer.lock')) -or (Live-Process (Native-Lease $control))) {
        throw 'Писатель прежнего сегмента удерживает lease.'
    }
    $null = Prepared-ForSegment $segment $Prepared
    $manifest = Sha (Join-Path $course 'manifest.tsv')
    $terminal = Read-Sealed071 (Join-Path $course 'terminal.tsv') 1024
    $contribution = Read-Sealed071 (Join-Path $course 'programme-contribution.tsv') 33554432
    $status = Read-Tsv (Join-Path $course 'status.tsv')
    $display = Read-Tsv (Join-Path $program 'progress.tsv')
    $generation = Join-Path $program "baselines/$($fields[3])"
    if ($terminal.header.Count -ne 6 -or $terminal.header[0] -cne 'combat-trainer/course-ledger/049/1' -or
        $terminal.header[1] -cne $manifest -or $terminal.header[2] -cne $status['completed'] -or $terminal.header[4] -cne '-' -or
        $terminal.header[5] -cnotin $normal -or $terminal.header[5] -cne $status['state'] -or $status['inFlight'] -cne '0' -or
        $terminal.pin -cne $fields[2] -or $terminal.pin -cne $status['checkpoint'] -or $active.verified -cne $terminal.pin -or
        $contribution.header.Count -ne 7 -or $contribution.header[0] -cne 'ACADEMY_CONTRIBUTION/066/1' -or
        $contribution.header[1] -cne "070-$segment" -or
        $contribution.header[3] -cne $manifest -or $contribution.header[4] -cne $terminal.pin -or
        $contribution.header[6] -cne (Sha (Join-Path $course 'programme-contribution.fit')) -or
        $display['lastSegment'] -cne $fields[1] -or $display['verifiedProof'] -cne $terminal.pin -or
        $display['disposition'] -cne 'READY_SEGMENT' -or (Sha $generation) + '.academy' -cne $fields[3]) {
        throw 'Не подтверждена накопительная фиксация терминального сегмента.'
    }
    $index
}

function Read-PartialProjection071($Preparation) {
    if (!$PartialCheckpointSha -or !$PartialProofSha) { throw 'Нужны SHA checkpoint и частичного принятия.' }
    $source = Plain (Join-Path $Preparation.stage "paused-prefix-$PartialCheckpointSha")
    $installed = Plain (Join-Path $source 'install-rehearsal')
    $before = Read-Sealed071 (Join-Path $source 'predecessor-index.tsv') 1048576
    $after = Read-Sealed071 (Join-Path $installed 'index.tsv') 1048576
    $evidence = "partial-acceptances/$PartialProofSha"
    $receipt = Read-Sealed071 (Join-Path $installed "$evidence.tsv") 4096
    $prefix = Read-Sealed071 (Join-Path $source 'partial071.tsv') 4096
    $a = $receipt.header
    if ($a.Count -ne 9 -or $a[0] -cne 'ACADEMY_071_PARTIAL_ACCEPTANCE/1' -or $receipt.pin -cne $PartialProofSha -or
        $a[1] -cnotmatch '^[1-9][0-9]{0,17}$' -or $a[2] -cnotmatch '^[1-9][0-9]{0,4}$' -or
        @($a[3..8] | Where-Object {$_ -cnotmatch '^[a-f0-9]{64}$'}).Count -or
        $before.header.Count -ne 5 -or $after.header.Count -ne 5 -or $before.header[1] -cnotmatch '^[0-9]{1,18}$' -or
        $after.header[0] -cne 'ACADEMY_070_INDEX/2' -or $after.header[1] -cne $a[1] -or
        [long]$after.header[1] -ne ([long]$before.header[1] + 1) -or $after.header[2] -cne $PartialProofSha -or
        $after.header[3] -cnotmatch '^[a-f0-9]{64}\.academy$' -or $after.header[4] -cne $before.header[4] -or
        $a[3] -cne $before.bodyPin -or $a[5] -cne $PartialCheckpointSha -or
        $prefix.header.Count -ne 11 -or $prefix.header[0] -cne 'ACADEMY_071_COMMITTED_PREFIX/1' -or
        $prefix.header[1] -cne (Segment-Name ([long]$a[1])) -or $prefix.header[2] -cne $a[4] -or
        $prefix.header[3] -cne $a[5] -or $prefix.header[4] -cne $a[2] -or $prefix.header[5] -cne $Preparation.predecessor -or
        $prefix.header[10] -cne $a[7] -or (Sha (Join-Path $source 'index.tsv')) -cne $after.pin) {
        throw 'Частичная проекция расходится с исходной контрольной точкой.'
    }
    $header = $after.header.Clone()
    $header[2] = $a[5]
    $normalized = ($header -join [char]9) + [char]10 + $after.body.Split([char]10, 2)[1]
    $normalizedPin = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($encoding.GetBytes($normalized))).ToLowerInvariant()
    $progressPath = Join-Path $installed 'progress.tsv'
    $progress = Read-Tsv $progressPath
    if ($normalizedPin -cne $a[8] -or $progress['lastSegment'] -cne $a[1] -or
        $progress['verifiedProof'] -cne $PartialProofSha -or $progress['disposition'] -cne 'READY_SEGMENT' -or
        $progress['baseTotal'] -cne '319108' -or $progress['holdouts'] -cne '26') {
        throw 'Изолированная установка не подтвердила следующий сегмент.'
    }
    $payload = @{ "$evidence.tsv"=$PartialProofSha; "$evidence.fit"=$a[7]; "$evidence.contribution"=$a[6] }
    foreach ($item in $payload.GetEnumerator()) {
        if ((Sha (Join-Path $installed $item.Key)) -cne $item.Value) { throw 'Изменился вклад частичной проекции.' }
    }
    $heads = Join-Path $installed 'heads'
    if ([IO.Directory]::Exists($heads)) {
        foreach ($file in Get-ChildItem -LiteralPath (Plain $heads) -Force) {
            $head = Read-Sealed071 $file.FullName 33554432
            if ($file.Name -cne "$($head.bodyPin).tsv" -or !$after.body.Contains(([string][char]9 + $head.bodyPin + [char]9), [StringComparison]::Ordinal)) {
                throw 'Проекция содержит постороннюю голову шарда.'
            }
            $payload["heads/$($file.Name)"] = $head.pin
        }
    }
    $headRefs = [regex]::Matches($after.body, '(?m)^[a-f0-9]{64}\t([a-f0-9]{64})\t')
    foreach ($match in $headRefs) {
        $headPin = $match.Groups[1].Value
        if (!$before.body.Contains(([string][char]9 + $headPin + [char]9), [StringComparison]::Ordinal) -and
            !$payload.ContainsKey("heads/$headPin.tsv")) { throw 'В проекции отсутствует новая голова шарда.' }
    }
    $required = [Collections.Generic.List[string]]::new()
    if ($after.header[3] -cne $before.header[3]) {
        $generation = $after.header[3]
        $bank = Plain (Join-Path $installed 'baselines')
        $manifest = Read-Sealed071 (Join-Path $bank "$generation.index") 32768
        $refs = $manifest.body.Split([char]10)
        if ($manifest.header.Count -ne 6 -or $manifest.header[0] -cne 'ACADEMY_070_BASELINE/1' -or
            $manifest.header[2] -cne $before.header[3] -or $manifest.header[3] -cne $a[6] -or $refs.Count -ne 258 -or
            $manifest.header[4] -cne $progress['baselineRows'] -or $manifest.header[5] -cne $progress['baselineConflicts'] -or
            ((Sha (Join-Path $bank $generation)) + '.academy') -cne $generation) {
            throw 'Изменилось закреплённое поколение частичной базы.'
        }
        $payload["baselines/$generation"] = $generation.Substring(0,64)
        $payload["baselines/$generation.index"] = $manifest.pin
        foreach ($file in Get-ChildItem -LiteralPath $bank -Filter '*.bucket' -Force) {
            $bucket = Read-Sealed071 $file.FullName 16777216
            if ($file.Name -cne "$($bucket.bodyPin).bucket" -or $bucket.bodyPin -cnotin $refs) { throw 'Проекция содержит постороннюю часть базы.' }
            $payload["baselines/$($file.Name)"] = $bucket.pin
        }
        foreach ($ref in $refs[1..256]) {
            if ($ref -ceq '-') { continue }
            if ($ref -cnotmatch '^[a-f0-9]{64}$') { throw 'Некорректная ссылка на часть базы.' }
            $required.Add("baselines/$ref.bucket")
        }
    }
    @{source=$installed; before=$before; after=$after; manifest=$a[4]; jobs=$a[2]; segment=$prefix.header[1]; payload=$payload;
        required=$required; progress=(Read-Text $progressPath 8192); predecessorPath=(Join-Path $source 'predecessor-index.tsv')}
}

function Install-PartialProjection071([string]$Destination, $Projection, [scriptblock]$RecordSelection) {
    $indexPath = Join-Path $Destination 'index.tsv'
    $indexLock = Open-Lock (Join-Path $Destination 'index-write.lock')
    try {
        $current = Sha $indexPath
        if ($current -cnotin $Projection.before.pin,$Projection.after.pin) { throw 'Индекс изменился до частичного принятия.' }
        foreach ($item in $Projection.payload.GetEnumerator()) {
            $source = Join-Path $Projection.source $item.Key
            $target = Join-Path $Destination $item.Key
            if (![IO.File]::Exists($target)) {
                $body = Read-Text $source 33554432
                $pin = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($encoding.GetBytes($body))).ToLowerInvariant()
                if ($pin -cne $item.Value) { throw 'Изменился проверенный файл проекции.' }
                [void][IO.Directory]::CreateDirectory((Plain (Split-Path -Parent $target) -MayCreate))
                Write-Atomic $target $body
            }
            if ((Sha $target) -cne $item.Value) { throw 'Конфликт неизменяемого файла индекса.' }
        }
        foreach ($required in $Projection.required) {
            if (![IO.File]::Exists((Plain (Join-Path $Destination $required)))) { throw 'Отсутствует часть принятого поколения.' }
        }
        if ($current -ceq $Projection.before.pin) {
            $candidate = Read-Text (Join-Path $Projection.source 'index.tsv') 1048576
            $candidatePin = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($encoding.GetBytes($candidate))).ToLowerInvariant()
            if ($candidatePin -cne $Projection.after.pin) { throw 'Изменился принятый индекс проекции.' }
            if ($RecordSelection) { & $RecordSelection }
            Write-Atomic $indexPath $candidate
        }
        if ((Sha $indexPath) -cne $Projection.after.pin) { throw 'Индекс частичной фиксации не подтверждён.' }
        Write-Atomic (Join-Path $Destination 'progress.tsv') $Projection.progress
    } finally { $indexLock.Dispose() }
}

function Test-PartialProjection071 {
    $candidate = Inspect-Preparation071 $CandidateStage $CandidateSha
    $projection = Read-PartialProjection071 $candidate
    $original = Sha (Join-Path $program 'index.tsv')
    if ($original -cne $projection.before.pin) { throw 'Рабочий индекс отличается от основания изолированной проверки.' }
    $target = Join-Path $candidate.stage "operator-fixture-$([Guid]::NewGuid().ToString('N').Substring(0,12))"
    if (Test-Path -LiteralPath $target) { throw 'Каталог проверки уже существует.' }
    [void][IO.Directory]::CreateDirectory((Plain $target -MayCreate))
    $fixtureIndex = Join-Path $target 'index.tsv'
    Write-Atomic $fixtureIndex "stale fixture"
    try {
        Install-PartialProjection071 $target $projection
        throw 'Подменённый указатель был принят.'
    } catch {
        if ($_.Exception.Message -cne 'Индекс изменился до частичного принятия.') { throw }
    }
    if ([IO.Directory]::Exists((Join-Path $target 'partial-acceptances'))) { throw 'Устаревшая проекция создала вклад.' }
    Write-Atomic $fixtureIndex (Read-Text $projection.predecessorPath 1048576)
    foreach ($ref in $projection.required) {
        if ($projection.payload.ContainsKey($ref)) { continue }
        $origin = Join-Path $program $ref
        $file = Join-Path $target $ref
        [void][IO.Directory]::CreateDirectory((Plain (Split-Path -Parent $file) -MayCreate))
        Copy-Pinned $origin $file (Sha $origin)
    }
    $selection = Join-Path $target 'executor071.tsv'
    try {
        Install-PartialProjection071 $target $projection {
            Write-Atomic $selection $PartialProofSha
            throw 'ACADEMY_071_FIXTURE_INTENT_ONLY'
        }
        throw 'Проверка не прервала запись после выбора исполнителя.'
    } catch {
        if ($_.Exception.Message -cne 'ACADEMY_071_FIXTURE_INTENT_ONLY') { throw }
    }
    if ((Sha $fixtureIndex) -cne $original -or (Read-Text $selection 128) -cne $PartialProofSha) {
        throw 'Незавершённый выбор изменил принятый индекс.'
    }
    Install-PartialProjection071 $target $projection {
        if ((Read-Text $selection 128) -cne $PartialProofSha) { throw 'Не совпал исходный выбор исполнителя.' }
    }
    $display = Join-Path $target 'progress.tsv'
    $pin = Sha $display
    [IO.File]::Delete((Plain $display))
    Install-PartialProjection071 $target $projection
    if ((Sha $fixtureIndex) -cne $projection.after.pin -or (Sha $display) -cne $pin -or
        (Sha (Join-Path $program 'index.tsv')) -cne $original) { throw 'Повтор изменил проекцию или рабочий индекс.' }
    "ACADEMY_071_OPERATOR_PARTIAL_CHECK_OK proof=$PartialProofSha staleRejected=true intentRetry=true replay=true originalUnchanged=true"
}

function Confirm-SelectedExecutor071($Prepared) {
    if (Test-Path -LiteralPath (Join-Path $program 'executor-pending.tsv')) {
        throw 'Незавершённый переход версии требует подтверждения принятого индекса.'
    }
    if (Test-Path -LiteralPath (Join-Path $program 'executor-selection.tsv')) {
        throw 'Этот путь запуска не проверяет универсальную цепочку выбранного executor.'
    }
    if (![IO.File]::Exists($executorFile071)) { return $Prepared }
    $record = Read-Sealed071 $executorFile071 4096
    $fields = $record.header
    if ($fields.Count -ne 12 -or $fields[0] -cne 'ACADEMY_071_EXECUTOR/1' -or
        $fields[1] -cne (Sha $preparedPath) -or $fields[3] -cnotmatch '^[1-9][0-9]{0,17}$' -or
        $fields[7] -cnotmatch '^[a-f0-9]{64}\.academy$' -or
        @($fields[2,4,5,6,8,9,10,11] | Where-Object {$_ -cnotmatch '^[a-f0-9]{64}$'}).Count) {
        throw 'Запись выбора 071 недействительна.'
    }
    $current = Read-Sealed071 (Join-Path $program 'index.tsv') 1048576
    if ($current.header.Count -ne 5 -or $current.header[0] -cnotin 'ACADEMY_070_INDEX/1','ACADEMY_070_INDEX/2' -or
        $current.header[1] -cnotmatch '^[1-9][0-9]{0,17}$' -or [long]$current.header[1] -lt [long]$fields[3] -or
        $current.header[4] -cne $fields[8] -or ((Sha (Join-Path $program "baselines/$($fields[7])")) + '.academy') -cne $fields[7]) {
        throw 'Индекс ушёл от принятой точки передачи 071.'
    }
    if ($current.header[1] -ceq $fields[3]) {
        if ($current.pin -cne $fields[4] -or $current.header[2] -cne $fields[6]) { throw 'Принятый индекс передачи 071 изменился.' }
        $display = Read-Tsv (Join-Path $program 'progress.tsv') -Optional
        if ($display['lastSegment'] -cne $fields[3] -or $display['verifiedProof'] -cne $fields[6]) {
            throw 'Отображение принятого индекса требует повтора операции передачи.'
        }
    } else {
        $first = Segment-Name ([long]$fields[3] + 1)
        $course = Join-Path $academy "courses/070-$first"
        $ancestor = Read-Sealed071 (Join-Path $course 'predecessor.tsv') 1024
        $lines = $ancestor.body.Split("`n")
        if ($lines.Count -ne 4 -or $ancestor.header.Count -ne 3 -or $ancestor.header[1] -cne $fields[5] -or
            $lines[1] -cne $fields[6] -or $lines[2] -cnotin $normal -or
            (Prepared-ForSegment $first $Prepared).trainer -cne $fields[2]) { throw 'Первый сегмент 071 потерял закреплённого предшественника.' }
    }
    $pin = $fields[2]
    $selected = @{core=$Prepared.core; trainer=$pin; trainer_file="versions/$pin/PhantomCombatTrainer.jar";
        dependencies=$Prepared.dependencies; persistent071=$true}
    if ((Sha (Trainer-Path $selected)) -cne $pin) { throw 'Закреплённый trainer 071 изменился.' }
    $selected
}

function Prepared-FileListPin($Files) {
    [string[]]$names = @($Files.Keys)
    [Array]::Sort($names, [StringComparer]::Ordinal)
    $content = (($names | ForEach-Object { "$_`t$($Files[$_])" }) -join "`n") + "`n"
    [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($encoding.GetBytes($content))).ToLowerInvariant()
}

function Release-Verifier($Prepared, [string]$Pin) {
    if ($Pin -cnotmatch '^[a-f0-9]{64}$') { throw 'Требуется точный SHA проверяющего trainer.' }
    $verifier = @{trainer=$Pin; trainer_file="versions/$Pin/PhantomCombatTrainer.jar"; dependencies=$Prepared.dependencies}
    if ((Sha (Trainer-Path $verifier)) -cne $Pin) { throw 'Закреплённый проверяющий trainer изменился.' }
    $verifier
}

function Resolve-ReleaseExecution($Prepared, [string]$Segment, $Pins, [switch]$ForTraining) {
    if ($Pins.authority -cnotmatch '^[a-f0-9]{64}$') { throw 'Для сверки цепочки нужен независимый SHA authority.' }
    $verifier = Release-Verifier $Prepared $Pins.verifier
    $index = Sha (Join-Path $program 'index.tsv')
    $geoPin = Prepared-FileListPin $prepared.tiles
    $dependenciesPin = Prepared-FileListPin $prepared.dependencies
    Set-ResourceLimits
    $jvm = @(Java-Arguments $verifier)
    if ($Segment -cne '-') { $jvm += "-Dphantom.academy.campaign=$Segment" }
    $inspection = if ($ForTraining) { 'inspect-training' } else { 'inspect-execution' }
    $output = @(& (Get-Java) @jvm "$package.AcademyReleaseLineage" $inspection $run $Pins.verifier $Pins.authority $geoPin $dependenciesPin $Segment $index)
    if ($LASTEXITCODE -ne 0) { throw "Сверка цепочки завершилась с кодом $LASTEXITCODE." }
    $execution = Read-ReleaseExecution $output $Segment $index
    if ((Sha (Join-Path $program 'executor-selection.tsv')) -cne $execution.selection) { throw 'Запись выбора изменилась после сверки.' }
    if ($Pins.selection) { Confirm-ReleaseLaunch $Pins $execution }
    $execution
}

function Get-InitialJobCount($Spec, $Origin, $Edge, $Receipt) {
    # AcademyProgram070 stores JOBS at offset 17 per shard. The plan begins after
    # the partial acceptance immediately following its frozen recipe index.
    $h = $Origin.header
    $r = $Receipt.header
    if ($Origin.pin -cne $Spec.recipeIndex -or $h.Count -ne 5 -or $h[0] -cnotin 'ACADEMY_070_INDEX/1','ACADEMY_070_INDEX/2' -or
        $Edge.Count -ne 9 -or $Edge[0] -cne 'ACADEMY_INDEX_EDGE/1' -or $Edge[1] -cne [string]([long]$h[1] + 1) -or
        $Edge[2] -cne $Origin.pin -or $Edge[3] -cne $Spec.index -or $Edge[4] -cne $Origin.bodyPin -or
        $Edge[6] -cne $h[2] -or $Edge[8] -cne $h[4] -or $Receipt.pin -cne $Edge[7] -or
        $r.Count -ne 9 -or $r[0] -cne 'ACADEMY_071_PARTIAL_ACCEPTANCE/1' -or $r[1] -cne $Edge[1] -or
        $r[2] -cnotmatch '^[1-9][0-9]{0,4}$' -or $r[3] -cne $Origin.bodyPin) { return $null }
    $jobs = [long]$r[2]
    $width = if ($h[0] -ceq 'ACADEMY_070_INDEX/2') { 26 } else { 24 }
    $lines = $Origin.body.TrimEnd([char]10).Split([char]10)
    if ($lines.Count -lt 2) { return $null }
    for ($i = 1; $i -lt $lines.Count; $i++) {
        $fields = $lines[$i].Split([char]9)
        if ($fields.Count -ne 3) { return $null }
        $counts = $fields[2].Split(',')
        if ($counts.Count -ne $width -or $counts[17] -cnotmatch '^[0-9]{1,18}$') { return $null }
        $jobs += [long]$counts[17]
    }
    $jobs
}

function Read-InitialJobCount($Spec, $Recipes) {
    try {
        $origin = Read-Sealed071 (Join-Path $Recipes 'index.tsv') 1048576
        $edge = (Read-Sealed071 (Join-Path $program "index-lineage/$($Spec.index).tsv") 1024).header
        if ($edge.Count -ne 9 -or $edge[7] -cnotmatch '^[a-f0-9]{64}$') { return $null }
        $receipt = Read-Sealed071 (Join-Path $program "partial-acceptances/$($edge[7]).tsv") 4096
        Get-InitialJobCount $Spec $origin $edge $receipt
    } catch {
        # Display-only evidence must never interrupt the coordinator.
        Write-Warning "Не удалось сверить начальный счётчик прогресса. $($_.Exception.Message)"
        return $null
    }
}

function Get-FamilyRuntime($Prepared, $Execution) {
    $spec = $Execution.familySchedule
    if (!$spec) { return $null }
    if ($Execution.modelPlan.phaseHigh -and (Sha (Join-Path $program 'index.tsv')) -ceq $spec.index) {
        $initial = Read-Tsv (Join-Path $program 'progress.tsv')
        if ($initial['jobs'] -cmatch '^[1-9][0-9]{0,17}$' -and (Sha (Join-Path $program 'index.tsv')) -ceq $spec.index) {
            $Execution.modelPlan.initialJobs = [long]$initial['jobs']
        }
    }
    $familyTask = 'PHANTOM-ACADEMY-FACTORIZED-COMBAT-MODEL-072'
    $owner = Plain (Join-Path (Join-Path (Split-Path -Parent $scratch) $familyTask) $spec.owner)
    Confirm-Owner $owner $familyTask $spec.owner @{}
    $game = Plain (Join-Path $owner 'game')
    $geo = Plain (Join-Path $owner 'geo')
    $plan = Plain (Join-Path $owner $spec.planDir)
    $agenda = Plain (Join-Path $owner $spec.agendaDir)
    $recipes = $program
    if ($spec.recipeIndex -cne $spec.index) {
        $recipes = Plain (Join-Path $program "admissions/$($Execution.modelPlan.pin)/initial-native-lane/family-origin")
        if ((Sha (Join-Path $recipes 'index.tsv')) -cne $spec.recipeIndex) { throw 'Изменена исходная граница рецептов.' }
        if ($Execution.modelPlan.phaseHigh -and $null -eq $Execution.modelPlan.initialJobs) {
            $Execution.modelPlan.initialJobs = Read-InitialJobCount $spec $recipes
        }
    }
    $engine = Plain (Join-Path $run "versions/$($spec.engine)/GameServer.jar")
    $trainer = Trainer-Path (Release-Verifier $Prepared $spec.trainer)
    if ((Sha $engine) -cne $spec.engine -or (Sha (Join-Path $plan 'summary.tsv')) -cne $spec.plan -or
        (Sha (Join-Path $agenda 'summary.tsv')) -cne $spec.agenda -or (Sha (Join-Path $agenda 'initial-orders.tsv')) -cne $spec.orders) {
        throw 'Входы семейной очереди разошлись с допуском релиза.'
    }
    $paths = @($trainer, $engine)
    foreach ($name in $Prepared.dependencies.Keys) { $paths += Join-Path $run "academy-deps/$name" }
    $useJvm = $null
    if ($spec.recipeIndex -cne $spec.index) {
        $selected = Trainer-Path $Prepared
        if ((Sha $selected) -cne $Execution.trainer) { throw 'Изменён исполнитель применения тактики.' }
        $usePaths = @($selected) + $paths[1..($paths.Count-1)]
        $useJvm = @('-Xmx2g','-XX:-UsePerfData',"-Djava.io.tmpdir=$run\child-temp",'-Dphantom.academy.standalone=true',
            "-Dphantom.academy.releaseAuthority=$($Prepared.releaseAuthority)","-Dphantom.academy.releaseSelection=$($Execution.selection)",
            '-Dphantom.academy.basicAudit=true','-Dphantom.academy.componentTrace=true','-Dphantom.academy.transientInventory=true',
            '-cp',($usePaths -join [IO.Path]::PathSeparator))
    }
    $selection = if ($Execution.completedFamily) { $Execution.completedFamily.selection } else { $Execution.selection }
    $consumer = if ($Execution.completedFamily) { $Execution.completedFamily.consumer } else { $Execution.trainer }
    $family = @{spec=$spec; owner=$owner; game=$game; geo=$geo; plan=$plan; agenda=$agenda; selection=$selection; recipes=$recipes;
        useJvm=$useJvm; consumer=$consumer; delivery=Join-Path $program "family-use-$selection.tsv";
        cursor=Join-Path $program "family-cursor-$selection.json";
        terminal=Join-Path $program "family-terminal-$selection.tsv";
        jvm=@('-Xmx2g','-XX:-UsePerfData',"-Djava.io.tmpdir=$run\child-temp",'-Dphantom.academy.standalone=true',
            '-Dphantom.academy.basicAudit=true','-Dphantom.academy.componentTrace=true','-Dphantom.academy.transientInventory=true',
            '-cp',($paths -join [IO.Path]::PathSeparator))}
    if ($Execution.completedFamily -and (!(Read-FamilyCursor $family).complete -or !(Read-FamilyUse $family))) {
        throw 'Отсутствует подтверждение завершённого семейного этапа 072. Повторная выдача запрещена.'
    }
    $family
}

function Family-SlicePath($Family, [string]$Slice) {
    if ($Slice -cnotmatch '^family-[a-f0-9]{32}$') { throw 'Некорректное имя выдачи семейной очереди.' }
    Plain (Join-Path $Family.owner $Slice) -MayCreate
}

function Read-FamilyBoundary($Family, [string]$Slice) {
    $path = Join-Path (Family-SlicePath $Family $Slice) 'summary.tsv'
    $sealed = Read-Sealed071 $path 1024
    $h = $sealed.header
    $spec = $Family.spec
    $schema = if ($Family.legacyFixture) { 'ACADEMY_INITIAL_FAMILY_BOUNDARY/1' } else { 'ACADEMY_INITIAL_FAMILY_BOUNDARY/2' }
    if ($h.Count -ne 12 -or $h[0] -cne $schema -or $h[1] -cne $spec.plan -or
        $h[2] -cne $spec.recipeIndex -or $h[3] -cne $spec.trainer -or $h[4] -cne $spec.orders -or $h[5] -cne [string]$spec.page -or
        $h[6] -cnotin 'FIT','QUALIFICATION','BLIND','INDEPENDENT','STOCK_APPLICATION','COMPLETE' -or
        $h[7] -cnotmatch '^(0|[1-9][0-9]{0,8})$' -or $h[8] -cnotmatch '^(0|[1-9][0-9]{0,17})$' -or
        $h[9] -cnotmatch '^(0|[1-9][0-9]{0,4})$' -or $h[11] -cne 'NO_COURSE_CREDIT' -or
        $h[10] -cnotin 'PHYSICAL_ARM_BUDGET','STOP_AT_PAGE_BOUNDARY','PAUSED_RESOURCES','PAUSED_MEMORY','PAUSED_STORAGE',
            'ACCEPTED_INDEX_MOVED','FAMILY_RESERVATIONS_TRAVERSED_OPEN_GATES_RETAINED') {
        throw 'Граница семейной очереди расходится с допуском или форматом доказательств.'
    }
    $complete = $h[6] -ceq 'COMPLETE'
    if ($complete -ne ($h[10] -ceq 'FAMILY_RESERVATIONS_TRAVERSED_OPEN_GATES_RETAINED') -or
        ($complete -and $h[7] -cne '0') -or [int]$h[9] -gt $spec.budget -or
        ($h[10] -ceq 'PHYSICAL_ARM_BUDGET' -and [int]$h[9] -ne $spec.budget)) {
        throw 'Граница семейной очереди содержит несовместимый бюджет или фазу.'
    }
    @{slice=$Slice; pin=$sealed.pin; phase=$h[6]; cursor=[int]$h[7]; attempts=[long]$h[8]; used=[int]$h[9]; reason=$h[10]; complete=$complete; path=$path}
}

function Read-FamilyCursor($Family) {
    $saved = Read-Document $Family.cursor
    if (!$saved) { return @{pin='-'; path='-'; phase='FIT'; cursor=0; attempts=0L; reason=''; complete=$false} }
    if ($saved.selection -cne $Family.selection) { throw 'Курсор семейной очереди принадлежит другому релизу.' }
    $boundary = Read-FamilyBoundary $Family $saved.slice
    if ($boundary.pin -cne $saved.pin) { throw 'Закреплённый курсор семейной очереди изменился.' }
    if ($Family.spec.recipeIndex -cne $Family.spec.index) {
        $file = Family-JournalPath $Family $boundary.slice
        if ($saved.journal -cnotmatch '^[a-f0-9]{64}$' -or (Sha $file) -cne $saved.journal) { throw 'Изменился журнал семейств.' }
        $journal = Read-Text $file 2097152 | ConvertFrom-Json -AsHashtable
        if ($journal.selection -cne $Family.selection -or $journal.boundary -cne $boundary.pin -or
            $journal.attempts -ne $boundary.attempts -or $journal.credit -cne 'NONE') { throw 'Журнал относится к другой выдаче.' }
        $boundary.journal = $saved.journal
        $boundary.panels = $journal.panels
    }
    $boundary
}

function Family-JournalPath($Family, [string]$Slice) {
    if ($Slice -cnotmatch '^family-[a-f0-9]{32}$') { throw 'Некорректная выдача журнала семейств.' }
    Join-Path (Split-Path -Parent $Family.cursor) "$Slice.outcomes.json"
}

# The latest native phase dispositions are observations only. Promotion needs the independent proof reader.
function Save-FamilyOutcomes($Family, $Before, $After) {
    $spec = $Family.spec
    if ($spec.recipeIndex -ceq $spec.index) { return }
    $panels = if ($Before.panels) { $Before.panels.Clone() } else { @{} }
    $root = Family-SlicePath $Family $After.slice
    $used = 0L
    foreach ($phase in 'FIT','QUALIFICATION','BLIND','INDEPENDENT') {
        $path = Join-Path $root $phase
        if (![IO.Directory]::Exists($path)) { continue }
        $sweep = (Read-Text (Join-Path $path 'summary.tsv') 1024).TrimEnd([char]10).Split([char]9)
        $stage = if ($phase -ceq 'INDEPENDENT') { 'INDEPENDENT_FAMILY_GATES' } else { $phase }
        if ($sweep.Count -ne 11 -or $sweep[0] -cne 'ACADEMY_INITIAL_SWEEP_BOUNDARY/1' -or $sweep[1] -cne $spec.plan -or
            $sweep[2] -cne $spec.recipeIndex -or $sweep[3] -cne $spec.trainer -or $sweep[4] -cne $spec.orders -or
            $sweep[5] -cne $stage -or $sweep[7] -cnotmatch '^[0-9]{1,7}$' -or $sweep[10] -cne 'NO_COURSE_CREDIT') {
            throw 'Не совпадает граница фазового прохода.'
        }
        $start = $used
        for ($number = 0; $number -lt [int]$sweep[7]; $number++) {
            $page = Join-Path $path "page-$number"
            $position = (Read-Text (Join-Path $page 'position.tsv') 1024).TrimEnd([char]10).Split([char]9)
            $table = Join-Path $page 'summary.tsv'
            if ($position.Count -ne 10 -or $position[0] -cne 'ACADEMY_INITIAL_SWEEP_PAGE/1' -or $position[1] -cne $spec.plan -or
                $position[2] -cne $spec.orders -or $position[3] -cne $stage -or $position[4] -cne [string]$number -or
                $position[9] -cne (Sha $table)) { throw 'Не совпадает контрольная сумма страницы.' }
            $fresh = 0
            $entries = (Read-Text $table 65536).Split([char]10)
            if ($entries[0] -cne (@('ACADEMY_INITIAL_BATCH/2',$spec.plan,$spec.recipeIndex,$spec.trainer,'NO_COURSE_CREDIT') -join [char]9)) {
                throw 'Страница относится к другому плану.'
            }
            foreach ($line in $entries | Select-Object -Skip 2) {
                $item = $line.Split([char]9)
                if ($item[0] -ceq 'totals') { break }
                if ($item.Count -ne 5 -or $item[0] -cnotmatch '^[a-f0-9]{64}$' -or $item[2] -cnotmatch '^[0-9]{1,2}$' -or
                    $item[3] -cne "$($item[0]).tsv") { throw 'Повреждена строка семейства.' }
                $file = Join-Path $page $item[3]
                if ((Sha $file) -cne $item[4]) { throw 'Повреждено свидетельство семейства.' }
                $result = (Read-Text $file 131072).TrimEnd([char]10).Split([char]10)
                $outcome = $result[-1].Split([char]9)
                if ($result.Count -lt 3 -or $outcome[0] -cnotin 'FIT','QUALIFICATION','BLIND' -or
                    $outcome[1] -cnotmatch '^[A-Z_0-9]{1,96}$') { throw 'Нет результата нативной фазы.' }
                $panels[$item[0]] = @($outcome[0],$outcome[1],$item[4],$After.slice,$phase,$number)
                $fresh += [int]$item[2]
            }
            if ($fresh -ne [int]$position[7]) { throw 'Нарушен счётчик страницы.' }
            $used += $fresh
        }
        if (($used - $start) -ne [long]$sweep[8]) { throw 'Нарушен счётчик фазы.' }
    }
    $stock = Join-Path $root 'STOCK_APPLICATION/roll-reservations.tsv'
    if ([IO.File]::Exists($stock)) {
        $rolls = (Read-Text $stock 524288).TrimEnd([char]10).Split([char]10)
        $end = $rolls[-1].Split([char]9)
        if ($end.Count -ne 9 -or $end[6] -cne 'freshArms' -or $end[8] -cne 'NO_COURSE_CREDIT') { throw 'Нарушен счётчик штатных бросков.' }
        $used += [int]$end[7]
    }
    if ($used -ne $After.used) { throw 'Сумма физических попыток расходится с границей выдачи.' }
    $record = [ordered]@{selection=$Family.selection; boundary=$After.pin; previous=$Before.pin; previousJournal=$Before.journal;
        attempts=$After.attempts; panels=$panels; credit='NONE'}
    $file = Family-JournalPath $Family $After.slice
    if ([IO.File]::Exists($file)) {
        $saved = Read-Text $file 2097152 | ConvertFrom-Json -AsHashtable
        if ($saved.boundary -cne $After.pin -or $saved.previous -cne $Before.pin -or $saved.previousJournal -cne $Before.journal -or
            $saved.selection -cne $Family.selection -or $saved.credit -cne 'NONE' -or $saved.attempts -ne $After.attempts -or
            $saved.panels.Count -ne $panels.Count) { throw 'Конфликт журнала семейств.' }
        foreach ($key in $panels.Keys) {
            if (($saved.panels[$key] -join [char]9) -cne ($panels[$key] -join [char]9)) { throw 'Конфликт статуса семейства.' }
        }
    } else { Write-Json $file $record }
    $After.journal = Sha $file
    $After.panels = $panels
}

function Seal-FamilyTerminal($Family, $Boundary) {
    if (!$Boundary.complete) { return }
    $fields = @('ACADEMY_RELEASE_FAMILY_TERMINAL/1',$Family.selection,$Boundary.slice,$Boundary.pin)
    if ($Family.spec.recipeIndex -cne $Family.spec.index) {
        $journal = Family-JournalPath $Family $Boundary.slice
        if (!$Boundary.panels.Count -or (Sha $journal) -cne $Boundary.journal) { throw 'Терминал не подтверждает результаты семейств.' }
        $file = Join-Path (Split-Path -Parent $Family.cursor) "family-panels-$($Family.selection).tsv"
        $lines = [Collections.Generic.List[string]]::new()
        $lines.Add((@('ACADEMY_FAMILY_PANELS/1',$Family.selection,$Boundary.pin,$Boundary.journal,'NO_COURSE_CREDIT') -join [char]9))
        [string[]]$ids = @($Boundary.panels.Keys)
        [Array]::Sort($ids,[StringComparer]::Ordinal)
        foreach ($id in $ids) {
            $panel = $Boundary.panels[$id]
            if ($id -cnotmatch '^[a-f0-9]{64}$' -or $panel.Count -ne 6 -or $panel[4] -cnotin 'BLIND','INDEPENDENT') {
                throw 'Нет итогового прохода для семейства.'
            }
            $lines.Add(((@($id) + $panel) -join [char]9))
        }
        $payload = ($lines -join [char]10) + [char]10
        if ([IO.File]::Exists($file)) {
            if ((Read-Text $file 1048576) -cne $payload) { throw 'Расходится индекс результатов семейств.' }
        } else { Write-Atomic $file $payload }
        $fields[0] = 'ACADEMY_RELEASE_FAMILY_TERMINAL/2'
        $fields += Sha $file
    }
    $body = ($fields -join [char]9) + [char]10
    $pin = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($encoding.GetBytes($body))).ToLowerInvariant()
    $sealed = $body + (@('sha256',$pin) -join [char]9) + [char]10
    if ([IO.File]::Exists($Family.terminal)) {
        if ((Read-Text $Family.terminal 1024) -cne $sealed) { throw 'Закреплённый терминал семейной очереди изменился.' }
    } else { Write-Atomic $Family.terminal $sealed }
}

function Accept-FamilySlice($Family, $Operation) {
    if ($Family.recipes -and ((Sha (Join-Path $program 'index.tsv')) -cne $Family.spec.index -or
        (Sha (Join-Path $Family.recipes 'index.tsv')) -cne $Family.spec.recipeIndex -or
        (Sha (Join-Path $program 'executor-selection.tsv')) -cne $Family.selection)) { throw 'Изменились входы семейной выдачи.' }
    if (!$Family -or !$Operation.family -or $Operation.operation -cne 'family072' -or $Operation.releaseSelection -cne $Family.selection -or
        $Operation.family.previous -cnotmatch '^(?:-|[a-f0-9]{64})$') { throw 'Семейная выдача принадлежит другому выбору версии.' }
    $after = Read-FamilyBoundary $Family $Operation.family.slice
    $before = Read-FamilyCursor $Family
    if ($after.pin -ceq $before.pin) { Seal-FamilyTerminal $Family $before; return $before }
    $phases = @('FIT','QUALIFICATION','BLIND','INDEPENDENT','STOCK_APPLICATION','COMPLETE')
    if ($before.complete -or $before.pin -cne $Operation.family.previous -or
        $after.attempts -ne ($before.attempts + $after.used) -or
        [array]::IndexOf($phases, $after.phase) -lt [array]::IndexOf($phases, $before.phase)) {
        throw 'Семейная выдача расходится с предыдущей долговечной границей.'
    }
    Save-FamilyOutcomes $Family $before $after
    Write-Json $Family.cursor @{selection=$Family.selection; slice=$after.slice; pin=$after.pin; journal=$after.journal}
    Seal-FamilyTerminal $Family $after
    $after
}

function Request-FamilyStop($Family, $Operation) {
    if (!$Family -or !$Operation.family -or $Operation.operation -cne 'family072' -or $Operation.releaseSelection -cne $Family.selection) {
        throw 'Остановка семейной выдачи требует её точного владельца.'
    }
    $output = Family-SlicePath $Family $Operation.family.slice
    if ([IO.Directory]::Exists($output)) {
        $stop = Join-Path $output 'STOP'
        if (![IO.File]::Exists($stop)) { Write-Atomic $stop ('STOP' + [char]10) }
    }
}

function Confirm-FamilyPool($Options,$Family) {
    if (!$Options) { return }
    if (!$Family -or $Options.sha -cnotmatch '^[a-f0-9]{64}$' -or $Options.workers -notin 1..16 -or
        $Options.selection -cne $Family.selection) { throw 'Параметры пула не соответствуют выпуску Академии.' }
    $jar = Plain (Join-Path $run "versions/$($Options.sha)/AcademyFamilyPool.jar")
    if ((Sha $jar) -cne $Options.sha) { throw 'Изменился JAR пула Академии.' }
    $Family.pool = $Options
    $Family.poolJar = $jar
}

function Read-FamilyActivity($Family,$Operation) {
    if (!$Family.pool -or !$Operation.family -or $Operation.operation -cne 'family072') { return }
    $path = Join-Path (Family-SlicePath $Family $Operation.family.slice) 'running.tsv'
    if (![IO.File]::Exists($path)) { return }
    $fields = (Read-Text $path 512).TrimEnd([char]10).Split([char]9)
    if ($fields.Count -ne 9 -or $fields[0] -cne 'ACADEMY_FAMILY_RUNNING/1' -or $fields[1] -cnotin 'FIT','QUALIFICATION','BLIND' -or
        ($fields[2..8] -cnotmatch '^[0-9]{1,8}$').Count -or [int]$fields[3] -gt $Family.spec.budget -or
        [int]$fields[4] + [int]$fields[5] -gt [int]$fields[3] -or [int]$fields[8] -ne $Family.pool.workers) { return }
    @{phase=$fields[1]; cursor=[int]$fields[2]; attempts=[int]$fields[3]; measured=[int]$fields[4]; aborted=[int]$fields[5];
        active=[int]$fields[6]; workers=[int]$fields[7]; limit=[int]$fields[8]}
}

function Start-FamilySlice([string]$Java, $Family, $Cursor, [string]$Cleanup) {
    $spec = $Family.spec
    if ($Cursor.complete -or (Sha (Join-Path $program 'index.tsv')) -cne $spec.index -or
        (Sha (Join-Path $Family.recipes 'index.tsv')) -cne $spec.recipeIndex -or
        (Sha (Join-Path $program 'executor-selection.tsv')) -cne $Family.selection -or
        (Has-Lock (Join-Path $Family.owner 'initial-fit.lock'))) { throw 'Потеряна точная граница или исключительное владение семейной очередью.' }
    $slice = 'family-' + [Guid]::NewGuid().ToString('N')
    $vm = $Family.jvm.Clone()
    $entry = "$package.AcademyInitialCurriculumFit072"
    if ($Family.pool) {
        Confirm-FamilyPool $Family.pool $Family
        $vm[-1] += [IO.Path]::PathSeparator + $Family.poolJar
        $vm = @("-Dphantom.academy.familyWorkers=$($Family.pool.workers)") + $vm
        $entry = "$package.AcademyFamilyScheduler072"
    }
    $arguments = $vm + @($entry,'--advance-initial-batch',$Family.owner,$Family.plan,$spec.plan,
        $Family.recipes,$Family.geo,$spec.trainer,'AUTO','0',[string]$spec.page,$slice,
        '--reduced-agenda',$Family.agenda,$spec.agenda,'--warm-family-curriculum',[string]$spec.budget,$Cursor.path,$Cursor.pin)
    if ($Cleanup) {
        $failed = Read-Json $operationFile
        $diagnostic = Join-Path $run "family072-$($failed.token).err"
        $pins = $Cleanup.Split(',')
        $view = Read-Json $runtimeFile
        $eof = !$failed.finished
        if (!$Family.pool -or $failed.operation -cne 'family072' -or $failed.pending -or
            $failed.releaseSelection -cne $Family.selection -or $failed.family.previous -cne $Cursor.pin -or
            $failed.token -cnotmatch '^[a-f0-9]{32}$' -or $failed.error -cne $diagnostic -or (Sha $diagnostic) -cne $pins[2] -or
            (Live-Process $failed.identity) -or (Live-Process $view.identity) -or
            (!$eof -and ($failed.exit -ne 1 -or $view.state -cne 'BLOCKED_ERROR')) -or
            [IO.File]::Exists((Join-Path (Family-SlicePath $Family $failed.family.slice) 'summary.tsv'))) {
            throw 'Нет подтверждения аварийного выхода исполнителя с незавершённой выдачей.'
        }
        if ($eof) {
            $old = Read-Json $launchPath
            if (!(Test-FamilyOwner $old $view $failed) -or (Live-Process $old.identity) -or
                (Heartbeat-Age $view.heartbeat ([DateTimeOffset]::UtcNow)) -le 90 -or [IO.File]::Exists($stopFile) -or
                [IO.File]::Exists((Join-Path (Family-SlicePath $Family $failed.family.slice) 'STOP')) -or
                $Cursor.phase -cne 'FIT' -or !(Read-FamilyActivity $Family $failed)) {
                throw 'Не подтверждена утрата владельца прерванной выдачи FIT.'
            }
        }
        if ($FamilyRefusalUnit) {
            $old = Read-Json $launchPath
            $activity = Read-FamilyActivity $Family $failed
            if ($eof -or $Cursor.phase -cne 'QUALIFICATION' -or !$activity -or $activity.phase -cne 'QUALIFICATION' -or
                $old.identity.pid -ne $view.identity.pid -or $old.identity.started -ne $view.identity.started -or
                $old.familyPool.sha -cne $failed.family.scheduler -or $old.familyPool.workers -ne $failed.family.workers -or
                $old.familyPool.selection -cne $Family.selection -or $view.releaseSelection -cne $Family.selection -or
                (Live-Process $old.standby) -or [IO.File]::Exists($stopFile) -or
                [IO.File]::Exists((Join-Path (Family-SlicePath $Family $failed.family.slice) 'STOP'))) {
                throw 'Не подтверждена прерванная выдача QUALIFICATION для восстановления рейдовой пары.'
            }
        }
        $recovery = @("-Dphantom.academy.cleanupClaim=$Cleanup","-Dphantom.academy.cleanupError=$diagnostic") + $arguments
        if ($eof) { $recovery = @('-Dphantom.academy.cleanupEof=true') + $recovery }
        if ($FamilyRefusalUnit) { $recovery = @("-Dphantom.academy.refusalUnit=$FamilyRefusalUnit") + $recovery }
        Push-Location -LiteralPath $Family.game
        try {
            $answer = @(& $Java @recovery)
            if ($LASTEXITCODE -ne 0 -or $answer -cnotcontains "ACADEMY_CLEANUP_RECOVERED claim=$($pins[1]) credit=NONE") {
                throw 'Не подтверждена изоляция прерванной попытки.'
            }
        } finally { Pop-Location }
        Write-Json (Join-Path $program "family-cleanup-$($failed.token).json") @{
            operation=$failed; recovery=$Cleanup; scheduler=$Family.pool.sha; credit='NONE'; refusalUnit=$FamilyRefusalUnit
        }
        if ($eof) {
            $failed.finished = $true
            $failed.interrupted = 'ABORTED_OWNER_LOST'
            Write-Json $operationFile $failed
        }
        $answer[-1]
        return
    }
    Start-Child $Java $arguments $Family.game 'family072' 'families' @{slice=$slice; previous=$Cursor.pin;
        workers=$Family.pool.workers; scheduler=$Family.pool.sha}
}

function Read-FamilyUse($Family) {
    if (!$Family.useJvm -or ![IO.File]::Exists($Family.delivery)) { return $null }
    $record = Read-Sealed071 $Family.delivery 4096
    $h = $record.header
    $outcomes = Join-Path (Split-Path -Parent $Family.terminal) "family-outcomes-$($Family.selection).tsv"
    if ($h.Count -ne 10 -or $h[0] -cne 'ACADEMY_FAMILY_USE/1' -or $h[1] -cne $Family.selection -or
        $h[2] -cne (Sha $Family.terminal) -or $h[3] -cne (Sha $outcomes) -or $h[4] -cne $Family.consumer -or
        @($h[5..8] | Where-Object { $_ -cnotmatch '^(0|[1-9][0-9]?)$' }).Count -or
        [int]$h[5] -ne ([int]$h[6] + [int]$h[7] + [int]$h[8]) -or $h[9] -cne 'NO_COURSE_CREDIT') {
        throw 'Результат применения тактики не соответствует выбранной программе.'
    }
    Get-FamilyUseTotals $record.body ([int]$h[6]) ([int]$h[7]) ([int]$h[8])
}

function Get-FamilyUseTotals([string]$Body, [int]$Applied, [int]$Fallback, [int]$Unknown) {
    $states = @{APPLIED=0; FALLBACK=0; UNKNOWN=0}
    $seen = @{}
    foreach ($line in $Body.TrimEnd([char]10).Split([char]10) | Select-Object -Skip 1) {
        $row = $line.Split([char]9)
        if ($row.Count -ne 3 -or $row[0] -cnotmatch '^[a-f0-9]{64}$' -or $seen.ContainsKey($row[0]) -or
            $row[1] -cnotin 'APPLIED','FALLBACK','UNKNOWN' -or $row[2] -cnotmatch '^[a-f0-9]{64}$') {
            throw 'Повреждён журнал применения тактики.'
        }
        $seen[$row[0]] = $true
        $states[$row[1]]++
    }
    if ($states.APPLIED -ne $Applied -or $states.FALLBACK -ne $Fallback -or $states.UNKNOWN -ne $Unknown) {
        throw 'Неверный счётчик применения тактики.'
    }
    @{charged=$seen.Count; applied=$states.APPLIED; fallback=$states.FALLBACK; unknown=$states.UNKNOWN}
}

function Start-FamilyUse([string]$Java, $Family) {
    if (!$Family.useJvm -or ![IO.File]::Exists($Family.terminal) -or [IO.File]::Exists($Family.delivery) -or
        (Sha (Join-Path $program 'index.tsv')) -cne $Family.spec.index -or
        (Sha (Join-Path $program 'executor-selection.tsv')) -cne $Family.selection -or
        (Has-Lock (Join-Path $Family.owner 'initial-fit.lock'))) { throw 'Потеряна граница применения тактики.' }
    $arguments = $Family.useJvm + @("$package.AcademyFamilyDispatch072",'--deliver',$run)
    Start-Child $Java $arguments $Family.game 'applyRoles072' 'families'
}

function Test-FamilyBoundary([string]$Stage) {
    $familyTask = 'PHANTOM-ACADEMY-FACTORIZED-COMBAT-MODEL-072'
    $fixture = Plain $Stage
    $parent = Join-Path (Split-Path -Parent $scratch) $familyTask
    if ((Split-Path -Parent $fixture) -cne $parent) { throw 'Проверка семейной границы требует собственного изолята 072.' }
    Confirm-Owner $fixture $familyTask (Split-Path -Leaf $fixture) @{}
    $spec = Read-FamilySchedule ((Read-Text (Join-Path $fixture 'family-schedule.tsv') 1024).TrimEnd([char]10))
    $test = @{owner=$fixture; spec=$spec; cursor=Join-Path $fixture 'cursor.json'; terminal=Join-Path $fixture 'terminal.tsv';
        selection=('e' * 64)}
    $first = @{operation='family072'; releaseSelection=$test.selection; family=@{slice=('family-' + 'a' * 32); previous='-'}}
    $second = @{operation='family072'; releaseSelection=$test.selection; family=@{slice=('family-' + 'b' * 32); previous='-'}}
    if ($spec.recipeIndex -cne $spec.index -and [IO.File]::Exists((Join-Path $fixture "$($first.family.slice)/running.tsv"))) {
        $test.pool = @{workers=4}
        $spec.budget = 16
        $prior = Read-FamilyBoundary $test $first.family.slice
        $live = Read-FamilyActivity $test $first
        if (!$live -or $live.attempts -ne $prior.used) { throw 'Количество попыток первой выдачи не совпало.' }
        Save-FamilyOutcomes $test @{pin='-'} $prior
        Write-Json $test.cursor @{selection=$test.selection; slice=$prior.slice; pin=$prior.pin; journal=$prior.journal}
        $second.family.previous = $prior.pin
        $test.pool.workers = 16
        $prior = Read-FamilyCursor $test
        $spec.budget = 64
        $live = Read-FamilyActivity $test $second
        $after = Read-FamilyBoundary $test $second.family.slice
        Save-FamilyOutcomes $test $prior $after
        $again = Read-FamilyBoundary $test $second.family.slice
        Save-FamilyOutcomes $test $prior $again
        if (!$live -or $live.attempts -ne $after.used -or $again.attempts -ne $prior.attempts + $live.attempts -or
            $after.journal -cne $again.journal) { throw 'Повтор приёмки изменил учёт параллельных заданий.' }
        "ACADEMY_072_PARALLEL_ACCEPT_OK attempts=$($again.attempts) fresh=$($live.attempts) measured=$($live.measured) cursor=$($after.cursor)"
        return
    }
    if ($spec.recipeIndex -cne $spec.index) {
        # The two measured slices used different physical budgets. Reopen each with its own exact limit.
        $spec.budget = 16
        $a = Accept-FamilySlice $test $first
        $restored = Read-FamilyCursor $test
        if ($restored.pin -cne $a.pin -or $restored.journal -cne $a.journal) { throw 'Не восстановлена первая граница.' }
        $refused = $false
        try { $null = Read-FamilyBoundary $test $second.family.slice } catch { $refused = $true }
        if (!$refused) { throw 'Принята выдача с изменившимся бюджетом.' }
        $spec.budget = 10
        $b = Read-FamilyBoundary $test $second.family.slice
        Save-FamilyOutcomes $test $restored $b
        $again = Read-FamilyBoundary $test $second.family.slice
        Save-FamilyOutcomes $test $restored $again
        $failed = @($again.panels.Values | Where-Object { $_[1] -ceq 'PANEL_NOT_ADMITTED' }).Count
        if ($a.used -le 0 -or $b.used -le 0 -or $b.attempts -ne ($a.used + $b.used) -or $b.journal -cne $again.journal -or
            !$failed -or $again.panels.Count -le $a.panels.Count -or $again.complete -or [IO.File]::Exists($test.terminal)) {
            throw 'Не подтверждено продолжение после отклонённой гипотезы.'
        }
        $partial = $again.Clone()
        $partial.complete = $true
        $rejected = $false
        try { Seal-FamilyTerminal $test $partial } catch {
            if ($_.Exception.Message -cne 'Нет итогового прохода для семейства.') { throw }
            $rejected = $true
        }
        if (!$rejected -or [IO.File]::Exists($test.terminal)) { throw 'Незавершённый FIT принят как итоговая выдача.' }
        $empty = Get-FamilyUseTotals 'COUNTER_CHECK' 0 0 0
        $interrupted = 'COUNTER_CHECK' + [char]10 + (@($spec.plan,'UNKNOWN',$again.journal) -join [char]9)
        $charged = Get-FamilyUseTotals $interrupted 0 0 1
        $rejected = $false
        try { $null = Get-FamilyUseTotals $interrupted 1 0 0 } catch { $rejected = $true }
        if ($empty.charged -ne 0 -or $charged.charged -ne 1 -or $charged.applied -ne 0 -or !$rejected) {
            throw 'Неверно учтена прерванная попытка применения роли.'
        }
        'ACADEMY_072_ROLE_ACCOUNTING_OK missingResultCharged=true falseSuccessRejected=true'
        "ACADEMY_072_FAMILY_RECOVERY_OK attempts=$($again.attempts) panels=$($again.panels.Count) failed=$failed changedBudgetRejected=true partialRejected=true credit=NONE"
        return
    }
    $legacyRejected = $false
    try { $null = Read-FamilyBoundary $test $first.family.slice }
    catch { $legacyRejected = $_.Exception.Message -ceq 'Граница семейной очереди расходится с допуском или форматом доказательств.' }
    if (!$legacyRejected) { throw 'Прежняя граница не подтверждает новый маршрут применения штатных бросков.' }
    $test.legacyFixture = $true
    $rejected = $false
    try { $null = Accept-FamilySlice $test $second }
    catch { $rejected = $_.Exception.Message -ceq 'Семейная выдача расходится с предыдущей долговечной границей.' }
    if (!$rejected -or [IO.File]::Exists($test.cursor)) { throw 'Проверка пропуска предыдущей границы не прошла.' }
    $a = Accept-FamilySlice $test $first
    $repeated = Accept-FamilySlice $test $first
    if ($a.pin -cne $repeated.pin -or $a.attempts -ne 1) { throw 'Повтор принятой семейной выдачи изменил счётчик.' }
    $second.family.previous = $a.pin
    $b = Accept-FamilySlice $test $second
    Request-FamilyStop $test $second
    if ($b.attempts -ne 2 -or $b.cursor -ne 2 -or $b.complete -or [IO.File]::Exists($test.terminal) -or (Read-FamilyCursor $test).pin -cne $b.pin -or
        ![IO.File]::Exists((Join-Path (Family-SlicePath $test $second.family.slice) 'STOP'))) {
        throw 'Проверка возобновления и адресного STOP семейной выдачи не прошла.'
    }
    'ACADEMY_072_FAMILY_SUPERVISOR_CHECK_OK attempts=2 skippedBoundaryRejected=true repeatIdempotent=true externalStop=true partialDoesNotAuthorizeNative=true legacyCannotAuthorizeNewPhase=true'
}

function Prepared-ReleaseEvaluator($Prepared, [string]$Segment, $Pins) {
    $execution = Resolve-ReleaseExecution $Prepared $Segment $Pins
    $pin = $execution.evaluator
    $evaluator = @{trainer=$pin; trainer_file="versions/$pin/PhantomCombatTrainer.jar"; dependencies=$Prepared.dependencies;
        evaluatorMode=$true; releaseAuthority=$Pins.authority; releaseSelection=$execution.selection}
    if ((Sha (Trainer-Path $evaluator)) -cne $pin) { throw 'Исторический evaluator изменился после сверки.' }
    $evaluator
}

function Inspect-Release {
    $prepared = Confirm-Prepared
    if (!$ReleaseAuthoritySha -and !$ReleaseVerifierSha) {
        $selected = if ($ReleaseSegment) { Prepared-ForSegment $ReleaseSegment $prepared } else { Confirm-SelectedExecutor071 $prepared }
        "ACADEMY_RELEASE_LEGACY trainer=$($selected.trainer) preparation=$(Sha $preparedPath) segment=$ReleaseSegment"
        return
    }
    $segment = if ($ReleaseSegment) { $ReleaseSegment } else { '-' }
    (Resolve-ReleaseExecution $prepared $segment @{authority=$ReleaseAuthoritySha; verifier=$ReleaseVerifierSha}).record
}

function Inspect-AcceptedRelease {
    $prepared = Confirm-Prepared
    $verifier = Release-Verifier $prepared $ReleaseVerifierSha
    $index = Sha (Join-Path $program 'index.tsv')
    Set-ResourceLimits
    $jvm = Java-Arguments $verifier
    & (Get-Java) @jvm "$package.AcademyReleaseLineage" 'inspect-accepted' $run $ReleaseVerifierSha $index
    if ($LASTEXITCODE -ne 0) { throw "Сверка принятой границы завершилась с кодом $LASTEXITCODE." }
}

function Get-ReleaseStopArguments($Prepared) {
    $launch = Sha $launchPath
    $runtime = Sha $runtimeFile
    $activePath = Join-Path $program 'active.json'
    $active = if (Test-Path -LiteralPath $activePath) { Sha $activePath } else { '-' }
    Confirm-BenchmarkQuiet071 -ReleaseRecovery:([bool]$ReleasePartialStage) -CompletedRelease:(!$ReleasePartialStage)
    if (!$ExpectedStopSha -or (Sha $stopFile) -cne $ExpectedStopSha) { throw 'Изменился подтверждённый STOP Академии.' }
    @($ExpectedStopSha,$launch,$runtime,$active,(Prepared-FileListPin $Prepared.tiles),(Prepared-FileListPin $Prepared.dependencies))
}

function Inspect-VersionedPartial {
    if (!$ReleasePartialStage) { throw 'Для проекции нужен маркированный scratch Академии 072.' }
    $prepared = Confirm-Prepared
    $verifier = Release-Verifier $prepared $ReleaseVerifierSha
    $stopArgs = Get-ReleaseStopArguments $prepared
    $authority = if ($ReleaseAuthoritySha) { $ReleaseAuthoritySha } else { '-' }
    Set-ResourceLimits
    $native = (Java-Arguments $verifier) + @("$package.AcademyReleaseLineage",'inspect-partial-release',$run,$ReleaseVerifierSha,
        $authority) + $stopArgs + @((Plain $ReleasePartialStage))
    & (Get-Java) @native
    if ($LASTEXITCODE -ne 0) { throw "Проекция частичного сегмента завершилась с кодом $LASTEXITCODE." }
}

function Apply-VersionedRelease {
    if (!$ReleaseAuthoritySha -or !$ReleaseIntentSha) { throw 'Для передачи нужны точные SHA authority и намерения.' }
    $prepared = Confirm-Prepared
    $verifier = Release-Verifier $prepared $ReleaseVerifierSha
    $stopArgs = Get-ReleaseStopArguments $prepared
    Set-ResourceLimits
    $native = (Java-Arguments $verifier) + @("$package.AcademyReleaseLineage",'apply-release',$run,$ReleaseVerifierSha,
        $ReleaseAuthoritySha,$ReleaseIntentSha) + $stopArgs
    if ($ReleasePartialStage) { $native += Plain $ReleasePartialStage }
    & (Get-Java) @native
    if ($LASTEXITCODE -ne 0) { throw "Передача версии завершилась с кодом $LASTEXITCODE." }
}

function Apply-Executor071($Prepared) {
    Confirm-BenchmarkQuiet071
    if (!$ExpectedStopSha -or !$CandidateSha -or !$ExpectedBenchmarkSha -or !$AcceptanceSha -or (Sha $stopFile) -cne $ExpectedStopSha) {
        throw 'Для передачи нужны точные pins остановки, сборки, приёмки и замера.'
    }
    $report = Join-Path $module 'docs/phantoms/reports/PHANTOM-ACADEMY-EFFICIENT-GENERALIZED-LEARNING-071.md'
    if ((Sha $report) -cne $AcceptanceSha -or !(Accepted-Gates071 (Read-Text $report 131072) $CandidateSha $ExpectedBenchmarkSha)) {
        throw 'Отчёт не подтвердил K0–K6 для точных trainer и замера.'
    }
    $lease = [IO.File]::Open((Plain $programLock), 'Open', 'ReadWrite', 'None')
    $writer = $null
    try {
        Confirm-BenchmarkQuiet071 -LeasesHeld
        $preparation = Inspect-Preparation071 $CandidateStage $CandidateSha
        $partial = $null
        if ($PartialProofSha -or $PartialCheckpointSha) {
            $pause = Read-PausedBoundary071 -LeasesHeld
            $writer = [IO.File]::Open((Plain (Join-Path $pause.control 'writer.lock')), 'Open', 'ReadWrite', 'None')
            $pause = Read-PausedBoundary071 -LeasesHeld
            $partial = Read-PartialProjection071 $preparation
            if ($pause.checkpoint -cne $PartialCheckpointSha -or $pause.segment -cne $partial.segment -or
                $pause.manifest -cne $partial.manifest -or $pause.completed -cne $partial.jobs -or
                $pause.index -cnotin $partial.before.pin,$partial.after.pin) { throw 'Частичное принятие не соответствует рабочей паузе.' }
            $null = Prepared-ForSegment $pause.segment $Prepared
            $accepted = $partial.after
        } else { $accepted = Read-AcceptedTerminal071 $Prepared }
        $sample = Join-Path $preparation.stage 'benchmark-sample.tsv'
        if ((Sha $sample) -cne $ExpectedBenchmarkSha) { throw 'Pin итогового замера изменился.' }
        $proof = (Verify-Benchmark071) -join "`n"
        if ($proof -cnotmatch ('(?m)^ACADEMY_071_BENCHMARK_VERIFIED proof=' + $ExpectedBenchmarkSha +
            ' matched=[1-9][0-9]* wallImproved=true cpuImproved=true verifiedClosures=NOT_MEASURED\r?$')) {
            throw 'Нет независимо подтверждённого выигрыша wall и CPU.'
        }
        $base = Sha $preparedPath
        if ($partial) {
            $latest = Read-PausedBoundary071 -LeasesHeld
            foreach ($field in 'segment','checkpoint','status','launch','index','manifest') {
                if ($latest[$field] -cne $pause[$field]) { throw 'Изменилась рабочая частичная граница.' }
            }
        }
        if ((Sha $stopFile) -cne $ExpectedStopSha -or (Sha $report) -cne $AcceptanceSha -or
            (!$partial -and (Read-AcceptedTerminal071 $Prepared).pin -cne $accepted.pin) -or (Sha $sample) -cne $ExpectedBenchmarkSha) {
            throw 'Pins изменились во время допуска 071.'
        }
        $body = @('ACADEMY_071_EXECUTOR/1',$base,$CandidateSha,$accepted.header[1],$accepted.pin,$accepted.bodyPin,
            $accepted.header[2],$accepted.header[3],$accepted.header[4],$ExpectedStopSha,$ExpectedBenchmarkSha,$AcceptanceSha) -join "`t"
        $body += "`n"
        $checksum = [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($encoding.GetBytes($body))).ToLowerInvariant()
        $record = $body + "sha256`t$checksum`n"
        if ([IO.File]::Exists($executorFile071) -and (Read-Text $executorFile071 4096) -cne $record) { throw 'Уже записан другой выбор исполнителя.' }
        $version = Join-Path $run "versions/$CandidateSha"
        [void][IO.Directory]::CreateDirectory((Plain $version -MayCreate))
        Copy-Pinned (Join-Path $preparation.stage 'PhantomCombatTrainer.jar') (Join-Path $version 'PhantomCombatTrainer.jar') $CandidateSha
        $recordSelection = { if (![IO.File]::Exists($executorFile071)) { Write-Atomic $executorFile071 $record } }
        if ($partial) { Install-PartialProjection071 $program $partial $recordSelection }
        else { & $recordSelection }
        $null = Confirm-SelectedExecutor071 $Prepared
        "ACADEMY_071_EXECUTOR_SELECTED trainer=$CandidateSha segment=$($accepted.header[1]) index=$($accepted.pin)"
    } finally {
        if ($writer) { $writer.Dispose() }
        $lease.Dispose()
    }
}

function Request-Stop([string]$Control, [switch]$Drain) {
    $owner = Native-Lease $Control
    if (Live-Process $owner) {
        $signal = if ($Drain) { 'drain' } else { 'stop' }
        $path = Join-Path $Control "$signal-$($owner.token)"
        if (![IO.File]::Exists($path)) { Write-Atomic $path ($owner.raw + "`n") }
    }
}

function Confirm-DrainCoordinator {
    $view = Read-Document $runtimeFile
    $launch = Read-Document $launchPath
    if (!$view.drainSupported -or $view.state -cne 'RUNNING' -or !(Live-Process $launch.identity) -or
        $view.identity.pid -ne $launch.identity.pid -or $view.identity.started -ne $launch.identity.started) {
        throw 'Действующий супервизор не подтвердил поддержку штатного завершения очереди.'
    }
    $active = Read-Document (Join-Path $program 'active.json')
    if ($active.segment -cnotmatch '^seg(?:[0-9]{6}|[1-9][0-9]{6,17})$' -or $active.segment -cne $view.segment) {
        throw 'Действующий сегмент не подтверждён.'
    }
    $prepared = Prepared-ForSegment $active.segment (Confirm-Prepared)
    $course = Join-Path $academy "courses/070-$($active.segment)"
    $manifestPath = Join-Path $course 'manifest.tsv'
    $control = Join-Path $run "academy-campaign-$($active.segment)"
    $lease = Native-Lease $control
    if (!$lease -or !(Live-Process $lease) -or !(Has-Lock (Join-Path $control 'writer.lock'))) {
        throw 'Текущий trainer не подтвердил поддержку штатного завершения очереди.'
    }
    $path = Join-Path $control "drain-supported-$($lease.token)"
    if (![IO.File]::Exists($path)) { throw 'У текущей эпохи координатора нет подтверждения DrainProgram.' }
    $capability = Read-Sealed071 $path 512
    $expected = "ACADEMY_071_DRAIN/1`t$($prepared.trainer)`t$(Sha $manifestPath)`t$($lease.raw)"
    if (($capability.header -join "`t") -cne $expected -or (Native-Lease $control).raw -cne $lease.raw) {
        throw 'Подтверждение DrainProgram относится к другой эпохе или манифесту.'
    }
    $control
}

function Segment-Name([long]$Number) {
    if ($Number -le 0) { throw 'Некорректный номер сегмента.' }
    'seg' + $Number.ToString('D6', [Globalization.CultureInfo]::InvariantCulture)
}

function Display-Number($Value) {
    if ([string]::IsNullOrEmpty([string]$Value)) { return '—' }
    ([long]$Value).ToString('N0', [Globalization.CultureInfo]::GetCultureInfo('ru-RU'))
}

function Display-Text($Value) { [Net.WebUtility]::HtmlEncode([string]$Value) }

$script:timeline = [Collections.Generic.List[object]]::new()
$script:progressState = 'STARTING'
$script:progressReason = 'Сверка входов и владельцев процесса.'
$script:releaseSelection = $null
$script:releaseLabel = '—'
$script:releasePlan = $null
$script:familyProgress = $null
$script:familyUse = $null

function Get-FirstPassAttempts($Jobs,$Plan,$Boundary,$Live) {
    if (!$Boundary -or $null -eq $Plan.initialJobs -or !$Plan.nativeHigh -or $null -eq $Jobs -or $Jobs -lt $Plan.initialJobs) { return $null }
    [long]$Boundary.attempts + [long]$script:familyUse.charged + [long]$Live.attempts + ($Jobs - $Plan.initialJobs)
}

# A model plan can span several passes, and a pass can span several executors.
function Read-GroupPassPin {
    try {
        $selection = (Read-Sealed071 (Join-Path $program 'executor-selection.tsv') 4096).header
        $record = Join-Path $program "records/$($selection[2]).tsv"
        if ((Sha $record) -cne $selection[2]) { return $null }
        $release = (Read-Text $record 4096).TrimEnd().Split([char]9)
        $approval = Read-Sealed071 (Join-Path $program "admissions/$($release[14]).tsv") 4096
        if ($approval.pin -cne $release[14] -or $approval.header[8] -cne 'GROUP_PASS_072') { return $null }
        $pin = $approval.header[9]
        $pass = Join-Path $program "admissions/$pin.pass.tsv"
        if ($pin -cnotmatch '^[a-f0-9]{64}$' -or (Sha $pass) -cne $pin) { return $null }
        return $pin
    } catch { return $null }
}

# Count accepted outcomes only in the originally untouched shards of the selected pass.
function Read-GroupAccepted($Index, $Pin = (Read-GroupPassPin)) {
    if (!$Pin) { return $null }
    try {
        $pass = Join-Path $program "admissions/$Pin.pass.tsv"
        $snapshot = Read-Sealed071 (Join-Path $program 'index.tsv') 1048576
        if ($snapshot.header[2] -cne $Index['verifiedProof'] -or $snapshot.header[1] -cne $Index['lastSegment']) { return $null }
        $slots = $snapshot.body.Split([char]10)
        $seen = @{}
        $done = $accepted = 0
        foreach ($line in (Read-Text $pass 32768).TrimEnd().Split([char]10) | Select-Object -Skip 1) {
            $shard,$catalogue,$id,$role = $line.Split([char]9)
            if ($seen[$shard]) { continue }
            $seen[$shard] = $true
            $row = $slots[1 + [int]$shard].Split([char]9)
            if ($row[0] -cne $catalogue) { return $null }
            $stats = $row[2].Split(',')
            $done += [int]$stats[0] - [int]$stats[15]
            $accepted += [int]$stats[4] + [int]$stats[5] + [int]$stats[6]
        }
        if ($done -eq [int]$Index['groupDone'] -and $accepted -le $done) { return $accepted }
    } catch { return $null } # A concurrent index handoff must never stop the course.
}

function Get-GroupProgress($Index,$Segment,$Status,$Accepted) {
    $closed = [int]$Index['groupDone']
    $waiting = 0
    $phases = @()
    $live = $null
    if ($Segment -cmatch '^seg([0-9]+)$' -and [long]$Matches[1] -eq (1 + [long]$Index['lastSegment'])) {
        if ($script:componentPass -and $Status.ContainsKey('completed')) { $live = $Status }
        foreach ($key in $Status.Keys) {
            if (!$script:componentPass -and $key -cmatch '^strata/(.+)$' -and $Matches[1] -cnotin 'RUNNING','INCONCLUSIVE_BUDGET') {
                $closed += [int]$Status[$key]
                if ($key -ceq 'strata/BLIND_VERIFIED') { $waiting += [int]$Status[$key] }
            }
            if ($key -cmatch '^objective/(gb_[^/]+)/state$') {
                $eligible = [int]$Status["objective/$($Matches[1])/stageEligible"]
                $label = switch -Regex ($Status[$key]) {
                    '^FIT$' { 'Обучение' }
                    '^QUALIFICATION$' { 'Квалификация' }
                    '^(BLIND|PREVIOUS)_' { 'Слепая проверка' }
                }
                if ($label) { $phases += "$label · $eligible / 24" }
            }
        }
    }
    $rejected = if ($null -ne $Accepted) { $closed - $Accepted - $waiting } else { '—' }
    @{done=$closed; accepted=($Accepted ?? '—'); waiting=$waiting; rejected=$rejected; phases=($phases | Sort-Object) -join ' · '; live=$live}
}

function Read-Coverage072($Index, [string]$Path) {
    $proof = Read-Sealed071 $Path 16384
    $rows = $proof.body.TrimEnd().Split([char]10)
    $values = $rows[-1].Split([char]9)
    if ($rows.Count -ne 8 -or $proof.header[0] -cne 'ACADEMY_TRANSFER_RESULT/1' -or $proof.header[1] -cnotmatch '^[0-9a-f]{64}$' -or
        $values.Count -ne 12 -or $values[0] -cne 'COVERAGE' -or ($values[1] -cne (Sha (Join-Path $program 'index.tsv')) -and !($script:componentPass -and
            $proof.pin -ceq '271de43e1cd1467b7a191cbb11b5ae7abece0c787f7bab0032bb749ed1643704')) -or
        $values[2] -cne (Sha (Join-Path $program 'family-outcomes-e397409fb472aaf6c0a7a235370dd4885dfbdbf93774b389811e3794e36e11c2.tsv')) -or
        $values[5] -cne $Index['baseTotal'] -or ($values[3..11] -cnotmatch '^[0-9]{1,8}$').Count -or
        [int]$values[3] -le 0 -or [int]$values[4] -gt [int]$values[3] -or ([int]$values[6] + [int]$values[7]) -gt [int]$values[5] -or
        [int]$values[8] -gt [int]$values[5] -or [int]$values[9] -gt [int]$values[8] -or $values[10] -ne '6' -or $values[11] -ne '6') {
        throw 'Снимок компонентов не соответствует принятому индексу или проверке переноса.'
    }
    $receipts = @{}
    foreach ($row in $rows[1..6]) {
        if ($row -cnotmatch '^[^\t]+\^([0-9a-f]{64})\t([0-9a-f]{64})\ttrue$' -or $receipts.ContainsKey($Matches[1])) {
            throw 'Повтор или неверное свидетельство переноса.'
        }
        $receipts[$Matches[1]] = $Matches[2]
    }
    @{families=$values[3]; confirmed=$values[4]; total=$values[5]; partial=$values[6]; blocked=$values[8]; basic=$values[9]
        matched=$values[10]; sample=$values[11]; pin=$proof.pin; scope=$proof.header[1]; receipts=$receipts}
}

function Render-Coverage072($Index,$Coverage) {
    if (!$Index['baseTotal']) { return '' }
    $closed = [long]$Index['direct'] + [long]$Index['transfer'] + [long]$Index['neutral'] + [long]$Index['exactStock']
    $details = '<small>Для текущего индекса ещё нет проверенного снимка переноса.</small>'
    if ($Coverage -and $Coverage.total -eq $Index['baseTotal']) {
        $percent = (100.0 * [int]$Coverage.confirmed / [int]$Coverage.families).ToString('F2',[Globalization.CultureInfo]::GetCultureInfo('ru-RU'))
        $details = @"
<h2>Подтверждено семейств механик <b>$percent%</b></h2>
<progress value="$($Coverage.confirmed)" max="$($Coverage.families)" aria-label="Подтверждённые семейства механик"></progress>
<section><div>Семейства<b>$($Coverage.confirmed) / $($Coverage.families)</b></div><div>Частичное покрытие<b>$(Display-Number $Coverage.partial)</b></div>
<div>Есть препятствия<b>$(Display-Number $Coverage.blocked)</b></div><div>Из них зависят от урона базовой атаки<b>$(Display-Number $Coverage.basic)</b></div></section>
<p>Перенос двух правил выполнения атаки на новые сцены подтверждён в $($Coverage.matched) / $($Coverage.sample) проверках PvE и PvP.</p>
<small>Частичное покрытие означает, что для комбинации есть проверенные компоненты. Другие компоненты могут блокировать её. Эти числа пересекаются.</small>
"@
    }
    return @"
<article class="summary" id="coverage072"><small>АКАДЕМИЯ 072 · ЧТО ПОДТВЕРЖДЕНО</small>
$details
<p>Полностью закрыто комбинаций по индексу <b>$(Display-Number $closed) / $(Display-Number $Index['baseTotal'])</b>. В базе <b>$(Display-Number $Index['baselineRows'])</b> строк знаний.</p>
<small>Каталог описывает варианты применения знаний. Одно правило можно использовать во многих вариантах. Число комбинаций не задаёт количество боёв.</small></article>
"@
}

function Render-FamilyProgress($State,$Now,$Jobs,$Plan,$Boundary,$Live,$History,$Segment,$Index,$Group) {
    if ($Index -and $Index['groupTotal']) {
        $total = [int]$Index['groupTotal']
        $closed = $Group.done
        $percent = ($closed * 100.0 / $total).ToString('F2',[Globalization.CultureInfo]::GetCultureInfo('ru-RU')) + '%'
        $attempts = [long]$Index['groupJobs'] + $Jobs - [long]$Index['jobs']
        $speed = '0 / ч'
        $forecast = if ($State -ceq 'GROUP_PASS_EXHAUSTED') { 'Завершён' } else { 'Приостановлен' }
        if ($State -ceq 'RUNNING') {
            $speed = 'Сбор данных'
            $forecast = if ($script:componentPass) { 'После приёмки сегмента' } else { 'Ожидание закрытых целей' }
            $epoch = $Now.ToUnixTimeSeconds()
            $samples = @($History | Where-Object {
                $Group.pin -and $_.pass -ceq $Group.pin -and $null -ne $_.groupDone -and $_.at -le $epoch
            })
            $first = $samples | Where-Object { $_.at -ge $epoch - 900 } | Select-Object -First 1
            if ($first -and $epoch - $first.at -ge 60 -and $Jobs -ge $first.jobs) {
                $speed = "$([Math]::Round(3600.0 * ($Jobs - $first.jobs) / ($epoch - $first.at),1)) / ч"
            }
            $base = $samples | Select-Object -First 1
            # Anchor the projection at the latest increase in completed targets.
            $milestone = $samples | Where-Object { $_.groupDone -eq $closed } | Select-Object -First 1
            if ($closed -eq $total) { $forecast = 'Приёмка сегмента' }
            if ($milestone -and $closed -gt $base.groupDone -and $closed -lt $total) {
                $seconds = ($total - $closed) * ($milestone.at - $base.at) / ($closed - $base.groupDone)
                $remaining = $milestone.at + $seconds - $epoch
                $forecast = if ($remaining -gt 0) { '≈ ' + $Now.AddSeconds($remaining).ToString('dd.MM.yyyy HH:mm') }
                    else { 'Уточнение после приёмки' }
            }
        }
        $phases = if ($Group.phases) { "<p>Зачтённые пары по активным целям<br>$(Display-Text $Group.phases)</p>" }
        $label = 'ВТОРОЙ ПРОХОД · ГРУППОВЫЕ БОИ PvE'
        if ($script:componentPass) {
            $label = 'ТРЕТИЙ ПРОХОД · ПЕРЕНОС МЕХАНИК PvE И PvP'
            if ($script:preFitPass) { $label = 'ЧЕТВЁРТЫЙ ПРОХОД · ПЕРЕНОС ОЦЕНОК ДО FIT · PvE' }
            if ($script:jointPass) { $label = 'ПЯТЫЙ ПРОХОД · СОВМЕСТНЫЕ ПРОВЕРКИ · PvE' }
            if ($script:fieldPass) { $label = 'ШЕСТОЙ ПРОХОД · СЦЕНЫ ПО БОЯМ ФАНТОМОВ · PvE' }
            if ($script:actionPass) { $label = 'СЕДЬМОЙ ПРОХОД · УРОН И ВЫБОР ДЕЙСТВИЯ · PvE' }
            if ($script:soulshotPass) { $label = 'ВОСЬМОЙ ПРОХОД · УРОН С ЗАРЯДОМ ДУШИ · PvE' }
            $phases = '<p>Цели обновляются после приёмки сегмента. Снимок семейств сделан перед проходом.</p>'
            $s = $Group.live
            if ($s) {
                $phases += "<section><div>Наблюдений в сегменте<b>$(Display-Number $s['components/assignedBlocks'])</b></div><div>Заданий в работе<b>$([int]$s.inFlight)</b></div><div>Строк после BLIND до приёмки<b>$([int]$s.qualified)</b></div></section>"
                if ($s.ContainsKey('components/verifiedTransfers')) {
                    $blind = [int]$s['components/active/BLIND_EFFECT'] + [int]$s['components/active/PREVIOUS_EFFECT']
                    $phases += "<p>Сейчас в работе · FIT $([int]$s['components/active/FIT']) · QUALIFICATION $([int]$s['components/active/QUALIFICATION']) · BLIND и сравнение $blind.</p>"
                    $phases += "<p>Перенос числовой оценки в этом сегменте · предложено $([int]$s['components/donorProposals']) · подтверждено $([int]$s['components/verifiedTransfers']). Повторное использование правил атаки учитывается отдельно.</p>"
                    if ($script:preFitPass) {
                        $phases += "<p>Возвратов к полному обучению в сегменте · $([int]$s['components/preFitFallbacks']). Независимые проверки сохранены.</p>"
                    }
                }
            }
        }
        return @"
<article class="summary"><small>$label · $(Display-Text $Segment)</small>
<h2>Прогресс прохода <b>$percent</b></h2>
<progress value="$closed" max="$total" aria-label="Закрытые цели прохода"></progress>
<section><div>Закрыто целей<b>$closed / $total</b></div><div>Выполнено заданий<b>$(Display-Number $attempts)</b></div>
<div>Текущий темп<b id="rate">$speed</b></div><div>Прогноз прохода<b id="forecast">$forecast</b></div></section>
<section><div>Принято целей<b>$($Group.accepted)</b></div><div>Отклонено<b>$($Group.rejected)</b></div>
<div>До приёмки<b>$($Group.waiting)</b></div><div>Строк знаний в базе<b>$(Display-Number $Index['baselineRows'])</b></div></section>
$phases
<small>Полоса учитывает завершённые проверки текущего сегмента, включая отказы. «До приёмки» — цели, прошедшие BLIND. Темп за 15 минут, прогноз по закрытым целям.</small></article>
"@
    }
    $done = Get-FirstPassAttempts $Jobs $Plan $Boundary $Live
    $budget = $Plan.nativeHigh
    $left = $null
    $percent = '—'
    $bar = ''
    if ($null -ne $done) {
        $left = [Math]::Max(0L, [long]$budget - $done)
        $percent = ($done * 100.0 / $budget).ToString('F2',[Globalization.CultureInfo]::GetCultureInfo('ru-RU')) + '%'
        $bar = ' value="' + [Math]::Min([long]$budget,[long]$done) + '" max="' + $budget + '"'
    }
    if ($State -ceq 'INITIAL_RESERVATIONS_EXHAUSTED') {
        $families = ''
        if ($Boundary.complete -and $Boundary.panels) {
            $accepted = 0
            $calibrated = 0
            foreach ($panel in $Boundary.panels.Values) {
                if ($panel[0] -cne 'BLIND') { continue }
                if ($panel[1] -ceq 'ACCEPTED') { $accepted++ }
                if ($panel[1] -ceq 'COHORT_CALIBRATED') { $calibrated++ }
            }
            $families = "<p>Принято семейств — $accepted из $($Boundary.panels.Count). Откалибровано групп — $calibrated. Эти результаты учитываются отдельно от строк знания.</p>"
        }
        return @"
<article class="summary"><small>ПЕРВЫЙ ПРОХОД · ЗАВЕРШЁН</small>
<h2>Расход верхней сметы <b>$percent</b></h2>
<progress$bar aria-label="Расход сметы первого прохода"></progress>
<section><div>Попыток по смете<b>$(Display-Number $done) / $(Display-Number $budget)</b></div>
<div>Не использовано<b>$(Display-Number $left)</b></div>
<div>Текущий темп<b id="rate">0 / ч</b></div><div>Первый проход<b id="forecast">Завершён</b></div></section>
<p>Очередь первого прохода пуста. Часть проверок завершилась досрочно. Для продолжения нужен новый план проверок.</p>
<p>Строк знания в принятой базе — $(Display-Number $Index['baselineRows']). Ключей без принятой строки — $(Display-Number $Index['baselineConflicts']).</p>
<small>Сюда входят и отклонённые гипотезы без альтернатив. После QUALIFICATION требуется независимая проверка BLIND.</small>
$families</article>
"@
    }
    $running = $State -cin 'FAMILY_RUNNING','RUNNING'
    $speed = if ($running) { 'Сбор данных' } else { '0 / ч' }
    $forecast = if ($running) { 'Сбор данных' } else { 'Прогноз приостановлен' }
    $epoch = $Now.ToUnixTimeSeconds()
    $rates = foreach ($window in 900,3600,86400) {
        $first = $History | Where-Object { $_.at -ge $epoch - $window -and $_.plan -ceq $Plan.pin -and $null -ne $_.native } | Select-Object -First 1
        if ($null -ne $done -and $first -and $epoch - $first.at -ge 60 -and $done -ge $first.native) {
            [Math]::Round(3600.0 * ($done - $first.native) / ($epoch - $first.at),1)
        } else { '—' }
    }
    if ($running -and $null -eq $done) {
        $speed = 'Нет данных'
        $forecast = 'Ожидание данных'
    } elseif ($running -and $rates[0] -ne '—') {
        $speed = "$($rates[0]) / ч"
        if ($rates[0] -gt 0 -and $left -gt 0) {
            $hours = $left / $rates[0]
            $forecast = "≈ $([Math]::Ceiling($hours)) ч · " + $Now.AddHours($hours).ToString('dd.MM.yyyy HH:mm')
        } elseif (!$left) { $forecast = 'Смета исчерпана' }
        else { $forecast = 'Нет прироста' }
    }
    $stage = if ($Segment -cmatch '^seg([0-9]+)$') { "СЕГМЕНТ $([long]$Matches[1])" }
        elseif ($Live) { "$(Display-Text $Live.phase) · КУРСОР $(Display-Number $Live.cursor)" }
        elseif ($Boundary -and !$Boundary.complete) { "$(Display-Text $Boundary.phase) · КУРСОР $(Display-Number $Boundary.cursor)" }
    $detail = if ($null -eq $done) {
        'Для расчёта прогресса требуется подтверждение исходного счётчика и текущих результатов.'
    } elseif ($Live) {
        "Принято $(Display-Number ($done - [long]$Live.attempts)). В выдаче $($Live.attempts) попыток, из них измерено $($Live.measured), прервано $($Live.aborted). JVM занято $($Live.active) из $($Live.workers)."
    } else { "На семейном этапе выполнено $(Display-Number $Boundary.attempts) попыток." }
    @"
<article class="summary"><small>ПЕРВЫЙ ПРОХОД$(if ($stage) { " · $stage" }) · Нативная работа</small>
<h2>Общий прогресс <b>$percent</b></h2>
<progress$bar aria-label="Расход сметы первого прохода"></progress>
<section><div>Попыток по смете<b>$(Display-Number $done) / $(Display-Number $budget)</b></div>
<div>До лимита сметы<b>$(Display-Number $left)</b></div>
<div>Текущий темп<b id="rate">$speed</b></div><div>Прогноз первого прохода<b id="forecast">$forecast</b></div></section>
<p>$detail</p>
<small>Попыток в час за 15 мин / 1 ч / 24 ч · $($rates -join ' / ')<br>
Процент показывает расход верхней сметы. Прогноз до лимита по последним 15 минутам включает паузы. Проверки могут завершиться раньше. Квалификация знаний учитывается отдельно.</small></article>
"@
}

function Write-Progress([string]$State, [string]$Reason, [string]$Segment, $Status, $Index, $Coordinator, $Cpu, [int]$PauseCount, [switch]$PreviewOnly, [DateTimeOffset]$PreviewAt) {
    $script:progressState = $State
    $script:progressReason = $Reason
    if ($null -eq $Index) { $Index = @{} }
    if ($null -eq $Status) { $Status = @{} }
    $now = if ($PreviewOnly -and $PSBoundParameters.ContainsKey('PreviewAt')) { $PreviewAt } else { [DateTimeOffset]::Now }
    $resolved = $null
    $remaining = $null
    $worldJobs = $null
    $old = $Segment -ceq '069-course069a'
    if ($Index.Count -gt 0) {
        $resolved = [long]$Index['direct'] + [long]$Index['transfer'] + [long]$Index['neutral'] + [long]$Index['exactStock']
        $remaining = [long]$Index['baseTotal'] - $resolved
        $worldJobs = [long]$Index['jobs']
        if (!$old -and $Segment -match '^seg([0-9]+)$' -and [long]$Matches[1] -gt [long]$Index['lastSegment']) {
            $worldJobs += [long]$Status['completed']
        }
    } elseif ($old -and $Status.Count -gt 0) { $worldJobs = [long]$Status['completed'] }
    $epoch = $now.ToUnixTimeSeconds()
    while ($script:timeline.Count -gt 0 -and $script:timeline[0].at -lt $epoch - 86410) { $script:timeline.RemoveAt(0) }
    $native = Get-FirstPassAttempts $worldJobs $script:releasePlan $script:familyProgress $script:familyActivity
    $passProgress = if ($Index['groupTotal']) {
        $pin = if ($PreviewOnly) { $Index['passPin'] } else { Read-GroupPassPin }
        $accepted = if ($PreviewOnly) { $Index['groupAccepted'] } else { Read-GroupAccepted $Index $pin }
        $progress = Get-GroupProgress $Index $Segment $Status $accepted
        $progress.pin = $pin
        $progress
    }
    $changed = $passProgress.pin -and ($script:timeline.Count -eq 0 -or $script:timeline[-1].pass -cne $passProgress.pin -or
        $script:timeline[-1].groupDone -ne $passProgress.done)
    if ($null -ne $worldJobs -and ($changed -or $script:timeline.Count -eq 0 -or $epoch - $script:timeline[-1].at -ge 240 -or
        ($null -ne $native -and ($null -eq $script:timeline[-1].native -or $epoch - $script:timeline[-1].at -ge 60)))) {
        $script:timeline.Add(@{at=$epoch; jobs=$worldJobs; resolved=$resolved; products=$Index['verified']; native=$native; plan=$script:releasePlan.pin
            groupDone=$passProgress.done; pass=$passProgress.pin; component=[bool]$script:componentPass})
        if (!$PreviewOnly) { Write-Json (Join-Path $program 'rates.json') @($script:timeline.ToArray()) }
    }
    $speeds = foreach ($window in 3600,86400) {
        $first = $script:timeline | Where-Object { $_.at -ge $epoch - $window } | Select-Object -First 1
        if ($first -and $epoch - $first.at -ge 60 -and $worldJobs -ge $first.jobs) {
            [Math]::Round(($worldJobs - $first.jobs) * 3600 / ($epoch - $first.at), 1)
        } else { '—' }
    }
    $eta = 'Недостаточно измерений для оценки.'
    $resolutionSpeed = '—'
    $firstUseful = $script:timeline | Where-Object { $null -ne $_.resolved } | Select-Object -First 1
    if ($firstUseful -and $epoch - $firstUseful.at -ge 1800 -and $resolved -ge $firstUseful.resolved) {
        $gain = $resolved - $firstUseful.resolved
        $resolutionSpeed = [Math]::Round($gain * 3600 / ($epoch - $firstUseful.at), 2)
        if ($gain -ge 20 -and $remaining -gt 0 -and $Index['driverGaps'] -eq '0') {
            $halfway = $firstUseful.at + ($epoch - $firstUseful.at) / 2
            $middle = $script:timeline | Where-Object { $_.at -ge $halfway -and $null -ne $_.resolved } | Select-Object -First 1
            if ($middle -and $epoch - $middle.at -ge 900 -and $middle.at - $firstUseful.at -ge 900 -and
                $middle.resolved - $firstUseful.resolved -ge 10 -and $resolved - $middle.resolved -ge 10) {
                $earlyRate = 3600.0 * ($middle.resolved - $firstUseful.resolved) / ($middle.at - $firstUseful.at)
                $lateRate = 3600.0 * ($resolved - $middle.resolved) / ($epoch - $middle.at)
                $high = [Math]::Max($earlyRate, $lateRate)
                $lowRate = [Math]::Min($earlyRate, $lateRate)
                if ($high / $lowRate -le 3) {
                    $lowerDays = [Math]::Round($remaining / (24 * $high), 1)
                    $upperDays = [Math]::Round($remaining / (24 * $lowRate), 1)
                    $eta = "При сохранении темпа двух последних окон ориентир составляет $lowerDays–$upperDays суток."
                }
            }
        }
    }
    $total = if ($Index['baseTotal']) { $Index['baseTotal'] } else { 319108 }
    $percent = if ($null -ne $resolved) { ' (' + [Math]::Round($resolved * 100.0 / [long]$total, 3) + '%)' } else { '' }
    $drive = [Math]::Round([IO.DriveInfo]::new('D').AvailableFreeSpace / 1GB, 1)
    $cpuText = if ($null -ne $Cpu -and $Cpu -ge 0) { "$([Math]::Round($Cpu, 1))%" } else { '—' }
    $coordinatorText = if ($Coordinator) { $Coordinator.Id } else { '—' }
    $actions = if ($old) { $Status['nativeActions'] } else { $Index['actions'] }
    $components = if ($old) { $Status['components/settled'] } else { $Index['nativeComponents'] }
    $verifiedStage = if ($old) { $Status['qualified'] } else { $Index['baselineRows'] }
    $fitJobs = if ($old) { $Status['partition/FIT'] } else { $Index['fitJobs'] }
    $qualJobs = if ($old) { $Status['partition/QUALIFICATION'] } else { $Index['qualJobs'] }
    $blindJobs = if ($old -and $Status.Count -gt 0) {
        ($Status.Keys | Where-Object { $_ -match '^partition/(BLIND|PREVIOUS)_' } | ForEach-Object { [long]$Status[$_] } | Measure-Object -Sum).Sum
    } else { $Index['blindJobs'] }
    $stamp = $now.ToString('yyyy-MM-dd HH:mm:ss zzz')
    $checkpoint = Display-Text $Status['checkpoint']
    $oldHint = if ($old) { 'Показаны счётчики действующего 069. Накопительный разбор начнётся после проверки его терминального журнала.' } else { '' }
    $modelPlan = Render-ReleaseModelPlan $script:releasePlan
    if ($script:familyProgress) {
        $familyPhase = Display-Text $script:familyProgress.phase
        $modelPlan += "<p>Семейная очередь $familyPhase · выполнено физических попыток $($script:familyProgress.attempts).</p>"
        if ($script:familyUse) {
            $delivery = $script:familyUse
            $modelPlan += "<p>Применено квалифицированных ролей в изолированной Академии $($delivery.applied). Штатное поведение или отказ $($delivery.fallback). Неизвестный исход $($delivery.unknown). Из резерва FIT списано $($delivery.charged) попыток без зачёта целей.</p>"
        }
        if ($script:familyProgress.panels) {
            $observations = $script:familyProgress.panels
            $last = foreach ($panel in $observations.Values) { "$($panel[0]) · $($panel[1])" }
            $modelPlan += "<h3>Последнее решение по каждому из $($observations.Count) посещённых семейств</h3><ul>"
            foreach ($group in $last | Group-Object | Sort-Object Name) {
                $modelPlan += "<li>$(Display-Text $group.Name) — $($group.Count)</li>"
            }
            $modelPlan += '</ul><p>Отклонённые гипотезы сохраняют штатное поведение. Закрытие цели требует проверки всех обязательств.</p>'
        }
        $eta = "Ориентир на принятой границе плана $($script:releasePlan.etaLow)–$($script:releasePlan.etaHigh) ч. Текущий сквозной темп требует измерений."
        if ($script:releasePlan.phaseHigh) {
            $eta = "Первый проход по смете $($script:releasePlan.etaLow)–$($script:releasePlan.etaHigh) ч. Срок полной квалификации неизвестен."
            $reserveText = 'Остаток резерва неизвестен.'
            if ($script:releasePlan.initialJobs -and [long]$Index['jobs'] -ge $script:releasePlan.initialJobs) {
                $unused = [long]$script:releasePlan.nativeHigh - $script:familyProgress.attempts - [long]$script:familyUse.charged - ([long]$Index['jobs'] - $script:releasePlan.initialJobs)
                $reserveText = if ($unused -ge 0) { "В раздельном резерве осталось $unused попыток." } else { 'Раздельный резерв исчерпан.' }
            }
            $modelPlan += "<p>$reserveText Запланировано $($script:releasePlan.modelHigh) модельных входов. Остаток пересчётов без подтверждённого снимка неизвестен.</p>"
        }

    }
    $axes = @('class/','level/','pveTeam/','pvpTeam/','domain/','loadout/' | ForEach-Object {
        $prefix = $_
        @($Status.Keys | Where-Object { $_.StartsWith($prefix, [StringComparison]::Ordinal) }).Count
    })
    $coverage = $null
    if (!$PreviewOnly -and $Index['baseTotal']) {
        try { $coverage = Read-Coverage072 $Index (Join-Path $academy 'coverage072.tsv') }
        catch { $coverage = $null } # A missing or superseded report must never stop a course.
    }
    $coveragePanel = Render-Coverage072 $Index $coverage
    $summary = Render-FamilyProgress $State $now $worldJobs $script:releasePlan $script:familyProgress $script:familyActivity $script:timeline $Segment $Index $passProgress
    $workerMask = if ($script:familyActivity.limit -gt 8) { '0xFFFF' } else { '0xFF' }
    $workerText = if ($script:familyActivity) { "$($script:familyActivity.active) / $($script:familyActivity.limit)" }
        else { "$(Display-Number $Status['inFlight']) / $(Display-Number ($Status['workerLimit'] ?? 4))" }
    $monitorText = $PID
    if ($State -cin 'INITIAL_RESERVATIONS_EXHAUSTED','GROUP_PASS_EXHAUSTED') {
        $eta = 'Первый проход завершён. Срок полной квалификации неизвестен.'
        $monitorText = 'завершён'
        $workerText = '0 / —'
    }
    $evidence = ''
    if ($Segment -match '^seg[0-9]+$' -and $null -ne $Status['qualified']) {
        $evidence = @"
<article><h2>Результаты сегмента $(Display-Text $Segment)</h2><dl>
<dt>Бои до конца отведённого времени · TIMEOUT</dt><dd>$(Display-Number ($Status['outcome/TIMEOUT'] ?? 0))</dd>
<dt>Зачтено пар для сравнения / из них с TIMEOUT</dt><dd>$(Display-Number $Status['pairs/credited']) / $(Display-Number $Status['pairs/withTimeout'])</dd>
<dt>Строк знания сегмента после BLIND</dt><dd>$(Display-Number $Status['qualified'])</dd>
<dt>Строк знания в принятой базе</dt><dd>$(Display-Number $Index['baselineRows'])</dd></dl>
<small>TIMEOUT означает, что бой дошёл до конца окна наблюдения. Пара может дать полезное сравнение, даже если победителя нет. Для зачёта знания нужны обучение, квалификация и независимая проверка. Счётчики сегмента и принятой базы не суммируются.</small></article>
"@
    }
    $page = @"
<!doctype html>
<!-- PhantomWorld Academy 070 -->
<html lang="ru"><head><meta charset="utf-8"><meta http-equiv="refresh" content="20">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Академия фантомов</title>
<style>body{font:16px/1.55 system-ui,sans-serif;margin:0;background:#eef2f1;color:#142925}main{max-width:930px;margin:auto;padding:2rem 1rem}
h1{margin:.35em 0}h2{font-size:1.2rem}article{background:white;border:1px solid #bdcdca;border-radius:.8rem;padding:1.15rem;margin:1rem 0}
strong[data-state]{display:inline-block;background:#dceae4;padding:.2rem .6rem;border-radius:.3rem}strong[data-state^="BLOCKED"],strong[data-state="STALE"]{background:#ffded3}
dl{display:grid;grid-template-columns:minmax(12rem,2fr) auto;gap:.45rem .85rem;margin:0}dt,dd{margin:0}dd{text-align:right;font-variant-numeric:tabular-nums}
small{overflow-wrap:anywhere;color:#405855}code,p,dd{overflow-wrap:anywhere}
.summary{border-top:4px solid #15725d;font-variant-numeric:tabular-nums}.summary h2{font-size:1.45rem;margin:.35rem 0}
.summary h2 b{float:right;color:#10664f}progress{width:100%;height:1rem;accent-color:#15725d}
section{display:grid;grid-template-columns:1.2fr .8fr 1fr 1.6fr;gap:1rem;margin-top:1rem;color:#405855}
section b{display:block;font-size:1.12rem;color:#123e35}details>summary{cursor:pointer;font-weight:600;padding:.5rem}
@media(max-width:720px){section{grid-template-columns:1fr 1fr}dl{grid-template-columns:minmax(0,1.5fr) minmax(0,1fr)}main{padding:.8rem}.summary h2{font-size:1.15rem}}
</style></head>
<body><main><h1>Академия фантомов</h1>
<strong id="state" data-state="$(Display-Text $State)">$(Display-Text $State)</strong>
<p>$(Display-Text $Reason)</p><small id="beat" data-epoch="$epoch">Обновлено $stamp · $($now.UtcDateTime.ToString('HH:mm:ss')) UTC · программа 070 · $(Display-Text $Segment)</small>
$coveragePanel
$summary
$evidence
<article><h2>Удовлетворено исходных обязательств $(Display-Number $resolved) / $(Display-Number $total)$percent</h2>
<p>Счётчики учитывают подтверждённые результаты после приёмки сегмента. $oldHint</p>
<dl><dt>Комбинаций без полного подтверждения</dt><dd>$(Display-Number $remaining)</dd>
<dt>Попробовано / измерено нативно</dt><dd>$(Display-Number $Index['attempted']) / $(Display-Number $Index['measured'])</dd>
<dt>Прямое доказательство / подтверждённый перенос</dt><dd>$(Display-Number $Index['direct']) / $(Display-Number $Index['transfer'])</dd>
<dt>Точные обязательства / компоненты по stock</dt><dd>$(Display-Number $Index['exactStock']) / $(Display-Number $Index['exactStockProducts'])</dd>
<dt>Нейтральные / открытые / неразрешённые пробелы</dt><dd>$(Display-Number $Index['neutral']) / $(Display-Number $Index['open']) / $(Display-Number $Index['driverGaps'])</dd>
<dt>Независимые контрольные сцены</dt><dd>$(Display-Number $Index['holdoutsVerified']) / 26</dd>
<dt>Продукты / проверено / отклонено / пробелы</dt><dd>$(Display-Number $Index['products']) / $(Display-Number $Index['verified']) / $(Display-Number $Index['rejected']) / $(Display-Number $Index['productGaps'])</dd>
<dt>Продуктов в FIT / QUAL / BLIND</dt><dd>$(Display-Number $Index['fit']) / $(Display-Number $Index['qual']) / $(Display-Number $Index['blind'])</dd></dl></article>
<details><summary>Задания и темп принятых сегментов</summary><article><dl>
<dt>Фактически выполнено заданий</dt><dd>$(Display-Number $worldJobs)</dd>
<dt>В текущем сегменте / внутренний предел</dt><dd>$(Display-Number $Status['completed']) / $(Display-Number $Status['workBudget'])</dd>
<dt>Заданий FIT / QUAL / BLIND</dt><dd>$(Display-Number $fitJobs) / $(Display-Number $qualJobs) / $(Display-Number $blindJobs)</dd>
<dt>Строк знания по текущей оценке</dt><dd>$(Display-Number $verifiedStage)</dd>
<dt>Ключей без принятой строки, включая отклонённые без альтернатив</dt><dd>$(Display-Number $Index['baselineConflicts'])</dd>
<dt>Нативных действий / компонентов</dt><dd>$(Display-Number $actions) / $(Display-Number $components)</dd>
<dt>Охват текущего сегмента по классам / уровням</dt><dd>$($axes[0]) из 103 / $($axes[1]) из 85</dd>
<dt>Сочетаний размеров PvE / PvP, доменов и комплектов</dt><dd>$($axes[2]) / $($axes[3]) / $($axes[4]) / $($axes[5])</dd>
<dt>Заданий в час за окно 1 ч / 24 ч</dt><dd>$($speeds[0]) / $($speeds[1])</dd>
<dt>Разобранных целей в час</dt><dd>$resolutionSpeed</dd></dl>
<p>$eta</p></article></details>
<details><summary>План модели и результаты семейств</summary>
$modelPlan
</details><details><summary>Процессы, ресурсы и контрольная точка</summary><article><dl>
<dt>Выбранный исполнитель</dt><dd>$(Display-Text $script:releaseLabel)</dd>
<dt>Монитор / координатор PID</dt><dd>$monitorText / $coordinatorText</dd>
<dt>В работе / предел исполнителей</dt><dd>$workerText</dd>
<dt>Общий CPU / маска / приоритет</dt><dd>$cpuText / $workerMask / BelowNormal</dd>
<dt>Свободно на диске D / ресурсных пауз</dt><dd>$drive ГиБ / $PauseCount</dd></dl>
<p><small>Контрольная точка <code>$checkpoint</code></small></p>
<p><small>Остановка через <code>Invoke-CombatAcademy070.ps1 StopProgram</code>. Снимок <code>$(Display-Text (Join-Path $program 'progress.tsv'))</code>.</small></p></article>
</details></main><script>
const state = document.getElementById('state');
const beat = Number(document.getElementById('beat').dataset.epoch);
if (/^(WAITING|RUNNING|FAMILY_RUNNING|VERIFY|EVALUATE|ADOPT|PAUSED_RESOURCES|STARTING|STOPPING)/.test(state.dataset.state) && Date.now()/1000-beat > 90) {
  state.dataset.state='STALE'; state.textContent='STALE · монитор давно не обновлял файл';
  if (document.getElementById('rate')) {
    document.getElementById('rate').textContent='Нет данных';
    document.getElementById('forecast').textContent='Прогноз приостановлен';
  }
}

</script></body></html>
"@
    if ($PreviewOnly) { return $page }
    if ([IO.File]::Exists($html) -and (Read-Text $html 131072) -notmatch '<!-- PhantomWorld Academy 070 -->') {
        throw 'Путь прогресса занят чужим HTML.'
    }
    Write-Atomic $html $page
    Write-Json $runtimeFile @{identity=(Process-Identity ([Diagnostics.Process]::GetCurrentProcess())); state=$State; reason=$Reason; drainSupported=$true;
        segment=$Segment; heartbeat=$now.ToString('o'); activePid=$coordinatorText; html=$html; pauses=$PauseCount;
        selectedExecutor=$script:releaseLabel; releaseSelection=$script:releaseSelection}
}

function Run-Supervisor($Launch) {
    $lock = Open-Lock $programLock
    try {
        $ready = Read-Document (Join-Path $program 'launch.json')
        if (!$WatchToken -or $ready.token -cne $WatchToken -or $ready.token -cne $Launch.token) { throw 'Токен запуска супервизора 070 не совпадает.' }
        Confirm-NoReleaseIntent (@([IO.Directory]::EnumerateFileSystemEntries($program,'executor-pending.tsv')).Count -gt 0)
        Set-ResourceLimits
        $prepared = Confirm-Prepared
        $family = $null
        if ($ready.release) {
            if ($ready.operation -cne 'ResumeProgram' -or (Read-Document $handoffFile).phase -cne 'done') {
                throw 'Универсальный запуск требует принятого исходного курса и ResumeProgram.'
            }
            $execution = Resolve-ReleaseExecution $prepared '-' $ready.release -ForTraining
            Confirm-ReleaseLaunch $ready.release $execution
            $prepared.trainer = $execution.trainer
            $prepared.trainer_file = "versions/$($execution.trainer)/PhantomCombatTrainer.jar"
            $prepared.releaseAuthority = $ready.release.authority
            $prepared.releaseSelection = $execution.selection
            $prepared.trainingRelease = $ready.release
            if ($execution.ordinal -in 75,76,77,78,79,80,81,82) { $prepared.courseWorkers = 8 }
            $script:actionPass = $execution.ordinal -eq 88
            $script:soulshotPass = $execution.ordinal -eq 89
            $script:componentPass = $execution.ordinal -in 83,84,85,86,87,88,89
            $script:preFitPass = $execution.ordinal -in 85,86,87
            $script:jointPass = $execution.ordinal -in 86,87
            $script:fieldPass = $execution.ordinal -eq 87
            # The manifest stores the ceiling. AcademyScoutBudget checks scout progress before raising six to eight.
            if ($script:componentPass) { $prepared.courseWorkers = 8 }
            $prepared.persistent071 = $true
            $script:releaseSelection = $execution.selection
            $script:releaseLabel = "$($execution.ordinal) · $($execution.trainer)"
            $script:releasePlan = $execution.modelPlan
            $family = Get-FamilyRuntime $prepared $execution
            Confirm-FamilyPool $ready.familyPool $family
        } else {
            $prepared = Confirm-SelectedExecutor071 $prepared
            $version = if ($prepared.persistent071) { '071' } else { '070' }
            $script:releaseLabel = "$version · $($prepared.trainer)"
        }
        $script:familyProgress = if ($family) { Read-FamilyCursor $family } else { $null }
        $applicationPause = ''
        if ($family) { Seal-FamilyTerminal $family $script:familyProgress }
        if ($family -and $family.useJvm -and $script:familyProgress.complete) {
            $script:familyUse = Read-FamilyUse $family
        }
        $java = Get-Java
        $pwsh = Join-Path $PSHOME 'pwsh.exe'
        $jvm = Java-Arguments $prepared
        $indexFile = Join-Path $program 'progress.tsv'
        $seriesFile = Join-Path $program 'rates.json'
        $priorRuntime = Read-Document $runtimeFile
        $pauseCount = [int]$priorRuntime.pauses
        if ([IO.File]::Exists($seriesFile)) {
            $passPin = Read-GroupPassPin
            foreach ($sample in @((Read-Text $seriesFile 524288) | ConvertFrom-Json -AsHashtable)) {
                if ($passPin) {
                    if ($sample.pass -ceq $passPin) { $script:timeline.Add($sample) }
                } elseif (!$sample.pass -and $null -eq $sample.groupDone) { $script:timeline.Add($sample) }
            }
        }
        $segment = '069-course069a'
        $status = @{}
        $index = @{}
        $coordinator = $null
        $cpu = $null
        $low = 0
        $pauseProof = ''
        $missing = 0
        $oldAbsence = 0
        $manual = $ready.operation -ceq 'ResumeProgram'
        $handoff = Read-Document $handoffFile
        if (!$handoff) { $handoff = @{phase='verify069'} }
        $activePath = Join-Path $program 'active.json'
        $active = Read-Document $activePath
        $previousOp = Read-Document $operationFile
        $child = $null
        if ($previousOp -and !$previousOp.finished) {
            if ($previousOp.pending) { throw 'Неясный исход предыдущего запуска. Проверьте operation.json и lease.' }
            $priorChild = Live-Process $previousOp.identity
            if ($priorChild) {
                if ($ready.release -and $previousOp.releaseSelection -cne $ready.release.selection) {
                    throw 'Живой дочерний процесс запущен под другим выбором версии.'
                }
                $null = $priorChild.Handle
                $child = @{process=$priorChild; record=$previousOp}
            } elseif ($previousOp.operation -ceq 'family072') {
                if (!$family -or (Has-Lock (Join-Path $family.owner 'initial-fit.lock'))) { throw 'Живой или неизвестный владелец семейной очереди.' }
                $script:familyProgress = Accept-FamilySlice $family $previousOp
                $previousOp.finished = $true
                $previousOp.exit = 0
                Write-Json $operationFile $previousOp
            } elseif ($previousOp.operation -ceq 'applyRoles072') {
                if (!$family.useJvm -or !$script:familyProgress.complete -or $previousOp.releaseSelection -cne $family.selection -or
                    (Has-Lock (Join-Path $family.owner 'initial-fit.lock'))) { throw 'Не подтверждена граница применения ролей.' }
                # A durable claim without a result remains charged and is never dispatched again.
                $previousOp.finished = $true
                $previousOp.recovered = $true
                Write-Json $operationFile $previousOp
            } elseif (!$manual) { throw 'Незавершённая операция требует явного ResumeProgram.' }
        }

        if ($ready.release) {
            $gate = Open-Lock $commandLock
            try {
                $observedStop = if ([IO.File]::Exists($stopFile)) { Sha $stopFile } else { '-' }
                Confirm-ReleaseStop $ready.release.stop $observedStop
                if ($observedStop -cne '-') { [IO.File]::Delete((Plain $stopFile)) }
            } finally { $gate.Dispose() }
        }

        while ($true) {
            $waiting = $handoff.phase -cne 'done'
            $index = Read-Tsv $indexFile -Optional
            $oldControl = Join-Path $oldRun 'academy-campaign'
            $segment = if ($waiting) { '069-course069a' } elseif ($active) { $active.segment } else { '—' }
            $current = if ($waiting) { $oldStore } elseif ($active) { Join-Path $academy "courses/070-$segment" }
            $control = if ($waiting) { $oldControl } elseif ($active) { Join-Path $run "academy-campaign-$segment" }
            $status = if ($current) { Read-Tsv (Join-Path $current 'status.tsv') -Optional } else { @{} }
            $lease = if ($control) { Native-Lease $control }
            $coordinator = Live-Process $lease
            $closed = $current -and [IO.File]::Exists((Join-Path $current 'terminal.tsv'))
            $state = $status['state']
            $stopped = [IO.File]::Exists($stopFile)
            $oldMonitorLive = $waiting -and (Has-Lock (Join-Path $oldMonitor 'monitor.lock'))
            $writerLive = $control -and (Has-Lock (Join-Path $control 'writer.lock'))
            $cpu = if ($status['cpuLoad'] -match '^[0-9]+(?:\.[0-9]+)?$') { [double]$status['cpuLoad'] * 100 }

            if ($child) {
                $child.process.Refresh()
                if ($child.process.HasExited) {
                    $finished = $child.record
                    $script:familyActivity = $null
                    $finished.finished = $true
                    $finished.exit = $child.process.ExitCode
                    if ($finished.exit -eq 0 -and $finished.operation -ceq 'family072') {
                        $script:familyProgress = Accept-FamilySlice $family $finished
                        $low = 0
                    }
                    if ($finished.exit -eq 0 -and $finished.operation -ceq 'applyRoles072') {
                        $script:familyUse = Read-FamilyUse $family
                        if (!$script:familyUse -and ![IO.File]::Exists($stopFile)) {
                            if ((Read-Text $finished.out) -cnotmatch '(?m)^ACADEMY_FAMILY_USE_PAUSED (PAUSED_(?:MEMORY|STORAGE|STOP|RESOURCES))\s*$') {
                                throw 'Нет итога применения роли или проверяемой паузы.'
                            }
                            $applicationPause = $Matches[1]
                            $low = 0
                            $manual = $false
                        }
                    }
                    Write-Json $operationFile $finished
                    if ($finished.exit -ne 0) {
                        $lines = Get-Content -Encoding UTF8 -LiteralPath (Plain $finished.error) -Tail 100
                        $details = $lines | Where-Object { $_ -match '^Caused by:|^[a-zA-Z0-9.$]+(Exception|Error|Failure):' } | Select-Object -Last 1
                        if (!$details) { $details = ($lines | Select-Object -Last 3) -join ' ' }
                        throw "Операция $($finished.operation) завершилась с кодом $($finished.exit). $details"
                    }
                    if ($finished.operation -cin 'verify069','evaluate069','adopt') {
                        $handoff = Advance-Handoff $handoff $finished.operation (Sha $finished.out) (Read-Text $finished.out) $status $index
                        Write-Json $handoffFile $handoff
                    }
                    switch -CaseSensitive ($finished.operation) {
                        'verify070' {
                            if ((Read-Text $finished.out) -notmatch '(?m)^ACADEMY_VERIFIED completed=[0-9]+ .*terminal=COURSE_') {
                                throw 'Verify 070 не подтвердил терминальный сегмент.'
                            }
                            $active.verified = $status['checkpoint']
                            Write-Json $activePath $active
                        }
                        'evaluate070' {
                            $after = Read-Tsv $indexFile
                            if ($after['verifiedProof'] -cne $active.verified -or [long]$after['lastSegment'] -ne $active.number) {
                                throw 'Квитанция включения сегмента расходится с индексом.'
                            }
                            $active = $null
                        }
                    }
                    $child = $null
                    continue
                }
            }

            if ($stopped) {
                $drain = (Read-Document $stopFile).action -ceq 'DrainProgram'
                if (!$waiting -and $control) { Request-Stop $control -Drain:$drain }
                if ($child -and $child.record.operation -ceq 'family072') { Request-FamilyStop $family $child.record }
                if (Can-StopSupervisor $waiting ($null -ne $child) ($null -ne $coordinator) $writerLive) {
                    Write-Progress 'STOPPED' 'Программа остановлена оператором. Возобновление доступно по ResumeProgram.' $segment $status $index $coordinator $cpu $pauseCount
                    return
                }
                Write-Progress 'STOPPING' 'Остановка зафиксирована. 070 завершает уже принятую работу.' $segment $status $index $coordinator $cpu $pauseCount
                Start-Sleep -Seconds $interval
                continue
            }

            if (!$waiting -and $active -and [long]$index['lastSegment'] -ge $active.number -and !$child -and !$writerLive) {
                $active = $null
                continue
            }
            if ($child -and $child.record.operation -cin 'family072','applyRoles072') {
                $script:familyActivity = Read-FamilyActivity $family $child.record
                if ($script:familyActivity) { $cpu = Read-Cpu }
                Write-Progress 'FAMILY_RUNNING' 'Семейная выдача работает под общим lock программы.' 'families' $status $index $child.process $cpu $pauseCount
                Start-Sleep -Seconds $interval
                continue
            }
            if (!$waiting -and !$active -and !$child -and $family -and
                (!$script:familyProgress.complete -or ($family.useJvm -and !$script:familyUse))) {
                $reason = if ($script:familyProgress.complete) { $applicationPause } else { $script:familyProgress.reason }
                if ($reason -ceq 'ACCEPTED_INDEX_MOVED') { throw 'Принятый индекс изменился во время семейного прохода.' }
                if (!$manual -and $reason -cin 'PAUSED_MEMORY','PAUSED_STORAGE','PAUSED_STOP') {
                    Write-Progress $reason 'Семейный курс сохранил границу перед паузой.' 'families' $status $index $null $cpu $pauseCount
                    return
                }
                if (!$manual -and $reason -ceq 'PAUSED_RESOURCES') {
                    $cpu = Read-Cpu
                    $low = Count-Low $low $cpu
                    if ($low -lt 4) {
                        Write-Progress $reason "Замеров CPU ниже 80% подряд $low из 4." 'families' $status $index $null $cpu $pauseCount
                        Start-Sleep -Seconds $interval
                        continue
                    }
                }
                $gate = Open-Lock $commandLock
                try {
                    if ([IO.File]::Exists($stopFile)) { continue }
                    if ([IO.DriveInfo]::new('D').AvailableFreeSpace -lt 20GB) { throw 'Достигнут резерв диска 20 ГиБ.' }
                    $child = if ($script:familyProgress.complete) { Start-FamilyUse $java $family }
                        else { Start-FamilySlice $java $family $script:familyProgress }
                    $manual = $false
                } finally { $gate.Dispose() }
                continue
            }
            if ($waiting) {
                if (!$coordinator -and !$writerLive -and !$oldMonitorLive -and (!$closed -or $state -cnotin $normal)) {
                    $oldAbsence++
                } else { $oldAbsence = 0 }
                if ($oldAbsence -gt 1 -or (!$coordinator -and $state -eq 'PAUSED_STOP')) {
                    throw "069 требует решения владельца. Последнее состояние $state."
                }
            } elseif (!$active -and !$child) {
                if ($index['disposition'] -ceq 'FULL') {
                    Write-Progress 'FULL' 'Все обязательные цели закрыты проверенными свидетельствами.' $segment $status $index $null $cpu $pauseCount
                    return
                }
                if ($family -and $script:familyProgress.complete -and $index['disposition'] -ceq 'GROUP_PASS_EXHAUSTED') {
                    $reason = if ($script:componentPass) { 'Проход с переносом механик окончен. Результаты сохранены.' } else { 'Групповой проход окончен. Результаты проверок сохранены.' }
                    if ($script:actionPass) { $reason = 'Проверка урона и выбора действия окончена. Результаты сохранены.' }
                    if ($script:soulshotPass) { $reason = 'Проверка урона с зарядом души окончена. Результаты сохранены.' }
                    Write-Progress 'GROUP_PASS_EXHAUSTED' $reason $segment $status $index $null $cpu $pauseCount
                    return
                }
                if ($family -and $script:familyProgress.complete -and $index['disposition'] -ceq 'INITIAL_RESERVATIONS_EXHAUSTED') {
                    Write-Progress 'INITIAL_RESERVATIONS_EXHAUSTED' 'Начальный проход завершён. Не прошедшие проверку гипотезы и конфликты сохранены. Для них действует штатное поведение.' $segment $status $index $null $cpu $pauseCount
                    return
                }
                if ($index['disposition'] -cne 'READY_SEGMENT') {
                    Write-Progress 'BLOCKED_REQUIRED_GAP' 'Открытых маршрутов проверки больше нет. Неразобранные цели и пробелы сохранены в индексе.' $segment $status $index $null $cpu $pauseCount
                    return
                }
                $state = 'READY_SEGMENT'
            }
            if (!$waiting -and $state -eq 'RUNNING' -and !$coordinator -and !$child -and !$writerLive) { $missing++ } else { $missing = 0 }
            if (!$waiting -and $state -eq 'PAUSED_RESOURCES' -and !$coordinator -and !$child -and !$writerLive) {
                if ($pauseProof -cne $status['checkpoint']) {
                    $pauseProof = $status['checkpoint']
                    $low = 0
                    $pauseCount++
                }
                $cpu = Read-Cpu
                $low = Count-Low $low $cpu
            } else { $low = 0 }
            $observation = @{
                Phase=if ($waiting) {'Waiting'} else {'Program'}; State=$state; Live=($coordinator -or $writerLive)
                Monitor=$oldMonitorLive; Terminal=$closed; Low=$low; Stop=$false; Child=($null -ne $child -or (!$waiting -and ($coordinator -or $writerLive)))
                Stale=($missing -ge 2 -or $oldAbsence -ge 2)
            }
            $decision = Next-Action $observation
            if (!$waiting -and $active -and !$child -and !$coordinator -and !$writerLive -and $manual -and
                ($state -cin 'PAUSED_STOP','PAUSED_DRAIN' -or ($state -ceq 'RUNNING' -and $missing -ge 2))) {
                $decision = 'Resume'
            }
            if ($ready.release -and $manual -and $active -and !$state -and !$closed -and !$child -and !$coordinator -and !$writerLive -and
                $active.number -eq ([long]$index['lastSegment'] + 1) -and $active.segment -ceq (Segment-Name $active.number)) {
                $decision = if ([IO.File]::Exists((Join-Path $current 'manifest.tsv'))) { 'Resume' } else { 'Start' }
            }
            if ($decision -ceq 'Block') {
                if (!$waiting -and $closed -and $state -cne 'COURSE_STORAGE_BUDGET' -and $state -cne 'COURSE_NATIVE_QUARANTINE_LIMIT') {
                    throw "Терминальный сегмент $segment остановлен с причиной $state."
                }
                if (!$waiting -or $closed -or $observation.Stale) { throw "Курс остановлен или его владелец не подтверждён. Состояние $state." }
                $decision = 'Observe'
            }
            if ($decision -ceq 'Observe') {
                $view = if ($waiting) { if ($child) { $child.record.operation.ToUpperInvariant() } else {'WAITING_FOR_069'} }
                    elseif ($child -and $child.record.operation -cin 'verify070','evaluate070') { $child.record.operation.ToUpperInvariant() }
                    elseif ($state -ceq 'PAUSED_RESOURCES') { 'PAUSED_RESOURCES' } else { 'RUNNING' }
                $reason = if ($waiting) { 'Курс 069 работает на исходном манифесте или проходит штатную терминальную проверку.' }
                    elseif ($view -ceq 'PAUSED_RESOURCES') { "Замеров CPU ниже 80% подряд $low из 4." }
                    else { 'Обучение и проверка идут в ограниченном сегменте 070.' }
                Write-Progress $view $reason $segment $status $index $coordinator $cpu $pauseCount
                Start-Sleep -Seconds $interval
                continue
            }

            $gate = Open-Lock $commandLock
            try {
                if ([IO.File]::Exists($stopFile)) { continue }
                if ([IO.DriveInfo]::new('D').AvailableFreeSpace -lt 20GB) { throw 'Достигнут резерв диска 20 ГиБ. Требуется вмешательство.' }
                switch ($decision) {
                    'Adopt' {
                        Confirm-OldPins
                        if ((Live-Process (Native-Lease $oldControl)) -or (Has-Lock (Join-Path $oldControl 'writer.lock')) -or
                            (Has-Lock (Join-Path $oldMonitor 'monitor.lock')) -or [IO.File]::Exists((Join-Path $oldControl 'stop-auto-resume.flag'))) {
                            throw 'Передача от 069 потеряла условие допуска.'
                        }
                        if ($handoff.phase -ceq 'adopt') {
                            $child = Start-Child $java ($jvm + @("$package.AcademyProgram070",'adopt',$run)) $stock 'adopt' $segment
                        } elseif ($handoff.phase -cin 'verify069','evaluate069') {
                            $verb = if ($handoff.phase -ceq 'verify069') { 'Verify' } else { 'Evaluate' }
                            $child = Start-Child $pwsh @('-NoProfile','-NonInteractive','-File',$oldOperator,$verb,'-RunRoot',$oldRun) $run $handoff.phase $segment
                        } else { throw 'Некорректная стадия передачи 069.' }
                    }
                    'Start' {
                        $number = [long]$index['lastSegment'] + 1
                        $name = Segment-Name $number
                        $course = Join-Path $academy "courses/070-$name"
                        Ensure-Owner $course "070-$name" @{worker_root=$run; prepared_sha256=(Sha $preparedPath)}
                        $active = @{number=$number; segment=$name; verified=''}
                        Write-Json $activePath $active
                        $null = Confirm-Prepared
                        $child = Start-Child $java (Native-Args 'start' $name $prepared) $stock 'start070' $name
                        $manual = $false
                    }
                    'Resume' {
                        if (![IO.File]::Exists((Join-Path $current 'manifest.tsv')) -or [IO.File]::Exists((Join-Path $current 'terminal.tsv')) -or
                            (Has-Lock (Join-Path $control 'writer.lock')) -or (Live-Process (Native-Lease $control))) {
                            throw 'Потеряно условие безопасного возобновления.'
                        }
                        $fresh = Read-Tsv (Join-Path $current 'status.tsv') -Optional:($manual -and $null -ne $ready.release -and !$state)
                        if ($fresh['checkpoint'] -cne $status['checkpoint'] -or $fresh['state'] -cne $state -or
                            (!$manual -and ($state -cne 'PAUSED_RESOURCES' -or $fresh['inFlight'] -ne '0'))) { throw 'Изменилась контрольная точка.' }
                        $null = Confirm-Prepared
                        $child = Start-Child $java (Native-Args 'resume' $segment $prepared) $stock 'resume070' $segment
                        $low = 0
                        $manual = $false
                    }
                    'Evaluate' {
                        $verb = if ($active.verified -ceq $status['checkpoint']) { 'evaluate' } else { 'verify' }
                        $child = Start-Child $java (Native-Args $verb $segment $prepared) $stock ($verb + '070') $segment
                    }
                }
            } finally { $gate.Dispose() }
        }
    } catch {
        $message = $_.Exception.Message
        try { Write-Progress 'BLOCKED_ERROR' $message $segment $status $index $coordinator $cpu $pauseCount } catch { }
        throw
    } finally { $lock.Dispose() }
}

if ($Action -eq 'Check' -and !$PartialProofSha -and !$PartialCheckpointSha) { Test-AcademyOperator; return }
if ($module -cne 'D:\Codex\repos\L2J-phantom-world\L2J_Mobius_CT_2.6_HighFive') { throw 'Неизвестный checkout Академии 070.' }
if ($Action -eq 'Prepare') { Prepare-Run; return }
if ($Action -ceq 'CheckFamilyBoundary') { Test-FamilyBoundary $CandidateStage; return }

Confirm-Owner $program $task $programName @{worker_root=$run}
$launchPath = Join-Path $program 'launch.json'

if ($Action -ceq 'Inspect071Boundary') {
    $snapshot = Inspect-Boundary071
    if ($CandidateStage -or $CandidateSha) { $snapshot.preparation = Inspect-Preparation071 $CandidateStage $CandidateSha }
    $snapshot | ConvertTo-Json -Depth 5 -Compress
    return
}
if ($Action -ceq 'Prepare071Benchmark') { Prepare-Benchmark071; return }
if ($Action -ceq 'Benchmark071') { Run-Benchmark071; return }
if ($Action -ceq 'Verify071Benchmark') { Verify-Benchmark071; return }
if ($Action -ceq 'Inspect071Paused') { Inspect-PausedPartial071; return }
if ($Action -ceq 'Check') { Test-PartialProjection071; return }
if ($Action -ceq 'InspectRelease') { Inspect-Release; return }
if ($Action -ceq 'InspectAcceptedRelease') { Inspect-AcceptedRelease; return }
if ($Action -ceq 'InspectReleasePartial') { Inspect-VersionedPartial; return }
if ($Action -ceq 'ApplyRelease') { Apply-VersionedRelease; return }
if ($Action -ceq 'Inspect071Trainer') {
    $activePath = Join-Path $program 'active.json'
    $active = Read-Json $activePath
    $preparation = Sha $preparedPath
    $selected = Prepared-ForSegment $active.segment (Confirm-Prepared)
    if ((Read-Json $activePath).segment -cne $active.segment -or (Sha $preparedPath) -cne $preparation) {
        throw 'Выбранный сегмент или закреплённая подготовка изменились во время сверки.'
    }
    "ACADEMY_071_SEGMENT_TRAINER segment=$($active.segment) trainer=$($selected.trainer) prepared=$preparation"
    return
}

if ($Action -ceq 'RefreshCoverage') {
    if (!$CandidateStage -or !$CandidateSha) { throw 'Укажите каталог проверки переноса и SHA-256 её результата.' }
    $guard = Open-Lock $programLock
    try {
        $snapshot = Read-Document $runtimeFile
        $index = Read-Tsv (Join-Path $program 'progress.tsv')
        $before = Sha $html
        $old = Read-Text $html 131072
        if ($snapshot.state -cne 'GROUP_PASS_EXHAUSTED' -or (Live-Process $snapshot.identity) -or
            $index['disposition'] -cne $snapshot.state -or $index['groupDone'] -cne $index['groupTotal'] -or
            !$old.Contains('<!-- PhantomWorld Academy 070 -->') -or !$old.Contains('data-state="GROUP_PASS_EXHAUSTED"')) {
            throw 'Обновление отчёта доступно только после завершения группового прохода.'
        }
        $accepted = Read-GroupAccepted $index
        if ($null -eq $accepted) { throw 'Не подтверждена приёмка группового прохода.' }
        $result = Join-Path $CandidateStage 'transfer.result.tsv'
        $report = Read-Coverage072 $index $result
        if ($report.pin -cne $CandidateSha -or $report.scope -cne (Sha (Join-Path $CandidateStage 'transfer.plan.tsv'))) {
            throw 'Изменился план или результат переноса.'
        }
        foreach ($pair in $report.receipts.GetEnumerator()) {
            if ($pair.Value -cne (Sha (Join-Path $CandidateStage "transfer-$($pair.Key).tsv"))) { throw 'Изменилась квитанция переноса.' }
        }
        $panel = Render-Coverage072 $index $report
        $group = Get-GroupProgress $index '—' @{} $accepted
        $summary = Render-FamilyProgress $snapshot.state ([DateTimeOffset]$snapshot.heartbeat) ([long]$index['jobs']) $null $null $null @() '—' $index $group
        # Preserve the previous heartbeat, resource snapshot, family history and measured rates.
        $start = $old.IndexOf('<article class="summary"', [StringComparison]::Ordinal)
        $pass = $old.IndexOf('<article class="summary"><small>ВТОРОЙ ПРОХОД', [StringComparison]::Ordinal)
        if ($start -lt 0 -or $pass -lt $start) { throw 'Не распознан верхний блок отчёта.' }
        $last = $old.IndexOf('</article>', $pass, [StringComparison]::Ordinal)
        if ($last -lt $pass) { throw 'Не найден конец сводки.' }
        $new = $old.Substring(0,$start) + $panel + "`n" + $summary + $old.Substring($last + '</article>'.Length)
        $new = $new.Replace('<dt>Осталось разобрать</dt>', '<dt>Комбинаций без полного подтверждения</dt>')
        $store = Join-Path $academy 'coverage072.tsv'
        $text = Read-Text $result 16384
        if ((Sha $result) -cne $CandidateSha -or (Sha $html) -cne $before -or
            ([IO.File]::Exists($store) -and (Sha $store) -cne $CandidateSha)) { throw 'Конфликт при записи сводки.' }
        if (![IO.File]::Exists($store)) { Write-Atomic $store $text }
        if ((Read-Coverage072 $index $store).pin -cne $CandidateSha) { throw 'Не подтверждён снимок отчёта.' }
        if ($old -cne $new) { Write-Atomic $html $new }
        "ACADEMY_COVERAGE_OK accepted=$accepted terminal=$($index['groupDone']) html=$(Sha $html)"
    } finally { $guard.Dispose() }
    return
}

if ($Action -eq 'Status') {
    $snapshot = Read-Document $runtimeFile
    if (!$snapshot) { "PREPARED $html"; return }
    $live = Live-Process $snapshot.identity
    $age = Heartbeat-Age $snapshot.heartbeat ([DateTimeOffset]::UtcNow)
    if ($snapshot.state -match '^(WAITING|RUNNING|FAMILY_RUNNING|VERIFY|EVALUATE|ADOPT|PAUSED_RESOURCES|STARTING|STOPPING)' -and (!$live -or $age -gt 90)) {
        $snapshot.state = 'STALE'
        $snapshot.reason = 'Супервизор не подтвердил свежий heartbeat.'
    }
    $snapshot | ConvertTo-Json -Depth 5
    return
}

if ($Action -eq 'Watch') {
    if ($Standby) {
        # This process belongs to one launch only. Never schedule a service or compete with a live owner.
        $primary = Read-Json $launchPath
        if (!$WatchToken -or $primary.token -cne $WatchToken -or !$primary.familyPool) { return }
        $process = Live-Process $primary.identity
        if ($process) { $process.WaitForExit() }
    }
    $gate = $null
    $until = [DateTimeOffset]::UtcNow.AddSeconds(10)
    while (!$gate) {
        try { $gate = Open-Lock $commandLock }
        catch [IO.IOException] { if ([DateTimeOffset]::UtcNow -ge $until) { throw }; Start-Sleep -Milliseconds 250 }
    }
    try {
        $launch = Read-Json $launchPath
        if ($Standby) {
            $view = Read-Document $runtimeFile
            $child = Read-Document $operationFile
            $self = Process-Identity ([Diagnostics.Process]::GetCurrentProcess())
            if ($launch.token -cne $WatchToken -or $launch.standby.pid -ne $self.pid -or
                $launch.standby.started -ne $self.started -or $launch.operatorSha -cne (Sha $PSCommandPath) -or
                (Live-Process $launch.identity) -or (Has-Lock $programLock) -or [IO.File]::Exists($stopFile) -or
                !(Test-FamilyOwner $launch $view $child) -or $launch.release.stop -cne '-') { return }
            $launch.replaced = $launch.identity
            $launch.identity = $self
            $launch.Remove('standby')
            Write-Json $launchPath $launch
            "ACADEMY_072_SUPERVISOR_TAKEOVER pid=$PID"
        }
        if ($launch.identity.pid -ne $PID -or
            $launch.identity.started -ne (Process-Identity ([Diagnostics.Process]::GetCurrentProcess())).started) {
            throw 'Не совпадает владелец запуска супервизора.'
        }
    } finally { $gate.Dispose() }
    Run-Supervisor $launch
    return
}

if ($Action -ceq 'DrainProgram') { $null = Confirm-DrainCoordinator }
if ($Action -ceq 'Apply071Executor') { Confirm-BenchmarkQuiet071 }

if ($Action -eq 'ApplyBaselineTrainer') {
    if (!$CandidateSha -or ![IO.File]::Exists($stopFile)) { throw 'Требуется новый pin и флаг остановки 070.' }
    Set-ResourceLimits
    $switch = Open-Lock (Join-Path $program 'baseline-switch.lock')
    $switchPath = Join-Path $program 'baseline-switch.json'
    $attempt = @{state='WAITING_FOR_SUPERVISOR_RELEASE'; candidate=$CandidateSha;
        identity=(Process-Identity ([Diagnostics.Process]::GetCurrentProcess())); at=[DateTimeOffset]::UtcNow.ToString('o')}
    try {
        $old = Read-Json $launchPath
        $attempt.previous = $old.identity
        $stopPin = Sha $stopFile
        $snapshot = Read-Json $runtimeFile
        if ($snapshot.segment -cne '069-course069a' -or $snapshot.state -cnotin 'WAITING_FOR_069','STOPPING','STOPPED') {
            throw 'Требуется граница ожидания 069.'
        }
        Write-Json $switchPath $attempt
        $deadline = [DateTimeOffset]::FromUnixTimeSeconds(1797019569).AddMinutes(30)
        while ((Live-Process $old.identity) -or (Has-Lock $programLock)) {
            if (![IO.File]::Exists($stopFile) -or (Sha $stopFile) -cne $stopPin -or
                (Read-Json $launchPath).token -cne $old.token) { throw 'Изменился запрос остановки или владелец 070.' }
            if ([DateTimeOffset]::UtcNow -ge $deadline) { throw 'Прежний супервизор не освободил lease после исходного дедлайна 069.' }
            Start-Sleep -Seconds $interval
        }
        if ((Read-Json $launchPath).token -cne $old.token -or (Sha $stopFile) -cne $stopPin) {
            throw 'Изменился запрос остановки или владелец 070.'
        }
        & $PSCommandPath SelectBaselineTrainer -CandidateSha $CandidateSha
        & $PSCommandPath ResumeProgram -ExpectedStopSha $stopPin
        $attempt.state = 'RESUMED'
        $attempt.at = [DateTimeOffset]::UtcNow.ToString('o')
        Write-Json $switchPath $attempt
    } catch {
        $attempt.state = 'BLOCKED'
        $attempt.reason = $_.Exception.Message
        Write-Json $switchPath $attempt
        throw
    } finally { $switch.Dispose() }
    return
}

$gate = $null
$until = [DateTimeOffset]::UtcNow.AddSeconds(10)
while (!$gate) {
    try { $gate = Open-Lock $commandLock }
    catch [IO.IOException] { if ([DateTimeOffset]::UtcNow -ge $until) { throw }; Start-Sleep -Milliseconds 250 }
}
try {
    if ($Action -ceq 'DrainProgram') {
        $control = Confirm-DrainCoordinator
        if ([IO.File]::Exists($stopFile)) { throw 'Супервизор уже получил запрос остановки.' }
        Write-Json $stopFile @{at=[DateTimeOffset]::UtcNow.ToString('o'); action=$Action}
        Request-Stop $control -Drain
        "DRAIN_REQUESTED $html"
        return
    }
    if ($Action -in 'StopProgram','PauseProgram') {
        Write-Json $stopFile @{at=[DateTimeOffset]::UtcNow.ToString('o'); action=$Action}
        $active = Read-Document (Join-Path $program 'active.json')
        if ($active -and $active.segment -cmatch '^seg[0-9]{6,18}$') { Request-Stop (Join-Path $run "academy-campaign-$($active.segment)") }
        "STOP_REQUESTED $html"
        return
    }
    $running = Read-Document $launchPath
    if ((Has-Lock $programLock) -or (Live-Process $running.identity)) { throw 'Супервизор 070 уже владеет программой.' }
    $prepared = Confirm-Prepared
    if ($Action -eq 'SelectBaselineTrainer') { Select-BaselineTrainer $prepared $CandidateSha; return }
    if ($Action -ceq 'Apply071Executor') {
        Apply-Executor071 $prepared
        $Action = 'ResumeProgram'
    }
    if ($Action -in 'Verify','Evaluate') {
        $active = Read-Document (Join-Path $program 'active.json')
        $segment = if ($ReleaseSegment) { $ReleaseSegment } else { $active.segment }
        if ($segment -cnotmatch '^seg[0-9]{6,18}$') { throw 'Нет выбранного терминального сегмента 070.' }
        $course = Join-Path $academy "courses/070-$segment"
        $control = Join-Path $run "academy-campaign-$segment"
        if ((Has-Lock (Join-Path $control 'writer.lock')) -or (Live-Process (Native-Lease $control)) -or
            ![IO.File]::Exists((Join-Path $course 'terminal.tsv'))) { throw 'Сегмент 070 ещё активен.' }
        Set-ResourceLimits
        if ($ReleaseAuthoritySha -or $ReleaseVerifierSha -or (Test-Path -LiteralPath (Join-Path $program 'executor-selection.tsv'))) {
            $prepared = Prepared-ReleaseEvaluator $prepared $segment @{authority=$ReleaseAuthoritySha; verifier=$ReleaseVerifierSha}
        }
        $jvm = Native-Args $Action.ToLowerInvariant() $segment $prepared
        & (Get-Java) @jvm
        if ($LASTEXITCODE -ne 0) { throw "Операция $Action завершилась с кодом $LASTEXITCODE." }
        return
    }
    Confirm-NoReleaseIntent (@([IO.Directory]::EnumerateFileSystemEntries($program,'executor-pending.tsv')).Count -gt 0)
    $versioned = Test-Path -LiteralPath (Join-Path $program 'executor-selection.tsv')
    if ($Action -eq 'StartProgram' -and ($versioned -or [IO.File]::Exists($stopFile) -or [IO.File]::Exists($runtimeFile))) {
        throw 'Для существующей сессии используйте явный ResumeProgram.'
    }
    $releaseLaunch = $null
    if ($Action -eq 'ResumeProgram') {
        if ($versioned -or $ReleaseAuthoritySha -or $ReleaseVerifierSha) {
            if ((Read-Document $handoffFile).phase -cne 'done') { throw 'Исходный курс должен быть штатно принят до универсального запуска.' }
            $releaseLaunch = @{authority=$ReleaseAuthoritySha; verifier=$ReleaseVerifierSha}
            $execution = Resolve-ReleaseExecution $prepared '-' $releaseLaunch -ForTraining
            $releaseLaunch.selection = $execution.selection
        } else { $null = Confirm-SelectedExecutor071 $prepared }
        if ($ExpectedStopSha -and (![IO.File]::Exists($stopFile) -or (Sha $stopFile) -cne $ExpectedStopSha)) {
            throw 'Появилась новая остановка. Автоматическое возобновление отменено.'
        }
        if ($releaseLaunch) {
            $releaseLaunch.stop = if ([IO.File]::Exists($stopFile)) { Sha $stopFile } else { '-' }
        } elseif ([IO.File]::Exists($stopFile)) { [IO.File]::Delete((Plain $stopFile)) }
    }
    $token = [Guid]::NewGuid().ToString('N')
    $record = @{token=$token; operation=$Action; identity=$null}
    if ($releaseLaunch) { $record.release = $releaseLaunch }
    if ($FamilyCleanup -and !$FamilyPoolSha) { throw 'Для восстановления требуется проверенный пул Академии.' }
    if ($FamilyRefusalUnit -and (!$FamilyCleanup -or $Action -ne 'ResumeProgram')) {
        throw 'Для восстановления отказа рейдовой пары нужны ResumeProgram и точная заявка FamilyCleanup.'
    }
    if ($FamilyPoolSha) {
        if (!$releaseLaunch) { throw 'Пул требует выбранной версии программы.' }
        $record.familyPool = @{sha=$FamilyPoolSha; workers=$FamilyWorkers; selection=$releaseLaunch.selection}
        $poolPrepared = $prepared.Clone()
        $poolPrepared.trainer = $execution.trainer
        $poolPrepared.trainer_file = "versions/$($execution.trainer)/PhantomCombatTrainer.jar"
        $poolPrepared.releaseAuthority = $releaseLaunch.authority
        $poolPrepared.releaseSelection = $execution.selection
        $selectedFamily = Get-FamilyRuntime $poolPrepared $execution
        Confirm-FamilyPool $record.familyPool $selectedFamily
        if ($FamilyCleanup) {
            Start-FamilySlice (Get-Java) $selectedFamily (Read-FamilyCursor $selectedFamily) $FamilyCleanup
        }
    }
    Write-Json $launchPath $record
    $out = Join-Path $run "supervisor-$token.out"
    $err = Join-Path $run "supervisor-$token.err"
    $commandLine = '-NoProfile -NonInteractive -File "' + $PSCommandPath + '" Watch -WatchToken ' + $token
    $options = @{FilePath=(Join-Path $PSHOME 'pwsh.exe'); ArgumentList=$commandLine; WorkingDirectory=(Plain $run);
        WindowStyle='Hidden'; RedirectStandardOutput=$out; RedirectStandardError=$err; PassThru=$true}
    $process = Start-Process @options
    $record.identity = Process-Identity $process
    Write-Json $launchPath $record
    if ($record.familyPool -and $record.release.stop -ceq '-') {
        $options.ArgumentList = $commandLine + ' -Standby'
        $options.RedirectStandardOutput = Join-Path $run "standby-$token.out"
        $options.RedirectStandardError = Join-Path $run "standby-$token.err"
        $record.operatorSha = Sha $PSCommandPath
        $record.standby = Process-Identity (Start-Process @options)
        Write-Json $launchPath $record
    }
    "ACADEMY_070_SUPERVISOR pid=$($process.Id) token=$token progress=$html"
} finally { $gate.Dispose() }
