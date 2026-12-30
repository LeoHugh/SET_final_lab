#!/usr/bin/env bash
# SConnect — application layer in containers.
#
#   bash script/xcontainers.sh check
#   bash script/xcontainers.sh build        # jars -> app image, dist -> webconsole image
#   bash script/xcontainers.sh up [--build] [--seed]
#   bash script/xcontainers.sh status
#   bash script/xcontainers.sh logs [service]
#   bash script/xcontainers.sh smoke
#   bash script/xcontainers.sh down
#
# Containers: core, transport-http, transport-mqtt-1, transport-mqtt-2,
# transport-coap, transport-lwm2m, transport-snmp, edge, integration-executor,
# report, webconsole, swagger-ui (12). Infrastructure comes from
# script/xinfra.sh and is joined through the `sconnect_net` network.

SX_TAG=xcontainers
# shellcheck source=_deploy-common.sh
. "$(dirname "${BASH_SOURCE[0]}")/_deploy-common.sh"

# This script always drives the demo instance: 282xx, project sconnect.
# The development instance (xdev.sh) runs on 292xx with its own infrastructure,
# so both can be up at the same time.
load_config
use_profile containers

cmd="${1:-}"
shift || true

BUILD=0
SEED=0
for arg in "$@"; do
  case "$arg" in
    --build) BUILD=1 ;;
    --seed)  SEED=1 ;;
    *) die "unknown option: $arg" ;;
  esac
done

SERVICES="core edge integration-executor report transport-http transport-mqtt-1 transport-mqtt-2 transport-coap transport-lwm2m transport-snmp"
ENV_ONLY_SERVICES="simulation-service"

jar_for() {
  case "$1" in
    core)                 echo "deliverable/core/src/application/target" ;;
    integration-executor) echo "deliverable/core/src/integration/executor/target" ;;
    report)               echo "deliverable/core/src/report/target" ;;
    edge)                 echo "deliverable/edgeruntime/src/application/target" ;;
    transport-http)       echo "deliverable/connectivity/src/transport/http/target" ;;
    transport-mqtt-1|transport-mqtt-2) echo "deliverable/connectivity/src/transport/mqtt/target" ;;
    transport-coap)       echo "deliverable/connectivity/src/transport/coap/target" ;;
    transport-lwm2m)      echo "deliverable/connectivity/src/transport/lwm2m/target" ;;
    transport-snmp)       echo "deliverable/connectivity/src/transport/snmp/target" ;;
  esac
}

jars_ready() {
  local svc dir
  for svc in $SERVICES; do
    dir="$(jar_for "$svc")"
    compgen -G "$SX_ROOT/$dir/*-boot.jar" >/dev/null || return 1
  done
  return 0
}

# Renders env/<service>.env into .generated/env/<service>.env with Docker service
# names in place of `localhost`. Sourcing happens in a subshell so the overrides
# are applied *before* the file expands its own ${...:-default} expressions.
generate_env() {
  local svc
  for svc in $SERVICES $ENV_ONLY_SERVICES; do
    [ -f "$SX_ENV_DIR/$svc.env" ] || die "missing env file: $SX_ENV_DIR/$svc.env"
    (
      set -a
      # shellcheck disable=SC1090
      . "$SX_DEPLOY/deploy.env"
      export INFRA_DB_HOST=postgres \
             INFRA_CASSANDRA_HOST=cassandra \
             INFRA_REDIS_HOST=redis \
             INFRA_ZOOKEEPER_HOST=zookeeper \
             INFRA_KAFKA_HOSTS="kafka-1:29092,kafka-2:29092,kafka-3:29092" \
             CORE_RPC_HOST=core
      # Inside the stack the services listen on their default ports; the 282xx
      # numbers are only the host-side publishing, so they must not leak into
      # the container configuration.
      export INFRA_PG_PORT=5432 \
             INFRA_CASSANDRA_PORT=9042 \
             INFRA_ZOOKEEPER_PORT=2181 \
             INFRA_REDIS_PORT=6379
      # shellcheck disable=SC1090
      . "$SX_ENV_DIR/$svc.env"
      set +a
      if [ "${SC_CLUSTER_RENDER:-0}" = 1 ]; then
        while IFS= read -r key; do
          printf '%s=%s\n' "$key" "${!key}"
        done < <(sed -nE 's/^([A-Z_][A-Z0-9_]*)=.*/\1/p' "$SX_ENV_DIR/$svc.env" | LC_ALL=C sort -u)
      else
        env | grep -E '^[A-Za-z_][A-Za-z0-9_]*=' | grep -vE '^(PWD|OLDPWD|SHLVL|_|HOME|HOSTNAME|PATH|LS_COLORS|TERM|SHELL|USER|LOGNAME|OS|TEMP|TMP|WINDIR|COMSPEC|ComSpec|SYSTEMROOT|SystemRoot|SYSTEMDRIVE|SystemDrive|JAVA_HOME|MAVEN_HOME|M2_HOME|USERPROFILE|APPDATA|LOCALAPPDATA|PUBLIC|HOMEDRIVE|HOMEPATH|PATHEXT|PSModulePath|ALLUSERSPROFILE|ProgramData|ProgramFiles|CommonProgramFiles|ORIGINAL_PATH|MSYSTEM.*|MINGW.*|PROCESSOR_.*|NUMBER_OF_PROCESSORS|USERDOMAIN.*|USERNAME|COMPUTERNAME|OneDrive.*|WSLENV|HTTP_PROXY|HTTPS_PROXY|http_proxy|https_proxy|NO_PROXY|no_proxy)=' | LC_ALL=C sort
      fi
    ) >"$SX_GENERATED/$svc.env"
    log "env rendered: .generated/env/$svc.env"
  done
}

do_check() {
  require_docker
  load_config

  if jars_ready; then
    log "boot jars:      present"
  else
    warn "boot jars:      MISSING — run 'bash script/build.sh' (or mvn -f deliverable/core/src/pom.xml package)"
  fi

  local image
  for image in "$JRE_IMAGE" "$NGINX_IMAGE"; do
    if docker image inspect "$image" >/dev/null 2>&1; then
      log "image ok:       $image"
    else
      warn "image missing (pulled on first build): $image"
    fi
  done
  for image in "$APP_IMAGE" "$WEBCONSOLE_IMAGE"; do
    if docker image inspect "$image" >/dev/null 2>&1; then log "image ok:       $image"
    else log "image build:    $image (built by 'bash script/xcontainers.sh build')"; fi
  done

  local port
  for port in "$CORE_HTTP_PORT" "$WEBCONSOLE_PORT" "$SWAGGER_PORT"; do
    if port_open "$port" && ! docker ps --format '{{.Ports}}' | grep -q ":$port->"; then
      warn "host port $port is already in use by another process"
    fi
  done

  if infra_healthy; then log "infrastructure: healthy"
  elif infra_running; then warn "infrastructure: starting or unhealthy"
  else warn "infrastructure: NOT running — run 'bash script/xinfra.sh up' first"; fi

  local mode; mode="$(current_mode)"
  [ -n "$mode" ] && log "current application mode: $mode"
  return 0
}

do_build() {
  load_config
  jars_ready || die "boot jars missing — run 'bash script/build.sh' first"

  log "building $APP_IMAGE"
  docker build --build-arg "JRE_IMAGE=$JRE_IMAGE" -f "$SX_DEPLOY/image/app.Dockerfile" -t "$APP_IMAGE" "$SX_ROOT"

  local dist="$SX_ROOT/deliverable/webconsole/src/apps/console/dist"
  if [ ! -d "$dist" ]; then
    if command -v pnpm >/dev/null 2>&1; then
      log "building the web console (pnpm build:sconnect)"
      ( cd "$SX_ROOT/deliverable/webconsole/src" && pnpm install --frozen-lockfile && pnpm run build:sconnect )
    else
      warn "pnpm not found — skipping the web console image (install pnpm 11.16.0 or provide $dist)"
      return 0
    fi
  fi
  log "building $WEBCONSOLE_IMAGE"
  docker build --build-arg "NGINX_IMAGE=$NGINX_IMAGE" -f "$SX_DEPLOY/image/webconsole.Dockerfile" -t "$WEBCONSOLE_IMAGE" "$SX_ROOT"
}

do_up() {
  do_check
  require_infra

  if [ "$BUILD" = 1 ] || ! docker image inspect "$APP_IMAGE" >/dev/null 2>&1; then
    do_build
  fi

  generate_env
  # The schema must exist before core starts, otherwise it crash-loops and
  # `--wait` fails. The installer runs on the host against the published
  # infrastructure port, so it does not need any application container.
  if [ "$SEED" = 1 ]; then
    bash "$(dirname "${BASH_SOURCE[0]}")/xinfra.sh" --profile=containers seed
  fi

  # Ensure Kafka sim.task.req has >= 2 partitions for dual-replica consumer group load balancing (AC-15-2)
  local kafka_c="${COMPOSE_PROJECT_NAME}-kafka-1-1"
  if docker ps --format '{{.Names}}' | grep -qx "$kafka_c"; then
    docker exec "$kafka_c" /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka-1:29092 \
      --create --if-not-exists --topic sim.task.req --partitions 4 --replication-factor 1 >/dev/null 2>&1 || true
    docker exec "$kafka_c" /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka-1:29092 \
      --alter --topic sim.task.req --partitions 4 >/dev/null 2>&1 || true
    docker exec "$kafka_c" /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka-1:29092 \
      --create --if-not-exists --topic sim.task.res --partitions 4 --replication-factor 1 >/dev/null 2>&1 || true
  fi

  log "starting application containers"
  compose_app up -d --wait --wait-timeout 600
  compose_app ps --format 'table {{.Service}}\t{{.Status}}\t{{.Ports}}'

  if wait_http "http://localhost:$CORE_HTTP_PORT/actuator/health" 60 3; then
    log "core is up: http://localhost:$CORE_HTTP_PORT"
  else
    warn "core did not answer on http://localhost:$CORE_HTTP_PORT/actuator/health"
  fi

  # Demo content lives behind the setup endpoint, so it can only be loaded once
  # core answers. `--seed` therefore means "schema + admin account + demo data".
  if [ "$SEED" = 1 ]; then
    ensure_setup_complete || warn "first-run setup did not complete — run 'bash script/xcontainers.sh up --seed' again once core is healthy"
  fi
}

do_status() {
  load_config
  compose_app ps --format 'table {{.Service}}\t{{.Status}}\t{{.Ports}}'
  log "mode file says: $(current_mode || echo none)"
}

do_logs() {
  load_config
  compose_app logs -f --tail=50 "$@"
}

do_smoke() {
  load_config
  local failed=0
  check() { if http_ok "$1"; then log "ok   $2"; else warn "fail $2 ($1)"; failed=1; fi; }

  check "http://localhost:$CORE_HTTP_PORT/actuator/health" "core health"
  check "http://localhost:$TRANSPORT_HTTP_PORT/actuator/health" "http transport health"
  check "http://localhost:$WEBCONSOLE_PORT/healthz-web" "web console front door"
  check "http://localhost:$SWAGGER_PORT/" "swagger ui"

  [ "$failed" = 0 ] || die "smoke failed"
  log "smoke passed"
}

do_down() {
  load_config
  log "stopping application containers (infrastructure untouched)"
  # No --remove-orphans here: the infrastructure containers belong to the same
  # compose project, so compose would treat them as orphans of app.yml and
  # delete the database containers along with the application.
  compose_app down
}

case "$cmd" in
  check)  do_check ;;
  render) load_config; generate_env ;;
  build)  do_build ;;
  up)     do_up ;;
  status) do_status ;;
  logs)   do_logs "$@" ;;
  smoke)  do_smoke ;;
  down)   do_down ;;
  ""|-h|--help) print_layers ;;
  *) die "unknown command: $cmd" ;;
esac
