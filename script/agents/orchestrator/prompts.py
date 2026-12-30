#!/usr/bin/env python3
"""
Structured Stage Prompt Templates for the SConnect x PowSyBl Multi-Agent Factory.

Every prompt enforces:
  - Reading `/workspace/AGENTS.md`, `/workspace/templates/交付与度量模板集.md`,
    and the raw course assignment mounted read-only at `/workspace/assignment/`.
  - Strict role write boundaries and zero-fabrication honesty rules.
  - Zero human sign-off / approval tables in any generated document.
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import List, Tuple

COMMON_GUARDRAILS = """
Mandatory global constraints (violating any rule fails `xcheck-turn` immediately):
1. Read `/workspace/AGENTS.md` and `/workspace/templates/交付与度量模板集.md` before acting.
2. Read the raw initial course assignment materials mounted read-only under `/workspace/assignment/` (if present).
3. Stay strictly inside your role's writable mount (`$HERMES_WRITE_SAFE_ROOT`). Never touch other roles' paths.
4. NEVER create `src/test/` anywhere (Java unit tests live ONLY at top-level `<module>/test/`).
5. NEVER modify `deliverable/connectivity/` (0-diff redline vs `4.4.1`).
6. `deliverable/core` must have ZERO `powsybl` dependencies; `deliverable/productservices` must have ZERO PostgreSQL / Cassandra / Groovy dependencies.
7. NEVER include human sign-off / signature / approval tables in any markdown document.
8. Honesty redline: NEVER fabricate test passes, coverage numbers, exit codes, or metrics. Every claim must cite real executed commands and outputs.
9. 1:N Test Case / Test Result separation: static test-case libraries (`tests/qa-suite/**/test-cases-*.md`) MUST remain pure reusable specifications with ZERO transient execution statuses (`待红灯`, `待执行`, `PASS`, `FAIL` status tags); every execution round MUST produce a separate Test Run report under `reports/<sprint>/test-runs/run-<version>-<round>.md` (Template §2.5) referencing each `TC ID` with its expected assertion, actual outcome, verdict, log path, and linked `BUG ID`.
""".strip()


@dataclass(frozen=True)
class SprintSpec:
    sprint_id: str          # sprint0 | sprint1 | sprint2 | sprint3
    version: str            # 4.4.1 | 4.4.2 | 4.4.3 | 4.4.4
    prev_version: str       # "" | 4.4.1 | 4.4.2 | 4.4.3
    rc_tag: str             # "" | rc-4.4.2 | rc-4.4.3 | rc-4.4.4
    pbi_range: str
    theme: str
    dev_slices: Tuple[Tuple[str, str], ...]   # (branch_slug, slice_objective)


SPRINT_SPECS: List[SprintSpec] = [
    SprintSpec(
        sprint_id="sprint0",
        version="4.4.1",
        prev_version="",
        rc_tag="",
        pbi_range="Baseline & Architecture Freeze",
        theme="SConnect 4.4.1 baseline audit, PowSyBl 7.5.0 + OpenLoadFlow 3.0.2 feasibility & fusion architecture, OpenAPI/AsyncAPI contracts, 11 feature flags defaults, and IEEE 14/30/118 reference fixtures.",
        dev_slices=(),
    ),
    SprintSpec(
        sprint_id="sprint1",
        version="4.4.2",
        prev_version="4.4.1",
        rc_tag="rc-4.4.2",
        pbi_range="PBI-01 ~ PBI-06",
        theme="SIMULATION_ENGINEER RBAC & menu, built-in IEEE 14/30/118 instantiation, async AC/DC LOAD_FLOW via Kafka (sim.task.req/res), simulation_model/task/outbox schema, WebSocket notifications, alert stub, and 501 feature-flag stubs.",
        dev_slices=(
            ("pbi-01-03-sim-engine", "Implement productservices/simulation-service 4.4.2 with PowSyBl 7.5.0 + OpenLoadFlow 3.0.2 + KLU health check, built-in IEEE 14/30/118, AC/DC load flow solver, Kafka consumer/producer, internal engine API, and 1:1 unit tests + JaCoCo >= 75%."),
            ("pbi-01-06-core-api", "Implement core SIMULATION_ENGINEER role, DB upgrade schema (simulation_model/task/outbox), REST APIs (/api/simulation/**), Kafka bridge, WS notifications, alert stub, 501 stubs for Sprint 2/3 flags, and 1:1 unit tests."),
            ("pbi-04-06-webconsole-compose", "Implement webconsole /simulation workbench UI (built-in models, AC/DC load flow submit/poll/results) and Docker Compose integration (sconnect/simulation:4.4.2, sconnect/app:4.4.2, sconnect/webconsole:4.4.2) with zero :latest tags."),
        ),
    ),
    SprintSpec(
        sprint_id="sprint2",
        version="4.4.3",
        prev_version="4.4.2",
        rc_tag="rc-4.4.3",
        pbi_range="PBI-07 ~ PBI-12",
        theme="Custom model upload (XIIDM/IEEE_CDF/MATPOWER + anti-XXE + 20MB/50MB limit + SHA-256), loadScale & adjustments recomputation, N-1 security analysis (VariantManager reuse, ISLANDED/NON_CONVERGED), SLD/NAD SVG with 4-layer zero-XSS + DOMPurify + ECharts, real SConnect platform Alarm 1:1 linkage (SC_SIM_ALERT_STUB=false), task search, cancel & 60s timeout Saga.",
        dev_slices=(
            ("pbi-07-08-upload-adjustments", "Upgrade productservices & core to 4.4.3 for PBI-07 (XIIDM/IEEE_CDF/MATPOWER parsers, anti-XXE, SHA-256, 50MB PayloadSizeFilter for /api/simulation/models) and PBI-08 (loadScale + adjustments) with 1:1 unit tests."),
            ("pbi-09-10-n1-diagrams", "Implement PBI-09 (N-1 security analysis with VariantManager reuse, ISLANDED/NON_CONVERGED iterationCount=null, violation grading) and PBI-10 (SLD + pure-SVG NAD with zero-XSS sanitizer & headless DejaVu fonts) with 1:1 unit tests."),
            ("pbi-11-12-alarms-cancel-ui", "Implement PBI-11 (real SConnect Alarm 1:1 linkage written BEFORE marking SUCCEEDED, SC_SIM_ALERT_STUB=false), PBI-12 (7-filter task search, cancel, 60s timeout Saga), webconsole upload/adjustments/N-1/SVG/ECharts UI, and 4.4.3 env flags."),
        ),
    ),
    SprintSpec(
        sprint_id="sprint3",
        version="4.4.4",
        prev_version="4.4.3",
        rc_tag="rc-4.4.4",
        pbi_range="PBI-13 ~ PBI-18 + AC-D1..D5",
        theme="Role grant/revoke instant enforcement (UserService.saveUser(..., false) + live JWT guard + audit), Ops aggregation (/api/admin/simulation/ops + /actuator/prometheus + webconsole /simulation/ops), global 429 rate-limit & bounded solver executor (SC_SIM_RATE_LIMIT_ENABLED=true, dual-replica capacity=24), 503 degradation & main-business zero-regression, dual-replica HA compose (simulation-service-1/2, restart: always, MTTR <= 30s), edge DB auto-seed, security hardening, and GA 4.4.4 closeout.",
        dev_slices=(
            ("pbi-13-14-sim-engine-444", "Upgrade productservices to 4.4.4: micrometer-registry-prometheus (/actuator/prometheus), bounded ThreadPoolExecutor(maxConcurrent, queueCapacity) with overflow FAILED+SIM-429-001+QUEUE_FULL, startup bounds validation, Kafka concurrency=maxConcurrent, and 1:1 unit tests + JaCoCo >= 80%."),
            ("pbi-13-14-core-ops-ratelimit", "Implement core 4.4.4: multi-replica SimulationInternalClient, SimulationLiveRoleService (instant revoke 403 SIM-403-001), SimulationOpsAndGovernanceService & SimulationAdminController (/api/admin/simulation/ops, /audit, /users/{userId}/roles/SIMULATION_ENGINEER via UserService.saveUser(..., false), /tenant), Sprint 3 precedence (400 -> 503 -> 429), AC-D1 SIM-400-005 mapping, and 1:1 unit tests."),
            ("pbi-15-ha-compose-webconsole", "Implement dual-replica HA script/deploy/app.yml (pinned container_name simulation-service-1/2, restart: always, 1536m/2cpus), flip SC_SIM_RATE_LIMIT_ENABLED=true & 4.4.4 env, idempotent sconnect_edge seed in xinfra.sh, Kafka 4-partition setup in xcontainers.sh, and admin-only webconsole /simulation/ops view (zero v-html)."),
        ),
    ),
    SprintSpec(
        sprint_id="sprint4", version="4.4.5", prev_version="4.4.4", rc_tag="rc-4.4.5",
        pbi_range="PBI-19..PBI-22",
        theme=(
            "鲁瑞特，统一原生微服务。保留 SConnect 与 PowSyBl 契约，单机 Docker Compose，"
            "一个 Nginx 网关/LB 对外 28200，根路径负载均衡至 2 个无状态 webconsole，"
            "/api 和 WebSocket 经网关到 2 个唯一实例 ID 的 Core 鉴权。"
            "用 Docker 内置 DNS 服务注册发现，服务名 simulation-service，N 个副本，缺省 2。"
            "同步调用动态发现健康实例，Kafka 消费组分摊异步任务。"
            "跨实例可见的业务状态全下沉 Redis/DB，Redis 开 AOF，禁止依赖共享目录。"
            "任务、租户、权限、全局限流和幂等以数据库事务或 Redis 原子操作为准。"
            "验收覆盖 2→3→2 动态伸缩、Core 切换、跨节点登录/撤权、故障重试、重复交付、"
            "全停降级、并发正确性与真实潮流结果。定义 UC-11..14 的 MF/AF 和各轨分工，"
            "保持既有接口、UC-01..10、开关与 400/503/429 顺序。"
        ),
        dev_slices=(
            ("s4-gateway", "Compose in deliverable/productservices/config/cluster, Nginx Docker DNS LB, 2 webconsole / 2 core, N simulation-service, private sim-redis AOF. Use SC_SIM_CLUSTER_ENABLED=true, SIM_REPLICAS, port 28200, X-SC-Upstream. Contract UC-11."),
            ("s4-discovery", "Dynamic Docker DNS discovery, HTTP failover and cluster health/capacity. No static endpoints in cluster mode. UC-12."),
            ("s4-state", "Redis binary storage for models/results/diagrams and shared authorization. Core DAO owns SQL, simulation never receives DB credentials."),
            ("s4-consistency", "Global atomic admission and idempotency, DB uniqueness, transactional outbox with retry, concurrent schema initialization."),
            ("s4-events", "Idempotent execution, cancel/terminal state in Redis, acknowledge after publish, multi-Core WebSocket fanout and tenant isolation."),
        ),
    ),
]


def get_sprint_spec(sprint_id: str) -> SprintSpec:
    for s in SPRINT_SPECS:
        if s.sprint_id == sprint_id:
            return s
    raise ValueError(f"Unknown sprint_id: {sprint_id}")


def build_stage1_ba_prompt(spec: SprintSpec) -> str:
    return f"""
You are the `ba` role executing Stage 1 of {spec.sprint_id.upper()} (target version `{spec.version}`, previous baseline `{spec.prev_version or 'initial'}`).

Objective:
- Inspect `/workspace/assignment/` (the raw course assignment & lectures), `/workspace/docs/01-architecture/`, `/workspace/docs/02-requirements/contracts/`, and any prior sprint backlog/baseline reports.
- Author and freeze `/workspace/docs/02-requirements/{spec.sprint_id}-backlog.md` covering `{spec.pbi_range}`:
  {spec.theme}
- Define numbered Acceptance Criteria (`AC-*`), exact MF/AF ownership for existing and new UCs, HTTP/error-code precedence, frozen 11 feature flags snapshot, Stage 2 three-track test guidance, and Stage 3 vertical slice plan.
- Ensure contracts remain single-source-of-truth and zero human sign-off tables exist.

{COMMON_GUARDRAILS}
""".strip()


def build_stage2_tester_prompt(spec: SprintSpec, role: str) -> str:
    if spec.sprint_id == "sprint4":
        track, focus = {'tester-int': ['integration', 'TC-CLINT-0001 起。拓扑检查 gateway 唯一业务入口、2 个 Core，动态检查跨 Core 并发同键提交、异租户隔离、权限与全局限流。'], 'tester-reg-a': ['regression-sconnect', 'TC-CLREG-0001 起。拓扑检查 2 WebUI+2 Core 且入口不直连，动态检查统一入口跨节点访问静态资源、登录态、错误 JWT、原业务回归，独立入口承担 Sprint 4 扩展 EC1。'], 'tester-reg-b': ['regression-powsybl', 'TC-CLSIM-0001 起。拓扑检查仿真服务使用可扩容单一服务名、无固定容器名、没有共享文件系统、存在 sim-redis。动态验证异步真实 IEEE 算例结果、查询一致、可扩展性。']}[role]
        return (f"{role} 仅写 /workspace/tests/qa-suite/{track}/。先读 /workspace/docs/02-requirements/sprint4-backlog.md。{focus}\n"
                + 'Sprint 4 测试补充约束（优先于通用提示词中的旧版约定）：\n仅改本轨，保留 Sprint 1..3 和原有 EC1 脚本，独立入口统一为所在轨目录下 run-sprint4.sh（set -eu，定位自身目录，调用 Python 3 标准库脚本，不能 pip），配套 test-cases-sprint4.md，表格每行 TC ID 在首列，写你负责的 4 至 7 条高价值自动化 TC 和 MF/AF 映射，必须有真实可执行断言。快速完成，控制在 6 轮 API 调用内，避免长篇解释。必须给入口加以下三个模式：\n1 --fixtures-only 本地夹具自检，确保离线通过。\n2 --topology <json路径> 用宿主导出的真实 Docker Compose config --format json（只保留 services 对象及各服务的 image,deploy,ports,environment 白名单,volumes,container_name,command，敏感字段已删），验证属于本轨的部署契约。只读指定 JSON，不读源文件。4.4.4 只有 core、webconsole 单实例、simulation-service-1 与 -2，应明确输出预期缺失和 TC ID，退出1。4.4.5 约定 gateway,core,webconsole,simulation-service 这四个服务名，使用 deploy.replicas，额外 Redis 服务名 sim-redis，持久化启用 AOF。禁止假造测试结果。\n3 --live 使用环境变量 SC_BASE_URL 默认 http://127.0.0.1:28200、SC_TOKEN（已有仿真工程师 JWT）、SC_ADMIN_TOKEN 和其他可选变量，写明依赖。未配置的场景明确 BLOCKED，非零退出；不能把网络不通当作符合预期的红灯/通过。只看公开契约、通过网关发请求，不打印口令令牌。为每项断言输出带 TC ID 的实测摘要和 PASS/FAIL，支持证据归档。不要运行 live，宿主编排器负责跑。仅写本轨文件，禁止读取任何 .env、密钥或其他角色历史。'
                + "\n拓扑中仿真副本数默认2，允许通过 SIM_REPLICAS 指定预期正整数。\n" + COMMON_GUARDRAILS)
    track_map = {
        "tester-int": ("Track A (Integration & Security)", "/workspace/tests/qa-suite/integration/"),
        "tester-reg-a": ("Track B (SConnect Regression & EC1 Smoke Gate)", "/workspace/tests/qa-suite/regression-sconnect/ and /workspace/tests/qa-suite/ec1/"),
        "tester-reg-b": ("Track C (PowSyBl Accuracy, N-1 & Diagram Regression)", "/workspace/tests/qa-suite/regression-powsybl/"),
    }
    track_name, out_dir = track_map[role]
    return f"""
You are `{role}` executing Stage 2 (TDD Red-Light First) of {spec.sprint_id.upper()} (target version `{spec.version}`).
Scope: {track_name}, writing strictly under `{out_dir}`.

Objective:
1. Read `/workspace/docs/02-requirements/{spec.sprint_id}-backlog.md`, frozen contracts under `/workspace/docs/02-requirements/contracts/`, and prior sprint test cases so every new TC ID is globally unique (zero duplicates).
2. Author `test-cases-{spec.sprint_id}.md` strictly following the 7-column test-case table and UC x TC traceability matrix in `/workspace/templates/交付与度量模板集.md`. Keep it a PURE reusable static test-case library (ZERO transient execution-status markers like `待红灯` / `待执行` / `PASS` / `FAIL`).
3. Create deterministic fixtures (with `manifest.json`) and runnable script `run-{spec.sprint_id}.sh` (supporting `--fixtures-only` for exit 0 validation, plus live assertions that FAIL red-light against `{spec.prev_version or 'unimplemented'}` with exit != 0).
4. If you are `tester-reg-a`, upgrade `/workspace/tests/qa-suite/ec1/smoke.sh` to cover all `{spec.version}` EC1 smoke gates (strictly no `:latest` images, LF line endings).

{COMMON_GUARDRAILS}
""".strip()


def build_stage2_sm_gate_prompt(spec: SprintSpec) -> str:
    return f"""
You are `scrum-master` executing the Stage 2 TDD Audit Gate for {spec.sprint_id.upper()} (`{spec.version}`).

Objective:
1. Audit ALL test-case markdown files across `/workspace/tests/qa-suite/` (cumulative Sprint 1..{spec.sprint_id[-1]}) using a reproducible Python audit script saved to `/workspace/reports/{spec.sprint_id}/audit/stage2-tdd-audit.py`.
2. Verify:
   - Global TC ID uniqueness (`duplicates == 0`),
   - Strict 7-column format compliance and 1:N purity (ZERO execution-status markers like `待红灯`/`待执行` inside static `test-cases-*.md` libraries),
   - MF/AF traceability for all in-scope UCs (`Gap == 0`, `Blocked == 0` for in-scope paths),
   - Red-light & fixture logs archived under `/workspace/reports/{spec.sprint_id}/red-light/`.
3. Write `/workspace/reports/{spec.sprint_id}/stage2-tdd-gate.md` with a standalone line gate=GO or gate=NO-GO and exact numeric evidence (zero human sign-off tables).

{COMMON_GUARDRAILS}
""".strip()


def build_stage3_dev_prompt(spec: SprintSpec, slice_slug: str, slice_objective: str) -> str:
    return f"""
You are `dev` implementing Stage 3 Vertical Slice `{slice_slug}` of {spec.sprint_id.upper()} (`{spec.version}`).

Objective:
{slice_objective}

Execution rules:
1. Read `/workspace/docs/02-requirements/{spec.sprint_id}-backlog.md` and `/workspace/docs/02-requirements/contracts/`. You do NOT have access to `tests/qa-suite/` (black-box isolation).
2. Write clean production code and 1:1 unit tests under module top-level `test/` (NEVER `src/test/`).
3. Run Maven/pnpm builds & unit tests inside your container (`mvn -o ... test` / `jacoco:report` / `pnpm ... build`) and confirm 100% PASS with real exit code 0 before finishing.
4. Keep `deliverable/connectivity/` untouched, `core` free of `powsybl`, and `productservices` free of PostgreSQL/Cassandra/Groovy.

{COMMON_GUARDRAILS}
""".strip()


def build_stage4_dev_fix_prompt(spec: SprintSpec, round_idx: int, failure_excerpt: str) -> str:
    return f"""
You are `dev` executing Stage 4 Defect-Fix Round {round_idx} for {spec.sprint_id.upper()} (`{spec.version}`).

Live Stage 4 verification failed with the following real log excerpt:
```
{failure_excerpt[-6000:]}
```

Objective:
1. Diagnose the root cause strictly from the contract (`/workspace/docs/02-requirements/{spec.sprint_id}-backlog.md`) and error evidence above.
2. Fix the production defect under `/workspace/deliverable/`, add/update a 1:1 unit test under top-level `test/` proving the fix, and verify unit tests & packaging pass cleanly (`exit 0`).
3. Do NOT weaken contracts, do NOT touch `deliverable/connectivity/`, and do NOT fabricate results.

{COMMON_GUARDRAILS}
""".strip()


def build_stage5_sm_closeout_prompt(spec: SprintSpec) -> str:
    return f"""
You are `scrum-master` executing Stage 5 Closeout & Release Baseline for {spec.sprint_id.upper()} (`{spec.version}`).

Objective:
1. Inspect ALL real Stage 2/3/4 logs under `/workspace/reports/{spec.sprint_id}/` (including `stage2-tdd-gate.md`, `build-logs/`, `stage4-logs/`, `metrics.json`) and `/workspace/docs/02-requirements/{spec.sprint_id}-backlog.md`.
2. Author the required Stage 5 deliverables strictly following `/workspace/templates/交付与度量模板集.md` (with ZERO human sign-off tables and ZERO fabricated numbers):
   - `/workspace/reports/{spec.sprint_id}/test-runs/run-{spec.version}-*.md` (1:N Test Run execution result reports per round — Template §2.5 — carrying each `TC ID`, expected assertion, actual result, verdict, log path, and linked `BUG ID`)
   - `/workspace/reports/{spec.sprint_id}/defects-{spec.sprint_id}.md` (full-attribute defect ledger; verify open Blocker=0, Critical=0)
   - `/workspace/reports/{spec.sprint_id}/{spec.sprint_id.capitalize()}_阶段报告.md` (3-tier report: 4.1 objective data -> 4.2 5-dim analysis -> 4.3 McCall 11-factor weighted score + GO/Conditional GO/NO-GO verdict)
   - `/workspace/docs/04-baseline/{spec.sprint_id.capitalize()}_基线与封板报告.md` (include standalone line EC2=GO only after full regression evidence, otherwise EC2=NO-GO. Release baseline, 3 pinned `{spec.version}` image SHA-256 digests, 11 frozen feature flags, 5 `features` snapshot, verified gate commands & evidence index)

{COMMON_GUARDRAILS}
""".strip()
