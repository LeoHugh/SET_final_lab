# SConnect 4.4.5 Cluster Deployment Slice (s4-gateway)

## Topology (single-host Compose)

- `gateway` (`sconnect/gateway:4.4.5`, built from `gateway.Dockerfile` on `nginx:1.27-alpine`,
  `deploy.replicas: 1`): only public entry, bound to `127.0.0.1:28200:80`.
  - `nginx.conf` is baked into the image via `COPY`; there is no host bind mount.
  - `/` -> `webconsole` replicas (`:80`, 2 replicas, stateless).
  - `/api/**` and WebSocket -> `core` replicas (`:28280`, 2 replicas), all `/api/simulation/**`
    traffic passes through Core authentication; no `simulation-service` route or bypass exists.
  - Shared proxy directives live at `server` level (single source of truth, no per-location copy).
  - Response header `X-SC-Upstream` is set from a `map $upstream_addr` that keeps only the last
    (successful) upstream address; client-supplied values are stripped.
  - Docker embedded DNS resolver `127.0.0.11 valid=1s`, `resolver_timeout 1s`;
    upstream `zone` + `server ... resolve`.
  - Timeouts: `proxy_connect_timeout 350ms`, `proxy_next_upstream_tries 2`,
    `proxy_next_upstream_timeout 2s` (connect budget is well below the total retry budget).
  - Retry: only idempotent GET/HEAD on `error timeout http_502 http_504`; `non_idempotent` is
    never enabled and business 503 is not retried/swallowed.
  - Access log records `$request_method $uri $status` only; `$uri` excludes the query string,
    so JWT-bearing URLs are never logged.
  - Upload limit: `client_max_body_size 20m`.
- `webconsole` (sconnect/webconsole:4.4.5, `deploy.replicas: 2`): `CORE_HTTP_HOST=core`, `CORE_HTTP_PORT=28280`.
- `core` (sconnect/app:4.4.5, `deploy.replicas: 2`, memory limit 1024M): `HTTP_BIND_PORT=28280`,
  `SC_SERVICE_TYPE=sc-core`, `INSTALL_DATA_DIR=/app/data`, `CACHE_TYPE=redis`,
  cluster mode `SC_SIM_CLUSTER_ENABLED=true`, discovery via `SC_SIM_DISCOVERY_HOST=simulation-service`
  / `SC_SIM_DISCOVERY_PORT=28193`, legacy `SC_SIM_INTERNAL_URLS`/`SC_SIM_INTERNAL_URL` forced empty.
  Per-replica `SC_SERVICE_ID` and `SERVICE_ID` are derived from container `$HOSTNAME` in `sh -ec`,
  then `exec java -jar /app/jars/core.jar`.
  JVM options: `-XX:ActiveProcessorCount=2 -XX:MaxRAMPercentage=65`.
  Healthcheck uses `bash -ec` with `/dev/tcp` HTTP/1.0 GET `/actuator/health`, requiring a `200`
  status line (the JRE image has no `curl`/`wget` but does have `bash`).
  `stop_grace_period: 30s`.
- `simulation-service` (sconnect/simulation:4.4.5, `deploy.replicas: ${SIM_REPLICAS:-2}`,
  memory limit 1024M): internal port `28193` only, never published to the host; no main database
  credentials and no Groovy. Same `/dev/tcp` bash healthcheck, `-XX:ActiveProcessorCount=2
  -XX:MaxRAMPercentage=65`, `stop_grace_period: 30s`.
- `sim-redis` (redis:7-alpine, `deploy.replicas: 1`, `--appendonly yes`, named volume
  `sim-redis-data`, healthcheck, `stop_grace_period: 20s`): dedicated internal bridge network
  `sim-redis` shared only with `core` and `simulation-service`. No explicit network `name` is set,
  so Compose scopes it to the project and avoids cross-project collisions. No shared host bind
  directory carries business state.

## Networks and external dependencies

- `sconnect_net` is an **external** network joining the existing Kafka, PostgreSQL, Cassandra,
  ZooKeeper and other platform services. Create it before `docker compose up` if absent
  (`docker network create sconnect_net`).
- `sim-redis` is an internal bridge network scoped to this Compose project and used only by
  `sim-redis`, `core` and `simulation-service`.

## Environment injection (host-driven)

The host deployment scripts own secrets and generated env files outside this delivery package.
Compose references them with long-form `env_file` and `required: false` so static rendering
checks work without secrets present:

- `../../../../script/deploy/.generated/env/core.env`
- `../../../../script/deploy/.generated/env/simulation-service.env`

No real secrets are stored in this repository. The host must generate both files before deploy.

## JVM DNS caching

`java.security` sets `networkaddress.cache.ttl=1` and `networkaddress.cache.negative.ttl=1`.
It is defined as a top-level Compose `config` (`java-security`, `file: ./java.security`) and
mounted read-only into `core` and `simulation-service` at `/app/config/java.security`, then
loaded through `JAVA_TOOL_OPTIONS=-Djava.security.properties=/app/config/java.security`, so
scale-in/scale-out and failover DNS changes are observed within ~1s. Both services expose
`/actuator/health` for container healthchecks.

## Scaling and checks

- Default simulation replicas: 2; override with `SIM_REPLICAS=3 docker compose up -d`
  (2 -> 3 -> 2 supported without fixed container names).
- Compose file is self-contained (no `extends`), uses no fixed `container_name` and no
  business-file bind mounts.
- Images are pinned to `4.4.5`; no `latest` tag is used.
- Render check: `docker compose -f compose.yml config`.
