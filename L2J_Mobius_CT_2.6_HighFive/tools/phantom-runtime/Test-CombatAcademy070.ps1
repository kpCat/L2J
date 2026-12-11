#Requires -Version 7.4
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'

# The fixture uses the production transition function with a fake clock and
# no connection to the real 069 coordinator, corpus or learned directories.
$operator = Join-Path $PSScriptRoot 'Invoke-CombatAcademy070.ps1'
$tokens = $null
$errors = $null
$syntax = [Management.Automation.Language.Parser]::ParseFile($operator, [ref]$tokens, [ref]$errors)
if ($errors.Count -ne 0 -or $syntax.EndBlock.Statements.Name -cnotcontains 'Run-Supervisor') {
    throw 'The operator does not expose a parsed supervisor entry point'
}
$result = & $operator Check
if ($result -cnotcontains 'ACADEMY_070_CHECK_OK handoff=1 rollovers=2 resume=1 stopped=1 stale=1') {
    throw "Unexpected 070 transition proof: $result"
}
