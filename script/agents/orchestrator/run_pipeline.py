#!/usr/bin/env python3
"""
End-to-End Multi-Agent Software Engineering Pipeline Driver (SConnect x PowSyBl).

Feeds the original course assignment + SConnect 4.4.1 starter repo into the
6-role isolated Hermes Agent Factory to drive Sprint 0 -> Sprint 1 (4.4.2) ->
Sprint 2 (4.4.3) -> Sprint 3 (4.4.4 GA) with automated Git branching, TDD gates,
turn-boundary audits (`xcheck-turn`), Docker live verification, bounded auto-fix
loops, and immutable Git release tagging.

Usage examples:
  # 1) Preflight check & print full execution DAG (zero LLM tokens spent):
  python script/agents/orchestrator/run_pipeline.py \\
      --repo /path/to/sconnect-4.4.1 \\
      --assignment-dir /path/to/initial-assignment-docs \\
      --env-file script/agents/.env \\
      --dry-run

  # 2) Run full Sprint 0 -> Sprint 3 pipeline on a fresh 4.4.1 starter repo:
  python script/agents/orchestrator/run_pipeline.py \\
      --repo /path/to/sconnect-4.4.1 \\
      --assignment-dir /path/to/initial-assignment-docs \\
      --env-file script/agents/.env \\
      --bootstrap-harness \\
      --sprints 0,1,2,3
"""

from __future__ import annotations

import argparse
import os
import pathlib
import shutil
import subprocess
import sys
import time
from typing import List, Optional

SCRIPT_DIR = pathlib.Path(__file__).resolve().parent
sys.path.insert(0, str(SCRIPT_DIR))
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8", errors="replace")

from hermes_runner import (  # noqa: E402
    ALL_ROLES,
    DEFAULT_BASE_IMAGE,
    DEFAULT_DEV_IMAGE,
    DEFAULT_VOLUME,
    parse_dotenv,
    resolve_role_model_config,
    run_hermes,
    run_xcheck,
    stop_all_hermes,
)
from prompts import (  # noqa: E402
    SPRINT_SPECS,
    SprintSpec,
    build_stage1_ba_prompt,
    build_stage2_sm_gate_prompt,
    build_stage2_tester_prompt,
    build_stage3_dev_prompt,
    build_stage4_dev_fix_prompt,
    build_stage5_sm_closeout_prompt,
    get_sprint_spec,
)

HARNESS_ASSETS = (
    "AGENTS.md",
    "templates",
    "profiles",
    "script/cluster.py",
    "script/build_cluster.py",
    "script/deploy/sprint4-infra.yml",
    "script/xcontainers.sh",
    "script/_deploy-common.sh",
    "script/xagent.ps1",
    "script/xagent.sh",
    "script/xcheck-turn.ps1",
    "script/xcheck-turn.sh",
    "script/check",
    "script/agents",
)


def sh(cmd: List[str], cwd: str, check: bool = True) -> subprocess.CompletedProcess:
    p = subprocess.run(cmd, cwd=cwd, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if check and p.returncode != 0:
        raise RuntimeError(f"Command failed (rc={p.returncode}): {' '.join(cmd)}\n{p.stdout}\n{p.stderr}")
    return p


def git_has_changes(repo: str) -> bool:
    p = sh(["git", "status", "--porcelain"], cwd=repo)
    return bool(p.stdout.strip())


def git_checkout_branch(repo: str, branch: str, base: str = "main") -> None:
    sh(["git", "checkout", base], cwd=repo)
    exists = subprocess.run(["git", "rev-parse", "--verify", branch], cwd=repo, capture_output=True).returncode == 0
    if exists:
        sh(["git", "checkout", branch], cwd=repo)
    else:
        sh(["git", "checkout", "-b", branch], cwd=repo)


def git_commit_and_merge_noff(repo: str, branch: str, commit_msg: str, merge_msg: str) -> None:
    if git_has_changes(repo):
        sh(["git", "add", "-A"], cwd=repo)
        sh(["git", "commit", "-m", commit_msg], cwd=repo)
    sh(["git", "checkout", "main"], cwd=repo)
    sh(["git", "merge", "--no-ff", branch, "-m", merge_msg], cwd=repo)
    sh(["git", "branch", "-d", branch], cwd=repo)


def git_tag_immutable(repo: str, tag: str, message: str) -> None:
    exists = subprocess.run(["git", "rev-parse", "--verify", f"refs/tags/{tag}"], cwd=repo, capture_output=True).returncode == 0
    if exists:
        print(f"[git] Tag {tag} already exists (immutable, skipping)", flush=True)
        return
    sh(["git", "tag", "-a", tag, "-m", message], cwd=repo)
    print(f"[git] Created immutable tag {tag}", flush=True)


def bootstrap_harness(factory_root: pathlib.Path, target_repo: str) -> None:
    """Copy AGENTS.md, templates, profiles, and isolation/check scripts into a clean 4.4.1 starter repo."""
    target = pathlib.Path(target_repo)
    copied = 0
    for rel in HARNESS_ASSETS:
        src = factory_root / rel
        dst = target / rel
        if not src.exists():
            continue
        if src.resolve() == dst.resolve():
            continue
        if src.is_dir():
            shutil.copytree(src, dst, dirs_exist_ok=True)
        else:
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(src, dst)
        copied += 1
    if copied and git_has_changes(target_repo):
        git_checkout_branch(target_repo, "feature/bootstrap-agent-harness")
        git_commit_and_merge_noff(
            target_repo,
            "feature/bootstrap-agent-harness",
            "chore(agents): bootstrap multi-agent profiles, templates and turn-guard harness",
            "Merge feature/bootstrap-agent-harness: initialize multi-agent engineering harness",
        )
        print(f"[bootstrap] Installed {copied} harness asset group(s) into {target_repo}", flush=True)


def preflight_check(
    repo: str,
    assignment_dir: Optional[str],
    env_file: Optional[str],
    base_image: str,
    dev_image: str,
    sprints: List[SprintSpec],
) -> None:
    print("=== Multi-Agent Pipeline Preflight Check ===")
    issues: List[str] = []

    if not os.path.isdir(os.path.join(repo, ".git")):
        issues.append(f"Target repo is not a git repository: {repo}")
    else:
        br = sh(["git", "rev-parse", "--abbrev-ref", "HEAD"], cwd=repo).stdout.strip()
        print(f"  [ok]   git repo: {repo} (HEAD={br})")

    if assignment_dir:
        if os.path.isdir(assignment_dir):
            files = sorted(os.listdir(assignment_dir))
            print(f"  [ok]   assignment dir: {assignment_dir} ({len(files)} entry/entries)")
        else:
            issues.append(f"Assignment dir not found: {assignment_dir}")
    else:
        print("  [warn] --assignment-dir not set (agents will use existing docs/ only)")

    p_docker = subprocess.run(["docker", "info"], capture_output=True, text=True, encoding="utf-8", errors="replace")
    if p_docker.returncode == 0:
        print("  [ok]   Docker daemon reachable")
        for img in (base_image, dev_image):
            pi = subprocess.run(["docker", "image", "inspect", img], capture_output=True)
            if pi.returncode == 0:
                print(f"  [ok]   Docker image present: {img}")
            else:
                issues.append(f"Required Docker image missing: {img}")
    else:
        issues.append("Docker daemon is not running or unreachable")

    env_map = parse_dotenv(env_file) if env_file else {}
    if env_file and not os.path.isfile(env_file):
        print(f"  [warn] env file not found: {env_file} (copy script/agents/.env.example and fill API key before live run)")
    else:
        dev_cfg = resolve_role_model_config(env_map, "dev")
        ba_cfg = resolve_role_model_config(env_map, "ba")
        print(f"  [ok]   model routing: dev={dev_cfg.provider}/{dev_cfg.model}, others={ba_cfg.provider}/{ba_cfg.model}")
        if not dev_cfg.env_vars:
            print("  [warn] no LLM API key found in env file (fine for --dry-run; required for live run)")

    for rel in ("AGENTS.md", "templates/交付与度量模板集.md", "script/check/turn_guard.py"):
        if os.path.exists(os.path.join(repo, rel)):
            print(f"  [ok]   harness asset present: {rel}")
        else:
            print(f"  [note] harness asset will be installed via --bootstrap-harness: {rel}")

    print("\n=== Planned Execution DAG ===")
    for sp in sprints:
        print(f"  * {sp.sprint_id.upper()} -> v{sp.version} ({sp.pbi_range})")
        if sp.sprint_id == "sprint0":
            print("      Stage 1: ba -> architecture, contracts, flags & IEEE fixtures -> tag 4.4.1")
        else:
            print(f"      Stage 1: ba -> docs/02-requirements/{sp.sprint_id}-backlog.md")
            print("      Stage 2: tester-int + tester-reg-a + tester-reg-b -> red-light -> scrum-master TDD Gate GO")
            for slug, _ in sp.dev_slices:
                print(f"      Stage 3: dev -> feature/{slug} (1:1 unit tests + build + --no-ff merge)")
            if sp.sprint_id == "sprint4":
                print("      Stage 4: mapping audit, build 4 app images, up with existing infra, 3x topology + live")
            else:
                print(f"      Stage 4: build 3 images (:{sp.version}) -> Docker stack up -> 3x EC1 smoke + regression + bounded fix loop")
            print(f"      Stage 5: scrum-master -> defects + 3-tier report + baseline -> tag {sp.rc_tag} & {sp.version}")

    if issues:
        print("\nPreflight issues detected:")
        for it in issues:
            print(f"  [FAIL] {it}")
        raise SystemExit(2)
    print("\nPreflight check PASSED.")


def run_ec1_verification(repo: str, spec: SprintSpec, round_label: str) -> tuple[int, str]:
    """Run EC1 smoke gate (3 consecutive passes required on final green check) and archive log."""
    if spec.sprint_id == "sprint4":
        # Do not leak QA implementation or live response bodies to a Dev role.
        for mode in ("topology", "live"):
            result = sh([sys.executable, str(SCRIPT_DIR / "verify_cluster.py"), mode, "--round", round_label], repo, check=False)
            if result.returncode:
                return result.returncode, f"Sprint 4 {mode} checks failed. See the host audit for triage."
        return 0, "Sprint 4 three-track checks passed"
    smoke_sh = os.path.join(repo, "tests", "qa-suite", "ec1", "smoke.sh")
    log_dir = os.path.join(repo, "reports", spec.sprint_id, "stage4-logs")
    os.makedirs(log_dir, exist_ok=True)
    log_file = os.path.join(log_dir, f"ec1-smoke-{spec.version.replace('.', '')}-{round_label}.log")

    if not os.path.isfile(smoke_sh):
        return 1, f"EC1 smoke script missing: {smoke_sh}"

    cmd = [
        "docker", "run", "--rm", "--network", "sconnect_net",
        "-v", "/var/run/docker.sock:/var/run/docker.sock",
        "-v", f"{os.path.abspath(repo)}:/work:ro",
        "-e", "EC1_CORE_URL=http://core:28280",
        "-e", "EC1_FRONTEND_URL=http://webconsole:80",
        "-e", "EC1_HTTP_TRANSPORT_URL=http://transport-http:28281",
        "-e", "EC1_EDGE_URL=http://edge:28290",
        "--entrypoint", "bash", DEFAULT_DEV_IMAGE, "-c",
        "tr -d '\\r' < /work/tests/qa-suite/ec1/smoke.sh > /tmp/smoke.sh && chmod +x /tmp/smoke.sh && bash /tmp/smoke.sh",
    ]
    p = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace")
    out = (p.stdout or "") + ("\n--- STDERR ---\n" + p.stderr if p.stderr else "")
    with open(log_file, "w", encoding="utf-8") as f:
        f.write(out)
    return p.returncode, out


def execute_sprint(
    repo: str,
    spec: SprintSpec,
    *,
    assignment_dir: Optional[str],
    env_map: dict,
    volume: str,
    base_image: str,
    dev_image: str,
    max_fix_rounds: int,
) -> None:
    log_root = os.path.join(repo, "reports", spec.sprint_id, "agent-logs")
    os.makedirs(log_root, exist_ok=True)

    def invoke_role(role: str, label: str, prompt: str, branch: str, keep_warm: bool = False) -> None:
        cfg = resolve_role_model_config(env_map, role)
        r = run_hermes(
            repo,
            role,
            prompt,
            log_path=os.path.join(log_root, f"{label}.log"),
            volume=volume,
            base_image=base_image,
            dev_image=dev_image,
            assignment_dir=assignment_dir,
            model_cfg=cfg,
            keep_warm=keep_warm,
        )
        xc = run_xcheck(repo, role, spec.sprint_id, label)
        if r.returncode != 0:
            raise RuntimeError(f"Role {role} ({label}) exited with code {r.returncode}")
        if xc.returncode != 0:
            raise RuntimeError(f"xcheck-turn FAILED for {role}/{label} on branch {branch}")

    # Sprint 0: baseline & tag 4.4.1
    if spec.sprint_id == "sprint0":
        br = "feature/sprint0-baseline"
        git_checkout_branch(repo, br)
        invoke_role("ba", "stage1-ba-sprint0", build_stage1_ba_prompt(spec), br)
        git_commit_and_merge_noff(repo, br, "docs(sprint0): freeze baseline architecture and contracts", "Merge feature/sprint0-baseline into main")
        git_tag_immutable(repo, spec.version, "SConnect 4.4.1 Sprint 0 Baseline")
        return

    # Stage 1: BA backlog freeze
    br1 = f"feature/{spec.sprint_id}-plan"
    git_checkout_branch(repo, br1)
    invoke_role("ba", f"stage1-ba-{spec.sprint_id}", build_stage1_ba_prompt(spec), br1)
    git_commit_and_merge_noff(
        repo, br1,
        f"docs({spec.sprint_id}): freeze {spec.sprint_id}-backlog.md ({spec.pbi_range})",
        f"Merge {br1} into main ({spec.sprint_id} Stage 1 Complete)",
    )

    # Stage 2: Three-track TDD + Red-Light + Scrum-Master TDD Gate
    br2 = f"feature/{spec.sprint_id}-tdd-red"
    git_checkout_branch(repo, br2)
    for role in ("tester-int", "tester-reg-a", "tester-reg-b"):
        invoke_role(role, f"stage2-{role}", build_stage2_tester_prompt(spec, role), br2)
        if spec.sprint_id == "sprint4":
            sh(["git", "add", "--", "tests/qa-suite", "reports/sprint4/metrics.json"], repo)
            sh(["git", "commit", "-m", f"test(sprint4): freeze {role} scripts"], repo)
    if spec.sprint_id == "sprint4":
        sh([sys.executable, str(SCRIPT_DIR / "verify_cluster.py"), "red"], repo)
        sh(["git", "add", "--", "reports/sprint4/red-light"], repo)
        sh(["git", "commit", "-m", "test(sprint4): capture 4.4.4 red-light checks"], repo)
    invoke_role("scrum-master", "stage2-sm-tdd-gate", build_stage2_sm_gate_prompt(spec), br2)
    if spec.sprint_id == "sprint4":
        gate = pathlib.Path(repo, "reports", spec.sprint_id, "stage2-tdd-gate.md")
        if not gate.is_file() or "gate=GO" not in gate.read_text(encoding="utf-8").splitlines():
            raise RuntimeError("No standalone gate=GO from the Stage 2 auditor. Do not start implementation.")
    git_commit_and_merge_noff(
        repo, br2,
        f"test({spec.sprint_id}): add 3-track TDD test cases, fixtures, red-light logs & SM TDD Gate GO",
        f"Merge {br2} into main ({spec.sprint_id} Stage 2 TDD Gate GO)",
    )

    # Stage 3: Dev vertical slices (reusing warm hermes-dev container across slices)
    for idx, (slug, objective) in enumerate(spec.dev_slices, 1):
        br3 = f"feature/{slug}"
        git_checkout_branch(repo, br3)
        keep_warm = idx < len(spec.dev_slices)
        invoke_role("dev", f"stage3-slice-{idx}-{slug}", build_stage3_dev_prompt(spec, slug, objective), br3, keep_warm=keep_warm)
        git_commit_and_merge_noff(
            repo, br3,
            f"feat({spec.sprint_id}): implement slice {idx} ({slug}) with 1:1 unit tests",
            f"Merge {br3} into main ({spec.sprint_id} Stage 3 Slice {idx})",
        )
    stop_all_hermes()

    # Stage 4: Live Docker Verification + Bounded Auto-Fix Loop
    if spec.sprint_id == "sprint4":
        review = "feature/sprint4-mapping"
        git_checkout_branch(repo, review)
        invoke_role("scrum-master", "stage3-mapping",
                    "按冻结 backlog 及测试用例复核 UC-11..14 映射。仅写 reports/sprint4/mapping.md，"
                    "全部覆盖才单列 mapping=GO，否则 mapping=NO-GO 。不能宣称实测通过。", review)
        mapping = pathlib.Path(repo, "reports/sprint4/mapping.md")
        if not mapping.exists() or "mapping=GO" not in mapping.read_text(encoding="utf-8").splitlines():
            raise RuntimeError("Sprint 4 mapping audit incomplete")
        git_commit_and_merge_noff(repo, review, "docs(sprint4): mapping audit", "Merge Sprint 4 mapping")
        if any(not os.environ.get(key) for key in ("SC_TOKEN", "SC_ADMIN_TOKEN", "SC_MODEL_ID")):
            raise RuntimeError("Sprint 4 live test credentials or model ID missing. EC1 blocked. No release.")
        sh([sys.executable, "script/cluster.py", "build"], repo)
        sh([sys.executable, "script/cluster.py", "up"], repo)
    passed = False
    for fix_round in range(max_fix_rounds + 1):
        rc, out = run_ec1_verification(repo, spec, f"round-{fix_round + 1}")
        if rc == 0:
            # Confirm 3 consecutive EC1 passes
            rc2, _ = run_ec1_verification(repo, spec, "final-2")
            rc3, _ = run_ec1_verification(repo, spec, "final-3")
            if rc2 == 0 and rc3 == 0:
                passed = True
                break
        if spec.sprint_id == "sprint4":
            raise RuntimeError("Sprint 4 checks failed or blocked. Review sanitized host evidence before assigning a defect. No release.")
        if fix_round >= max_fix_rounds:
            break
        fix_br = f"fix/{spec.sprint_id}-stage4-round-{fix_round + 1}"
        git_checkout_branch(repo, fix_br)
        invoke_role("dev", f"stage4-fix-round-{fix_round + 1}", build_stage4_dev_fix_prompt(spec, fix_round + 1, out), fix_br)
        git_commit_and_merge_noff(
            repo, fix_br,
            f"fix({spec.sprint_id}): resolve Stage 4 verification failure (round {fix_round + 1})",
            f"Merge {fix_br} into main",
        )
        stop_all_hermes()
    if not passed:
        raise RuntimeError(f"{spec.sprint_id} Stage 4 did not achieve 3/3 EC1 green within {max_fix_rounds} fix round(s)")

    if spec.sprint_id == "sprint4":
        git_checkout_branch(repo, "feature/sprint4-verification")
        git_commit_and_merge_noff(repo, "feature/sprint4-verification", "test(sprint4): archive verified rounds", "Merge verification")
    # Stage 5: Scrum-Master Closeout Reports & Immutable Release Tagging
    br5 = f"feature/{spec.sprint_id}-stage5-closeout"
    git_checkout_branch(repo, br5)
    invoke_role("scrum-master", "stage5-closeout", build_stage5_sm_closeout_prompt(spec), br5)
    stop_all_hermes()
    git_commit_and_merge_noff(
        repo, br5,
        f"docs({spec.sprint_id}): complete Stage 5 defects, 3-tier report & {spec.version} baseline",
        f"Merge {br5} into main ({spec.sprint_id} {spec.version} Closeout)",
    )
    if spec.sprint_id == "sprint4":
        baseline = pathlib.Path(repo, "docs", "04-baseline", "Sprint4_基线与封板报告.md")
        if not baseline.is_file() or "EC2=GO" not in baseline.read_text(encoding="utf-8").splitlines():
            raise RuntimeError("EC2 release evidence missing. No release tags created.")
    if spec.rc_tag:
        git_tag_immutable(repo, spec.rc_tag, f"Release Candidate {spec.version} ({spec.sprint_id})")
    git_tag_immutable(repo, spec.version, f"SConnect {spec.version} Release ({spec.sprint_id})")


def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="SConnect x PowSyBl Multi-Agent Pipeline Orchestrator")
    parser.add_argument("--repo", required=True, help="Path to target SConnect Git repository (4.4.1 starter)")
    parser.add_argument("--assignment-dir", default=None, help="Directory with original course assignment files (.docx/.pptx/.txt)")
    parser.add_argument("--env-file", default=str(SCRIPT_DIR.parent / ".env"), help="Path to LLM .env configuration file")
    parser.add_argument("--sprints", default="0,1,2,3", help="Comma-separated sprint numbers to execute (default: 0,1,2,3)")
    parser.add_argument("--volume", default=DEFAULT_VOLUME, help=f"Hermes Docker volume (default: {DEFAULT_VOLUME})")
    parser.add_argument("--base-image", default=DEFAULT_BASE_IMAGE, help=f"Base Hermes image (default: {DEFAULT_BASE_IMAGE})")
    parser.add_argument("--dev-image", default=DEFAULT_DEV_IMAGE, help=f"Dev Hermes image (default: {DEFAULT_DEV_IMAGE})")
    parser.add_argument("--max-fix-rounds", type=int, default=3, help="Max Stage 4 verify->fix loops per sprint")
    parser.add_argument("--bootstrap-harness", action="store_true", help="Copy AGENTS.md/templates/profiles/scripts into fresh starter repo")
    parser.add_argument("--dry-run", action="store_true", help="Validate environment & print execution DAG without calling any LLM")
    args = parser.parse_args(argv)

    repo = os.path.abspath(args.repo)
    selected_sprints = [get_sprint_spec(f"sprint{s.strip()}") for s in args.sprints.split(",") if s.strip()]

    preflight_check(repo, args.assignment_dir, args.env_file, args.base_image, args.dev_image, selected_sprints)
    if args.dry_run:
        print("\n[dry-run] Complete. Zero LLM calls made, zero repository changes written.")
        return 0

    factory_root = SCRIPT_DIR.parent.parent.parent
    if args.bootstrap_harness:
        bootstrap_harness(factory_root, repo)

    env_map = parse_dotenv(args.env_file) if args.env_file else {}
    t0 = time.time()
    try:
        for spec in selected_sprints:
            print(f"\n==================== {spec.sprint_id.upper()} (v{spec.version}) ====================", flush=True)
            execute_sprint(
                repo,
                spec,
                assignment_dir=args.assignment_dir,
                env_map=env_map,
                volume=args.volume,
                base_image=args.base_image,
                dev_image=args.dev_image,
                max_fix_rounds=args.max_fix_rounds,
            )
    finally:
        stop_all_hermes()

    print(f"\nPipeline finished cleanly in {(time.time() - t0) / 60:.1f} min.", flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
