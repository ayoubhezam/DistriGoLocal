-- The Business pilot, P2.6 (docs/p2_plan.md): each client's debt for the reps' phones (PD2), and the server's own time
-- for each stamp (docs/sync_plan.md §12.5).
-- A draft on business/s1: it reaches main, then live, only as docs/branching.md §3.2 says.

-- ───────────────────────────── Client debt (PD2, PD3) ─────────────────────────────

-- Each client's debt, kept by the server as the phone keeps `clients.balance`: recomputed from the client's whole
-- history whenever a sale, payment or return of theirs is written. The phone's formula (ClientDao.recomputeBalanceOnly):
--     Σ(sale total − paid) − Σ payments − Σ returns
-- every sale counted whatever its status; a deleted document no longer counts (Room deletes it, the server marks it).
-- The manager's own documents are counted as the reps' are (PD2). A rep reads the figure through
-- public.client_debts, never this table nor the documents behind it.
create table private.client_balances (
    business_id  uuid not null,
    client_id    uuid not null,
    balance      numeric(16, 2) not null,
    -- From private.server_seq, like the pilot tables' own: client_debts' cursor
    server_seq   bigint not null,
    updated_at   timestamptz not null,
    primary key (business_id, client_id),
    foreign key (business_id, client_id) references public.clients (business_id, id) on delete cascade
);
create index client_balances_pull on private.client_balances (business_id, server_seq);

-- Recomputes one client's debt. One business's debts are written one transaction at a time, from here until the
-- transaction ends: a number is never handed out while a smaller one is still to come, so a phone that asks for what
-- changed after the last number it saw misses nothing (two uploads committing in the other order than their numbers
-- would otherwise hide one).
create function private.recompute_client_balance(p_business uuid, p_client uuid) returns void
language plpgsql security definer set search_path = '' as $$
declare
    v_balance numeric(16, 2);
begin
    perform pg_advisory_xact_lock(hashtextextended('client_balances:' || p_business::text, 0));
    -- After the lock, so that it counts what another upload of this business has just committed
    v_balance :=
          (select coalesce(sum(v.total - v.montant_paye), 0) from public.ventes v
           where v.business_id = p_business and v.client_id = p_client and v.deleted_at is null)
        - (select coalesce(sum(p.amount), 0) from public.client_payments p
           where p.business_id = p_business and p.client_id = p_client and p.deleted_at is null)
        - (select coalesce(sum(r.total), 0) from public.retour_client r
           where r.business_id = p_business and r.client_id = p_client and r.deleted_at is null);
    insert into private.client_balances as b (business_id, client_id, balance, server_seq, updated_at)
    values (p_business, p_client, v_balance, nextval('private.server_seq'), now())
    on conflict (business_id, client_id) do update
        set balance = excluded.balance, server_seq = excluded.server_seq, updated_at = excluded.updated_at
        where b.balance is distinct from excluded.balance;
end
$$;

-- After a sale, payment or return is written: its client's debt, and its old client's when it moved. tg_argv: the
-- columns whose amounts count. Nothing for a change the debt does not see (a note, a line).
create function private.keep_client_balance() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    if tg_op = 'UPDATE' then
        if old.client_id = new.client_id and old.deleted_at is not distinct from new.deleted_at
           and not exists (select 1 from unnest(tg_argv) c where to_jsonb(old) -> c is distinct from to_jsonb(new) -> c) then
            return null;
        end if;
        if old.client_id <> new.client_id then
            perform private.recompute_client_balance(old.business_id, old.client_id);
        end if;
    end if;
    perform private.recompute_client_balance(new.business_id, new.client_id);
    return null;
end
$$;

-- A new client starts at zero, so a rep's phone gets a figure for every client (PD3)
create function private.open_client_balance() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    perform private.recompute_client_balance(new.business_id, new.id);
    return null;
end
$$;

-- Deletes are not watched: on the server a delete is an update (deleted_at), and a real one is the business's own
-- deletion, whose cascade takes the debts with it.
create trigger keep_client_balance after insert or update on public.ventes
    for each row execute function private.keep_client_balance('total', 'montant_paye');
create trigger keep_client_balance after insert or update on public.client_payments
    for each row execute function private.keep_client_balance('amount');
create trigger keep_client_balance after insert or update on public.retour_client
    for each row execute function private.keep_client_balance('total');
create trigger open_client_balance after insert on public.clients
    for each row execute function private.open_client_balance();

-- The clients already on the server
select private.recompute_client_balance(c.business_id, c.id) from public.clients c;

-- What a phone of the business asks (P5): the debts written after p_since_seq, oldest first, at most p_limit (up to
-- 5 000). It asks again from the last server_seq it got until fewer come back. Any active member gets every client's
-- figure (PD3), and nothing else: not the sales, payments or returns behind it. The business is named because one
-- account may belong to more than one; not a member: 42501.
-- A rep's bons not yet sent are added on the phone (P5).
create function public.client_debts(p_business uuid, p_since_seq bigint default 0, p_limit int default 1000)
returns table (client_id uuid, balance numeric, server_seq bigint)
language plpgsql stable security definer set search_path = '' as $$
begin
    if not private.is_member(p_business) then
        raise exception 'not_member' using errcode = '42501';
    end if;
    return query
        select b.client_id, b.balance::numeric, b.server_seq
        from private.client_balances b
        where b.business_id = p_business and b.server_seq > coalesce(p_since_seq, 0)
        order by b.server_seq
        limit least(greatest(coalesce(p_limit, 1000), 1), 5000);
end
$$;

-- ───────────────────────────── Trusted times (docs/sync_plan.md §12.5) ─────────────────────────────

-- The server's time for a stamp, written when the stamp first arrives (private.push_document), never by a phone:
--   server_at     when it happened, as far as the server can tell; null when it cannot
--   time_quality  exact:   the same boot at the stamp and at the upload: the server's time at the upload minus the
--                          uptime passed since the stamp. Changing the phone's date changes nothing.
--                 floor:   a reboot in between, or a boot count missing: the TrustedClock floor, the earliest time
--                          the phone can prove. Shown « ≈ » (P6).
--                 invalid: the counters cannot be true (the uptime gone back within one boot, the boot count gone
--                          back, or an exact time before the proven floor): the floor, and the badge.
--                 unknown: no exact time and no floor (a phone whose anchor was lost): null, and the badge.
--   time_badge    the phone's date was more than 5 minutes off, or set by hand; always with invalid and unknown.
alter table public.trust_stamps
    add column server_at     timestamptz,
    add column time_quality  text check (time_quality in ('exact', 'floor', 'invalid', 'unknown')),
    add column time_badge    boolean;

-- p_stamp as sent (wall_at, auto_time, floor_at, elapsed_ms, boot_count); p_clock what the upload carried:
-- {"elapsed_ms", "boot_count"} the phone's counter and boot count when it sent, "received_at" the server's time when
-- the call arrived (sync-push). A missing p_clock gives the floor. Returns {server_at, time_quality, time_badge}.
create function private.stamp_time(p_stamp jsonb, p_clock jsonb) returns jsonb
language plpgsql stable set search_path = '' as $$
declare
    v_wall          timestamptz := (p_stamp ->> 'wall_at')::timestamptz;
    v_by_hand       boolean := not coalesce((p_stamp ->> 'auto_time')::boolean, false);
    v_floor         timestamptz := (p_stamp ->> 'floor_at')::timestamptz;
    v_elapsed       bigint := (p_stamp ->> 'elapsed_ms')::bigint;
    v_boot          int := (p_stamp ->> 'boot_count')::int;
    v_sent_elapsed  bigint := (p_clock ->> 'elapsed_ms')::bigint;
    v_sent_boot     int := (p_clock ->> 'boot_count')::int;
    v_received      timestamptz := (p_clock ->> 'received_at')::timestamptz;
    v_tolerance     constant interval := interval '5 minutes';
    v_at            timestamptz;
begin
    if v_boot is not null and v_sent_boot is not null and v_sent_elapsed is not null and v_received is not null then
        if v_sent_boot = v_boot and v_sent_elapsed >= v_elapsed then
            v_at := v_received - (v_sent_elapsed - v_elapsed)::double precision * interval '1 millisecond';
            if v_floor is null or v_at >= v_floor - v_tolerance then
                return jsonb_build_object('server_at', v_at, 'time_quality', 'exact',
                                          'time_badge', v_by_hand or abs(extract(epoch from v_wall - v_at)) > 300);
            end if;
        end if;
        if v_sent_boot <= v_boot then
            -- the same boot, yet the uptime went back or lands before the floor; or the boot count went back
            return jsonb_build_object('server_at', v_floor, 'time_quality', 'invalid', 'time_badge', true);
        end if;
    end if;
    if v_floor is null then
        return jsonb_build_object('server_at', null, 'time_quality', 'unknown', 'time_badge', true);
    end if;
    -- The floor is a time the real one had certainly reached: a date before it is wrong, one after it may be right
    return jsonb_build_object('server_at', v_floor, 'time_quality', 'floor',
                              'time_badge', v_by_hand or v_wall < v_floor - v_tolerance);
end
$$;

-- ───────────────────────────── Privileges ─────────────────────────────

revoke all on private.client_balances from public, anon, authenticated;
revoke execute on function private.recompute_client_balance(uuid, uuid), private.keep_client_balance(),
                           private.open_client_balance(), private.stamp_time(jsonb, jsonb)
    from public, anon, authenticated;
revoke execute on function public.client_debts(uuid, bigint, int) from public, anon;
grant execute on function public.client_debts(uuid, bigint, int) to authenticated;
