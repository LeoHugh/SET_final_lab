#!/usr/bin/env bash
# One-time database installation for the core process.
#
# The installer reads <install.data_dir>/sql/*.sql and <install.data_dir>/json,
# and the schema files live in the dao module resources, so the data directory is
# staged under target/ before the installer runs. No files are duplicated in the
# repository.
set -euo pipefail

deploy_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
root="$(cd "$deploy_dir/../.." && pwd)"
core_src="$root/deliverable/core/src"
app_dir="$core_src/application"
stage_dir="$app_dir/target/sc-data"

env_file="${SC_ENV_FILE:-$deploy_dir/env/core.env}"
[[ -f "$env_file" ]] || { echo "missing env file: $env_file"; exit 1; }

echo "[install] staging data directory"
mkdir -p "$stage_dir/sql" "$stage_dir/cassandra"
cp -r "$app_dir/src/main/data/." "$stage_dir/"
cp "$core_src/dao/src/main/resources/sql"/*.sql "$stage_dir/sql/"
# The keyspace and table definitions for the timeseries backend are loaded from
# the data directory as well when DATABASE_TS_TYPE=cassandra.
cp "$core_src/dao/src/main/resources/cassandra"/*.cql "$stage_dir/cassandra/"

echo "[install] resolving runtime classpath"
mvn -o -q -f "$core_src/pom.xml" -pl application dependency:build-classpath \
  -DincludeScope=runtime \
  -Dmdep.outputFile="$app_dir/target/cp.txt" >/dev/null

set -a
# shellcheck disable=SC1090
source "$env_file"
set +a

echo "[install] running installer against $SPRING_DATASOURCE_URL"
# The installer is not a server: binding the shared HTTP port would collide with
# a running core container (or a host-run core) that already owns it. Port 0
# keeps Spring's web context but picks a free port.
# Use a Java @argfile to avoid the Windows command-line length limit.
classes_dir="$app_dir/target/classes"
cp_sep=":"
case "$(uname -s 2>/dev/null || true)" in
  MINGW*|MSYS*|CYGWIN*)
    cp_sep=";"
    if command -v cygpath >/dev/null 2>&1; then
      classes_dir="$(cygpath -w "$classes_dir")"
    fi
    ;;
esac
argfile="$app_dir/target/install.args"
{
  printf '%s\n' "-cp"
  printf '"%s%s%s"\n' "${classes_dir//\\/\\\\}" "$cp_sep" "$(sed 's/\\/\\\\/g' "$app_dir/target/cp.txt")"
} >"$argfile"
java "@$argfile" \
  com.sconnect.server.SconnectInstallApplication \
  "--install.data_dir=$stage_dir" \
  "--server.port=0" \
  "--spring.config.name=sconnect"
