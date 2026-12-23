#!/usr/bin/env bash
set -euo pipefail

usage() {
  echo "Usage: bash script/xagent.sh -r <role> -t \"<task>\"" >&2
  echo "Roles: ba, dev, scrum-master, tester-int, tester-reg-a, tester-reg-b" >&2
  exit 2
}

ROLE=""
TASK=""
while getopts "r:t:h" opt; do
  case "$opt" in
    r) ROLE="${OPTARG}" ;;
    t) TASK="${OPTARG}" ;;
    h) usage ;;
    *) usage ;;
  esac
done

case "$ROLE" in
  ba|dev|scrum-master|tester-int|tester-reg-a|tester-reg-b) ;;
  *) usage ;;
esac
if [ -z "$TASK" ]; then usage; fi

REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VOLUME="hermes-exp01-data-v2"
DEV_M2_VOLUME="sconnect-dev-m2"
if [ "$ROLE" = "dev" ]; then IMAGE="hermes-dev:4.4"; else IMAGE="hermes-agent:exp01"; fi
PROFILE="$REPO/profiles/$ROLE"

if [ ! -f "$PROFILE/SOUL.md" ] || [ ! -d "$PROFILE/skills" ]; then
  echo "Missing profile SOUL.md or skills/: $PROFILE" >&2
  exit 1
fi
if ! docker image inspect "$IMAGE" >/dev/null 2>&1; then
  echo "Image $IMAGE not found. For dev: docker build -f script/agents/dev.Dockerfile -t hermes-dev:4.4 script/agents" >&2
  exit 1
fi

# Synchronize SOUL.md and skills/ into the named volume profile; never mount host files as profile.
docker run --rm \
  --mount "type=volume,source=$VOLUME,target=/opt/data" \
  --mount "type=bind,source=$PROFILE,target=/seed,readonly" \
  --entrypoint sh hermes-agent:exp01 -lc "
set -eu
mkdir -p /opt/data/profiles/$ROLE/skills
cp -f /seed/SOUL.md /opt/data/profiles/$ROLE/SOUL.md
rm -rf /opt/data/profiles/$ROLE/skills/*
cp -R /seed/skills/. /opt/data/profiles/$ROLE/skills/
if [ ! -f /opt/data/profiles/$ROLE/.env ]; then
  if [ -f /opt/data/profiles/dev/.env ]; then
    cp /opt/data/profiles/dev/.env /opt/data/profiles/$ROLE/.env
  elif [ -f /opt/data/.env ]; then
    cp /opt/data/.env /opt/data/profiles/$ROLE/.env
  fi
fi
if [ ! -f /opt/data/profiles/$ROLE/config.yaml ]; then
  cat > /opt/data/profiles/$ROLE/config.yaml <<'CFG'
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
  sed -i 's/max_turns: 8/max_turns: 16/' /opt/data/profiles/$ROLE/config.yaml
fi
chown -R 10000:10000 /opt/data/profiles/$ROLE
chmod 700 /opt/data/profiles/$ROLE
chmod 600 /opt/data/profiles/$ROLE/SOUL.md
if [ -f /opt/data/profiles/$ROLE/.env ]; then chmod 600 /opt/data/profiles/$ROLE/.env; fi
if [ -f /opt/data/profiles/$ROLE/config.yaml ]; then chmod 600 /opt/data/profiles/$ROLE/config.yaml; fi
find /opt/data/profiles/$ROLE/skills -type d -exec chmod 700 {} +
find /opt/data/profiles/$ROLE/skills -type f -exec chmod 600 {} +
if [ -f /opt/data/.env ]; then chown 10000:10000 /opt/data/.env; chmod 600 /opt/data/.env; fi
"

if [ "$ROLE" = "dev" ]; then
  docker run --rm \
    --mount "type=volume,source=$DEV_M2_VOLUME,target=/m2_seed" \
    --entrypoint sh hermes-agent:exp01 -lc 'chown 10000:10000 /m2_seed && chmod 700 /m2_seed'
  if ! docker run --rm --entrypoint sh "$IMAGE" -lc \
    'java -version >/dev/null 2>&1 && mvn -v >/dev/null 2>&1 && node -v >/dev/null 2>&1 && pnpm -v >/dev/null 2>&1'; then
    echo "Dev preflight failed: $IMAGE lacks JDK 25/Maven/Node/pnpm. Rebuild script/agents/dev.Dockerfile." >&2
    exit 1
  fi
fi

MOUNTS=(
  "type=volume,source=$VOLUME,target=/opt/data"
  "type=bind,source=$REPO/docs,target=/workspace/docs,readonly"
  "type=bind,source=$REPO/templates,target=/workspace/templates,readonly"
  "type=bind,source=$REPO/AGENTS.md,target=/workspace/AGENTS.md,readonly"
)
EXTRA_ARGS=(--name "hermes-$ROLE")

case "$ROLE" in
  ba)
    MOUNTS+=("type=bind,source=$REPO/docs/02-requirements,target=/workspace/docs/02-requirements")
    EXTRA_ARGS+=(-e "HERMES_WRITE_SAFE_ROOT=/opt/data:/workspace/docs/02-requirements")
    ;;
  dev)
    MOUNTS+=("type=volume,source=$DEV_M2_VOLUME,target=/opt/data/.m2")
    MOUNTS+=("type=bind,source=$REPO/deliverable,target=/workspace/deliverable")
    MOUNTS+=("type=bind,source=$REPO/deliverable/connectivity,target=/workspace/deliverable/connectivity,readonly")
    EXTRA_ARGS+=(-e "HERMES_WRITE_SAFE_ROOT=/opt/data:/workspace/deliverable")
    ;;
  tester-int)
    MOUNTS+=("type=bind,source=$REPO/tests/qa-suite/integration,target=/workspace/tests/qa-suite/integration")
    MOUNTS+=("type=bind,source=$REPO/script,target=/workspace/script,readonly")
    EXTRA_ARGS+=(--add-host "host.docker.internal:host-gateway" -e "HERMES_WRITE_SAFE_ROOT=/opt/data:/workspace/tests/qa-suite/integration")
    ;;
  tester-reg-a)
    MOUNTS+=("type=bind,source=$REPO/tests/qa-suite/regression-sconnect,target=/workspace/tests/qa-suite/regression-sconnect")
    MOUNTS+=("type=bind,source=$REPO/tests/qa-suite/ec1,target=/workspace/tests/qa-suite/ec1")
    MOUNTS+=("type=bind,source=$REPO/script,target=/workspace/script,readonly")
    EXTRA_ARGS+=(--add-host "host.docker.internal:host-gateway" -e "HERMES_WRITE_SAFE_ROOT=/opt/data:/workspace/tests/qa-suite/regression-sconnect:/workspace/tests/qa-suite/ec1")
    ;;
  tester-reg-b)
    MOUNTS+=("type=bind,source=$REPO/tests/qa-suite/regression-powsybl,target=/workspace/tests/qa-suite/regression-powsybl")
    MOUNTS+=("type=bind,source=$REPO/script,target=/workspace/script,readonly")
    EXTRA_ARGS+=(--add-host "host.docker.internal:host-gateway" -e "HERMES_WRITE_SAFE_ROOT=/opt/data:/workspace/tests/qa-suite/regression-powsybl")
    ;;
  scrum-master)
    MOUNTS+=("type=bind,source=$REPO/reports,target=/workspace/reports")
    MOUNTS+=("type=bind,source=$REPO/tests/qa-suite,target=/workspace/tests/qa-suite,readonly")
    MOUNTS+=("type=bind,source=$REPO/docs/04-baseline,target=/workspace/docs/04-baseline")
    EXTRA_ARGS+=(-e "HERMES_WRITE_SAFE_ROOT=/opt/data:/workspace/reports:/workspace/docs/04-baseline")
    ;;
esac

ARGS=(run --rm "${EXTRA_ARGS[@]}")
for mount in "${MOUNTS[@]}"; do
  ARGS+=(--mount "$mount")
done
ARGS+=(--workdir /workspace "$IMAGE" hermes -p "$ROLE" -z "$TASK" --yolo)

exec docker "${ARGS[@]}"
