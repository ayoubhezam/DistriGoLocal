-- The Business pilot, P2.3: the sales documents, the tournées, the chargements, the trust stamps and the clients, and
-- who reads them (docs/p2_plan.md §1, P2.3). A draft on business/s1: it reaches main and live only on the owner's word
-- (§5, Q2, Q8).
--
-- Made as P2.2's tables are (20261213140000_pilot_catalogue.sql): keyed by (business_id, id), tracked by
-- private.track_table(), Room's column names kept, Int references turned into the parent's uuid with a key on
-- (business_id, …_id), derived figures left out (`reste`, `balance`: the server computes its own, P2.6). And:
--   - created_by, the account that recorded the row; rep_id, the rep whose camion or tournée it is (A1, P1.2). Both
--     come from the server, never from the phone (P2.4). Two tables have no rep_id: a client is the whole business's
--     (PD3), and a chargement session is the day's, for every camion (Room's own rule);
--   - costs never leave the manager's phone (§12.2): no purchase_price_snapshot, no cost_estimated.
--
-- Who reads (docs/sync_plan.md §12, PD3):
--   - the owner and the managers read everything;
--   - a rep reads their own documents, tournées and stamps, and the chargements of their camion: the rows whose rep_id
--     is them. A row with no rep_id (the manager's own vente, a payment taken at the dépôt) is no rep's;
--   - every member reads every client;
--   - nobody writes through the API: `authenticated` gets select only, every write goes through P2.4's functions.
--
-- A line has its document's rep_id, a stamp its subject's, a chargement its camion's: triggers copy them on every write,
-- whatever was sent, so the one-check policies below can never show a rep a line of a document they cannot read. Once
-- recorded, a document's rep and author, a chargement's camion and a camion's rep do not change.

-- ───────────────────────────── The rules the tables share ─────────────────────────────

-- Whether the signed-in user reads a row belonging to rep p_rep (null: no rep's): an active owner or manager of the
-- business reads every one, an active rep only their own. One indexed lookup in memberships.
create function private.sees_rep_row(p_business uuid, p_rep uuid) returns boolean
language sql stable security definer set search_path = '' as $$
    select exists (
        select 1 from public.memberships m
        where m.business_id = p_business and m.user_id = (select auth.uid()) and m.status = 'active'
          and (m.role in ('owner', 'manager') or (m.role = 'rep' and m.user_id = p_rep))
    )
$$;

-- A line takes its document's rep and author: tg_argv[0] is the document's table, tg_argv[1] the line's column naming
-- it. A line whose document is not there gets neither, and its key then refuses it.
create function private.take_document_owner() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    execute format('select rep_id, created_by from public.%I where business_id = $1 and id = $2', tg_argv[0])
        into new.rep_id, new.created_by
        using new.business_id, (to_jsonb(new) ->> tg_argv[1])::uuid;
    return new;
end
$$;

-- A stamp takes its subject's rep and author, the subject's table following from the stamp's kind (P1.4). A stamp
-- whose subject is not there is refused: it travels with its subject (P2.4), so it never comes first.
create function private.take_subject_owner() returns trigger
language plpgsql security definer set search_path = '' as $$
declare
    v_table text := case new.kind
        when 'bon' then 'ventes'
        when 'encaissement' then 'client_payments'
        when 'retour' then 'retour_client'
        when 'tournee_start' then 'tournees'
        when 'tournee_close' then 'tournees'
        when 'visit' then 'tournee_clients'
    end;
    v_found boolean;
begin
    if v_table is null then
        return new;   -- an unknown kind: the table's check refuses it
    end if;
    execute format('select rep_id, created_by, true from public.%I where business_id = $1 and id = $2', v_table)
        into new.rep_id, new.created_by, v_found
        using new.business_id, new.subject_uuid;
    if v_found is null then
        raise exception 'trust stamp %: no % row % in its business', new.id, v_table, new.subject_uuid
            using errcode = 'foreign_key_violation';
    end if;
    return new;
end
$$;

-- A chargement takes its camion's rep. One with no camion (made before the pilot, when there was one camion) is no
-- rep's. A chargement names a camion, never the dépôt.
create function private.take_camion_rep() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
    new.rep_id := null;
    if new.camion_id is not null then
        select l.rep_id into new.rep_id
        from public.stock_locations l
        where l.business_id = new.business_id and l.id = new.camion_id and l.kind = 'camion';
        if new.rep_id is null and exists (select 1 from public.stock_locations l
                                          where l.business_id = new.business_id and l.id = new.camion_id) then
            raise exception 'chargement %: % is the dépôt, not a camion', new.id, new.camion_id
                using errcode = 'check_violation';
        end if;
    end if;
    return new;
end
$$;

-- The columns named in tg_argv never change once the row is recorded: whose it is, who wrote it, what it names.
create function private.keep_owner() returns trigger
language plpgsql security definer set search_path = '' as $$
declare
    v_column text;
begin
    foreach v_column in array tg_argv loop
        if (to_jsonb(new) -> v_column) is distinct from (to_jsonb(old) -> v_column) then
            raise exception '%.% cannot change once recorded', tg_table_name, v_column
                using errcode = 'check_violation';
        end if;
    end loop;
    return new;
end
$$;

-- A camion is its rep's for good (D3): a rep who leaves keeps theirs, deleted; a new rep gets a new one.
create trigger keep_owner before update on public.stock_locations
    for each row execute function private.keep_owner('kind', 'rep_id');

-- ───────────────────────────── Clients ─────────────────────────────

-- Every member reads every client (PD3). No balance: the debt is P2.6's figure. created_by is the rep who created the
-- client (PD4), or the manager.
create table public.clients (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    name               text not null check (char_length(name) between 1 and 200),
    phone              text check (char_length(phone) <= 200),
    wilaya_name        text check (char_length(wilaya_name) <= 200),
    commune_name       text check (char_length(commune_name) <= 200),
    secteur_id         uuid,
    secteur_name       text check (char_length(secteur_name) <= 200),
    quartier_id        uuid,
    quartier_name      text check (char_length(quartier_name) <= 200),
    address            text check (char_length(address) <= 1000),
    note               text check (char_length(note) <= 1000),
    customer_type      text not null default 'retail' check (char_length(customer_type) between 1 and 40),
    image_uri          text check (image_uri ~ '^img:[0-9a-f]{64}$'),
    latitude           double precision check (latitude between -90 and 90),
    longitude          double precision check (longitude between -180 and 180),
    created_at         timestamptz,
    version            integer not null default 1 check (version > 0),
    origin_device_id   uuid,
    created_by         uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id),
    foreign key (business_id, secteur_id) references public.secteurs (business_id, id),
    foreign key (business_id, quartier_id) references public.quartiers (business_id, id)
);
create index clients_secteur on public.clients (business_id, secteur_id);
create index clients_quartier on public.clients (business_id, quartier_id);
select private.track_table('public.clients');
create trigger keep_owner before update on public.clients
    for each row execute function private.keep_owner('created_by');

-- ───────────────────────────── Tournées ─────────────────────────────

create table public.tournees (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    nom                text not null check (char_length(nom) between 1 and 200),
    status             text not null check (char_length(status) between 1 and 40),
    date_debut         timestamptz,
    date_fin           timestamptz,
    note               text check (char_length(note) <= 1000),
    wilaya_name        text check (char_length(wilaya_name) <= 200),
    commune_name       text check (char_length(commune_name) <= 200),
    created_at         timestamptz not null,
    version            integer not null default 1 check (version > 0),
    origin_device_id   uuid,
    created_by         uuid,
    rep_id             uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id)
);
select private.track_table('public.tournees');
create trigger keep_owner before update on public.tournees
    for each row execute function private.keep_owner('rep_id', 'created_by');

create table public.tournee_clients (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    tournee_id         uuid not null,
    client_id          uuid not null,
    status             text not null check (status in ('a_visiter', 'en_cours', 'visite')),
    order_index        integer not null default 0,
    visited_at         timestamptz,
    created_at         timestamptz,
    origin_device_id   uuid,
    created_by         uuid,
    rep_id             uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id),
    foreign key (business_id, tournee_id) references public.tournees (business_id, id) on delete cascade,
    foreign key (business_id, client_id) references public.clients (business_id, id)
);
create index tournee_clients_tournee on public.tournee_clients (business_id, tournee_id);
create index tournee_clients_client on public.tournee_clients (business_id, client_id);
select private.track_table('public.tournee_clients');
create trigger take_document_owner before insert or update on public.tournee_clients
    for each row execute function private.take_document_owner('tournees', 'tournee_id');

create table public.tournee_secteurs (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    tournee_id         uuid not null,
    secteur_id         uuid not null,
    secteur_name       text not null check (char_length(secteur_name) between 1 and 200),
    order_index        integer not null default 0,
    created_at         timestamptz,
    origin_device_id   uuid,
    created_by         uuid,
    rep_id             uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id),
    foreign key (business_id, tournee_id) references public.tournees (business_id, id) on delete cascade,
    foreign key (business_id, secteur_id) references public.secteurs (business_id, id)
);
create index tournee_secteurs_tournee on public.tournee_secteurs (business_id, tournee_id);
create index tournee_secteurs_secteur on public.tournee_secteurs (business_id, secteur_id);
select private.track_table('public.tournee_secteurs');
create trigger take_document_owner before insert or update on public.tournee_secteurs
    for each row execute function private.take_document_owner('tournees', 'tournee_id');

-- ───────────────────────────── Sales ─────────────────────────────

-- numero is indexed, never unique: the uuid identifies a document, and a duplicate number is flagged (P2.4).
create table public.ventes (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    client_id          uuid not null,
    tournee_id         uuid,
    source             text not null check (source in ('depot', 'camion')),
    numero             text check (char_length(numero) between 1 and 40),
    -- What is left to pay once the remise is taken off; the lines add up to total + remise
    total              numeric(14, 2) not null check (total between 0 and 1000000000),
    montant_paye       numeric(14, 2) not null default 0 check (montant_paye between 0 and 1000000000),
    remise             numeric(14, 2) not null default 0 check (remise between 0 and 1000000000),
    remise_pct         numeric(5, 2) check (remise_pct between 0 and 100),
    status             text not null check (char_length(status) between 1 and 40),
    note               text check (char_length(note) <= 1000),
    client_name        text check (char_length(client_name) <= 200),
    client_image_uri   text check (client_image_uri ~ '^img:[0-9a-f]{64}$'),
    -- « Effectué par », as printed
    user_name          text check (char_length(user_name) <= 200),
    created_at         timestamptz not null,
    version            integer not null default 1 check (version > 0),
    origin_device_id   uuid,
    created_by         uuid,
    rep_id             uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id),
    foreign key (business_id, client_id) references public.clients (business_id, id),
    foreign key (business_id, tournee_id) references public.tournees (business_id, id)
);
create index ventes_client on public.ventes (business_id, client_id);
create index ventes_tournee on public.ventes (business_id, tournee_id);
create index ventes_numero on public.ventes (business_id, numero);
select private.track_table('public.ventes');
create trigger keep_owner before update on public.ventes
    for each row execute function private.keep_owner('rep_id', 'created_by');

-- No purchase_price_snapshot, no cost_estimated (§12.2).
create table public.vente_items (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    vente_id           uuid not null,
    product_id         uuid not null,
    product_name       text not null check (char_length(product_name) between 1 and 200),
    unit_type          text not null check (unit_type in ('carton', 'pièce', 'kg')),
    quantity           numeric(14, 3) not null check (quantity > 0 and quantity <= 1000000),
    unit_price         numeric(14, 2) not null check (unit_price between 0 and 1000000000),
    total_price        numeric(14, 2) not null check (total_price between 0 and 1000000000),
    created_at         timestamptz,
    origin_device_id   uuid,
    created_by         uuid,
    rep_id             uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id),
    foreign key (business_id, vente_id) references public.ventes (business_id, id) on delete cascade,
    foreign key (business_id, product_id) references public.products (business_id, id)
);
create index vente_items_vente on public.vente_items (business_id, vente_id);
create index vente_items_product on public.vente_items (business_id, product_id);
select private.track_table('public.vente_items');
create trigger take_document_owner before insert or update on public.vente_items
    for each row execute function private.take_document_owner('ventes', 'vente_id');

create table public.client_payments (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    client_id          uuid not null,
    amount             numeric(14, 2) not null check (amount between 0 and 1000000000),
    note               text check (char_length(note) <= 1000),
    created_at         timestamptz not null,
    version            integer not null default 1 check (version > 0),
    origin_device_id   uuid,
    created_by         uuid,
    rep_id             uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id),
    foreign key (business_id, client_id) references public.clients (business_id, id)
);
create index client_payments_client on public.client_payments (business_id, client_id);
select private.track_table('public.client_payments');
create trigger keep_owner before update on public.client_payments
    for each row execute function private.keep_owner('rep_id', 'created_by');

create table public.retour_client (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    client_id          uuid not null,
    tournee_id         uuid,
    -- The sale it was made from; null for a return made before FIN-02
    vente_id           uuid,
    numero             text check (char_length(numero) between 1 and 40),
    date               date not null,
    motif              text check (char_length(motif) <= 200),
    note               text check (char_length(note) <= 1000),
    total              numeric(14, 2) not null check (total between 0 and 1000000000),
    -- Where the goods came back; null for a return made before STK-02
    emplacement        text check (emplacement in ('depot', 'camion')),
    created_at         timestamptz not null,
    version            integer not null default 1 check (version > 0),
    origin_device_id   uuid,
    created_by         uuid,
    rep_id             uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id),
    foreign key (business_id, client_id) references public.clients (business_id, id),
    foreign key (business_id, tournee_id) references public.tournees (business_id, id),
    foreign key (business_id, vente_id) references public.ventes (business_id, id)
);
create index retour_client_client on public.retour_client (business_id, client_id);
create index retour_client_tournee on public.retour_client (business_id, tournee_id);
create index retour_client_vente on public.retour_client (business_id, vente_id);
create index retour_client_numero on public.retour_client (business_id, numero);
select private.track_table('public.retour_client');
create trigger keep_owner before update on public.retour_client
    for each row execute function private.keep_owner('rep_id', 'created_by');

-- No purchase_price_snapshot (§12.2).
create table public.retour_client_items (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    retour_id          uuid not null,
    product_id         uuid not null,
    -- The sale line it came back from; null before FIN-02
    vente_item_id      uuid,
    product_name       text not null check (char_length(product_name) between 1 and 200),
    unit_type          text not null check (unit_type in ('carton', 'pièce', 'kg')),
    quantity           numeric(14, 3) not null check (quantity > 0 and quantity <= 1000000),
    unit_price         numeric(14, 2) not null check (unit_price between 0 and 1000000000),
    total_price        numeric(14, 2) not null check (total_price between 0 and 1000000000),
    motif              text check (char_length(motif) <= 200),
    created_at         timestamptz,
    origin_device_id   uuid,
    created_by         uuid,
    rep_id             uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id),
    foreign key (business_id, retour_id) references public.retour_client (business_id, id) on delete cascade,
    foreign key (business_id, product_id) references public.products (business_id, id),
    foreign key (business_id, vente_item_id) references public.vente_items (business_id, id)
);
create index retour_client_items_retour on public.retour_client_items (business_id, retour_id);
create index retour_client_items_product on public.retour_client_items (business_id, product_id);
create index retour_client_items_vente_item on public.retour_client_items (business_id, vente_item_id);
select private.track_table('public.retour_client_items');
create trigger take_document_owner before insert or update on public.retour_client_items
    for each row execute function private.take_document_owner('retour_client', 'retour_id');

-- ───────────────────────────── Chargements ─────────────────────────────

-- A session is the day's, for every camion: no rep_id. A rep reads it when it holds a chargement of their camion.
create table public.chargement_sessions (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    session_date       date not null,
    note               text check (char_length(note) <= 1000),
    created_at         timestamptz not null,
    version            integer not null default 1 check (version > 0),
    origin_device_id   uuid,
    created_by         uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id)
);
select private.track_table('public.chargement_sessions');

-- Each chargement names its camion (D3); its rep_id is the camion's. Locked once sent (Q9): corrected by a new
-- chargement or a déchargement, so a rep's camion stock never changes under them.
create table public.chargements (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    session_id         uuid not null,
    camion_id          uuid,
    note               text check (char_length(note) <= 1000),
    created_at         timestamptz not null,
    version            integer not null default 1 check (version > 0),
    origin_device_id   uuid,
    created_by         uuid,
    rep_id             uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id),
    foreign key (business_id, session_id) references public.chargement_sessions (business_id, id) on delete cascade,
    foreign key (business_id, camion_id) references public.stock_locations (business_id, id)
);
create index chargements_session on public.chargements (business_id, session_id);
create index chargements_camion on public.chargements (business_id, camion_id);
select private.track_table('public.chargements');
create trigger keep_owner before update on public.chargements
    for each row execute function private.keep_owner('camion_id', 'rep_id', 'created_by');
create trigger take_camion_rep before insert or update on public.chargements
    for each row execute function private.take_camion_rep();

create table public.chargement_items (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    chargement_id      uuid not null,
    product_id         uuid not null,
    quantity           numeric(14, 3) not null check (quantity > 0 and quantity <= 1000000),
    direction          text not null check (direction in ('vers_camion', 'vers_depot')),
    product_name       text not null check (char_length(product_name) between 1 and 200),
    unit_type          text not null check (unit_type in ('carton', 'pièce', 'kg')),
    created_at         timestamptz,
    origin_device_id   uuid,
    created_by         uuid,
    rep_id             uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id),
    foreign key (business_id, chargement_id) references public.chargements (business_id, id) on delete cascade,
    foreign key (business_id, product_id) references public.products (business_id, id)
);
create index chargement_items_chargement on public.chargement_items (business_id, chargement_id);
create index chargement_items_product on public.chargement_items (business_id, product_id);
select private.track_table('public.chargement_items');
create trigger take_document_owner before insert or update on public.chargement_items
    for each row execute function private.take_document_owner('chargements', 'chargement_id');

-- ───────────────────────────── Trust stamps ─────────────────────────────

-- When and where a rep did something, as far as the phone can prove it (P1.4, P1.5). The server's own time for each
-- stamp is P2.6's. Written on a rep's phone only, never edited, and sent with its subject.
create table public.trust_stamps (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    kind               text not null check (kind in ('bon', 'encaissement', 'retour', 'tournee_start', 'tournee_close', 'visit')),
    -- The vente, payment, client return, tournée, or tournée client (a visit) stamped
    subject_uuid       uuid not null,
    -- What the phone said the time was: anyone can change it
    wall_at            timestamptz not null,
    -- The phone took its date from the network at that moment
    auto_time          boolean not null,
    -- The TrustedClock floor: a time the real one had certainly reached; null with no anchor yet
    floor_at           timestamptz,
    -- Milliseconds since boot, which nobody can set, and the boots since the phone was set up
    elapsed_ms         bigint not null check (elapsed_ms >= 0),
    boot_count         integer check (boot_count >= 0),
    -- Where, for a bon only; all null without a fix, and gps_issue says why
    lat                double precision check (lat between -90 and 90),
    lng                double precision check (lng between -180 and 180),
    accuracy_m         double precision check (accuracy_m >= 0),
    fix_age_ms         bigint check (fix_age_ms >= 0),
    mock_location      boolean,
    gps_issue          text check (gps_issue in ('no_permission', 'location_off', 'no_fix')),
    origin_device_id   uuid,
    created_by         uuid,
    rep_id             uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id)
);
create index trust_stamps_subject on public.trust_stamps (business_id, subject_uuid);
select private.track_table('public.trust_stamps');
create trigger keep_owner before update on public.trust_stamps
    for each row execute function private.keep_owner('kind', 'subject_uuid');
create trigger take_subject_owner before insert or update on public.trust_stamps
    for each row execute function private.take_subject_owner();

-- ───────────────────────────── Who reads ─────────────────────────────

revoke all on function private.sees_rep_row(uuid, uuid), private.take_document_owner(), private.take_subject_owner(),
                       private.take_camion_rep(), private.keep_owner()
    from public, anon, authenticated;
grant execute on function private.sees_rep_row(uuid, uuid) to authenticated;

grant select on public.clients, public.tournees, public.tournee_clients, public.tournee_secteurs, public.ventes,
                public.vente_items, public.client_payments, public.retour_client, public.retour_client_items,
                public.chargement_sessions, public.chargements, public.chargement_items, public.trust_stamps
    to authenticated;

create policy "clients: members read" on public.clients for select to authenticated
    using ((select private.is_member(business_id)));

create policy "tournees: managers, and the rep's own" on public.tournees for select to authenticated
    using ((select private.sees_rep_row(business_id, rep_id)));
create policy "tournee_clients: managers, and the rep's own" on public.tournee_clients for select to authenticated
    using ((select private.sees_rep_row(business_id, rep_id)));
create policy "tournee_secteurs: managers, and the rep's own" on public.tournee_secteurs for select to authenticated
    using ((select private.sees_rep_row(business_id, rep_id)));
create policy "ventes: managers, and the rep's own" on public.ventes for select to authenticated
    using ((select private.sees_rep_row(business_id, rep_id)));
create policy "vente_items: managers, and the rep's own" on public.vente_items for select to authenticated
    using ((select private.sees_rep_row(business_id, rep_id)));
create policy "client_payments: managers, and the rep's own" on public.client_payments for select to authenticated
    using ((select private.sees_rep_row(business_id, rep_id)));
create policy "retour_client: managers, and the rep's own" on public.retour_client for select to authenticated
    using ((select private.sees_rep_row(business_id, rep_id)));
create policy "retour_client_items: managers, and the rep's own" on public.retour_client_items for select to authenticated
    using ((select private.sees_rep_row(business_id, rep_id)));
create policy "chargements: managers, and the rep's camion" on public.chargements for select to authenticated
    using ((select private.sees_rep_row(business_id, rep_id)));
create policy "chargement_items: managers, and the rep's camion" on public.chargement_items for select to authenticated
    using ((select private.sees_rep_row(business_id, rep_id)));
create policy "trust_stamps: managers, and the rep's own" on public.trust_stamps for select to authenticated
    using ((select private.sees_rep_row(business_id, rep_id)));

-- A session: the managers, and a rep who reads one of its chargements (the chargements' own policy decides which)
create policy "chargement_sessions: managers, and a rep with a chargement in it" on public.chargement_sessions
    for select to authenticated
    using ((select private.has_role(business_id, array['owner', 'manager']))
           or exists (select 1 from public.chargements c
                      where c.business_id = chargement_sessions.business_id and c.session_id = chargement_sessions.id));
