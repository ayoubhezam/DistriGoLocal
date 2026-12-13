-- The pilot's base (supabase/pilot/migrations/20261213120000_pilot_base.sql), on a plain PostgreSQL: run.sh.
-- Every check prints "ok: …"; the first failure stops the script.

\set ON_ERROR_STOP on
set client_min_messages = notice;
\ir as_user.sql

-- ── People ──
-- Business A « Distribution Pilote »: owner_a, manager_a, rep_a1, rep_a2, and rep_a5 who was removed
-- Business B « Autre Distribution »: owner_b
insert into auth.users (id) values
    ('5a000000-0000-4000-8000-0000000000a1'), ('5a000000-0000-4000-8000-0000000000a2'),
    ('5a000000-0000-4000-8000-0000000000a3'), ('5a000000-0000-4000-8000-0000000000a4'),
    ('5a000000-0000-4000-8000-0000000000a5'), ('5a000000-0000-4000-8000-0000000000b1');
insert into public.businesses (id, name) values
    ('5a00000a-0000-4000-8000-00000000000a', 'Distribution Pilote'),
    ('5a00000b-0000-4000-8000-00000000000b', 'Autre Distribution');

-- ───────────── The rep role ─────────────

do $$
begin
    insert into public.memberships (business_id, user_id, role) values
        ('5a00000a-0000-4000-8000-00000000000a', '5a000000-0000-4000-8000-0000000000a1', 'owner'),
        ('5a00000a-0000-4000-8000-00000000000a', '5a000000-0000-4000-8000-0000000000a2', 'manager'),
        ('5a00000a-0000-4000-8000-00000000000a', '5a000000-0000-4000-8000-0000000000a3', 'rep'),
        ('5a00000a-0000-4000-8000-00000000000a', '5a000000-0000-4000-8000-0000000000a4', 'rep'),
        ('5a00000b-0000-4000-8000-00000000000b', '5a000000-0000-4000-8000-0000000000b1', 'owner');
    insert into public.memberships (business_id, user_id, role, status) values
        ('5a00000a-0000-4000-8000-00000000000a', '5a000000-0000-4000-8000-0000000000a5', 'rep', 'removed');
    raise notice 'ok: memberships take the rep role';

    begin
        insert into public.memberships (business_id, user_id, role)
        values ('5a00000b-0000-4000-8000-00000000000b', '5a000000-0000-4000-8000-0000000000a5', 'vendeur');
        raise exception 'an unknown role was accepted';
    exception when check_violation then
        raise notice 'ok: an unknown role is still refused';
    end;

    insert into public.memberships (business_id, user_id, role)
    values ('5a00000b-0000-4000-8000-00000000000b', '5a000000-0000-4000-8000-0000000000a5', 'agent');
    delete from public.memberships where user_id = '5a000000-0000-4000-8000-0000000000a5' and role = 'agent';
    raise notice 'ok: agent is still allowed (unused), as are owner and manager';
end $$;

-- ───────────── A pilot table: what track_table gives it ─────────────

-- A stand-in for P2.2's tables, made the way their migrations will make them.
create table public.pilot_probe (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    label              text,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id)
);
select private.track_table('public.pilot_probe');

-- A line under it, keyed and tracked the same way, removed with its parent only when the parent really goes.
create table public.pilot_probe_line (
    business_id  uuid not null,
    id           uuid not null,
    probe_id     uuid not null,
    server_seq   bigint not null,
    updated_at   timestamptz not null,
    deleted_at   timestamptz,
    primary key (business_id, id),
    foreign key (business_id, probe_id) references public.pilot_probe (business_id, id) on delete cascade
);
select private.track_table('public.pilot_probe_line');

do $$
declare
    a       uuid := '5a00000a-0000-4000-8000-00000000000a';
    b       uuid := '5a00000b-0000-4000-8000-00000000000b';
    one     uuid := '0b000000-0000-4000-8000-000000000001';
    two     uuid := '0b000000-0000-4000-8000-000000000002';
    seq_1   bigint;
    seq_2   bigint;
    seq_1b  bigint;
    row_1   public.pilot_probe;
begin
    -- Whatever a row arrives with, the server writes its own number and time
    insert into public.pilot_probe (business_id, id, label, client_updated_at, server_seq, updated_at)
    values (a, one, 'first', '2000-01-01T00:00:00Z', 999999999, '2000-01-01T00:00:00Z')
    returning * into row_1;
    assert row_1.server_seq < 999999999 and row_1.updated_at = now(), row_1::text;
    assert row_1.client_updated_at = '2000-01-01T00:00:00Z';
    seq_1 := row_1.server_seq;
    insert into public.pilot_probe (business_id, id, label) values (a, two, 'second') returning server_seq into seq_2;
    assert seq_2 > seq_1;
    raise notice 'ok: an insert gets the server''s number and time, above every earlier row''s; the phone''s time is kept apart';

    update public.pilot_probe set label = 'first, edited', server_seq = 1 where business_id = a and id = one
    returning server_seq into seq_1b;
    assert seq_1b > seq_2, format('%s after %s', seq_1b, seq_2);
    raise notice 'ok: an update takes a new number, above every earlier row''s';

    -- The same uuid in two businesses: two rows, neither in the other's way
    insert into public.pilot_probe (business_id, id, label) values (b, one, 'B''s own');
    assert (select count(*) from public.pilot_probe where id = one) = 2;
    raise notice 'ok: the same uuid in two businesses gives two rows (the key is business and uuid)';
end $$;

-- ───────────── A delete is kept ─────────────

do $$
declare
    a       uuid := '5a00000a-0000-4000-8000-00000000000a';
    b       uuid := '5a00000b-0000-4000-8000-00000000000b';
    one     uuid := '0b000000-0000-4000-8000-000000000001';
    before  bigint := (select max(server_seq) from public.pilot_probe);
    kept    public.pilot_probe;
    n       int;
begin
    insert into public.pilot_probe_line (business_id, id, probe_id)
    values (a, '0c000000-0000-4000-8000-000000000001', one);

    delete from public.pilot_probe where business_id = a and id = one;
    get diagnostics n = row_count;
    select * into kept from public.pilot_probe where business_id = a and id = one;
    assert n = 0 and kept.id is not null and kept.deleted_at = now() and kept.label = 'first, edited', kept::text;
    assert kept.server_seq > before;
    assert (select deleted_at from public.pilot_probe where business_id = b and id = one) is null;
    assert (select count(*) from public.pilot_probe_line where probe_id = one) = 1;
    raise notice 'ok: a delete keeps the row, marked deleted, with a new number for the pull; the other business''s row and the lines stay';

    perform pg_sleep(0.01);
    delete from public.pilot_probe where business_id = a and id = one;
    assert (select deleted_at from public.pilot_probe where business_id = a and id = one) = kept.deleted_at;
    assert (select server_seq from public.pilot_probe where business_id = a and id = one) = kept.server_seq;
    raise notice 'ok: deleting it again changes nothing';
end $$;

-- Deleted again in a later transaction, when "now" has moved on
do $$
begin
    delete from public.pilot_probe
    where business_id = '5a00000a-0000-4000-8000-00000000000a' and id = '0b000000-0000-4000-8000-000000000001';
    assert (select deleted_at < now() from public.pilot_probe
            where business_id = '5a00000a-0000-4000-8000-00000000000a' and id = '0b000000-0000-4000-8000-000000000001');
    raise notice 'ok: a marked row keeps its first mark';
end $$;

-- ───────────── A business that leaves for good takes its rows ─────────────

do $$
declare
    gone  uuid := '5a0000ff-0000-4000-8000-0000000000ff';
begin
    insert into public.businesses (id, name) values (gone, 'Partie');
    insert into public.pilot_probe (business_id, id, label) values (gone, '0b000000-0000-4000-8000-000000000001', 'to go');
    insert into public.pilot_probe_line (business_id, id, probe_id)
    values (gone, '0c000000-0000-4000-8000-000000000001', '0b000000-0000-4000-8000-000000000001');
    delete from public.businesses where id = gone;
    assert not exists (select 1 from public.pilot_probe where business_id = gone);
    assert not exists (select 1 from public.pilot_probe_line where business_id = gone);
    assert (select count(*) from public.pilot_probe where id = '0b000000-0000-4000-8000-000000000001') = 2;
    raise notice 'ok: deleting a business (account deletion, retention) really removes its pilot rows and their lines, and no one else''s';
end $$;

-- ───────────── track_table: the shape it insists on, the lock it puts ─────────────

do $$
begin
    create table public.pilot_bad_columns (business_id uuid not null, id uuid not null, server_seq bigint not null,
                                           updated_at timestamptz not null, primary key (business_id, id));
    begin
        perform private.track_table('public.pilot_bad_columns');
        raise exception 'a table without deleted_at was tracked';
    exception when raise_exception then
        assert sqlerrm like '%missing or wrong column(s): deleted_at%', sqlerrm;
    end;
    create table public.pilot_bad_key (business_id uuid not null, id uuid primary key, server_seq bigint not null,
                                       updated_at timestamptz not null, deleted_at timestamptz);
    begin
        perform private.track_table('public.pilot_bad_key');
        raise exception 'a table keyed by id alone was tracked';
    exception when raise_exception then
        assert sqlerrm like '%primary key must be (business_id, id)%', sqlerrm;
    end;
    drop table public.pilot_bad_columns, public.pilot_bad_key;
    raise notice 'ok: track_table refuses a table missing a column, or keyed by its uuid alone';

    assert (select relrowsecurity from pg_class where oid = 'public.pilot_probe'::regclass);
    assert not exists (select 1 from information_schema.role_table_grants
                       where table_schema = 'public' and table_name in ('pilot_probe', 'pilot_probe_line')
                         and grantee in ('PUBLIC', 'anon', 'authenticated'));
    raise notice 'ok: a tracked table has row-level security on, and no privilege for anon or authenticated';
end $$;

-- Even with a privilege granted by mistake, row-level security without a policy shows nothing, and the API's roles
-- cannot write: they hold no write privilege
do $$
begin
    grant select on public.pilot_probe to authenticated;
    perform pg_temp.as_user('5a000000-0000-4000-8000-0000000000a1');
    assert (select count(*) from public.pilot_probe) = 0;
    begin
        insert into public.pilot_probe (business_id, id) values ('5a00000a-0000-4000-8000-00000000000a', gen_random_uuid());
        raise exception 'authenticated wrote a pilot table';
    exception when insufficient_privilege then null;
    end;
    begin
        delete from public.pilot_probe;
        raise exception 'authenticated deleted from a pilot table';
    exception when insufficient_privilege then null;
    end;
    perform pg_temp.as_anon();
    begin
        perform count(*) from public.pilot_probe;
        raise exception 'anon read a pilot table';
    exception when insufficient_privilege then null;
    end;
    perform pg_temp.as_postgres();
    revoke select on public.pilot_probe from authenticated;
    raise notice 'ok: as a signed-in owner or anon, a tracked table can be neither written nor deleted from';
end $$;

-- ───────────── Who is asking ─────────────

do $$
declare
    a       uuid := '5a00000a-0000-4000-8000-00000000000a';
    b       uuid := '5a00000b-0000-4000-8000-00000000000b';
    owner   uuid := '5a000000-0000-4000-8000-0000000000a1';
    manager uuid := '5a000000-0000-4000-8000-0000000000a2';
    rep_1   uuid := '5a000000-0000-4000-8000-0000000000a3';
    rep_2   uuid := '5a000000-0000-4000-8000-0000000000a4';
    removed uuid := '5a000000-0000-4000-8000-0000000000a5';
begin
    perform pg_temp.as_user(owner);
    assert private.member_role(a) = 'owner' and private.member_role(b) is null;
    perform pg_temp.as_user(manager);
    assert private.member_role(a) = 'manager';
    perform pg_temp.as_user(rep_1);
    assert private.member_role(a) = 'rep';
    perform pg_temp.as_user(removed);
    assert private.member_role(a) is null;
    perform pg_temp.as_anon();
    begin
        perform private.member_role(a);
        raise exception 'anon ran member_role';
    exception when insufficient_privilege then null;
    end;
    perform pg_temp.as_postgres();
    raise notice 'ok: member_role gives the signed-in user''s active role, null outside the business or once removed';

    perform pg_temp.as_user(rep_1);
    assert private.is_rep_of(a, rep_1);
    assert not private.is_rep_of(a, rep_2);
    assert not private.is_rep_of(b, rep_1);
    assert not private.is_rep_of(a, null);
    perform pg_temp.as_user(manager);
    assert not private.is_rep_of(a, manager) and not private.is_rep_of(a, rep_1);
    perform pg_temp.as_user(removed);
    assert not private.is_rep_of(a, removed);
    perform pg_temp.as_postgres();
    raise notice 'ok: is_rep_of is true only for an active rep''s own id: never another rep''s, a manager''s, a removed rep''s or a null';
end $$;

-- ───────────── The kill switch ─────────────

do $$
declare
    a  uuid := '5a00000a-0000-4000-8000-00000000000a';
    b  uuid := '5a00000b-0000-4000-8000-00000000000b';
    r  jsonb;
begin
    assert private.sync_gate(a, 'push', 10000) = '{"status": "ok"}'::jsonb;
    assert private.sync_gate(a, 'pull', null) = '{"status": "ok"}'::jsonb;
    raise notice 'ok: with no switch touched, every business may push and pull';

    -- One business's uploads off
    r := private.set_sync_paused(a, true, null, 'push');
    assert r ->> 'push_enabled' = 'false' and r ->> 'pull_enabled' = 'true' and r ->> 'reason' = 'maintenance', r::text;
    r := private.sync_gate(a, 'push', 10000);
    assert r = '{"status": "paused", "scope": "business", "reason": "maintenance", "retry_after": 900}'::jsonb, r::text;
    assert private.sync_gate(a, 'pull', 10000) ->> 'status' = 'ok';
    assert private.sync_gate(b, 'push', 10000) ->> 'status' = 'ok';
    raise notice 'ok: one business''s uploads off: that business is told paused (Retry-After 900 s); its downloads and other businesses go on';

    -- The whole server off, with a reason and a wait of its own; the server is answered before the business
    perform private.set_sync_paused(null, true, 'server_upgrade', 'both', 3600);
    r := private.sync_gate(b, 'pull', 10000);
    assert r = '{"status": "paused", "scope": "server", "reason": "server_upgrade", "retry_after": 3600}'::jsonb, r::text;
    assert private.sync_gate(a, 'push', 10000) ->> 'scope' = 'server';
    raise notice 'ok: the whole server off: every business is told paused, with its reason and wait';

    perform private.set_sync_paused(null, false);
    perform private.set_sync_paused(a, false);
    assert private.sync_gate(a, 'push', 10000) ->> 'status' = 'ok';
    assert private.sync_gate(b, 'pull', 10000) ->> 'status' = 'ok';
    assert (select count(*) from private.sync_control where reason is not null) = 0;
    raise notice 'ok: switched back on, everyone syncs again and no reason is left behind';

    -- The oldest build allowed: the stricter of the server's and the business's
    perform private.set_sync_min_build(null, 10002);
    perform private.set_sync_min_build(b, 10005);
    assert private.sync_gate(a, 'push', 10001) = '{"status": "update_required", "min_build": 10002}'::jsonb;
    assert private.sync_gate(a, 'push', 10002) ->> 'status' = 'ok';
    assert private.sync_gate(b, 'pull', 10004) = '{"status": "update_required", "min_build": 10005}'::jsonb;
    assert private.sync_gate(b, 'pull', null) ->> 'status' = 'update_required';
    perform private.set_sync_min_build(null, null);
    perform private.set_sync_min_build(b, null);
    assert private.sync_gate(b, 'pull', 1) ->> 'status' = 'ok';
    raise notice 'ok: a build below the server''s or its business''s minimum is told update_required, and an unknown build too';

    begin
        perform private.set_sync_paused(a, true, 'Maintenance du serveur');
        raise exception 'a sentence was taken as a reason';
    exception when check_violation then null;
    end;
    raise notice 'ok: a reason is a key the app translates, never a sentence';

    delete from public.businesses where id = b;
    assert not exists (select 1 from private.sync_control where business_id = b);
    assert exists (select 1 from private.sync_control where business_id is null);
    raise notice 'ok: a business deleted takes its switch row; the server''s stays';
end $$;

-- ───────────── Fenced: only postgres runs the switch and the bookkeeping ─────────────

do $$
declare
    f  text;
begin
    perform pg_temp.as_user('5a000000-0000-4000-8000-0000000000a1');
    foreach f in array array[
        'select private.sync_gate(null, ''push'', 1)',
        'select private.set_sync_paused(null, true)',
        'select private.set_sync_min_build(null, 1)',
        'select private.track_table(''public.pilot_probe'')',
        'select count(*) from private.sync_control',
        'select nextval(''private.server_seq'')']
    loop
        begin
            execute f;
            raise exception 'a signed-in owner ran: %', f;
        exception when insufficient_privilege then null;
        end;
    end loop;
    perform pg_temp.as_postgres();
    raise notice 'ok: a signed-in user, even the owner, cannot flip the switch, read it, or touch the bookkeeping';
end $$;

drop table public.pilot_probe_line, public.pilot_probe;
