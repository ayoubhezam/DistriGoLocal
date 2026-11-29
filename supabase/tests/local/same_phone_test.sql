-- The same phone, reinstalled or its data cleared, gets its seat back at once without a counted transfer (migration
-- 20261129120000_same_phone_reinstall.sql), and what still has to move the seat. Run by run.sh after
-- license_checks_test.sql. Every check prints "ok: …"; the first failure stops the script.
--
-- At the database, a reinstall and Android's « Clear data » are the same thing: a new installation id and a new key,
-- with the same ANDROID_ID and model.

\set ON_ERROR_STOP on
set client_min_messages = notice;

insert into auth.users (id, email) values ('95000000-0000-4000-8000-000000000005', 'samephone@example.com');

-- One activation of user 95, from installation p_installation of the phone p_hint
create function pg_temp.on(p_installation text, p_hint text, p_tier text default 'normal',
                           p_model text default 'SM-M346B', p_transfer boolean default false) returns jsonb
language sql as $$
    select private.activate_device('95000000-0000-4000-8000-000000000005', null, p_installation::uuid,
                                   'key-' || p_installation, convert_to(p_installation, 'UTF8'), p_hint, p_model,
                                   '16', '1.0.1', '{}'::jsonb, p_tier, p_transfer, null)
$$;

create function pg_temp.counted() returns int language sql as $$
    select count(*)::int from private.device_transfers t
    join public.memberships m on m.business_id = t.business_id
    where m.user_id = '95000000-0000-4000-8000-000000000005' and t.counted
$$;

create function pg_temp.active() returns int language sql as $$
    select count(*)::int from public.devices d
    join public.memberships m on m.business_id = d.business_id
    where m.user_id = '95000000-0000-4000-8000-000000000005' and d.status = 'active'
$$;

do $$
declare
    r      jsonb;
    first  uuid;
begin
    perform private.create_business('95000000-0000-4000-8000-000000000005', 'Dépôt Même', 'phone-m');
    r := pg_temp.on('c5000000-0000-4000-8000-000000000001', 'phone-m');
    assert r ->> 'status' = 'activated', r::text;
    first := (r ->> 'device_id')::uuid;

    -- Reinstalled, or its data cleared, five minutes after its last check-in
    update public.devices set last_seen_at = now() - interval '5 minutes' where id = first;
    r := pg_temp.on('c5000000-0000-4000-8000-000000000002', 'phone-m');
    assert r ->> 'status' = 'activated', r::text;
    assert (select status from public.devices where id = first) = 'released';
    assert (select not counted from private.device_transfers where from_device = first);
    assert pg_temp.counted() = 0 and pg_temp.active() = 1;
    raise notice 'ok: the same phone reinstalled, or its data cleared, minutes after a check-in gets its seat back at once, not counted';

    -- The owner's morning, and more: reinstalled again and again
    assert pg_temp.on('c5000000-0000-4000-8000-000000000003', 'phone-m') ->> 'status' = 'activated';
    assert pg_temp.on('c5000000-0000-4000-8000-000000000004', 'phone-m') ->> 'status' = 'activated';
    assert pg_temp.on('c5000000-0000-4000-8000-000000000005', 'phone-m') ->> 'status' = 'activated';
    assert pg_temp.counted() = 0 and pg_temp.active() = 1;
    assert (select installation_id from public.devices d
            join public.memberships m on m.business_id = d.business_id
            where m.user_id = '95000000-0000-4000-8000-000000000005' and d.status = 'active')
           = 'c5000000-0000-4000-8000-000000000005';
    raise notice 'ok: four reinstalls in a row cost no transfer, and the last installation holds the seat';
end $$;

do $$
declare
    r  jsonb;
begin
    -- The seat holder (installation …05, « normal », phone-m, SM-M346B) still checks in
    r := pg_temp.on('c5000000-0000-4000-8000-000000000006', 'phone-m', p_model => 'Redmi Note 13');
    assert r ->> 'status' = 'seat_taken', r::text;
    r := pg_temp.on('c5000000-0000-4000-8000-000000000007', 'phone-other');
    assert r ->> 'status' = 'seat_taken', r::text;
    r := pg_temp.on('c5000000-0000-4000-8000-000000000008', null);
    assert r ->> 'status' = 'seat_taken', r::text;
    assert pg_temp.active() = 1;
    raise notice 'ok: another model, another phone''s ANDROID_ID, or none, is still asked to move the seat';

    r := pg_temp.on('c5000000-0000-4000-8000-000000000009', 'phone-m', 'reduced');
    assert r ->> 'status' = 'seat_taken', r::text;
    raise notice 'ok: an unlocked phone (« reduced ») sending the same ANDROID_ID is still asked to move the seat';
end $$;

do $$
declare
    r       jsonb;
    holder  uuid;
begin
    -- The seat holder's check-ins now say « reduced » (its bootloader was unlocked): LIC-01's 48 hours apply again
    update public.devices d set policy_tier = 'reduced'
    from public.memberships m
    where m.business_id = d.business_id and m.user_id = '95000000-0000-4000-8000-000000000005' and d.status = 'active'
    returning d.id into holder;
    r := pg_temp.on('c5000000-0000-4000-8000-000000000010', 'phone-m');
    assert r ->> 'status' = 'seat_taken', r::text;
    update public.devices set last_seen_at = now() - interval '49 hours' where id = holder;
    r := pg_temp.on('c5000000-0000-4000-8000-000000000010', 'phone-m');
    assert r ->> 'status' = 'activated', r::text;
    assert (select status from public.devices where id = holder) = 'released';
    assert pg_temp.counted() = 0;
    raise notice 'ok: when the seat holder is « reduced », the same phone waits for 48 hours of silence, as before';
end $$;

do $$
declare
    r    jsonb;
    biz  uuid := (select m.business_id from public.memberships m where m.user_id = '95000000-0000-4000-8000-000000000005');
begin
    -- Three real moves this month (the limit), then the phone is reinstalled once more
    insert into private.device_transfers (business_id, from_device, to_device, counted)
    select biz, null, null, true from generate_series(1, 3);
    assert pg_temp.counted() = 3;
    r := pg_temp.on('c5000000-0000-4000-8000-000000000011', 'phone-m');
    assert r ->> 'status' = 'activated', r::text;
    assert pg_temp.counted() = 3 and pg_temp.active() = 1;
    raise notice 'ok: at the transfer limit, the same phone reinstalled still gets its seat back';

    r := pg_temp.on('c5000000-0000-4000-8000-000000000012', 'phone-other', p_transfer => true);
    assert r ->> 'status' = 'transfer_limit', r::text;
    assert (select installation_id from public.devices where business_id = biz and status = 'active')
           = 'c5000000-0000-4000-8000-000000000011';
    raise notice 'ok: and a move to another phone is still refused at the limit';
end $$;
