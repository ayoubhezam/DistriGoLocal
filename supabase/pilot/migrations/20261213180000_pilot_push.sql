-- The Business pilot, P2.4: the upload function (docs/p2_plan.md §1, P2.4; §3.1, §3.6, §3.7). A draft on
-- business/s1: it reaches main and live only on the owner's word (§5, Q2, Q8).
--
--   private.push_document(user, device, kind, doc) → one answer
--
-- One call is one document, in one transaction: the header, its lines and its stamps all go in, or none does. The Edge
-- Function sync-push (P2.5) calls it once per document, after the JWT, the device, the kill switch, the size and the
-- rate; nothing else calls it (executing it is revoked from the API's roles).
--
-- ── The document (P4 sends it so) ──
--   {"row": {header}, "<lines>": [{line}, …], "stamps": [{stamp}, …]}
-- Each row carries the server's column names and types (P2.2, P2.3): `id` is the phone's uuid, a reference is the
-- parent's uuid, a time is ISO-8601 text, a day yyyy-MM-dd, the phone's updated_at goes in `client_updated_at`.
-- A delete is the header alone with `deleted_at` set. The lines' keys per kind are in private.push_kinds().
-- Whatever the phone puts in business_id, created_by, rep_id, camion_id, server_seq or updated_at is replaced by the
-- server's own value; a line's reference to its document is set to the document.
--
-- ── The answer ──
--   accepted     {"status": "accepted", "id", "server_seq", "version", "flags": […]}   done
--   duplicate    {"status": "duplicate", "id"}                                           done: nothing changed
--   conflict     {"status": "conflict", "id", "reason", "version"}                       not retried; kept and shown
--   retry_later  {"status": "retry_later", "id", "reason", "detail"}                     after the master data is sent
--   refused      {"status": "refused", "id", "reason", "detail"}                         not retried; kept and shown
-- A reason is a key the app translates (§3.7), never a sentence. Reasons:
--   refused:     not_member, unknown_kind, not_allowed, invalid_document, too_many_lines, unknown_rep, invalid_value
--   retry_later: unknown_reference (detail: the column naming what the server does not hold)
--   conflict:    locked, not_author, stale_version, stamp_changed
--
-- ── Who may send what ──
--   - A rep: their ventes, encaissements, client returns and tournées, and clients (§12.4). Anything else: not_allowed.
--   - An owner or manager: every kind.
--   - A sent document is locked (PD5): a rep's vente, encaissement or return, and every chargement (Q9), once on the
--     server, answer `conflict` (locked) to a changed copy or a delete.
--   - Editable by their author only (Q9): the manager's own ventes, encaissements and returns, and every tournée (its
--     rep starts, visits, closes and reopens it). An edit needs a version above the server's. The replaced copy of a
--     vente, encaissement or return goes to private.document_history: it explains a debt that moved.
--   - Master data (catalogue, places, settings, clients): the last write to reach the server wins, unless its version
--     is below the server's (an old copy, from a restored backup: §6.8). A rep sends a new client, or changes only the
--     phone, address, GPS, photo and note of one (docs/sync_plan.md §5).
--   - Flags, never refusals (§12.2, Q5), in public.document_flags for the manager: a rep's line price that differs
--     from the product's, a rep's remise, a numero two documents share, a client a rep created while not allowed to.

-- ───────────────────────────── What the server keeps beside the documents ─────────────────────────────

-- What the manager is shown about a document that was accepted anyway (P6). The owner and managers read it; reps do
-- not.
create table public.document_flags (
    business_id    uuid not null references public.businesses (id) on delete cascade,
    id             uuid not null default gen_random_uuid(),
    subject_kind   text not null check (subject_kind in ('vente', 'retour_client', 'client')),
    subject_uuid   uuid not null,
    flag           text not null check (flag in ('price_differs', 'remise', 'duplicate_numero', 'client_not_allowed')),
    -- What the phone had: the line prices beside the product's, the remise, the other document's uuid
    detail         jsonb not null default '{}',
    -- The rep who sent the document, if a rep did
    rep_id         uuid,
    created_at     timestamptz not null default now(),
    server_seq     bigint not null,
    updated_at     timestamptz not null,
    deleted_at     timestamptz,
    primary key (business_id, id)
);
create index document_flags_subject on public.document_flags (business_id, subject_uuid);
select private.track_table('public.document_flags');

-- A copy the server did not take (conflict), beside the one it kept, so the manager is shown both (Q6). The copy is
-- stored as the server read it: only the columns its tables have.
create table public.sync_conflicts (
    business_id     uuid not null references public.businesses (id) on delete cascade,
    id              uuid not null default gen_random_uuid(),
    subject_kind    text not null,
    subject_uuid    uuid not null,
    reason          text not null check (reason in ('locked', 'not_author', 'stale_version', 'stamp_changed')),
    sent_by         uuid not null,
    device_id       uuid,
    sent            jsonb not null,
    server_version  integer,
    created_at      timestamptz not null default now(),
    server_seq      bigint not null,
    updated_at      timestamptz not null,
    deleted_at      timestamptz,
    primary key (business_id, id)
);
create index sync_conflicts_subject on public.sync_conflicts (business_id, subject_uuid);
select private.track_table('public.sync_conflicts');

-- Every copy an edit or a delete replaced (Q9): it explains a debt that moved. No app reads it.
create table private.document_history (
    id             bigint generated always as identity primary key,
    business_id    uuid not null references public.businesses (id) on delete cascade,
    subject_kind   text not null,
    subject_uuid   uuid not null,
    version        integer,
    reason         text not null check (reason in ('edited', 'deleted')),
    content        jsonb not null,
    replaced_by    uuid not null,
    replaced_at    timestamptz not null default now()
);
create index document_history_subject on private.document_history (business_id, subject_uuid);

-- ───────────────────────────── The camions ─────────────────────────────

-- A rep's camion, created the first time it is needed (docs/p2_plan.md, P2.4: the server creates camions; phones
-- never name one). P2.4 needs it for a chargement; P3's join will call it when a rep joins. Null when p_rep has never
-- been a rep of the business. A departed rep's camion is still theirs: the manager unloads it.
create function private.camion_of(p_business uuid, p_rep uuid) returns uuid
language plpgsql security definer set search_path = '' as $$
declare
    v_camion uuid;
begin
    if p_rep is null or not exists (select 1 from public.memberships m
                                    where m.business_id = p_business and m.user_id = p_rep and m.role = 'rep') then
        return null;
    end if;
    perform pg_advisory_xact_lock(hashtextextended('camion:' || p_business::text || ':' || p_rep::text, 0));
    select l.id into v_camion from public.stock_locations l
    where l.business_id = p_business and l.kind = 'camion' and l.rep_id = p_rep and l.deleted_at is null;
    if v_camion is null then
        insert into public.stock_locations (business_id, id, kind, rep_id, name)
        select p_business, gen_random_uuid(), 'camion', p_rep,
               coalesce('Camion ' || nullif(trim(p.display_name), ''), 'Camion')
        from (select 1) one left join public.profiles p on p.id = p_rep
        returning id into v_camion;
    end if;
    return v_camion;
end
$$;

-- ───────────────────────────── The kinds ─────────────────────────────

-- Each kind: its table, its class (who may send it, what happens to a second copy), its lines (the document's key,
-- the line table, the line's column naming the document) and the stamp kinds it carries.
create function private.push_kinds() returns jsonb language sql immutable set search_path = '' as $$
    select '{
        "vente":          {"table": "ventes", "class": "document", "stamps": ["bon"],
                           "lines": [{"key": "items", "table": "vente_items", "fk": "vente_id"}]},
        "client_payment": {"table": "client_payments", "class": "document", "stamps": ["encaissement"], "lines": []},
        "retour_client":  {"table": "retour_client", "class": "document", "stamps": ["retour"],
                           "lines": [{"key": "items", "table": "retour_client_items", "fk": "retour_id"}]},
        "tournee":        {"table": "tournees", "class": "tournee", "stamps": ["tournee_start", "tournee_close", "visit"],
                           "lines": [{"key": "clients", "table": "tournee_clients", "fk": "tournee_id"},
                                     {"key": "secteurs", "table": "tournee_secteurs", "fk": "tournee_id"}]},
        "chargement":     {"table": "chargements", "class": "chargement", "stamps": [],
                           "lines": [{"key": "items", "table": "chargement_items", "fk": "chargement_id"}]},
        "client":         {"table": "clients", "class": "client", "stamps": [], "lines": []},
        "product":        {"table": "products", "class": "master", "stamps": [],
                           "lines": [{"key": "barcodes", "table": "product_barcodes", "fk": "product_id"},
                                     {"key": "images", "table": "product_images", "fk": "product_id"}]},
        "category":       {"table": "categories", "class": "master", "stamps": [], "lines": []},
        "sous_categorie": {"table": "sous_categories", "class": "master", "stamps": [], "lines": []},
        "marque":         {"table": "marques", "class": "master", "stamps": [], "lines": []},
        "secteur":        {"table": "secteurs", "class": "master", "stamps": [], "lines": []},
        "quartier":       {"table": "quartiers", "class": "master", "stamps": [], "lines": []},
        "settings":       {"table": "business_settings_shared", "class": "master", "stamps": [], "lines": []}
    }'::jsonb
$$;

-- The columns the server sets, whatever a phone sends
create function private.push_server_keys() returns text[] language sql immutable set search_path = '' as $$
    select array['business_id', 'created_by', 'rep_id', 'camion_id', 'server_seq', 'updated_at',
                 'rep_can_create_clients', 'rep_can_sell_on_credit', 'rep_can_change_price', 'rep_can_give_remise',
                 'server_at', 'time_quality', 'time_badge']
$$;

-- What two copies of a row are compared on: everything but what the server sets, the phone's own clock and device
create function private.push_content(p_row jsonb) returns jsonb language sql immutable set search_path = '' as $$
    select p_row - private.push_server_keys() - array['deleted_at', 'client_updated_at', 'origin_device_id']
$$;

-- A row as the table would hold it once written (its columns, its types), as jsonb. A column the row does not name
-- keeps the server's value (p_base, the stored row), as private.push_put leaves it.
create function private.push_typed(p_table text, p_row jsonb, p_base jsonb default null) returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare
    v_typed jsonb;
begin
    execute format('select to_jsonb(jsonb_populate_record(jsonb_populate_record(null::public.%I, $2), $1))', p_table)
        into v_typed using p_row, coalesce(p_base, '{}');
    return v_typed;
end
$$;

-- The rows a document's server copy is made of, as jsonb: {"row": …, "<lines key>": [live lines, by id]}
create function private.push_stored(p_conf jsonb, p_business uuid, p_id uuid) returns jsonb
language plpgsql stable security definer set search_path = '' as $$
declare
    v_doc   jsonb;
    v_line  jsonb;
    v_rows  jsonb;
begin
    execute format('select jsonb_build_object(''row'', to_jsonb(t)) from public.%I t where business_id = $1 and id = $2',
                   p_conf ->> 'table')
        into v_doc using p_business, p_id;
    for v_line in select * from jsonb_array_elements(p_conf -> 'lines') loop
        execute format('select coalesce(jsonb_agg(to_jsonb(t) order by t.id), ''[]'') from public.%I t
                        where business_id = $1 and %I = $2 and deleted_at is null', v_line ->> 'table', v_line ->> 'fk')
            into v_rows using p_business, p_id;
        v_doc := v_doc || jsonb_build_object(v_line ->> 'key', v_rows);
    end loop;
    return v_doc;
end
$$;

-- What a document is compared on: its header's and lines' content, the lines in uuid order
create function private.push_compared(p_conf jsonb, p_doc jsonb) returns jsonb
language sql immutable set search_path = '' as $$
    select jsonb_build_object('row', private.push_content(p_doc -> 'row'))
        || coalesce((select jsonb_object_agg(l ->> 'key',
                                             (select coalesce(jsonb_agg(private.push_content(x) order by x ->> 'id'), '[]')
                                              from jsonb_array_elements(p_doc -> (l ->> 'key')) x))
                     from jsonb_array_elements(p_conf -> 'lines') l), '{}')
$$;

-- Writes one row: a new one, or, for a uuid the server holds, the columns the row names (the others keep their
-- values). A line is written only under its own document (p_fk). False when nothing was written: the uuid is another
-- document's line.
create function private.push_put(p_table text, p_row jsonb, p_fk text default null) returns boolean
language plpgsql security definer set search_path = '' as $$
declare
    v_columns  text;
    v_set      text;
    v_count    bigint;
begin
    select string_agg(format('%I', a.attname), ', ' order by a.attnum),
           string_agg(format('%1$I = s.%1$I', a.attname), ', ' order by a.attnum)
               filter (where a.attname not in ('business_id', 'id', 'created_by', 'rep_id', 'camion_id', 'origin_device_id'))
    into v_columns, v_set
    from pg_attribute a
    where a.attrelid = format('public.%I', p_table)::regclass and a.attnum > 0 and not a.attisdropped
      and p_row ? a.attname;
    execute format('select count(*) from public.%I where business_id = $1 and id = $2', p_table)
        into v_count using (p_row ->> 'business_id')::uuid, (p_row ->> 'id')::uuid;
    if v_count = 0 then
        execute format('insert into public.%1$I (%2$s) select %2$s from jsonb_populate_record(null::public.%1$I, $1)',
                       p_table, v_columns)
            using p_row;
        return true;
    end if;
    if p_fk is not null then
        execute format('select count(*) from public.%1$I where business_id = $1 and id = $2 and %2$I = $3', p_table, p_fk)
            into v_count using (p_row ->> 'business_id')::uuid, (p_row ->> 'id')::uuid, (p_row ->> p_fk)::uuid;
        if v_count = 0 then
            return false;
        end if;
    end if;
    if v_set is not null then
        execute format('update public.%1$I t set %2$s from jsonb_populate_record(null::public.%1$I, $1) s
                        where t.business_id = $2 and t.id = $3', p_table, v_set)
            using p_row, (p_row ->> 'business_id')::uuid, (p_row ->> 'id')::uuid;
    end if;
    return true;
end
$$;

create function private.push_answer(p_status text, p_id uuid, p_reason text default null, p_detail text default null)
returns jsonb language sql immutable set search_path = '' as $$
    select jsonb_strip_nulls(jsonb_build_object('status', p_status, 'id', p_id, 'reason', p_reason, 'detail', p_detail))
$$;

-- ───────────────────────────── The upload ─────────────────────────────

-- p_clock: the phone's counter and boot count when it sent the upload, and the server's time when it arrived
-- (sync-push); each new stamp's own time is worked out from it (private.stamp_time, P2.6).
create function private.push_document(p_user uuid, p_device uuid, p_kind text, p_doc jsonb, p_clock jsonb default null)
returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_conf          jsonb := private.push_kinds() -> p_kind;
    v_table         text := v_conf ->> 'table';
    v_class         text := v_conf ->> 'class';
    v_business      uuid;
    v_installation  uuid;
    v_role          text;
    v_manager       boolean;
    v_id            uuid;
    v_row           jsonb := p_doc -> 'row';
    v_deleting      boolean;
    v_line          jsonb;
    v_x             jsonb;
    v_sent          jsonb;      -- the document as sent, with the server's values in place
    v_typed         jsonb;      -- the same, typed as the tables hold it
    v_stored        jsonb;      -- the server's copy, typed; null when it has none
    v_stamps        jsonb := '[]';
    v_new_stamps    jsonb := '[]';
    v_stamp         jsonb;
    v_old_stamp     jsonb;
    v_session       jsonb;
    v_line_ids      text[];
    v_visit_ids     text[];
    v_rep_id        uuid;
    v_camion        uuid;
    v_settings      public.business_settings_shared;
    v_flags         jsonb := '[]';
    v_reason        text;
    v_constraint    text;
    v_answer        jsonb;
    v_server        record;
    v_free_fields   constant text[] := array['phone', 'address', 'latitude', 'longitude', 'image_uri', 'note'];
begin
    -- ── Who: an active device of an active member; the business is the device's ──
    select d.business_id, d.installation_id, m.role into v_business, v_installation, v_role
    from public.devices d
    join public.memberships m on m.business_id = d.business_id and m.user_id = d.user_id
    where d.id = p_device and d.user_id = p_user and d.status = 'active' and m.status = 'active';

    if jsonb_typeof(v_row) = 'object' and (v_row ->> 'id') ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$' then
        v_id := (v_row ->> 'id')::uuid;
    end if;
    if v_business is null then
        return private.push_answer('refused', v_id, 'not_member');
    end if;
    if v_conf is null then
        return private.push_answer('refused', v_id, 'unknown_kind');
    end if;
    v_manager := v_role in ('owner', 'manager');
    if not v_manager and not (v_role = 'rep' and v_class in ('document', 'tournee', 'client')) then
        return private.push_answer('refused', v_id, 'not_allowed');
    end if;

    -- ── The document's shape ──
    if v_id is null then
        return private.push_answer('refused', null, 'invalid_document', 'row');
    end if;
    v_deleting := v_row ? 'deleted_at' and jsonb_typeof(v_row -> 'deleted_at') <> 'null';
    -- The header, with the server's values in place
    v_row := (v_row - private.push_server_keys() - 'deleted_at')
             || jsonb_build_object('business_id', v_business, 'id', v_id, 'deleted_at', null,
                                   'origin_device_id', coalesce(v_row -> 'origin_device_id', 'null'::jsonb));
    if v_row -> 'origin_device_id' = 'null'::jsonb then
        v_row := v_row || jsonb_build_object('origin_device_id', v_installation);
    end if;
    v_sent := jsonb_build_object('row', v_row);
    for v_line in select * from jsonb_array_elements(v_conf -> 'lines') loop
        v_x := coalesce(p_doc -> (v_line ->> 'key'), '[]');
        if jsonb_typeof(v_x) <> 'array' then
            return private.push_answer('refused', v_id, 'invalid_document', v_line ->> 'key');
        end if;
        if jsonb_array_length(v_x) > 300 then
            return private.push_answer('refused', v_id, 'too_many_lines', v_line ->> 'key');
        end if;
        if exists (select 1 from jsonb_array_elements(v_x) e
                   where jsonb_typeof(e) <> 'object'
                      or not coalesce(e ->> 'id' ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$', false))
           or (select count(distinct lower(e ->> 'id')) from jsonb_array_elements(v_x) e) <> jsonb_array_length(v_x) then
            return private.push_answer('refused', v_id, 'invalid_document', v_line ->> 'key');
        end if;
        -- Each line: under this document, in this business, with the sender's device if it names none
        v_sent := v_sent || jsonb_build_object(v_line ->> 'key', (
            select coalesce(jsonb_agg((e - private.push_server_keys() - 'deleted_at')
                                      || jsonb_build_object('business_id', v_business, v_line ->> 'fk', v_id,
                                                            'deleted_at', null,
                                                            'origin_device_id', coalesce(nullif(e -> 'origin_device_id', 'null'::jsonb),
                                                                                         to_jsonb(v_installation)))), '[]')
            from jsonb_array_elements(v_x) e));
    end loop;
    -- Stamps: only the kinds this document carries, each naming this document (a visit: one of its clients)
    v_x := coalesce(p_doc -> 'stamps', '[]');
    if jsonb_typeof(v_x) <> 'array' then
        return private.push_answer('refused', v_id, 'invalid_document', 'stamps');
    end if;
    if jsonb_array_length(v_x) > 300 then
        return private.push_answer('refused', v_id, 'too_many_lines', 'stamps');
    end if;
    v_visit_ids := array(select lower(e ->> 'id') from jsonb_array_elements(coalesce(v_sent -> 'clients', '[]')) e);
    for v_stamp in select * from jsonb_array_elements(v_x) loop
        if jsonb_typeof(v_stamp) <> 'object'
           or not coalesce(v_stamp ->> 'id' ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$', false)
           or not coalesce((v_conf -> 'stamps') ? (v_stamp ->> 'kind'), false)
           or not (case when v_stamp ->> 'kind' = 'visit' then lower(v_stamp ->> 'subject_uuid') = any (v_visit_ids)
                        else lower(v_stamp ->> 'subject_uuid') = v_id::text end) then
            return private.push_answer('refused', v_id, 'invalid_document', 'stamps');
        end if;
        v_stamps := v_stamps || jsonb_build_array((v_stamp - private.push_server_keys() - 'deleted_at')
            || jsonb_build_object('business_id', v_business, 'deleted_at', null,
                                  'origin_device_id', coalesce(nullif(v_stamp -> 'origin_device_id', 'null'::jsonb),
                                                               to_jsonb(v_installation))));
    end loop;
    -- A chargement's camion: the rep the phone names (Room's rep_id), mapped to that rep's camion by the server
    if v_class = 'chargement' and not v_deleting and jsonb_typeof(p_doc -> 'row' -> 'rep_id') = 'string' then
        begin
            v_rep_id := (p_doc -> 'row' ->> 'rep_id')::uuid;
        exception when invalid_text_representation then
            return private.push_answer('refused', v_id, 'invalid_document', 'rep_id');
        end;
        if not exists (select 1 from public.memberships m
                       where m.business_id = v_business and m.user_id = v_rep_id and m.role = 'rep') then
            return private.push_answer('refused', v_id, 'unknown_rep');
        end if;
    end if;

    -- One document at a time: a retry racing the first copy waits for it
    perform pg_advisory_xact_lock(hashtextextended(v_business::text || ':' || v_table || ':' || v_id::text, 0));

    begin
        execute format('select to_jsonb(t) from public.%I t where business_id = $1 and id = $2 for update', v_table)
            into v_x using v_business, v_id;
        if v_x is not null then
            v_stored := private.push_stored(v_conf, v_business, v_id);
        end if;

        -- ── A delete ──
        if v_deleting then
            if v_stored is null or v_stored -> 'row' ->> 'deleted_at' is not null then
                return private.push_answer('duplicate', v_id);
            end if;
            if v_class in ('master', 'client') then
                if not v_manager then
                    return private.push_answer('refused', v_id, 'not_allowed');
                end if;
            elsif (v_stored -> 'row' ->> 'created_by') is distinct from p_user::text then
                v_reason := 'not_author';
            elsif v_class = 'chargement' or (v_class = 'document' and not v_manager) then
                v_reason := 'locked';
            else
                if v_class = 'document' then
                    insert into private.document_history (business_id, subject_kind, subject_uuid, version, reason,
                                                          content, replaced_by)
                    values (v_business, p_kind, v_id, (v_stored -> 'row' ->> 'version')::int, 'deleted', v_stored, p_user);
                end if;
                for v_line in select * from jsonb_array_elements(v_conf -> 'lines') loop
                    execute format('delete from public.%I where business_id = $1 and %I = $2', v_line ->> 'table', v_line ->> 'fk')
                        using v_business, v_id;
                end loop;
            end if;
            if v_reason is not null then
                v_answer := private.push_answer('conflict', v_id, v_reason)
                            || jsonb_build_object('version', (v_stored -> 'row' ->> 'version')::int);
                if not exists (select 1 from public.sync_conflicts c
                               where c.business_id = v_business and c.subject_uuid = v_id and c.reason = v_reason
                                 and c.sent = jsonb_build_object('row', jsonb_build_object('deleted', true))) then
                    insert into public.sync_conflicts (business_id, subject_kind, subject_uuid, reason, sent_by, device_id,
                                                       sent, server_version)
                    values (v_business, p_kind, v_id, v_reason, p_user, p_device,
                            jsonb_build_object('row', jsonb_build_object('deleted', true)),
                            (v_stored -> 'row' ->> 'version')::int);
                end if;
                return v_answer;
            end if;
            execute format('delete from public.%I where business_id = $1 and id = $2', v_table) using v_business, v_id;
            execute format('select server_seq, (to_jsonb(t) ->> ''version'')::int as version from public.%I t
                            where business_id = $1 and id = $2', v_table)
                into v_server using v_business, v_id;
            return private.push_answer('accepted', v_id)
                   || jsonb_build_object('server_seq', v_server.server_seq, 'version', v_server.version);
        end if;

        -- ── Whose it is: the server's word ──
        if v_class in ('document', 'tournee') then
            v_sent := jsonb_set(v_sent, '{row}', (v_sent -> 'row') || jsonb_build_object(
                'created_by', coalesce(v_stored -> 'row' -> 'created_by', to_jsonb(p_user)),
                'rep_id', case when v_stored is not null then v_stored -> 'row' -> 'rep_id'
                               when v_role = 'rep' then to_jsonb(p_user) else 'null'::jsonb end));
        elsif v_class = 'chargement' then
            v_sent := jsonb_set(v_sent, '{row}', (v_sent -> 'row') || jsonb_build_object(
                'created_by', coalesce(v_stored -> 'row' -> 'created_by', to_jsonb(p_user)),
                'rep_id', to_jsonb(v_rep_id)));
        elsif v_class = 'client' and v_stored is null then
            v_sent := jsonb_set(v_sent, '{row}', (v_sent -> 'row') || jsonb_build_object('created_by', p_user));
        end if;

        -- The sent copy, typed as the tables would hold it
        v_typed := jsonb_build_object('row', private.push_typed(v_table, v_sent -> 'row', v_stored -> 'row'));
        for v_line in select * from jsonb_array_elements(v_conf -> 'lines') loop
            v_typed := v_typed || jsonb_build_object(v_line ->> 'key', (
                select coalesce(jsonb_agg(private.push_typed(v_line ->> 'table', e,
                           (select o from jsonb_array_elements(v_stored -> (v_line ->> 'key')) o
                            where o ->> 'id' = lower(e ->> 'id')))), '[]')
                from jsonb_array_elements(v_sent -> (v_line ->> 'key')) e));
        end loop;

        -- Stamps already held must be the same; the others are new
        for v_stamp in select * from jsonb_array_elements(v_stamps) loop
            select to_jsonb(s) into v_old_stamp from public.trust_stamps s
            where s.business_id = v_business and s.id = (v_stamp ->> 'id')::uuid;
            if v_old_stamp is null then
                v_new_stamps := v_new_stamps || jsonb_build_array(v_stamp);
            elsif private.push_content(v_old_stamp) <> private.push_content(private.push_typed('trust_stamps', v_stamp, v_old_stamp)) then
                v_reason := 'stamp_changed';
            end if;
        end loop;

        -- ── A copy the server already holds ──
        if v_stored is not null and v_reason is null then
            if private.push_compared(v_conf, v_typed) = private.push_compared(v_conf, v_stored)
               and (v_class <> 'chargement' or (v_typed -> 'row' -> 'rep_id') = (v_stored -> 'row' -> 'rep_id'))
               and (v_class <> 'client' or v_manager)
               and jsonb_array_length(v_new_stamps) = 0 then
                return private.push_answer('duplicate', v_id);
            end if;
            if v_class = 'client' and not v_manager then
                -- A rep changes only the phone, address, GPS, photo and note of a client
                if (select bool_and((v_typed -> 'row' -> f) is not distinct from (v_stored -> 'row' -> f))
                    from unnest(v_free_fields) f) then
                    return private.push_answer('duplicate', v_id);
                end if;
                if coalesce((v_typed -> 'row' ->> 'version')::int, 0) < (v_stored -> 'row' ->> 'version')::int then
                    v_reason := 'stale_version';
                else
                    v_sent := jsonb_build_object('row', jsonb_build_object('business_id', v_business, 'id', v_id)
                        || (select jsonb_object_agg(f, v_sent -> 'row' -> f) from unnest(v_free_fields || array[
                                'version', 'client_updated_at']) f where v_sent -> 'row' ? f));
                end if;
            elsif v_class in ('master', 'client') then
                if coalesce((v_typed -> 'row' ->> 'version')::int, 0) < (v_stored -> 'row' ->> 'version')::int then
                    v_reason := 'stale_version';
                end if;
            elsif (v_stored -> 'row' ->> 'created_by') is distinct from p_user::text then
                v_reason := 'not_author';
            elsif v_class = 'chargement' or (v_class = 'document' and not v_manager) then
                v_reason := 'locked';
            elsif coalesce((v_typed -> 'row' ->> 'version')::int, 0) <= (v_stored -> 'row' ->> 'version')::int then
                v_reason := 'stale_version';
            end if;
        end if;

        if v_reason is not null then
            v_x := private.push_compared(v_conf, v_typed);
            if not exists (select 1 from public.sync_conflicts c
                           where c.business_id = v_business and c.subject_uuid = v_id and c.reason = v_reason
                             and c.sent = v_x) then
                insert into public.sync_conflicts (business_id, subject_kind, subject_uuid, reason, sent_by, device_id,
                                                   sent, server_version)
                values (v_business, p_kind, v_id, v_reason, p_user, p_device, v_x,
                        (v_stored -> 'row' ->> 'version')::int);
            end if;
            return private.push_answer('conflict', v_id, v_reason)
                   || jsonb_build_object('version', (v_stored -> 'row' ->> 'version')::int);
        end if;

        -- ── The write: header, lines, stamps, in one go ──
        if v_stored is not null and v_class = 'document' then
            insert into private.document_history (business_id, subject_kind, subject_uuid, version, reason, content,
                                                  replaced_by)
            values (v_business, p_kind, v_id, (v_stored -> 'row' ->> 'version')::int, 'edited', v_stored, p_user);
        end if;
        if v_class = 'chargement' then
            v_camion := private.camion_of(v_business, v_rep_id);
            v_sent := jsonb_set(v_sent, '{row}', (v_sent -> 'row') || jsonb_build_object('camion_id', v_camion));
            -- Its session: the day's, for every camion, written as master data
            v_x := p_doc -> 'session';
            if jsonb_typeof(v_x) = 'object' and lower(v_x ->> 'id') = lower(v_sent -> 'row' ->> 'session_id') then
                v_x := (v_x - private.push_server_keys() - 'deleted_at')
                       || jsonb_build_object('business_id', v_business, 'deleted_at', null,
                                             'origin_device_id', coalesce(nullif(v_x -> 'origin_device_id', 'null'::jsonb),
                                                                          to_jsonb(v_installation)));
                select to_jsonb(s) into v_session from public.chargement_sessions s
                where s.business_id = v_business and s.id = (v_x ->> 'id')::uuid;
                if v_session is null then
                    perform private.push_put('chargement_sessions', v_x || jsonb_build_object('created_by', p_user));
                elsif coalesce((v_x ->> 'version')::int, 0) >= (v_session ->> 'version')::int
                      and private.push_content(private.push_typed('chargement_sessions', v_x, v_session)) <> private.push_content(v_session) then
                    perform private.push_put('chargement_sessions', v_x);
                end if;
            end if;
        end if;
        perform private.push_put(v_table, v_sent -> 'row');

        for v_line in select * from jsonb_array_elements(v_conf -> 'lines') loop
            v_line_ids := array(select e ->> 'id' from jsonb_array_elements(v_sent -> (v_line ->> 'key')) e);
            -- Lines the new copy no longer has: deleted (kept, marked)
            if v_stored is not null then
                execute format('delete from public.%I where business_id = $1 and %I = $2 and not (id::text = any ($3))',
                               v_line ->> 'table', v_line ->> 'fk')
                    using v_business, v_id, array(select lower(i) from unnest(v_line_ids) i);
            end if;
            for v_x in select * from jsonb_array_elements(v_sent -> (v_line ->> 'key')) loop
                if not private.push_put(v_line ->> 'table', v_x, v_line ->> 'fk') then
                    raise exception 'line % is another document''s', v_x ->> 'id' using errcode = 'P0001',
                        hint = 'invalid_document:' || (v_line ->> 'key');
                end if;
            end loop;
        end loop;

        for v_stamp in select * from jsonb_array_elements(v_new_stamps) loop
            perform private.push_put('trust_stamps', v_stamp || private.stamp_time(v_stamp, p_clock));
        end loop;

        -- ── Flags: accepted, and shown to the manager ──
        if v_stored is null and v_role = 'rep' and p_kind = 'vente' then
            select coalesce(jsonb_agg(jsonb_build_object('product_id', i.product_id, 'unit_price', i.unit_price,
                                                         'selling_price', p.selling_price) order by i.id), '[]')
            into v_x
            from public.vente_items i
            join public.products p on p.business_id = i.business_id and p.id = i.product_id
            where i.business_id = v_business and i.vente_id = v_id and i.deleted_at is null
              and i.unit_price <> p.selling_price;
            if jsonb_array_length(v_x) > 0 then
                v_flags := v_flags || jsonb_build_array(jsonb_build_object('flag', 'price_differs', 'detail',
                                                                           jsonb_build_object('lines', v_x)));
            end if;
            if coalesce((v_typed -> 'row' ->> 'remise')::numeric, 0) > 0 then
                v_flags := v_flags || jsonb_build_array(jsonb_build_object('flag', 'remise', 'detail',
                    jsonb_build_object('remise', v_typed -> 'row' -> 'remise', 'remise_pct', v_typed -> 'row' -> 'remise_pct')));
            end if;
        end if;
        if v_stored is null and p_kind in ('vente', 'retour_client') and v_typed -> 'row' ->> 'numero' is not null then
            execute format('select coalesce(jsonb_agg(id order by id), ''[]'') from public.%I
                            where business_id = $1 and numero = $2 and id <> $3 and deleted_at is null', v_table)
                into v_x using v_business, v_typed -> 'row' ->> 'numero', v_id;
            if jsonb_array_length(v_x) > 0 then
                v_flags := v_flags || jsonb_build_array(jsonb_build_object('flag', 'duplicate_numero', 'detail',
                                                                           jsonb_build_object('others', v_x)));
            end if;
        end if;
        if v_stored is null and v_role = 'rep' and p_kind = 'client' then
            select * into v_settings from public.business_settings_shared s where s.business_id = v_business;
            if not coalesce(v_settings.rep_can_create_clients, true) then
                v_flags := v_flags || jsonb_build_array(jsonb_build_object('flag', 'client_not_allowed', 'detail', '{}'::jsonb));
            end if;
        end if;
        insert into public.document_flags (business_id, subject_kind, subject_uuid, flag, detail, rep_id)
        select v_business, p_kind, v_id, f ->> 'flag', f -> 'detail', case when v_role = 'rep' then p_user end
        from jsonb_array_elements(v_flags) f;

        execute format('select server_seq, (to_jsonb(t) ->> ''version'')::int as version from public.%I t
                        where business_id = $1 and id = $2', v_table)
            into v_server using v_business, v_id;
        return private.push_answer('accepted', v_id)
               || jsonb_build_object('server_seq', v_server.server_seq, 'version', v_server.version,
                                     'flags', (select coalesce(jsonb_agg(f ->> 'flag'), '[]') from jsonb_array_elements(v_flags) f));
    exception
        -- A row the document names that the server does not hold yet: the phone sends its master data, then retries
        when foreign_key_violation then
            get stacked diagnostics v_constraint = constraint_name;
            return private.push_answer('retry_later', v_id, 'unknown_reference',
                                       coalesce(substring(v_constraint from '_business_id_(.*)_fkey$'), 'subject_uuid'));
        -- A value the tables refuse: too long, out of range, not a date, not a known key
        when integrity_constraint_violation or data_exception then
            get stacked diagnostics v_constraint = constraint_name;
            return private.push_answer('refused', v_id, 'invalid_value', coalesce(nullif(v_constraint, ''), sqlstate));
        when raise_exception then
            get stacked diagnostics v_constraint = pg_exception_hint;
            if v_constraint like 'invalid_document:%' then
                return private.push_answer('refused', v_id, 'invalid_document', substring(v_constraint from 18));
            end if;
            raise;
    end;
end
$$;

revoke all on table public.document_flags, public.sync_conflicts, private.document_history from public, anon, authenticated;
revoke all on function private.camion_of(uuid, uuid), private.push_kinds(), private.push_server_keys(),
                       private.push_content(jsonb), private.push_typed(text, jsonb, jsonb), private.push_stored(jsonb, uuid, uuid),
                       private.push_compared(jsonb, jsonb), private.push_put(text, jsonb, text),
                       private.push_answer(text, uuid, text, text), private.push_document(uuid, uuid, text, jsonb, jsonb)
    from public, anon, authenticated;

-- The flags and the conflicts: the owner and the managers read them (P6); reps do not
grant select on public.document_flags, public.sync_conflicts to authenticated;
create policy "document_flags: owners and managers read" on public.document_flags for select to authenticated
    using ((select private.has_role(business_id, array['owner', 'manager'])));
create policy "sync_conflicts: owners and managers read" on public.sync_conflicts for select to authenticated
    using ((select private.has_role(business_id, array['owner', 'manager'])));
