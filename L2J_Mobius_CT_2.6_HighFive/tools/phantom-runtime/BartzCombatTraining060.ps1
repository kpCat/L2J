#Requires -Version 7.4
[CmdletBinding()]
param(
    [Parameter(Mandatory, Position=0)][ValidateSet('Arm','Seal','Start','Status','Stop','Verify')][string]$Action,
    [string]$RuntimeRoot,
    [string]$BuildRoot,
    [ValidatePattern('^[a-f0-9]{40}$')][string]$SourceCommit,
    [ValidatePattern('^[a-f0-9]{64}$')][string]$ApprovedCampaign,
    [string]$TestRoot,
    [ValidateRange(4,6)][int]$Workers = 4,
    [ValidateRange(4,6)][int]$MaximumWorkers = 6,
    [switch]$Retry060
)

$PSBoundParameters['MaximumWorkers'] = $MaximumWorkers
if ($ApprovedCampaign) {
    $null = $PSBoundParameters.Remove('ApprovedCampaign')
    $PSBoundParameters['ApprovedPlan'] = $ApprovedCampaign
}
& (Join-Path $PSScriptRoot 'BartzCombatTraining056.ps1') @PSBoundParameters -OpeningCourse
