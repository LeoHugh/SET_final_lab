param(
    [Parameter(Mandatory = $true)]
    [ValidateSet('ba', 'dev', 'scrum-master', 'tester-int', 'tester-reg-a', 'tester-reg-b')]
    [string]$Role,
    [Parameter(Mandatory = $true)]
    [string]$Task
)

$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$volume = 'hermes-exp01-data-v2'
$devM2Volume = 'sconnect-dev-m2'
if ($Role -eq 'dev') { $image = 'hermes-dev:4.4' } else { $image = 'hermes-agent:exp01' }
$profileDir = Join-Path $repo "profiles\$Role"

if (-not (Test-Path (Join-Path $profileDir 'SOUL.md'))) { throw "Missing profile SOUL: $profileDir" }
if (-not (Test-Path (Join-Path $profileDir 'skills'))) { throw "Missing profile skills: $profileDir\skills" }

& docker image inspect $image *> $null
if ($LASTEXITCODE -ne 0) {
    if ($Role -eq 'dev') { throw "Image $image not found. Build it: docker build -f script/agents/dev.Dockerfile -t hermes-dev:4.4 script/agents" }
    throw "Image $image not found."
}

# Synchronize SOUL.md and skills/ into the named volume profile; never mount host files as profile.
$initScript = @"
set -eu
mkdir -p /opt/data/profiles/$Role/skills
cp -f /seed/SOUL.md /opt/data/profiles/$Role/SOUL.md
rm -rf /opt/data/profiles/$Role/skills/*
cp -R /seed/skills/. /opt/data/profiles/$Role/skills/
if [ ! -f /opt/data/profiles/$Role/.env ]; then
  if [ -f /opt/data/profiles/dev/.env ]; then
    cp /opt/data/profiles/dev/.env /opt/data/profiles/$Role/.env
  elif [ -f /opt/data/.env ]; then
    cp /opt/data/.env /opt/data/profiles/$Role/.env
  fi
fi
if [ ! -f /opt/data/profiles/$Role/config.yaml ]; then
  cat > /opt/data/profiles/$Role/config.yaml <<'CFG'
model:
  provider: deepseek
  default: deepseek-flash
  base_url: ''
agent:
  max_turns: 16
auxiliary:
  background_review:
    enabled: false
skills:
  write_approval: true
memory:
  write_approval: true
CFG
else
  sed -i 's/max_turns: 8/max_turns: 16/' /opt/data/profiles/$Role/config.yaml
fi
chown -R 10000:10000 /opt/data/profiles/$Role
chmod 700 /opt/data/profiles/$Role
chmod 600 /opt/data/profiles/$Role/SOUL.md
if [ -f /opt/data/profiles/$Role/.env ]; then chmod 600 /opt/data/profiles/$Role/.env; fi
if [ -f /opt/data/profiles/$Role/config.yaml ]; then chmod 600 /opt/data/profiles/$Role/config.yaml; fi
find /opt/data/profiles/$Role/skills -type d -exec chmod 700 {} +
find /opt/data/profiles/$Role/skills -type f -exec chmod 600 {} +
if [ -f /opt/data/.env ]; then chown 10000:10000 /opt/data/.env; chmod 600 /opt/data/.env; fi
"@ -replace "`r`n", "`n"
& docker run --rm `
    --mount "type=volume,source=$volume,target=/opt/data" `
    --mount "type=bind,source=$profileDir,target=/seed,readonly" `
    --entrypoint sh hermes-agent:exp01 -lc $initScript
if ($LASTEXITCODE -ne 0) { throw "Profile initialization failed for $Role" }

if ($Role -eq 'dev') {
    & docker run --rm `
        --mount "type=volume,source=$devM2Volume,target=/m2_seed" `
        --entrypoint sh hermes-agent:exp01 -lc 'chown 10000:10000 /m2_seed && chmod 700 /m2_seed'
    if ($LASTEXITCODE -ne 0) { throw "Maven cache volume initialization failed ($devM2Volume)" }

    & docker run --rm --entrypoint sh $image -lc 'java -version >/dev/null 2>&1 && mvn -v >/dev/null 2>&1 && node -v >/dev/null 2>&1 && pnpm -v >/dev/null 2>&1'
    if ($LASTEXITCODE -ne 0) { throw "Dev preflight failed: $image lacks JDK 25/Maven/Node/pnpm. Rebuild script/agents/dev.Dockerfile." }
}

$mounts = @(
    "type=volume,source=$volume,target=/opt/data",
    "type=bind,source=$repo\docs,target=/workspace/docs,readonly",
    "type=bind,source=$repo\templates,target=/workspace/templates,readonly",
    "type=bind,source=$repo\AGENTS.md,target=/workspace/AGENTS.md,readonly"
)
$extraArgs = @('--name', "hermes-$Role")

switch ($Role) {
    'ba' {
        $mounts += "type=bind,source=$repo\docs\02-requirements,target=/workspace/docs/02-requirements"
        $extraArgs += @('-e', 'HERMES_WRITE_SAFE_ROOT=/opt/data:/workspace/docs/02-requirements')
    }
    'dev' {
        $mounts += "type=volume,source=$devM2Volume,target=/opt/data/.m2"
        $mounts += "type=bind,source=$repo\deliverable,target=/workspace/deliverable"
        $mounts += "type=bind,source=$repo\deliverable\connectivity,target=/workspace/deliverable/connectivity,readonly"
        $extraArgs += @('-e', 'HERMES_WRITE_SAFE_ROOT=/opt/data:/workspace/deliverable')
    }
    'tester-int' {
        $mounts += "type=bind,source=$repo\tests\qa-suite\integration,target=/workspace/tests/qa-suite/integration"
        $mounts += "type=bind,source=$repo\script,target=/workspace/script,readonly"
        $extraArgs += @('--add-host', 'host.docker.internal:host-gateway', '-e', 'HERMES_WRITE_SAFE_ROOT=/opt/data:/workspace/tests/qa-suite/integration')
    }
    'tester-reg-a' {
        $mounts += "type=bind,source=$repo\tests\qa-suite\regression-sconnect,target=/workspace/tests/qa-suite/regression-sconnect"
        $mounts += "type=bind,source=$repo\tests\qa-suite\ec1,target=/workspace/tests/qa-suite/ec1"
        $mounts += "type=bind,source=$repo\script,target=/workspace/script,readonly"
        $extraArgs += @('--add-host', 'host.docker.internal:host-gateway', '-e', 'HERMES_WRITE_SAFE_ROOT=/opt/data:/workspace/tests/qa-suite/regression-sconnect:/workspace/tests/qa-suite/ec1')
    }
    'tester-reg-b' {
        $mounts += "type=bind,source=$repo\tests\qa-suite\regression-powsybl,target=/workspace/tests/qa-suite/regression-powsybl"
        $mounts += "type=bind,source=$repo\script,target=/workspace/script,readonly"
        $extraArgs += @('--add-host', 'host.docker.internal:host-gateway', '-e', 'HERMES_WRITE_SAFE_ROOT=/opt/data:/workspace/tests/qa-suite/regression-powsybl')
    }
    'scrum-master' {
        $mounts += "type=bind,source=$repo\reports,target=/workspace/reports"
        $mounts += "type=bind,source=$repo\tests\qa-suite,target=/workspace/tests/qa-suite,readonly"
        $mounts += "type=bind,source=$repo\docs\04-baseline,target=/workspace/docs/04-baseline"
        $extraArgs += @('-e', 'HERMES_WRITE_SAFE_ROOT=/opt/data:/workspace/reports:/workspace/docs/04-baseline')
    }
}

$dockerArgs = @('run', '--rm') + $extraArgs
foreach ($mount in $mounts) { $dockerArgs += @('--mount', $mount) }
$dockerArgs += @('--workdir', '/workspace', $image, 'hermes', '-p', $Role, '-z', $Task, '--yolo')

& docker @dockerArgs
exit $LASTEXITCODE
