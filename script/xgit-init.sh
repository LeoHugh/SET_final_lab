#!/usr/bin/env bash
# Enable repository-tracked Git hooks (blocks direct commits to main and src/test/ staging).
set -euo pipefail

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$root"

chmod +x script/git-hooks/pre-commit
git config core.hooksPath script/git-hooks

echo "Git hooks enabled: core.hooksPath=$(git config --get core.hooksPath)"
