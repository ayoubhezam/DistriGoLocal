#!/usr/bin/env bash
# Every command that reaches the staging Supabase project goes through here (docs/p2_plan.md §2, §2.1).
#
#   tools/staging.sh target          the project the commands below would reach; connects to nothing
#   tools/staging.sh check           the same, then connects and prints the server's version, and the two Auth
#                                    switches the license flow needs (anonymous sign-ins on, e-mail confirmation off)
#   tools/staging.sh psql [args…]    psql on the staging database (PostgreSQL's psql, PG_BIN as in the tests)
#   tools/staging.sh push            main's migrations, then the pilot drafts, each once and in one transaction
#   tools/staging.sh deploy [name…]  Edge Functions, by name (Supabase CLI, --use-api: no Docker): with no name, every
#                                    one staging runs (STAGING_FUNCTIONS below); a name not in that list is refused
#   tools/staging.sh secrets         the license functions' secrets for staging (docs/p3_plan.md P3.1): the TEST key of
#                                    tools/license/test-keys.json (test-a, which only debug builds trust) and the debug
#                                    certificate's digest, read from the debug keystore. Never a release key
#   tools/staging.sh app-config [off]  points debug builds at staging: writes PILOT_SERVER=staging and staging's address
#                                    and publishable key into local.properties, unprinted; `off` takes PILOT_SERVER out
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
    target | check | psql | push | deploy | secrets | app-config | smoke) shift ;;
    *) echo "usage: tools/staging.sh target | check | psql [psql args…] | push | deploy [name…] | secrets | app-config [off] | smoke" >&2
       exit 2 ;;
esac

# The Edge Functions staging runs: the pilot's, and main's license functions, which joining as a rep needs (P3.1).
# Main's code, deployed from here to staging only; live's copies are deployed from main, as always.
STAGING_FUNCTIONS="sync-push license-nonce license-activate license-refresh code-redeem device-release account-delete business-profile"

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

supabase_cli() { (cd "$root" && npx -y supabase@2.120.0 "$@"); }

# Staging's publishable key (or its legacy anon key), from the CLI login, on stdout: never echo it to the terminal.
publishable_key() {
    local keys
    keys="$(supabase_cli projects api-keys --project-ref "$ref" -o json 2>/dev/null)" \
        || refuse "could not read staging's API keys: is the Supabase CLI logged in (npx supabase login)?"
    printf '%s' "$keys" | node -e '
        const j = JSON.parse(require("fs").readFileSync(0, "utf8"));
        const list = Array.isArray(j) ? j : j.keys ?? j.api_keys ?? [];
        const key = list.find((k) => k.type === "publishable")?.api_key ?? list.find((k) => k.name === "anon")?.api_key;
        if (!key) process.exit(1);
        process.stdout.write(key);' || refuse "staging's API keys hold no publishable key"
}

if [ "$command" = app-config ]; then
    # local.properties is gitignored and holds the release key's passwords: only our three lines are touched, and
    # nothing of the file is printed. LOCAL_PROPERTIES names another file (tools_test.sh).
    properties="${LOCAL_PROPERTIES:-$root/local.properties}"
    [ -f "$properties" ] || refuse "no $properties: open the project in Android Studio once, which makes it"
    case "${1:-}" in
        "")
            key="$(publishable_key)"
            kept="$(sed -e '/^PILOT_SERVER=/d' -e '/^PILOT_STAGING_URL=/d' -e '/^PILOT_STAGING_KEY=/d' "$properties")"
            printf '%s\nPILOT_SERVER=staging\nPILOT_STAGING_URL=https://%s.supabase.co\nPILOT_STAGING_KEY=%s\n' \
                "$kept" "$ref" "$key" > "$properties"
            echo "local.properties: debug builds now use staging ($ref); release builds always use live ($live)"
            ;;
        off)
            kept="$(sed -e '/^PILOT_SERVER=/d' "$properties")"
            printf '%s\n' "$kept" > "$properties"
            echo "local.properties: debug builds use live ($live) again"
            ;;
        *) echo "usage: tools/staging.sh app-config [off]" >&2; exit 2 ;;
    esac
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
        # The two Auth switches the license flow needs (docs/p3_plan.md P3.1), from Auth's public settings
        publishable_key | node -e '
            const key = require("fs").readFileSync(0, "utf8");
            fetch(`https://${process.argv[1]}.supabase.co/auth/v1/settings`, { headers: { apikey: key } })
                .then((r) => r.json())
                .then((s) => {
                    const anonymous = s.external?.anonymous_users === true, confirm = s.mailer_autoconfirm !== true;
                    console.log(`auth: anonymous sign-ins ${anonymous ? "on" : "OFF (turn them on)"}, ` +
                        `e-mail confirmation ${confirm ? "ON (turn it off)" : "off"}`);
                })
                .catch((e) => { console.error(`auth settings unreadable: ${e.message}`); process.exit(1); });' "$ref"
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
        # Always named: the CLI given no name would send every function of the folder.
        names=("$@")
        [ "${#names[@]}" -gt 0 ] || read -r -a names <<< "$STAGING_FUNCTIONS"
        for name in "${names[@]}"; do
            [[ " $STAGING_FUNCTIONS " == *" $name "* ]] || refuse "$name is not one of staging's functions ($STAGING_FUNCTIONS)"
        done
        supabase_cli functions deploy "${names[@]}" --project-ref "$ref" --use-api
        ;;
    secrets)
        # The TEST key: debug builds trust it (LicenseKeys.TEST), release builds never do, so no license staging
        # signs can open a release build. On one line, in single quotes (read as is), which importSigningKey takes.
        test_key="$(node -e '
            const k = require(process.argv[1]).keys["test-a"];
            process.stdout.write(k.replace(/[\r\n]/g, ""));' "$root/tools/license/test-keys.json")" \
            || refuse "could not read the test key from tools/license/test-keys.json"
        [[ "$test_key" =~ ^-----BEGIN\ PRIVATE\ KEY-----[A-Za-z0-9+/=]+-----END\ PRIVATE\ KEY-----$ ]] \
            || refuse "test-keys.json's test-a is not a PKCS#8 key"
        # The debug certificate this PC signs debug builds with: real phones' attestations name it (P3.6).
        keystore="${DEBUG_KEYSTORE:-$HOME/.android/debug.keystore}"
        keytool="${JAVA_HOME:+$JAVA_HOME/bin/}keytool"
        digest="$("$keytool" -list -v -keystore "$keystore" -storepass android -alias androiddebugkey 2>/dev/null \
            | sed -n 's/^[[:space:]]*SHA256: //p' | tr -d ':\r' | tr 'A-F' 'a-f')"
        [[ "$digest" =~ ^[0-9a-f]{64}$ ]] || refuse "could not read the debug certificate's SHA-256 from $keystore (keytool: JAVA_HOME)"
        env_out="$(mktemp)"
        trap 'rm -f "$env_out"' EXIT
        printf "LICENSE_SIGNING_KEY='%s'\nLICENSE_SIGNING_KID=test-a\nLICENSE_APP_SIGNING_DIGESTS=%s\n" "$test_key" "$digest" > "$env_out"
        supabase_cli secrets set --project-ref "$ref" --env-file "$env_out" >/dev/null
        echo "staging's secrets: LICENSE_SIGNING_KEY (test-a), LICENSE_SIGNING_KID=test-a, LICENSE_APP_SIGNING_DIGESTS=${digest:0:8}… (debug)"
        ;;
    smoke)
        tests="$root/supabase/functions/tests"
        [[ -d "$tests/node_modules" ]] || (cd "$tests" && npm ci --no-audit --no-fund >/dev/null)
        keys="$(supabase_cli projects api-keys --project-ref "$ref" -o json 2>/dev/null)" \
            || refuse "could not read staging's API keys: is the Supabase CLI logged in (npx supabase login)?"
        printf '%s' "$keys" | STAGING_DB_HOST="$host" STAGING_DB_USER="$user" STAGING_DB_PASSWORD="$password" \
            node "$root/supabase/tests/smoke/pilot_staging.mjs" "$ref" "$@"
        ;;
esac
