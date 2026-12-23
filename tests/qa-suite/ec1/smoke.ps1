# Windows entry point for the EC1 smoke gate skeleton. Mirrors smoke.sh and
# delegates to bash so both platforms share one assertion set.
param(
    [switch]$FixturesOnly
)

$ErrorActionPreference = "Stop"

$script = Join-Path $PSScriptRoot "smoke.sh"
if (-not (Test-Path $script)) {
    Write-Host "missing $script"
    exit 1
}

$bash = Get-Command bash -ErrorAction SilentlyContinue
if (-not $bash) {
    Write-Host "bash not found; run tests/qa-suite/ec1/smoke.sh from WSL instead"
    exit 1
}

$arguments = @($script)
if ($FixturesOnly) { $arguments += "--fixtures-only" }

& $bash.Source @arguments
exit $LASTEXITCODE
