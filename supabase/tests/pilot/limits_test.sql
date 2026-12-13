-- P2.5's admission and log (supabase/pilot/migrations/20261213200000_pilot_limits.sql), on a plain PostgreSQL:
-- run.sh. The rates' edges (the 30th call, the 31st, the wait) are tested through sync-push itself, in
-- supabase/functions/tests/sync_push.test.ts. Every check prints "ok: …"; the first failure stops the script.

\set ON_ERROR_STOP on
set client_min_messages = notice;
\ir as_user.sql

-- ── People and their phones ──
-- Business A: owner a1, manager a2, rep A a3, rep B a4, a5 a removed rep, a7 a rep whose phone was released
-- Business B: owner b1
insert into auth.users (id) values
    ('5f000000-0000-4000-8000-0000000000a1'), ('5f000000-0000-4000-8000-0000000000a2'),
    ('5f000000-0000-4000-8000-0000000000a3'), ('5f000000-0000-4000-8000-0000000000a4'),
    ('5f000000-0000-4000-8000-0000000000a5'), ('5f000000-0000-4000-8000-0000000000a7'),
    ('5f000000-0000-4000-8000-0000000000b1');
insert into public.businesses (id, name) values
    ('5f00000a-0000-4000-8000-00000000000a', 'Distribution Pilote'),
    ('5f00000b-0000-4000-8000-00000000000b', 'Autre Distribution');
insert into public.memberships (business_id, user_id, role, status) values
    ('5f00000a-0000-4000-8000-00000000000a', '5f000000-0000-4000-8000-0000000000a1', 'owner', 'active'),
    ('5f00000a-0000-4000-8000-00000000000a', '5f000000-0000-4000-8000-0000000000a2', 'manager', 'active'),
    ('5f00000a-0000-4000-8000-00000000000a', '5f000000-0000-4000-8000-0000000000a3', 'rep', 'active'),
    ('5f00000a-0000-4000-8000-00000000000a', '5f000000-0000-4000-8000-0000000000a4', 'rep', 'active'),
    ('5f00000a-0000-4000-8000-00000000000a', '5f000000-0000-4000-8000-0000000000a5', 'rep', 'removed'),
    ('5f00000a-0000-4000-8000-00000000000a', '5f000000-0000-4000-8000-0000000000a7', 'rep', 'active'),
    ('5f00000b-0000-4000-8000-00000000000b', '5f000000-0000-4000-8000-0000000000b1', 'owner', 'active');
-- One phone each: device 5f0000de-…-<user's last two digits>; a7's was released
insert into public.devices (id, business_id, user_id, installation_id, key_hash, key_spki, status)
select ('5f0000de-0000-4000-8000-0000000000' || right(u.id::text, 2))::uuid,
       case when right(u.id::text, 2) = 'b1' then '5f00000b-0000-4000-8000-00000000000b'::uuid
            else '5f00000a-0000-4000-8000-00000000000a'::uuid end,
       u.id, ('5f0000ee-0000-4000-8000-0000000000' || right(u.id::text, 2))::uuid, 'key-' || u.id, '\x00',
       case when right(u.id::text, 2) = 'a7' then 'released' else 'active' end
from auth.users u where u.id::text like '5f000000-%';

-- Asks to send p_documents from a user's own phone, as sync-push does
create function pg_temp.admit(p_user text, p_documents int default 1, p_build int default 1004) returns jsonb
language sql as $$
    select private.sync_admit(('5f000000-0000-4000-8000-0000000000' || p_user)::uuid,
                              ('5f0000de-0000-4000-8000-0000000000' || p_user)::uuid, p_build, p_documents)
$$;

-- p_count calls of p_documents each, made p_ago ago from a user's phone, as if admitted then
create function pg_temp.made(p_user text, p_count int, p_ago interval, p_documents int default 1) returns void
language sql as $$
    insert into private.sync_calls (business_id, device_id, at, documents, answers, duration_ms)
    select d.business_id, d.id, now() - p_ago, p_documents, '{"accepted": 1}', 40
    from public.devices d, generate_series(1, p_count)
    where d.id = ('5f0000de-0000-4000-8000-0000000000' || p_user)::uuid
$$;

create function pg_temp.calls(p_user text) returns bigint language sql as $$
    select count(*) from private.sync_calls where device_id = ('5f0000de-0000-4000-8000-0000000000' || p_user)::uuid
$$;

-- ── Who may call ──
do $$
declare
    answer jsonb;
begin
    assert pg_temp.admit('a3') ->> 'status' = 'ok' and pg_temp.calls('a3') = 1;
    -- an unknown device, another user's device, a removed member, a released phone
    assert private.sync_admit('5f000000-0000-4000-8000-0000000000a3', gen_random_uuid(), 1004, 1) ->> 'status' = 'not_member';
    assert private.sync_admit('5f000000-0000-4000-8000-0000000000a3', '5f0000de-0000-4000-8000-0000000000a4', 1004, 1) ->> 'status' = 'not_member';
    assert pg_temp.admit('a5') ->> 'status' = 'not_member';
    assert pg_temp.admit('a7') ->> 'status' = 'not_member';
    update public.devices set status = 'revoked' where id = '5f0000de-0000-4000-8000-0000000000a4';
    assert pg_temp.admit('a4') ->> 'status' = 'not_member';
    update public.devices set status = 'active' where id = '5f0000de-0000-4000-8000-0000000000a4';
    assert (select count(*) from private.sync_calls where device_id::text like '5f0000de-%') = 1;
    -- 0 or 51 documents is not a call sync-push makes
    begin
        perform pg_temp.admit('a3', 51);
        raise exception '51 documents were admitted';
    exception when raise_exception then
        if sqlerrm not like 'sync_admit:%' then raise; end if;
    end;
    raise notice 'ok: only an active phone of an active member is admitted (not_member otherwise: unknown, another''s, released or revoked phone, removed member); a refused call is not counted';

    -- The switch comes before the rates, and a paused call is not counted
    perform private.set_sync_paused('5f00000a-0000-4000-8000-00000000000a', true, 'inventaire', 'push', 600);
    answer := pg_temp.admit('a3');
    assert answer ->> 'status' = 'paused' and answer ->> 'scope' = 'business' and (answer ->> 'retry_after')::int = 600
        and answer ->> 'reason' = 'inventaire', answer::text;
    assert pg_temp.admit('b1') ->> 'status' = 'ok';
    perform private.set_sync_paused('5f00000a-0000-4000-8000-00000000000a', false);
    perform private.set_sync_paused(null, true, null, 'push');
    assert pg_temp.admit('b1') ->> 'scope' = 'server';
    perform private.set_sync_paused(null, false);
    perform private.set_sync_min_build(null, 1010);
    answer := pg_temp.admit('a3', 1, 1004);
    assert answer ->> 'status' = 'update_required' and (answer ->> 'min_build')::int = 1010, answer::text;
    assert pg_temp.admit('a3', 1, 1010) ->> 'status' = 'ok';
    perform private.set_sync_min_build(null, null);
    assert pg_temp.calls('a3') = 2;
    raise notice 'ok: a paused upload (the business''s or the server''s) or an old build is answered before the rates, and not counted';
end $$;

-- ── The rates are counted per device and per business ──
delete from private.sync_calls where device_id::text like '5f0000de-%';
do $$
declare
    answer jsonb;
begin
    -- Rep A's phone has made its 30 calls this minute: it waits; rep B's phone, the same business's, does not
    perform pg_temp.made('a3', 30, interval '20 seconds');
    answer := pg_temp.admit('a3');
    assert answer ->> 'status' = 'rate_limited' and answer ->> 'scope' = 'device'
        and (answer ->> 'retry_after')::int between 39 and 40, answer::text;
    assert pg_temp.admit('a4') ->> 'status' = 'ok';
    -- Calls older than a minute leave the minute
    update private.sync_calls set at = now() - interval '61 seconds' where device_id = '5f0000de-0000-4000-8000-0000000000a3';
    assert pg_temp.admit('a3') ->> 'status' = 'ok';
    raise notice 'ok: a phone''s 30 calls a minute hold back that phone only, and a call older than a minute no longer counts';

    -- The owner's and the managers' phones go faster: 60 calls a minute, 200 000 documents a day
    perform pg_temp.made('a2', 45, interval '10 seconds');
    assert pg_temp.admit('a2') ->> 'status' = 'ok';
    perform pg_temp.made('a2', 14, interval '10 seconds');
    assert pg_temp.admit('a2') ->> 'scope' = 'device';
    perform pg_temp.made('a1', 200, interval '3 hours', 50);
    assert pg_temp.admit('a1', 50) ->> 'status' = 'ok';
    perform pg_temp.made('a4', 100, interval '3 hours', 50);
    answer := pg_temp.admit('a4');
    assert answer ->> 'scope' = 'device_day' and (answer ->> 'retry_after')::int between 75599 and 75600, answer::text;
    raise notice 'ok: the owner''s and a manager''s phones have their own ceilings (60 calls a minute, 200 000 documents a day: their first upload); a rep''s phone stops at 5 000 documents a day';

    -- All the business's phones together: 300 calls a minute. Business B is not held back by A's
    delete from private.sync_calls where device_id::text like '5f0000de-%';
    perform pg_temp.made('a1', 50, interval '5 seconds');
    perform pg_temp.made('a2', 50, interval '5 seconds');
    perform pg_temp.made('a3', 25, interval '5 seconds');
    perform pg_temp.made('a4', 25, interval '5 seconds');
    -- 150 more from phones since released (the business's calls count, whoever made them)
    insert into private.sync_calls (business_id, device_id, at, documents)
    select '5f00000a-0000-4000-8000-00000000000a', '5f0000de-0000-4000-8000-0000000000a7', now() - interval '5 seconds', 1
    from generate_series(1, 149);
    assert pg_temp.admit('a4') ->> 'status' = 'ok';
    answer := pg_temp.admit('a3');
    assert answer ->> 'status' = 'rate_limited' and answer ->> 'scope' = 'business'
        and (answer ->> 'retry_after')::int between 54 and 55, answer::text;
    assert pg_temp.admit('b1') ->> 'status' = 'ok';
    raise notice 'ok: a business''s phones together make 300 calls a minute, then wait; another business is not held back';

    -- The owner changes a number from Studio, and it holds from the next call
    delete from private.sync_calls where device_id::text like '5f0000de-%';
    update private.sync_limits set device_calls_per_minute = 5, updated_at = now();
    perform pg_temp.made('a3', 5, interval '1 second');
    assert pg_temp.admit('a3') ->> 'scope' = 'device';
    update private.sync_limits set device_calls_per_minute = 30, updated_at = now();
    assert pg_temp.admit('a3') ->> 'status' = 'ok';
    begin
        update private.sync_limits set device_documents_per_day = 10;
        raise exception 'a day''s limit below one call''s 50 documents was taken';
    exception when check_violation then null;
    end;
    raise notice 'ok: the rates are numbers in private.sync_limits: changed from Studio, they hold from the next call';
end $$;

-- ── The log ──
delete from private.sync_calls where device_id::text like '5f0000de-%';
do $$
declare
    call bigint;
begin
    -- Kept 30 days: an admitted call forgets what is older
    perform pg_temp.made('b1', 1, interval '31 days');
    perform pg_temp.made('b1', 1, interval '29 days');
    call := (pg_temp.admit('a3') ->> 'call')::bigint;
    assert pg_temp.calls('b1') = 1 and (select min(at) from private.sync_calls where device_id = '5f0000de-0000-4000-8000-0000000000b1') > now() - interval '30 days';
    -- The call's end: its answers and duration, once
    perform private.sync_call_done(call, '{"accepted": 3, "duplicate": 1}', 85);
    perform private.sync_call_done(call, '{"refused": 4}', 1);
    assert (select answers = '{"accepted": 3, "duplicate": 1}' and duration_ms = 85 and documents = 1
            from private.sync_calls where id = call);
    -- What the log holds: who, when, how many, the answers and the time; never a document
    assert (select array_agg(column_name::text order by ordinal_position) from information_schema.columns
            where table_schema = 'private' and table_name = 'sync_calls')
        = array['id', 'business_id', 'device_id', 'at', 'documents', 'answers', 'duration_ms'];
    raise notice 'ok: the log keeps a call''s phone, time, documents counted, answers and duration, for 30 days; never a document';
end $$;

-- ── Fenced ──
do $$
begin
    perform pg_temp.as_user('5f000000-0000-4000-8000-0000000000a1');
    begin
        perform private.sync_admit('5f000000-0000-4000-8000-0000000000a1', '5f0000de-0000-4000-8000-0000000000a1', 1004, 1);
        raise exception 'a signed-in owner ran sync_admit';
    exception when insufficient_privilege then null;
    end;
    begin
        perform private.sync_call_done(1, '{}', 1);
        raise exception 'a signed-in owner ran sync_call_done';
    exception when insufficient_privilege then null;
    end;
    begin
        perform count(*) from private.sync_calls;
        raise exception 'a signed-in owner read the log';
    exception when insufficient_privilege then null;
    end;
    begin
        update private.sync_limits set device_calls_per_minute = 1000;
        raise exception 'a signed-in owner changed the rates';
    exception when insufficient_privilege then null;
    end;
    perform pg_temp.as_anon();
    begin
        perform private.sync_admit('5f000000-0000-4000-8000-0000000000a1', '5f0000de-0000-4000-8000-0000000000a1', 1004, 1);
        raise exception 'anon ran sync_admit';
    exception when insufficient_privilege then null;
    end;
    perform pg_temp.as_postgres();
    raise notice 'ok: only the Edge Function''s connection admits and logs calls; no signed-in user, not even the owner, nor anon, reads the log or changes the rates';
end $$;

-- The two test businesses go, their calls with them, and their people
delete from public.businesses where id in ('5f00000a-0000-4000-8000-00000000000a', '5f00000b-0000-4000-8000-00000000000b');
do $$ begin
    assert (select count(*) from private.sync_calls where device_id::text like '5f0000de-%') = 0;
end $$;
delete from auth.users where id::text like '5f000000-%';
