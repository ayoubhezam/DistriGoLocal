-- Business pilot, P2.1: the base every pilot table uses (docs/p2_plan.md P2.1; docs/sync_plan.md §4.2, §7.3).
--
-- A DRAFT. It lives on business/s1 in supabase/pilot/migrations/ until the owner approves going live (P2 plan, Q2 and
-- Q8); it then moves to main's supabase/migrations/ under the date it lands there. Tested by supabase/tests/pilot/run.sh.
--
-- Only adds, and only widens: the released Solo app reads nothing here, and nothing Solo stored can fail the wider
-- check on memberships.role.

-- ───────────────────────────── The rep (D1) ─────────────────────────────

-- A rep sells from their camion. `agent`, planned before the pilot, stays allowed and unused (P2 plan, Q7).
alter table public.memberships drop constraint memberships_role_check;
alter table public.memberships add constraint memberships_role_check
    check (role in ('owner', 'manager', 'agent', 'rep'));

-- ───────────────────────────── Order and time: the server's ─────────────────────────────

-- Every pilot row takes a number from this one sequence at each insert and update: the pull cursor
-- (docs/sync_plan.md §4.2, §6.3). A phone asks for the rows above the last number it saw; device clocks are never
-- used for ordering. A number is taken before its transaction commits, so a row can land just behind a cursor: the
-- phone re-reads a short overlap (§6.3).
create sequence private.server_seq as bigint;

-- The server writes server_seq and updated_at itself: whatever a row arrives with is replaced. The phone's own time
-- is kept apart, as client_updated_at, for information only.
create function private.stamp_row() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    new.server_seq := nextval('private.server_seq');
    new.updated_at := now();
    return new;
end
$$;

-- Nothing is deleted on the server (docs/sync_plan.md §4.2): a delete marks the row instead, and the mark reaches the
-- other phones through the pull like any change. A row already marked keeps its first mark.
--
-- The exception is a business leaving for good. Deleting a business (account deletion, Administration, retention:
-- main's migrations) cascades through the foreign keys to its pilot rows, and those really go: a cascade runs this
-- trigger from inside the foreign key's own trigger, so at a depth above 1.
create function private.keep_deleted_row() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if pg_trigger_depth() > 1 then
        return old;
    end if;
    execute format('update %I.%I set deleted_at = now() where business_id = $1 and id = $2 and deleted_at is null',
                   tg_table_schema, tg_table_name)
    using old.business_id, old.id;
    return null;
end
$$;

-- Makes p_table a pilot table: run once, by the migration that creates it, after its columns.
--
-- Every pilot table has
--   business_id  uuid         not null  the tenant, on every row, so each policy is one indexed check
--   id           uuid         not null  the phone's uuid
--   server_seq   bigint       not null  written here
--   updated_at   timestamptz  not null  written here
--   deleted_at   timestamptz            a delete, kept
-- and is keyed by (business_id, id), not by id alone: the settings row has the same uuid in every business
-- (BUSINESS_SETTINGS_UUID), and a phone of one business can then never take a uuid another business will send.
--
-- It gets the two triggers above and an index for the pull. It is locked: row-level security on, and no privilege for
-- the API's roles. Each table's migration then grants `select` and adds its read policies; writes only ever go through
-- the sync functions (P2 plan §3.6).
create function private.track_table(p_table regclass) returns void
language plpgsql set search_path = '' as $$
declare
    v_name    text := (select c.relname from pg_catalog.pg_class c where c.oid = p_table);
    v_missing text;
begin
    select string_agg(format('%s %s', want.name, want.type), ', ') into v_missing
    from (values ('business_id', 'uuid', true), ('id', 'uuid', true), ('server_seq', 'bigint', true),
                 ('updated_at', 'timestamp with time zone', true), ('deleted_at', 'timestamp with time zone', false))
         as want (name, type, not_null)
    where not exists (
        select 1 from pg_catalog.pg_attribute a
        where a.attrelid = p_table and a.attname = want.name and not a.attisdropped
          and pg_catalog.format_type(a.atttypid, a.atttypmod) = want.type and a.attnotnull = want.not_null);
    if v_missing is not null then
        raise exception 'track_table(%): missing or wrong column(s): %', p_table, v_missing;
    end if;
    if not exists (
        select 1 from pg_catalog.pg_constraint k
        where k.conrelid = p_table and k.contype = 'p'
          and (select array_agg(a.attname::text order by a.attname) from pg_catalog.pg_attribute a
               where a.attrelid = p_table and a.attnum = any (k.conkey)) = array['business_id', 'id']) then
        raise exception 'track_table(%): the primary key must be (business_id, id)', p_table;
    end if;

    execute format('create trigger stamp_row before insert or update on %s for each row execute function private.stamp_row()', p_table);
    execute format('create trigger keep_deleted_row before delete on %s for each row execute function private.keep_deleted_row()', p_table);
    execute format('create index %I on %s (business_id, server_seq)', v_name || '_pull', p_table);
    execute format('alter table %s enable row level security', p_table);
    execute format('revoke all on %s from public, anon, authenticated', p_table);
end
$$;

-- ───────────────────────────── Who is asking: helpers for the policies ─────────────────────────────

-- In the style of private.has_role: security definer, so a policy reads memberships without recursing into its policy.

-- The signed-in user's role in p_business, or null when they are not an active member.
create function private.member_role(p_business uuid) returns text
language sql stable security definer set search_path = '' as $$
    select m.role from public.memberships m
    where m.business_id = p_business and m.user_id = (select auth.uid()) and m.status = 'active'
$$;

-- Whether the signed-in user is p_rep, and an active rep of p_business: a rep's own rows (rep_id) in a policy.
-- A removed rep reads nothing, and a manager is never "the rep" of a row, even one with their own id.
create function private.is_rep_of(p_business uuid, p_rep uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select coalesce(p_rep = (select auth.uid()), false) and exists (
        select 1 from public.memberships m
        where m.business_id = p_business and m.user_id = p_rep and m.status = 'active' and m.role = 'rep'
    )
$$;

-- ───────────────────────────── The kill switch (P2 plan §3.5) ─────────────────────────────

-- One row for the whole server (business_id null) and, when needed, one per business. Every sync call asks
-- private.sync_gate first. Off, a call answers `paused` with a Retry-After: phones keep selling offline and their
-- documents wait; nothing is refused or dropped.
create table private.sync_control (
    business_id          uuid unique nulls not distinct references public.businesses (id) on delete cascade,
    push_enabled         boolean not null default true,
    pull_enabled         boolean not null default true,
    -- Builds below this versionCode are told update_required; null: any build.
    min_build            int check (min_build > 0),
    -- Why it is paused: a key the app shows in French and Arabic (P2 plan §3.7), never a sentence.
    reason               text check (reason ~ '^[a-z][a-z0-9_]{0,39}$'),
    retry_after_seconds  int not null default 900 check (retry_after_seconds between 60 and 86400),
    updated_at           timestamptz not null default now()
);
insert into private.sync_control (business_id) values (null);

-- What every sync function asks first. p_direction is 'push' or 'pull', p_build the phone's versionCode.
-- The whole server is asked before the business. Answers
--   {"status": "ok"}
--   {"status": "paused", "scope": "server" | "business", "reason": <key>, "retry_after": <seconds>}
--   {"status": "update_required", "min_build": <versionCode>}
create function private.sync_gate(p_business uuid, p_direction text, p_build int) returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare
    r      record;
    v_min  int;
begin
    if p_direction is null or p_direction not in ('push', 'pull') then
        raise exception 'sync_gate: direction must be push or pull, not %', p_direction;
    end if;
    for r in select * from private.sync_control c
             where c.business_id is null or c.business_id = p_business
             order by c.business_id nulls first
    loop
        if not (case p_direction when 'push' then r.push_enabled else r.pull_enabled end) then
            return jsonb_build_object('status', 'paused',
                                      'scope', case when r.business_id is null then 'server' else 'business' end,
                                      'reason', coalesce(r.reason, 'maintenance'),
                                      'retry_after', r.retry_after_seconds);
        end if;
        v_min := greatest(v_min, r.min_build);
    end loop;
    if v_min is not null and coalesce(p_build, 0) < v_min then
        return jsonb_build_object('status', 'update_required', 'min_build', v_min);
    end if;
    return jsonb_build_object('status', 'ok');
end
$$;

-- The switch, flipped by the owner from Studio's SQL editor:
--   select private.set_sync_paused(null, true, 'maintenance');            the whole server, both ways
--   select private.set_sync_paused('<business id>', true, null, 'push');  one business's uploads
--   select private.set_sync_paused(null, false);                          back on
-- p_reason is a key (lowercase letters, digits, _); p_retry_after_seconds, when given, is the wait the phones are told.
create function private.set_sync_paused(p_business uuid, p_paused boolean, p_reason text default null,
                                        p_direction text default 'both', p_retry_after_seconds int default null)
returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_row private.sync_control;
begin
    if p_paused is null or p_direction is null or p_direction not in ('push', 'pull', 'both') then
        raise exception 'set_sync_paused: p_paused true or false, p_direction push, pull or both';
    end if;
    insert into private.sync_control (business_id) values (p_business) on conflict (business_id) do nothing;
    update private.sync_control c
    set push_enabled = case when p_direction in ('push', 'both') then not p_paused else c.push_enabled end,
        pull_enabled = case when p_direction in ('pull', 'both') then not p_paused else c.pull_enabled end,
        reason = case when p_paused then coalesce(p_reason, c.reason, 'maintenance') else c.reason end,
        retry_after_seconds = coalesce(p_retry_after_seconds, c.retry_after_seconds),
        updated_at = now()
    where c.business_id is not distinct from p_business;
    -- Fully back on: no reason left behind for the next pause.
    update private.sync_control c set reason = null
    where c.business_id is not distinct from p_business and c.push_enabled and c.pull_enabled;
    select * into v_row from private.sync_control c where c.business_id is not distinct from p_business;
    return to_jsonb(v_row);
end
$$;

-- The oldest build allowed to sync, for the whole server (p_business null) or one business; null lifts it.
create function private.set_sync_min_build(p_business uuid, p_min_build int) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_row private.sync_control;
begin
    insert into private.sync_control (business_id) values (p_business) on conflict (business_id) do nothing;
    update private.sync_control c set min_build = p_min_build, updated_at = now()
    where c.business_id is not distinct from p_business
    returning * into v_row;
    return to_jsonb(v_row);
end
$$;

-- ───────────────────────────── Privileges ─────────────────────────────

-- Only the sync functions (as postgres, from the Edge Functions) and the owner (from Studio) run these; the two
-- policy helpers are the exception, as private.has_role is.
revoke all on sequence private.server_seq from public, anon, authenticated;
revoke all on private.sync_control from public, anon, authenticated;
revoke execute on function private.stamp_row(), private.keep_deleted_row(), private.track_table(regclass),
                           private.member_role(uuid), private.is_rep_of(uuid, uuid),
                           private.sync_gate(uuid, text, int),
                           private.set_sync_paused(uuid, boolean, text, text, int),
                           private.set_sync_min_build(uuid, int)
    from public, anon, authenticated;
grant execute on function private.member_role(uuid), private.is_rep_of(uuid, uuid) to authenticated;
