#Requires -Version 7.4
[CmdletBinding()]
param(
    [Parameter(Mandatory, Position=0)][ValidateSet('Prepare','Start','Status','Stop','Verify')][string]$Action,
    [string]$RuntimeRoot,
    [string]$BuildRoot,
    [ValidatePattern('^[a-f0-9]{40}$')][string]$SourceCommit,
    [ValidatePattern('^[a-f0-9]{64}$')][string]$ApprovedPlan,
    [string]$TestRoot,
    [switch]$StageProduction,
    [ValidateRange(1,256)][int]$FixtureCells = 24,
    [ValidateRange(1,6)][int]$Workers = 4,
    [ValidateRange(1,6)][int]$MaximumWorkers = 6
)

$PSBoundParameters['MaximumWorkers'] = $MaximumWorkers
& (Join-Path $PSScriptRoot 'BartzCombatTraining056.ps1') @PSBoundParameters -UtilityCourse
