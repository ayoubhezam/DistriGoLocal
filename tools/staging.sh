#!/usr/bin/env bash
# Every command that reaches the staging Supabase project goes through here (docs/p2_plan.md §2, §2.1).
#
#   tools/staging.sh target          the project the commands below would reach; connects to nothing
#   tools/staging.sh check           the same, then connects and prints the server's version
#   tools/staging.sh psql [args…]    psql on the staging database (PostgreSQL's psql, PG_BIN as in the tests)
#   tools/staging.sh push            main's migrations, then the pilot drafts, each once and in one transaction
#   tools/staging.sh deploy          the sync-push Edge Function (Supabase CLI, --use-api: no Docker)
#   tools/staging.sh smoke [--once]  supabase/tests/smoke/pilot_staging.mjs, end to end over HTTP (P2.7); --once:
#                                    one upload from the smoke's rep A, and the server's answer
#
# push records each file in supabase_migrations.schema_migrations, as `supabase db push` does, with its SHA-256: a
# file changed after it was applied is refused, since staging cannot apply it twice. A draft staging holds is frozen:
# a correction is a new draft (supabase/pilot/README.md). deploy and smoke use the Supabase CLI login (npx supabase login, once) and name staging's ref
# explicitly, never a link; smoke pipes the project's API keys from the CLI into the script, unprinted.
#
# It reads supabase/.staging.env (gitignored; STAGING_ENV names another file): STAGING_PROJECT_REF, STAGING_DB_HOST,
# STAGING_DB_PASSWORD. It refuses to run when that target is the live project, the one the app signs in to
# (AuthSession.kt), and it never links the worktree, so `supabase db push` there stays pointed at nothing. The
# password goes to psql through its environment and is never printed.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
. "$root/tools/supabase_target.sh"

refuse() { echo "staging.sh: $1" >&2; exit 1; }

command="${1:-}"
case "$command" in
    target | check | psql | push | deploy | smoke) shift ;;
    *) echo "usage: tools/staging.sh target | check | psql [psql args…] | push | deploy | smoke" >&2; exit 2 ;;
esac

live="$(live_project_ref "$root")"
[ -n "$live" ] || refuse "cannot read the live project from AuthSession.kt: refusing to run"

env_file="${STAGING_ENV:-$root/supabase/.staging.env}"
[ -f "$env_file" ] || refuse "no $env_file: create it as docs/p2_plan.md §2.1 says"

# KEY=value lines, read and never run; Notepad's byte-order mark and CRLF line ends are fine.
value() { sed -e '1s/^\xEF\xBB\xBF//' -e 's/\r$//' "$env_file" | sed -n "s/^$1=//p" | tail -1; }
ref="$(value STAGING_PROJECT_REF)"
host="$(value STAGING_DB_HOST)"
password="$(value STAGING_DB_PASSWORD)"

[[ "$ref" =~ ^[a-z]{20}$ ]] || refuse "STAGING_PROJECT_REF must be the Project ID: 20 lowercase letters"
[ "$ref" != "$live" ] || refuse "STAGING_PROJECT_REF is the LIVE project ($live): refused"
[[ "$host" != *"$live"* ]] || refuse "STAGING_DB_HOST names the LIVE project ($live): refused"
[[ "$host" =~ ^[a-z0-9.-]+\.supabase\.(com|co)$ ]] \
    || refuse "STAGING_DB_HOST must be the pooler's host name, such as aws-0-eu-west-1.pooler.supabase.com"
[ -n "$password" ] || refuse "STAGING_DB_PASSWORD is empty"

# The session pooler signs in as postgres.<ref>; a direct host (db.<ref>.supabase.co) as postgres, and must be ours.
user="postgres.$ref"
if [[ "$host" =~ ^db\.([a-z]{20})\.supabase\.co$ ]]; then
    [ "${BASH_REMATCH[1]}" = "$ref" ] || refuse "STAGING_DB_HOST is another project's database, not $ref"
    user=postgres
fi

if [ "$command" = target ]; then
    echo "staging: $ref at $host, as $user (not live: $live)"
    exit 0
fi

if [[ -z "${PG_BIN:-}" ]]; then
    for version in 19 18 17 16; do
        if [[ -x "/c/Program Files/PostgreSQL/$version/bin/psql.exe" || -x "/c/Program Files/PostgreSQL/$version/bin/psql" ]]; then
            PG_BIN="/c/Program Files/PostgreSQL/$version/bin"
            break
        fi
    done
fi
[[ -n "${PG_BIN:-}" ]] || refuse "no PostgreSQL found under /c/Program Files/PostgreSQL: set PG_BIN to its bin folder"

# UTF-8 always: on Windows, psql writing to a console (or to NUL) would otherwise read files in the console's code
# page, and « pièce » in a migration would reach the server as « piÃ¨ce ».
staging_psql() {
    PGPASSWORD="$password" PGSSLMODE=require PGCONNECT_TIMEOUT=15 PGCLIENTENCODING=UTF8 \
        "$PG_BIN/psql" -X -h "$host" -p 5432 -U "$user" -d postgres "$@"
}

case "$command" in
    check)
        version="$(staging_psql -At -c "show server_version")" || refuse "could not connect to $ref at $host"
        echo "staging: $ref at $host (not live: $live), PostgreSQL $version"
        ;;
    psql)
        staging_psql -v ON_ERROR_STOP=1 "$@"
        ;;
    push)
        staging_psql -v ON_ERROR_STOP=1 -q -c "create schema if not exists supabase_migrations;
            create table if not exists supabase_migrations.schema_migrations
                (version text primary key, statements text[], name text);"
        for file in "$root"/supabase/migrations/*.sql "$root"/supabase/pilot/migrations/*.sql; do
            name="$(basename "$file" .sql)"
            version="${name%%_*}"
            digest="$(sha256sum "$file" | cut -d' ' -f1)"
            stored="$(staging_psql -At -c "select coalesce(statements[1], 'none') from supabase_migrations.schema_migrations
                                            where version = '$version'")"
            if [ "$stored" = "sha256:$digest" ]; then
                echo "already applied: $name"
                continue
            elif [ -n "$stored" ]; then
                refuse "$name was applied before and has changed since: staging cannot apply it again (it needs a fresh staging)"
            fi
            staging_psql -v ON_ERROR_STOP=1 -q -1 -f "$file" \
                -c "insert into supabase_migrations.schema_migrations (version, statements, name)
                    values ('$version', array['sha256:$digest'], '${name#*_}')" >/dev/null \
                || refuse "$name failed: nothing of it was applied"
            echo "applied: $name"
        done
        ;;
    deploy)
        # Only sync-push, named: a deploy without names would send every function of the folder.
        (cd "$root" && npx -y supabase@2.120.0 functions deploy sync-push --project-ref "$ref" --use-api)
        ;;
    smoke)
        tests="$root/supabase/functions/tests"
        [[ -d "$tests/node_modules" ]] || (cd "$tests" && npm ci --no-audit --no-fund >/dev/null)
        keys="$(cd "$root" && npx -y supabase@2.120.0 projects api-keys --project-ref "$ref" -o json 2>/dev/null)" \
            || refuse "could not read staging's API keys: is the Supabase CLI logged in (npx supabase login)?"
        printf '%s' "$keys" | STAGING_DB_HOST="$host" STAGING_DB_USER="$user" STAGING_DB_PASSWORD="$password" \
            node "$root/supabase/tests/smoke/pilot_staging.mjs" "$ref" "$@"
        ;;
esac
