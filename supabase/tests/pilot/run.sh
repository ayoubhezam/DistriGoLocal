#!/usr/bin/env bash
# The Business pilot's server drafts and their tests, on a throwaway PostgreSQL cluster: no Supabase, no Docker, and
# never the live project (docs/p2_plan.md §2).
#
#   supabase/tests/pilot/run.sh [work-dir]
#
# 1. main's migrations (supabase/migrations), as live has them;
# 2. the pilot drafts (supabase/pilot/migrations), in name order;
# 3. main's SQL tests, as main's run.sh lists them: the drafts change nothing Solo relies on;
# 4. the pilot's SQL tests;
# 5. the scripts that keep live out of reach (tools_test.sh).
#
# PG_BIN is PostgreSQL's bin folder (default: the newest in /c/Program Files/PostgreSQL), work-dir where the cluster
# lives while it runs (default: a new temporary folder). The cluster is stopped and deleted at the end. Its port
# (PGPORT_PILOT, default 54339) is not main's, so both runs can go at once.
set -euo pipefail
# UTF-8 always: on Windows, psql writing to a console (or to NUL) reads files in the console's code page, so a
# migration loaded from a terminal and a test whose output is captured would disagree on « pièce ».
export PGCLIENTENCODING=UTF8

here="$(cd "$(dirname "$0")" && pwd)"
supabase="$(cd "$here/../.." && pwd)"
if [[ -z "${PG_BIN:-}" ]]; then
    for version in 19 18 17 16; do
        if [[ -x "/c/Program Files/PostgreSQL/$version/bin/initdb.exe" || -x "/c/Program Files/PostgreSQL/$version/bin/initdb" ]]; then
            PG_BIN="/c/Program Files/PostgreSQL/$version/bin"
            break
        fi
    done
fi
if [[ -z "${PG_BIN:-}" ]]; then
    echo "No PostgreSQL found under /c/Program Files/PostgreSQL: set PG_BIN to its bin folder." >&2
    exit 1
fi
work="${1:-$(mktemp -d)}"
port="${PGPORT_PILOT:-54339}"
data="$work/pgdata"

rm -rf "$data"
mkdir -p "$work"
"$PG_BIN/initdb" -D "$data" -U postgres -A trust -E UTF8 --no-locale >/dev/null
"$PG_BIN/pg_ctl" -D "$data" -o "-p $port" -l "$work/postgres.log" -w start >/dev/null
trap '"$PG_BIN/pg_ctl" -D "$data" -m fast -w stop >/dev/null; rm -rf "$data"' EXIT

sql() { "$PG_BIN/psql" -X -q -v ON_ERROR_STOP=1 -h localhost -p "$port" -U postgres -d postgres "$@"; }

# 1–2. main's migrations, then the drafts
sql -f "$supabase/tests/local/supabase_stub.sql"
for migration in "$supabase"/migrations/*.sql; do
    sql -f "$migration"
done
echo "applied main's $(ls "$supabase"/migrations/*.sql | wc -l) migrations"
for draft in "$supabase"/pilot/migrations/*.sql; do
    sql -f "$draft"
    echo "applied draft $(basename "$draft")"
done

# 3. main's SQL tests, in the order main's run.sh runs them
main_tests="$(sed -n 's/^for test in \(.*_test\.sql\); do$/\1/p' "$supabase/tests/local/run.sh")"
if [[ -z "$main_tests" ]]; then
    echo "FAILED: could not read the list of main's SQL tests from supabase/tests/local/run.sh" >&2
    exit 1
fi
main_checks=0
for test in $main_tests; do
    output="$(sql -f "$supabase/tests/local/$test" 2>&1)" || { echo "$output"; echo "FAILED: main's $test, on top of the drafts"; exit 1; }
    main_checks=$((main_checks + $(echo "$output" | grep -c 'ok: ')))
done
echo "ok: main's SQL tests pass on top of the drafts ($main_checks checks): Solo's server is unchanged"

# 4. the pilot's SQL tests; each prints "ok: …" per check, and the first failure stops it
checks=0
for test in base_test.sql catalogue_rls_test.sql documents_rls_test.sql push_test.sql; do
    output="$(cd "$here" && sql -f "$test" 2>&1)" || { echo "$output"; exit 1; }
    echo "$output" | grep -o 'ok: .*'
    checks=$((checks + $(echo "$output" | grep -c 'ok: ')))
done

# 5. the scripts that keep live out of reach
output="$("$here/tools_test.sh" 2>&1)" || { echo "$output"; exit 1; }
echo "$output"
checks=$((checks + $(echo "$output" | grep -c '^ok: ')))

echo "$checks pilot checks passed"
