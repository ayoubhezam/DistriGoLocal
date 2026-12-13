-- P2.6's trusted times (private.stamp_time, supabase/pilot/migrations/20261213220000_pilot_debts_times.sql), on a
-- plain PostgreSQL: run.sh. docs/sync_plan.md §12.5. Every check prints "ok: …"; the first failure stops the script.
--
-- In every case below the phone sends its upload when it has been up 10 000 s since its 3rd boot, and the upload
-- reaches the server at 12:00:00 UTC. The stamp, unless said otherwise: taken at 10:00:00 in the same boot (uptime
-- 2 800 s), the phone's date automatic and right, its TrustedClock floor at 09:59:00.

\set ON_ERROR_STOP on
set client_min_messages = notice;
set timezone = 'UTC';
\ir as_user.sql

create function pg_temp.upload(p_elapsed bigint default 10000000, p_boot int default 3) returns jsonb
language sql immutable as $$
    select jsonb_build_object('elapsed_ms', p_elapsed, 'boot_count', p_boot, 'received_at', '2026-12-13T12:00:00Z')
$$;

create function pg_temp.stamp(p_changes jsonb default '{}') returns jsonb language sql immutable as $$
    select jsonb_build_object('wall_at', '2026-12-13T10:00:00Z', 'auto_time', true, 'floor_at', '2026-12-13T09:59:00Z',
                              'elapsed_ms', 2800000, 'boot_count', 3) || p_changes
$$;

-- What the server makes of it: "quality server_at badge", server_at as HH:MM:SS (or none)
create function pg_temp.seen(p_stamp jsonb, p_clock jsonb default pg_temp.upload()) returns text language sql as $$
    select t ->> 'time_quality' || ' ' || coalesce(to_char((t ->> 'server_at')::timestamptz, 'HH24:MI:SS'), 'none')
           || case when (t ->> 'time_badge')::boolean then ' badge' else '' end
    from private.stamp_time(p_stamp, p_clock) t
$$;

do $$
begin
    -- §12.5's cases
    assert pg_temp.seen(pg_temp.stamp()) = 'exact 10:00:00', pg_temp.seen(pg_temp.stamp());
    raise notice 'ok: no reboot since a stamp 2 h before the upload: its exact time (10:00:00), no badge';

    assert pg_temp.seen(pg_temp.stamp('{"boot_count": 2, "elapsed_ms": 9000000}')) = 'floor 09:59:00';
    raise notice 'ok: a reboot between the stamp and the upload: the floor (09:59:00), shown « ≈ »';

    assert pg_temp.seen(pg_temp.stamp('{"wall_at": "2026-12-13T13:00:00Z", "auto_time": false}')) = 'exact 10:00:00 badge';
    assert pg_temp.seen(pg_temp.stamp('{"wall_at": "2026-12-13T13:00:00Z"}')) = 'exact 10:00:00 badge';
    assert pg_temp.seen(pg_temp.stamp('{"wall_at": "2026-12-13T10:04:00Z"}')) = 'exact 10:00:00';
    assert pg_temp.seen(pg_temp.stamp('{"auto_time": false}')) = 'exact 10:00:00 badge';
    raise notice 'ok: the phone''s date set 3 hours ahead: still the exact time, with a badge; 4 minutes off: no badge; set by hand: a badge';

    assert pg_temp.seen(pg_temp.stamp('{"elapsed_ms": 12000000}')) = 'invalid 09:59:00 badge';
    raise notice 'ok: an uptime higher at the stamp than at the upload, in the same boot, is impossible: invalid, the floor and a badge';

    assert pg_temp.seen(pg_temp.stamp('{"boot_count": null}')) = 'floor 09:59:00';
    assert pg_temp.seen(pg_temp.stamp(), pg_temp.upload(p_boot => null)) = 'floor 09:59:00';
    raise notice 'ok: no boot count, at the stamp or at the upload: a reboot cannot be ruled out, so the floor';

    -- Beyond §12.5's list
    assert pg_temp.seen(pg_temp.stamp('{"boot_count": 4}')) = 'invalid 09:59:00 badge';
    assert pg_temp.seen(pg_temp.stamp('{"floor_at": "2026-12-13T11:00:00Z"}')) = 'invalid 11:00:00 badge';
    assert pg_temp.seen(pg_temp.stamp('{"floor_at": "2026-12-13T10:03:00Z"}')) = 'exact 10:00:00';
    raise notice 'ok: also invalid: a boot count gone back, and an exact time more than 5 minutes before the floor the phone proved (3 minutes: exact)';

    assert pg_temp.seen(pg_temp.stamp('{"boot_count": 2, "floor_at": null}')) = 'unknown none badge';
    assert pg_temp.seen(pg_temp.stamp('{"floor_at": null}')) = 'exact 10:00:00';
    assert pg_temp.seen(pg_temp.stamp(), null) = 'floor 09:59:00';
    raise notice 'ok: no floor and no exact time (a phone whose anchor was lost, then rebooted): unknown, with a badge; an upload without its clock: the floor';

    assert pg_temp.seen(pg_temp.stamp('{"boot_count": 2, "wall_at": "2026-12-13T08:00:00Z"}')) = 'floor 09:59:00 badge';
    assert pg_temp.seen(pg_temp.stamp('{"boot_count": 2, "wall_at": "2026-12-13T11:30:00Z"}')) = 'floor 09:59:00';
    raise notice 'ok: with the floor, a date before it is wrong (a badge); a date after it may be right (none)';

    -- Days in the same boot, to the millisecond
    assert pg_temp.seen(pg_temp.stamp('{"elapsed_ms": 1, "wall_at": "2026-12-10T12:00:00Z", "floor_at": "2026-12-10T11:00:00Z"}'),
                        pg_temp.upload(p_elapsed => 3 * 86400000 + 1)) = 'exact 12:00:00';
    assert (private.stamp_time(pg_temp.stamp('{"elapsed_ms": 1, "floor_at": null}'), pg_temp.upload(p_elapsed => 3 * 86400000 + 1))
            ->> 'server_at')::timestamptz = '2026-12-10T12:00:00Z';
    assert (private.stamp_time(pg_temp.stamp('{"elapsed_ms": 2800001}'), pg_temp.upload()) ->> 'server_at')::timestamptz
        = '2026-12-13T10:00:00.001Z';
    raise notice 'ok: the exact time is to the millisecond, and holds over days without a reboot';
end $$;

-- ── Through the upload: the server writes the times, never the phone ──
insert into auth.users (id) values ('7a000000-0000-4000-8000-0000000000a1'), ('7a000000-0000-4000-8000-0000000000a3');
insert into public.businesses (id, name) values ('7a00000a-0000-4000-8000-00000000000a', 'Distribution Pilote');
insert into public.memberships (business_id, user_id, role, status) values
    ('7a00000a-0000-4000-8000-00000000000a', '7a000000-0000-4000-8000-0000000000a1', 'owner', 'active'),
    ('7a00000a-0000-4000-8000-00000000000a', '7a000000-0000-4000-8000-0000000000a3', 'rep', 'active');
insert into public.devices (id, business_id, user_id, installation_id, key_hash, key_spki)
select ('7a0000de-0000-4000-8000-0000000000' || right(u.id::text, 2))::uuid, '7a00000a-0000-4000-8000-00000000000a',
       u.id, ('7a0000ee-0000-4000-8000-0000000000' || right(u.id::text, 2))::uuid, 'key-' || u.id, '\x00'
from auth.users u where u.id::text like '7a000000-%';

do $$
declare
    owner    uuid := '7a000000-0000-4000-8000-0000000000a1';
    rep      uuid := '7a000000-0000-4000-8000-0000000000a3';
    tournee  jsonb;
    stored   record;
begin
    assert private.push_document(owner, '7a0000de-0000-4000-8000-0000000000a1', 'client', jsonb_build_object('row', jsonb_build_object(
        'id', '7a0000c0-0000-4000-8000-000000000001', 'name', 'Supérette Nour', 'version', 1))) ->> 'status' = 'accepted';
    -- The rep's tournée starts at 10:00; the phone also sends a time of its own for the stamp, which is not taken
    tournee := jsonb_build_object(
        'row', jsonb_build_object('id', '7a000070-0000-4000-8000-000000000001', 'nom', 'Centre', 'status', 'ouverte',
                                  'date_debut', '2026-12-13T10:00:00Z', 'created_at', '2026-12-13T10:00:00Z', 'version', 1),
        'stamps', jsonb_build_array(pg_temp.stamp() || jsonb_build_object(
            'id', '7a000057-0000-4000-8000-000000000001', 'kind', 'tournee_start',
            'subject_uuid', '7a000070-0000-4000-8000-000000000001',
            'server_at', '2020-01-01T00:00:00Z', 'time_quality', 'exact', 'time_badge', false)));
    assert private.push_document(rep, '7a0000de-0000-4000-8000-0000000000a3', 'tournee', tournee, pg_temp.upload()) ->> 'status' = 'accepted';
    select s.server_at, s.time_quality, s.time_badge into stored from public.trust_stamps s
    where s.id = '7a000057-0000-4000-8000-000000000001';
    assert stored.server_at = '2026-12-13T10:00:00Z' and stored.time_quality = 'exact' and not stored.time_badge, stored::text;
    raise notice 'ok: a stamp''s time is the server''s, worked out from the upload''s clock; a time the phone sends for it is replaced';

    -- Sent again an hour later, after a reboot: the same stamp, a duplicate, its time unchanged
    assert private.push_document(rep, '7a0000de-0000-4000-8000-0000000000a3', 'tournee', tournee,
                                 jsonb_build_object('elapsed_ms', 600000, 'boot_count', 4, 'received_at', '2026-12-13T13:00:00Z'))
           ->> 'status' = 'duplicate';
    assert (select s.server_at = '2026-12-13T10:00:00Z' and s.time_quality = 'exact' from public.trust_stamps s
            where s.id = '7a000057-0000-4000-8000-000000000001');
    raise notice 'ok: a stamp sent again keeps the time its first upload gave it: a duplicate, not a change';
end $$;

-- Fenced: only the Edge Function's connection works out times
do $$
begin
    perform pg_temp.as_user('7a000000-0000-4000-8000-0000000000a1');
    begin
        perform private.stamp_time('{}', '{}');
        raise exception 'a signed-in owner ran stamp_time';
    exception when insufficient_privilege then null;
    end;
    perform pg_temp.as_postgres();
    raise notice 'ok: no signed-in user, not even the owner, runs stamp_time';
end $$;

delete from public.businesses where id = '7a00000a-0000-4000-8000-00000000000a';
delete from auth.users where id::text like '7a000000-%';
