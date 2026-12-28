#!/usr/bin/env python3
"""
Export a clean, secret-free Reproducible Agent Factory submission bundle.

Creates a self-contained directory containing everything needed for a reviewer
or instructor to feed the original course assignment + SConnect 4.4.1 starter
repository into our 6-role multi-agent pipeline and reproduce the full
Sprint 0 -> Sprint 3 (4.4.4 GA) engineering process.

Usage:
  python script/agents/export-submission.py --out ../sconnect-agent-factory-submission
  python script/agents/export-submission.py --out ../sconnect-agent-factory-submission --include-image-tar
"""

from __future__ import annotations

import argparse
import hashlib
import os
import pathlib
import shutil
import subprocess
import sys

REPO_ROOT = pathlib.Path(__file__).resolve().parents[2]
if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
if hasattr(sys.stderr, "reconfigure"):
    sys.stderr.reconfigure(encoding="utf-8", errors="replace")

INCLUDE_ITEMS = (
    "AGENTS.md",
    "REPRODUCE.md",
    "templates",
    "profiles",
    "script/xagent.ps1",
    "script/xagent.sh",
    "script/xcheck-turn.ps1",
    "script/xcheck-turn.sh",
    "script/check",
    "script/agents",
)

FORBIDDEN_FILENAMES = {
    ".env",
    "xaccount",
    ".DS_Store",
}


def ignore_filter(directory: str, names: list[str]) -> set[str]:
    ignored: set[str] = set()
    for n in names:
        if n in FORBIDDEN_FILENAMES or n == "__pycache__" or n.endswith(".pyc"):
            ignored.add(n)
    return ignored


def sha256_file(path: pathlib.Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def main() -> int:
    parser = argparse.ArgumentParser(description="Export secret-free Multi-Agent Factory submission bundle")
    parser.add_argument("--out", required=True, help="Output directory for the exported bundle")
    parser.add_argument(
        "--include-image-tar",
        action="store_true",
        help="Also run `docker save` to bundle hermes-agent:exp01 (~4.7 GB) into images/",
    )
    parser.add_argument("--force", action="store_true", help="Overwrite output directory if it already exists")
    args = parser.parse_args()

    out_dir = pathlib.Path(args.out).resolve()
    factory_dir = out_dir / "agent-factory"
    if out_dir.exists():
        if not args.force:
            print(f"ERROR: output directory already exists: {out_dir} (pass --force to overwrite)", file=sys.stderr)
            return 2
        shutil.rmtree(out_dir)
    factory_dir.mkdir(parents=True, exist_ok=True)

    for rel in INCLUDE_ITEMS:
        src = REPO_ROOT / rel
        dst = factory_dir / rel
        if not src.exists():
            print(f"WARN: skipping missing path: {rel}")
            continue
        if src.is_dir():
            shutil.copytree(src, dst, ignore=ignore_filter)
        else:
            dst.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(src, dst)

    if args.include_image_tar:
        img_dir = out_dir / "images"
        img_dir.mkdir(parents=True, exist_ok=True)
        tar_path = img_dir / "hermes-agent-exp01.tar"
        print(f"Exporting Docker image hermes-agent:exp01 -> {tar_path} ...")
        p = subprocess.run(["docker", "save", "-o", str(tar_path), "hermes-agent:exp01"], capture_output=True, text=True)
        if p.returncode != 0:
            print(f"ERROR: docker save failed: {p.stderr}", file=sys.stderr)
            return 1

    # Generate SHA-256 manifest
    manifest_lines = []
    file_count = 0
    for root, _, files in os.walk(factory_dir):
        for fn in sorted(files):
            fp = pathlib.Path(root) / fn
            rel = fp.relative_to(out_dir).as_posix()
            manifest_lines.append(f"{sha256_file(fp)}  {rel}")
            file_count += 1
    (out_dir / "MANIFEST.sha256").write_text("\n".join(manifest_lines) + "\n", encoding="utf-8")

    print(f"Exported clean submission bundle to: {out_dir}")
    print(f"  Files packaged : {file_count} (secrets/cache excluded)")
    print(f"  Manifest       : {out_dir / 'MANIFEST.sha256'}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
