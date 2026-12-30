# SConnect 4.4.5 Cluster Deployment Slice (s4-gateway)

## Topology (single-host Compose)

- `gateway` (nginx:1.27-alpine): only public entry, bound to `127.0.0.1:28200:80`.
  - `/` -> `webconsole` replicas (`:80`, 2 replicas, stateless).
  - `/api/**` and WebSocket -> `core` replicas (`:28280`, 2 replicas), all `/api/simulation/**`
    traffic passes through Core authentication; no `simulation-service` route or bypass exists.
  - Response header `X-SC-Upstream` is always overwritten with the real upstream instance
    (`$upstream_addr`), client-supplied values are stripped.
  - Docker embedded DNS resolver `127.0.0.11`; upstream `zone` + `server ... resolve`;
    connect/next-upstream timeout 2s; idempotent GET/HEAD retried, non-idempotent POST not replayed.
  - Upload limit: `client_max_body_size 20m`.
- `webconsole` (sconnect/webconsole:4.4.5, `deploy.replicas: 2`): `CORE_HTTP_HOST=core`, `CORE_HTTP_PORT=28280`.
- `core` (sconnect/app:4.4.5, `deploy.replicas: 2`): `HTTP_BIND_PORT=28280`,
  `SC_SERVICE_TYPE=sc-core`, `INSTALL_DATA_DIR=/app/data`, `CACHE_TYPE=redis`,
  cluster mode `SC_SIM_CLUSTER_ENABLED=true`, discovery via `SC_SIM_DISCOVERY_HOST=simulation-service`
  / `SC_SIM_DISCOVERY_PORT=28193`, legacy `SC_SIM_INTERNAL_URLS`/`SC_SIM_INTERNAL_URL` forced empty.
  Per-replica `SC_SERVICE_ID` and `SERVICE_ID` are derived from container `$HOSTNAME` in `sh -ec`,
  then `exec java -jar /app/jars/core.jar`.
- `simulation-service` (sconnect/simulation:4.4.5, `deploy.replicas: ${SIM_REPLICAS:-2}`): internal
  port `28193` only, never published to the host; no main database credentials and no Groovy.
- `sim-redis` (redis:7-alpine, `--appendonly yes`, named volume `sim-redis-data`, healthcheck):
  dedicated internal state network `sim-redis` shared only with `core` and `simulation-service`.
  No shared host bind directory carries business state.

## Networks and external dependencies

- `sconnect_net` is an **external** network joining the existing Kafka, PostgreSQL, Cassandra,
  ZooKeeper and other platform services. Create it before `docker compose up` if absent
  (`docker network create sconnect_net`).
- `sim-redis` (`sconnect_sim_redis`) is an internal bridge network used only by `sim-redis`,
  `core` and `simulation-service`.

## Environment injection (host-driven)

The host deployment scripts own secrets and generated env files outside this delivery package.
Compose references them with long-form `env_file` and `required: false` so static rendering
checks work without secrets present:

- `../../../../script/deploy/.generated/env/core.env`
- `../../../../script/deploy/.generated/env/simulation-service.env`

No real secrets are stored in this repository. The host must generate both files before deploy.

## JVM DNS caching

`java.security` sets `networkaddress.cache.ttl=1` and `networkaddress.cache.negative.ttl=1`.
It is mounted read-only at `/app/config/java.security` and loaded through
`JAVA_TOOL_OPTIONS=-Djava.security.properties=/app/config/java.security` for both `core`
and `simulation-service`, so scale-in/scale-out and failover DNS changes are observed within ~1s.
Both services expose `/actuator/health` for container healthchecks.

## Scaling and checks

- Default simulation replicas: 2; override with `SIM_REPLICAS=3 docker compose up -d`
  (2 -> 3 -> 2 supported without fixed container names).
- Compose file is self-contained (no `extends`), uses no fixed `container_name` and no
  business-file bind mounts.
- Images are pinned to `4.4.5`; no `latest` tag is used.
- Render check: `docker compose -f compose.yml config`.
