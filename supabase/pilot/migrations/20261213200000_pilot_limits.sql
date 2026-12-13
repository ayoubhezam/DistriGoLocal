-- The Business pilot, P2.5 (docs/p2_plan.md): what sync-push lets through, and the log of its calls.
-- A draft on business/s1: it reaches main, then live, only as docs/branching.md §3.2 says.
--
-- sync-push checks a call's size itself (512 KB, 50 documents: the app's contract, in sync-push/limits.ts), then asks
-- private.sync_admit once, which answers in this order:
--   not_member       the device is not an active device of an active member (as private.push_document asks);
--   paused, update_required   the kill switch (private.sync_gate, P2.1): the server's, then the business's;
--   rate_limited     a rate of private.sync_limits is reached: per device, then per business (§3.4);
--   ok               the call is counted in private.sync_calls, and sync-push sends its documents.
-- A refused call is not counted: a phone that waits out a 429 is not kept waiting longer by its own tries.
-- private.sync_call_done then adds the call's answers and duration: the log keeps 30 days, never a document.

-- ───────────────────────────── The rates (P2 plan §3.4) ─────────────────────────────

-- One row. The owner changes a number from Studio's SQL editor; it holds from the next call:
--   update private.sync_limits set device_calls_per_minute = 40, updated_at = now();
create table private.sync_limits (
    singleton                  boolean primary key default true check (singleton),
    -- A rep's phone
    device_calls_per_minute    int not null default 30 check (device_calls_per_minute > 0),
    device_documents_per_day   int not null default 5000 check (device_documents_per_day >= 50),
    -- The owner's and the managers' phones: their first upload is the business's history (80 000 sales in the
    -- pilot's), 50 documents a call
    manager_calls_per_minute   int not null default 60 check (manager_calls_per_minute > 0),
    manager_documents_per_day  int not null default 200000 check (manager_documents_per_day >= 50),
    -- All of a business's phones together
    business_calls_per_minute  int not null default 300 check (business_calls_per_minute > 0),
    updated_at                 timestamptz not null default now()
);
insert into private.sync_limits default values;

-- ───────────────────────────── The calls ─────────────────────────────

-- One row per admitted call: what counts against the rates, and the log (30 days). The documents themselves are in
-- their tables; here only how many there were and what they were answered.
create table private.sync_calls (
    id           bigint generated always as identity primary key,
    business_id  uuid not null references public.businesses (id) on delete cascade,
    device_id    uuid not null references public.devices (id) on delete cascade,
    at           timestamptz not null default now(),
    documents    int not null check (documents between 1 and 50),
    -- Filled when the call ends: {"accepted": 48, "duplicate": 2}. Null: the call did not finish
    answers      jsonb check (jsonb_typeof(answers) = 'object'),
    duration_ms  int check (duration_ms >= 0)
);
create index sync_calls_device on private.sync_calls (device_id, at);
create index sync_calls_business on private.sync_calls (business_id, at);
create index sync_calls_at on private.sync_calls (at);

-- Seconds until the newest call at p_at leaves a window of p_window: at least 1
create function private.sync_wait(p_at timestamptz, p_window interval) returns int
language sql stable set search_path = '' as $$
    select greatest(1, ceil(extract(epoch from p_at + p_window - now())))::int
$$;

-- Whether this device may send p_documents now (see the top of this file). The rates are sliding windows, counted
-- one call at a time per business. retry_after is exact: when enough of the counted calls have left their window.
create function private.sync_admit(p_user uuid, p_device uuid, p_build int, p_documents int) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_business  uuid;
    v_role      text;
    v_gate      jsonb;
    v_limits    private.sync_limits;
    v_calls     int;
    v_per_day   int;
    v_at        timestamptz;
    v_call      bigint;
begin
    if p_documents is null or p_documents not between 1 and 50 then
        raise exception 'sync_admit: 1 to 50 documents, not %', p_documents;
    end if;

    -- Who: an active device of an active member; the business is the device's
    select d.business_id, m.role into v_business, v_role
    from public.devices d
    join public.memberships m on m.business_id = d.business_id and m.user_id = d.user_id
    where d.id = p_device and d.user_id = p_user and d.status = 'active' and m.status = 'active';
    if v_business is null then
        return jsonb_build_object('status', 'not_member');
    end if;

    -- The kill switch
    v_gate := private.sync_gate(v_business, 'push', p_build);
    if v_gate ->> 'status' <> 'ok' then
        return v_gate;
    end if;

    -- The rates. One call of the business at a time from here, so two calls at once cannot both take the last place
    perform pg_advisory_xact_lock(hashtextextended('sync_admit:' || v_business::text, 0));
    select * into v_limits from private.sync_limits;
    if v_role in ('owner', 'manager') then
        v_calls := v_limits.manager_calls_per_minute;
        v_per_day := v_limits.manager_documents_per_day;
    else
        v_calls := v_limits.device_calls_per_minute;
        v_per_day := v_limits.device_documents_per_day;
    end if;

    -- Per device, calls in the last minute: with v_calls of them, the call waits for the v_calls-th newest to leave
    select c.at into v_at from private.sync_calls c
    where c.device_id = p_device and c.at > now() - interval '1 minute'
    order by c.at desc, c.id desc offset v_calls - 1 limit 1;
    if found then
        return jsonb_build_object('status', 'rate_limited', 'scope', 'device',
                                  'retry_after', private.sync_wait(v_at, interval '1 minute'));
    end if;

    -- Per device, documents in the last day: newest first, the call waits for the newest call past which the day's
    -- documents and its own would pass the limit
    select s.at into v_at from (
        select c.at, sum(c.documents) over (order by c.at desc, c.id desc) as newer
        from private.sync_calls c
        where c.device_id = p_device and c.at > now() - interval '1 day'
    ) s
    where s.newer > v_per_day - p_documents
    order by s.newer limit 1;
    if found then
        return jsonb_build_object('status', 'rate_limited', 'scope', 'device_day',
                                  'retry_after', private.sync_wait(v_at, interval '1 day'));
    end if;

    -- Per business, calls in the last minute
    select c.at into v_at from private.sync_calls c
    where c.business_id = v_business and c.at > now() - interval '1 minute'
    order by c.at desc, c.id desc offset v_limits.business_calls_per_minute - 1 limit 1;
    if found then
        return jsonb_build_object('status', 'rate_limited', 'scope', 'business',
                                  'retry_after', private.sync_wait(v_at, interval '1 minute'));
    end if;

    -- Admitted: counted, and the log forgets what is older than 30 days
    delete from private.sync_calls c where c.at < now() - interval '30 days';
    insert into private.sync_calls (business_id, device_id, documents)
    values (v_business, p_device, p_documents)
    returning id into v_call;
    return jsonb_build_object('status', 'ok', 'call', v_call);
end
$$;

-- The end of an admitted call: how many documents got each answer, and how long the call took
create function private.sync_call_done(p_call bigint, p_answers jsonb, p_duration_ms int) returns void
language sql security definer set search_path = '' as $$
    update private.sync_calls c
    set answers = p_answers, duration_ms = p_duration_ms
    where c.id = p_call and c.answers is null;
$$;

-- ───────────────────────────── Privileges ─────────────────────────────

-- Only the Edge Function's connection (postgres) and Studio reach these.
revoke all on private.sync_limits, private.sync_calls from public, anon, authenticated;
revoke execute on function private.sync_wait(timestamptz, interval), private.sync_admit(uuid, uuid, int, int),
                           private.sync_call_done(bigint, jsonb, int)
    from public, anon, authenticated;
