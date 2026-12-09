-- A business's key and its newest code reopen it on a new phone; older renewal codes don't
-- (migration 20261209120000_newest_code_reopens.sql), tested on a plain PostgreSQL after codes_test.sql: run.sh.
-- Every check prints "ok: …"; the first failure stops the script.

\set ON_ERROR_STOP on
set client_min_messages = notice;

-- ── People ──
-- kader_1  d1…21  anonymous: creates « Épicerie Kader » with a code, then renews twice
-- kader_2  d2…22  anonymous: Kader's next phone
-- kader_3  d3…23  anonymous: and the one after
-- kader_4  d4…24  anonymous: a fourth phone, for the transfer limit
-- stray_5  d5…25  anonymous: someone typing an older code
-- mail_6   d6…26  e-mail account: a trial business paid with a code (no key at all)
-- anon_7   d7…27  anonymous: mail_6's next phone, with that code
insert into auth.users (id, email, is_anonymous) values
    ('d1111111-0000-4000-8000-000000000021', null, true),
    ('d2222222-0000-4000-8000-000000000022', null, true),
    ('d3333333-0000-4000-8000-000000000023', null, true),
    ('d4444444-0000-4000-8000-000000000024', null, true),
    ('d5555555-0000-4000-8000-000000000025', null, true),
    ('d6666666-0000-4000-8000-000000000026', 'd6@example.com', false),
    ('d7777777-0000-4000-8000-000000000027', null, true);

create function pg_temp.code(p_days int default 182) returns text language sql as $$
    select c.code from private.create_codes(1, 'solo', p_days, 'Codes récents') c
$$;

-- A phone activated in p_business: its own installation, key and android id, so it is never "the same phone".
create function pg_temp.activate(p_user uuid, p_phone int, p_business uuid, p_transfer boolean default false)
returns jsonb language sql as $$
    select private.activate_device(p_user, p_business, ('a1000000-0000-4000-8000-00000000000' || p_phone)::uuid,
                                   'key-new-' || p_phone, convert_to('key-new-' || p_phone, 'UTF8'), 'android-new-' || p_phone,
                                   'SM-A156B', '15', '1.0', '{}'::jsonb, 'normal', p_transfer)
$$;

create function pg_temp.member(p_user uuid, p_business uuid) returns text language sql as $$
    select m.status from public.memberships m where m.user_id = p_user and m.business_id = p_business
$$;

create temporary table kader (name text primary key, code text);
insert into kader values ('key', pg_temp.code()), ('first_renewal', pg_temp.code(30)), ('second_renewal', pg_temp.code(30));

-- ───────────── Kader: a key, then two renewals ─────────────

do $$
declare
    b  uuid;
    r  jsonb;
begin
    r := private.redeem_code('d1111111-0000-4000-8000-000000000021', (select code from kader where name = 'key'), 'Épicerie Kader');
    assert r ->> 'status' = 'created', r::text;
    b := (r ->> 'business_id')::uuid;
    assert pg_temp.activate('d1111111-0000-4000-8000-000000000021', 1, b) ->> 'status' = 'activated';
    assert private.renew_with_code('d1111111-0000-4000-8000-000000000021', (select code from kader where name = 'first_renewal')) ->> 'status' = 'renewed';
    assert private.renew_with_code('d1111111-0000-4000-8000-000000000021', (select code from kader where name = 'second_renewal')) ->> 'status' = 'renewed';
    -- One transaction gave all three the same redeemed_at: spread them over three days, in their real order
    update private.activation_codes set redeemed_at = redeemed_at - interval '2 days'
    where digest = private.code_digest((select code from kader where name = 'key'));
    update private.activation_codes set redeemed_at = redeemed_at - interval '1 day'
    where digest = private.code_digest((select code from kader where name = 'first_renewal'));
    assert (select count(*) from private.activation_codes where business_id = b) = 3;
    raise notice 'ok: Kader''s business has its key and two renewal codes';
end $$;

-- ───────────── The newest code reopens it; an older renewal does not ─────────────

do $$
declare
    b  uuid := (select business_id from private.activation_codes where digest = private.code_digest((select code from kader where name = 'key')));
    r  jsonb;
begin
    -- The older renewal: refused, and nothing written
    r := private.redeem_code('d5555555-0000-4000-8000-000000000025', (select code from kader where name = 'first_renewal'));
    assert r = jsonb_build_object('status', 'code_used'), r::text;
    assert pg_temp.member('d5555555-0000-4000-8000-000000000025', b) is null;
    raise notice 'ok: an older renewal code is refused (code_used) and joins nobody';

    -- The newest: Kader's next phone joins the business; the old phone still runs, so the seat goes by transfer
    r := private.redeem_code('d2222222-0000-4000-8000-000000000022', lower((select code from kader where name = 'second_renewal')));
    assert r ->> 'status' = 'joined' and (r ->> 'business_id')::uuid = b, r::text;
    assert pg_temp.member('d2222222-0000-4000-8000-000000000022', b) = 'active';
    assert (select role from public.memberships where user_id = 'd2222222-0000-4000-8000-000000000022' and business_id = b) = 'owner';
    assert pg_temp.activate('d2222222-0000-4000-8000-000000000022', 2, b) ->> 'status' = 'seat_taken';
    assert pg_temp.activate('d2222222-0000-4000-8000-000000000022', 2, b, true) ->> 'status' = 'activated';
    raise notice 'ok: the newest code brings the business to a new phone, then the usual seat rules: seat taken, transfer';

    -- The newest code adds no days when it reopens
    assert (select count(*) from private.payments where business_id = b) = 3;
    assert private.renew_with_code('d2222222-0000-4000-8000-000000000022', (select code from kader where name = 'second_renewal')) ->> 'status' = 'code_used';
    raise notice 'ok: reopening adds no days, and « Saisir un code » still refuses a used code';

    -- The key still opens it, though it is not the newest
    r := private.redeem_code('d3333333-0000-4000-8000-000000000023', (select code from kader where name = 'key'));
    assert r ->> 'status' = 'joined' and (r ->> 'business_id')::uuid = b, r::text;
    assert pg_temp.activate('d3333333-0000-4000-8000-000000000023', 3, b, true) ->> 'status' = 'activated';
    raise notice 'ok: the first code, the key, still reopens the business';
end $$;

-- ───────────── The transfer limit still applies ─────────────

do $$
declare
    b  uuid := (select business_id from private.activation_codes where digest = private.code_digest((select code from kader where name = 'key')));
    r  jsonb;
begin
    -- Two transfers so far (phones 2 and 3); the newest code brings a fourth phone: the third transfer
    assert private.redeem_code('d4444444-0000-4000-8000-000000000024', (select code from kader where name = 'second_renewal')) ->> 'status' = 'joined';
    assert pg_temp.activate('d4444444-0000-4000-8000-000000000024', 4, b, true) ->> 'status' = 'activated';
    -- Kader moves to a fifth phone: the fourth transfer in 30 days
    r := pg_temp.activate('d4444444-0000-4000-8000-000000000024', 5, b, true);
    assert r ->> 'status' = 'transfer_limit' and (r ->> 'next_at')::timestamptz > now() + interval '29 days', r::text;
    assert (select count(*) from public.devices where business_id = b and status = 'active') = 1;
    raise notice 'ok: phones brought by the newest code still count against 3 transfers per 30 days';
end $$;

-- ───────────── A newer renewal replaces it ─────────────

do $$
declare
    b      uuid := (select business_id from private.activation_codes where digest = private.code_digest((select code from kader where name = 'key')));
    third  text := pg_temp.code(30);
    r      jsonb;
begin
    assert private.renew_with_code('d4444444-0000-4000-8000-000000000024', third) ->> 'status' = 'renewed';
    assert private.redeem_code('d5555555-0000-4000-8000-000000000025', (select code from kader where name = 'second_renewal')) ->> 'status' = 'code_used';
    assert private.redeem_code('d5555555-0000-4000-8000-000000000025', third) ->> 'status' = 'joined';
    raise notice 'ok: once the merchant renews again, the code that was newest is refused and the new one opens';

    -- Revoked, the newest opens nothing, and does not bring the one before it back
    perform private.revoke_code(third, 'Volé');
    assert private.redeem_code('d5555555-0000-4000-8000-000000000025', third) ->> 'status' = 'bad_code';
    assert private.redeem_code('d5555555-0000-4000-8000-000000000025', (select code from kader where name = 'second_renewal')) ->> 'status' = 'code_used';
    assert private.redeem_code('d5555555-0000-4000-8000-000000000025', (select code from kader where name = 'key')) ->> 'status' = 'joined';
    raise notice 'ok: a revoked newest code opens nothing and brings no older renewal back; the key still opens';

    -- A business deleted with its account: its codes open nothing
    update private.activation_codes set business_id = null where digest = private.code_digest(third);
    update private.activation_codes set revoked_at = null where digest = private.code_digest(third);
    assert private.redeem_code('d5555555-0000-4000-8000-000000000025', third) ->> 'status' = 'bad_code';
    raise notice 'ok: a code whose business is gone opens nothing';
end $$;

-- ───────────── An e-mail business paid with a code: that code reopens it ─────────────

do $$
declare
    b     uuid := (private.create_business('d6666666-0000-4000-8000-000000000026', 'Distribution D6', 'phone-d6') ->> 'business_id')::uuid;
    paid  text := pg_temp.code(30);
    r     jsonb;
begin
    -- Entered in the onboarding by the e-mail account that already has its business: a renewal
    r := private.redeem_code('d6666666-0000-4000-8000-000000000026', paid);
    assert r ->> 'status' = 'renewed' and (r ->> 'business_id')::uuid = b, r::text;
    assert (select use from private.activation_codes where digest = private.code_digest(paid)) = 'renewal';

    -- On a new phone, without the e-mail: the code, its only one, opens the business
    r := private.redeem_code('d7777777-0000-4000-8000-000000000027', paid);
    assert r ->> 'status' = 'joined' and (r ->> 'business_id')::uuid = b, r::text;
    -- The e-mail account is no anonymous member: it stays
    assert pg_temp.member('d6666666-0000-4000-8000-000000000026', b) = 'active';
    -- The same account typing it again: joined again, no days added
    assert private.redeem_code('d6666666-0000-4000-8000-000000000026', paid) ->> 'status' = 'joined';
    assert (select count(*) from private.payments where business_id = b and provider = 'code') = 1;
    raise notice 'ok: an e-mail business paid with a code reopens with that code; the e-mail owner stays';
end $$;

-- ───────────── The attempt limits still apply ─────────────

do $$
declare
    phone  uuid := 'a1000000-0000-4000-8000-0000000000f9';
    g      jsonb;
begin
    delete from private.code_attempts;
    -- An older renewal refused is not a guess: it counts no attempt (license-activate counts bad_code only)
    assert private.redeem_code('d5555555-0000-4000-8000-000000000025', (select code from kader where name = 'first_renewal')) ->> 'status' = 'code_used';
    assert (select count(*) from private.code_attempts) = 0;
    -- Five wrong codes in an hour: the phone waits, whatever code it brings next (the gate comes before the code)
    for i in 1 .. 5 loop
        perform private.record_code_failure(phone, 'd5555555-0000-4000-8000-000000000025', '203.0.113.50');
    end loop;
    g := private.code_attempts_gate(phone, 'd5555555-0000-4000-8000-000000000025', '203.0.113.50');
    assert (g ->> 'blocked')::boolean and (g ->> 'retry_at')::timestamptz > now() + interval '59 minutes', g::text;
    delete from private.code_attempts;
    raise notice 'ok: the attempt limits are unchanged: 5 wrong codes an hour and the phone waits, newest code or not';
end $$;
