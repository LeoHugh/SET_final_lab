# Windows entry point for the EC1 smoke gate (SConnect 4.4.2 / Sprint 1 PBI-06).
# Mirrors smoke.sh and delegates to bash so both platforms share one assertion set.
#
#   .\tests\qa-suite\ec1\smoke.ps1                  # full mode: E-1 ~ E-9 blocking assertions
#   .\tests\qa-suite\ec1\smoke.ps1 -FixturesOnly    # strict 10-file IEEE fixtures check only
#
# Full mode assertions (docs/02-requirements/sprint1-backlog.md §4.3):
#   E-1 service/container health (core /actuator/health=UP, connectivity HTTP transport,
#       simulation-service health via EC1_SIM_HEALTH_URL or docker container health) and
#       non-latest image tags when docker is available
#   E-2 10 IEEE fixtures + core health + tenant@sconnect.org login + webconsole 200
#   E-3 SIMULATION_ENGINEER login, JWT payload contains SIMULATION_ENGINEER
#   E-4 GET /api/simulation/models/built-in -> 200 with IEEE_14/30/118 (busCount 14/30/118)
#   E-5 POST /api/simulation/models/built-in/IEEE_14/instantiate -> 201, sourceType=BUILT_IN, UUID id
#   E-6 POST /api/simulation/tasks (LOAD_FLOW/AC/modelId) -> 202, poll to SUCCEEDED (<= 60s)
#   E-7 GET /api/simulation/tasks/{taskId}/result -> 200, totalLossMw=13.393272 +/- 1e-4,
#       busCount=14, branchCount=20
#   E-8 CUSTOMER_USER GET built-in -> 403 + simulationErrorCode=SIM-403-001
#   E-9 wall-clock <= 180s, failure summary, any failure exits non-zero (pipeline blocked)
#
# Environment variables honoured by smoke.sh (inherited by this wrapper):
#   EC1_CORE_URL              core base url                 (default http://localhost:28280)
#   EC1_FRONTEND_URL          webconsole base url           (default http://localhost:28200)
#   EC1_HTTP_TRANSPORT_URL    connectivity HTTP transport   (default http://localhost:28281)
#   EC1_TENANT_USER           tenant login user             (default tenant@sconnect.org)
#   EC1_TENANT_PASSWORD       tenant login password         (default tenant)
#   EC1_SIM_USER              SIMULATION_ENGINEER user      (default simulation@sconnect.org)
#   EC1_SIM_PASSWORD          SIMULATION_ENGINEER password  (default simulation)
#   EC1_CUSTOMER_USER         CUSTOMER_USER login user      (default customer@sconnect.org)
#   EC1_CUSTOMER_PASSWORD     CUSTOMER_USER password        (default customer)
#   EC1_SIM_HEALTH_URL        simulation-service health url (default empty; falls back to docker)
#   EC1_IEEE_FIXTURES_DIR     IEEE fixtures dir override    (default repo tests/qa-suite/regression-powsybl/ieee)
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
