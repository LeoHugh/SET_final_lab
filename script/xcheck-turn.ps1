# Host-side post-turn audit & telemetry collector (PowerShell mirror of script/xcheck-turn.sh).
# Usage: powershell -ExecutionPolicy Bypass -File script/xcheck-turn.ps1 -Role dev [-Sprint sprint1] [-Label slice1]
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('ba', 'dev', 'scrum-master', 'tester-int', 'tester-reg-a', 'tester-reg-b')]
    [string]$Role,
    [string]$Sprint = 'sprint1',
    [string]$Label = 'turn',
    [switch]$AllowMain,
    [switch]$NoMetrics,
    [switch]$SkipCi
)

$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$guard = Join-Path $repo 'script\check\turn_guard.py'

$py = $null
foreach ($cand in @('python3', 'python')) {
    $cmd = Get-Command $cand -ErrorAction SilentlyContinue
    if ($cmd) {
        & $cmd.Source --version *> $null
        if ($LASTEXITCODE -eq 0) { $py = $cmd.Source; break }
    }
}
if (-not $py) { throw 'xcheck-turn: working python3/python not found on PATH' }

$pyArgs = @($guard, '--role', $Role, '--sprint', $Sprint, '--label', $Label)
if ($AllowMain) { $pyArgs += '--allow-main' }
if ($NoMetrics) { $pyArgs += '--no-metrics' }
if ($SkipCi) { $pyArgs += '--skip-ci' }

& $py @pyArgs
exit $LASTEXITCODE
