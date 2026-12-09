#!/usr/bin/env bash
# Runs the migrations and their tests on a throwaway PostgreSQL cluster: no Supabase, no Docker.
#
#   supabase/tests/local/run.sh [work-dir]
#
# PG_BIN is PostgreSQL's bin folder (default: the newest one in /c/Program Files/PostgreSQL), work-dir where the cluster lives
# while it runs (default: a new temporary folder). The cluster is stopped and deleted at the end.
set -euo pipefail

here="$(cd "$(dirname "$0")" && pwd)"
supabase="$(cd "$here/../.." && pwd)"
if [[ -z "${PG_BIN:-}" ]]; then
    # The newest PostgreSQL installed in its default Windows folder (17 on the old laptop, 18 on this one)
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
port="${PGPORT_TEST:-54329}"
data="$work/pgdata"

rm -rf "$data"
mkdir -p "$work"
"$PG_BIN/initdb" -D "$data" -U postgres -A trust -E UTF8 --no-locale >/dev/null
"$PG_BIN/pg_ctl" -D "$data" -o "-p $port" -l "$work/postgres.log" -w start >/dev/null
trap '"$PG_BIN/pg_ctl" -D "$data" -m fast -w stop >/dev/null; rm -rf "$data"' EXIT

sql() { "$PG_BIN/psql" -X -q -v ON_ERROR_STOP=1 -h localhost -p "$port" -U postgres -d postgres "$@"; }

sql -f "$here/supabase_stub.sql"
for migration in "$supabase"/migrations/*.sql; do
    sql -f "$migration"
    echo "applied $(basename "$migration")"
done

# The tests print "ok: …" for each check; the first failure stops them.
checks=0
for test in license_test.sql codes_test.sql business_profile_test.sql codes_admin_test.sql clients_admin_test.sql batch_admin_test.sql refused_trial_test.sql trial_length_test.sql license_checks_test.sql same_phone_test.sql retention_test.sql play_billing_test.sql newest_code_test.sql; do
    output="$(sql -f "$here/$test" 2>&1)" || { echo "$output"; exit 1; }
    echo "$output" | grep -o 'ok: .*'
    checks=$((checks + $(echo "$output" | grep -c 'ok: ')))
done

# ── The last seat, raced for by two phones at once ──
# Phone 1's activation holds its transaction open; phone 2 asks for the seat meanwhile. The subscription's row
# lock must make phone 2 wait and then see the seat taken, never give both a seat.
sql <<'SQL'
insert into auth.users (id) values ('eeeeeeee-0000-4000-8000-000000000005');
select private.create_business('eeeeeeee-0000-4000-8000-000000000005', 'Distribution E', 'phone-e');
create schema race;
create function race.activate(p_installation uuid) returns jsonb language sql as $$
    select private.activate_device('eeeeeeee-0000-4000-8000-000000000005', null, p_installation, p_installation::text,
                                   '\x00', null, 'SM-M346B', '16', '1.0', '{}', 'normal', false)
$$;
SQL

sql -At <<'SQL' >"$work/race-1.txt" &
begin;
select race.activate('e0000000-0000-4000-8000-0000000000e1') ->> 'status';
select pg_sleep(1.5);
commit;
SQL
first=$!
second=$(sql -At -c "select pg_sleep(0.3)" -c "select race.activate('e0000000-0000-4000-8000-0000000000e2') ->> 'status'" | tail -1)
wait $first
first_status=$(grep -v '^$' "$work/race-1.txt" | head -1)
active=$(sql -At -c "select count(*) from public.devices d join public.memberships m using (business_id)
                     where m.user_id = 'eeeeeeee-0000-4000-8000-000000000005' and d.status = 'active'")
if [[ "$first_status" != "activated" || "$second" != "seat_taken" || "$active" != "1" ]]; then
    echo "FAILED: the race for the last seat gave '$first_status' and '$second', $active active"
    exit 1
fi
echo "ok: two phones racing for the last seat: the first gets it, the second waits and is told it is taken"
checks=$((checks + 1))

# ── One new code, typed on two phones at once ──
# The code's row lock must make the second wait, then find the business the first made: one business, joined.
code=$(sql -At -c "insert into auth.users (id, is_anonymous) values ('eeeeeeee-0000-4000-8000-0000000000f1', true),
                                                                ('eeeeeeee-0000-4000-8000-0000000000f2', true)" \
               -c "select code from private.create_codes(1, 'solo', 30, 'Course', 'Distribution Course')" | tail -1)
sql -At <<SQL >"$work/code-race-1.txt" &
begin;
select private.redeem_code('eeeeeeee-0000-4000-8000-0000000000f1', '$code') ->> 'status';
select pg_sleep(1.5);
commit;
SQL
first=$!
second=$(sql -At -c "select pg_sleep(0.3)" -c "select private.redeem_code('eeeeeeee-0000-4000-8000-0000000000f2', '$code') ->> 'status'" | tail -1)
wait $first
first_status=$(grep -v '^$' "$work/code-race-1.txt" | head -1)
made=$(sql -At -c "select count(*) from public.businesses where name = 'Distribution Course'")
if [[ "$first_status" != "created" || "$second" != "joined" || "$made" != "1" ]]; then
    echo "FAILED: one code on two phones at once gave '$first_status' and '$second', $made businesses"
    exit 1
fi
echo "ok: one new code typed on two phones at once makes one business: the second phone waits, then joins it"
checks=$((checks + 1))
echo "$checks SQL checks passed"

# ── The Edge Functions' code (Node 24 runs the TypeScript as is), against the same database ──
tests="$supabase/functions/tests"
[[ -d "$tests/node_modules" ]] || (cd "$tests" && npm ci --no-audit --no-fund >/dev/null)
DISTRIGO_TEST_DB_URL="postgres://postgres@localhost:$port/postgres" \
    node --test --test-reporter=spec "$tests"/*.test.ts
