-- The Business pilot, P2.2: what every phone of a business reads — the catalogue, the places, the settings a rep's
-- phone needs to sell and print, and the camions (docs/p2_plan.md §1, P2.2). A draft on business/s1: it reaches main
-- and live only on the owner's word (§5, Q2, Q8).
--
-- Every table is made the same way (supabase/pilot/migrations/20261213120000_pilot_base.sql):
--   - keyed by (business_id, id), id being the phone's `uuid`;
--   - private.track_table() gives it server_seq, updated_at, the kept delete, the pull index, row-level security on,
--     and no privilege for anon or authenticated;
--   - client_updated_at is the phone's updated_at, for information only; created_at is the phone's;
--   - version where Room has one; origin_device_id, the device that created the row (DeviceIdentity, a uuid).
--
-- Room's columns keep their names, so the phone maps a row with no renaming; references by Int become the parent's
-- uuid (docs/sync_plan.md §4.2). Derived figures (stock, camion_stock, packages) are not here: the server computes its
-- own.
--
-- Costs never leave the manager's phone, not even to the server (§12.2): no purchase price, no supplier, no cost
-- method. catalogue_rls_test.sql fails if a column named like a cost appears on any pilot table.
--
-- Who reads: every active member of the business, the deleted rows included (a phone learns of a delete by pulling
-- it). Who writes: nobody through the API, not even the owner: `authenticated` gets select only, and every write goes
-- through the upload functions (P2.4), which run as the table's owner.
--
-- Text sizes follow §3.3: names 200 characters, notes 1 000.

-- ───────────────────────────── Catalogue ─────────────────────────────

create table public.categories (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    name               text not null check (char_length(name) between 1 and 200),
    sort_order         integer not null default 0,
    created_at         timestamptz,
    version            integer not null default 1 check (version > 0),
    origin_device_id   uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id)
);
select private.track_table('public.categories');

create table public.sous_categories (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    category_id        uuid not null,
    name               text not null check (char_length(name) between 1 and 200),
    sort_order         integer not null default 0,
    created_at         timestamptz,
    version            integer not null default 1 check (version > 0),
    origin_device_id   uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id),
    foreign key (business_id, category_id) references public.categories (business_id, id)
);
create index sous_categories_category on public.sous_categories (business_id, category_id);
select private.track_table('public.sous_categories');

create table public.marques (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    name               text not null check (char_length(name) between 1 and 200),
    sort_order         integer not null default 0,
    created_at         timestamptz,
    version            integer not null default 1 check (version > 0),
    origin_device_id   uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id)
);
select private.track_table('public.marques');

-- No purchase_price, supplier_id or supplier_name (§12.2). The *_name columns are the copies Room keeps beside each
-- reference ("rename updates copied names"); they are sent as the phone holds them.
create table public.products (
    business_id          uuid not null references public.businesses (id) on delete cascade,
    id                   uuid not null,
    name                 text not null check (char_length(name) between 1 and 200),
    -- The primary code: product_barcodes' position 0, as Room mirrors it
    barcode              text check (char_length(barcode) between 1 and 200),
    selling_price        numeric(14, 2) not null check (selling_price between 0 and 1000000000),
    min_stock            numeric(14, 3) not null default 0 check (min_stock between 0 and 1000000),
    unit_type            text not null check (unit_type in ('carton', 'pièce', 'kg')),
    -- Units per colis, for a pièce product bought by the colis; 0 when it has none
    pack_size            integer not null default 0 check (pack_size between 0 and 1000000),
    has_expiry           boolean not null default false,
    expiry_date          date,
    -- The cover photo, as Room's image_uri: an ImageStore reference. The file goes to Storage in P4.
    image_uri            text check (image_uri ~ '^img:[0-9a-f]{64}$'),
    category_id          uuid,
    category_name        text check (char_length(category_name) <= 200),
    sous_categorie_id    uuid,
    sous_categorie_name  text check (char_length(sous_categorie_name) <= 200),
    marque_id            uuid,
    marque_name          text check (char_length(marque_name) <= 200),
    created_at           timestamptz,
    version              integer not null default 1 check (version > 0),
    origin_device_id     uuid,
    client_updated_at    timestamptz,
    server_seq           bigint not null,
    updated_at           timestamptz not null,
    deleted_at           timestamptz,
    primary key (business_id, id),
    foreign key (business_id, category_id) references public.categories (business_id, id),
    foreign key (business_id, sous_categorie_id) references public.sous_categories (business_id, id),
    foreign key (business_id, marque_id) references public.marques (business_id, id)
);
create index products_category on public.products (business_id, category_id);
create index products_sous_categorie on public.products (business_id, sous_categorie_id);
create index products_marque on public.products (business_id, marque_id);
select private.track_table('public.products');

-- A product's codes and photos are its lines: they go with it only when its business is deleted.
create table public.product_barcodes (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    product_id         uuid not null,
    code               text not null check (char_length(code) between 1 and 200),
    -- Dense from 0 within a product; 0 is the primary code
    position           integer not null check (position >= 0),
    -- How many of the product's units one scan stands for; always 1 today
    units              integer not null default 1 check (units >= 1),
    created_at         timestamptz,
    origin_device_id   uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id),
    foreign key (business_id, product_id) references public.products (business_id, id) on delete cascade
);
create index product_barcodes_product on public.product_barcodes (business_id, product_id);
select private.track_table('public.product_barcodes');

create table public.product_images (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    product_id         uuid not null,
    image_ref          text not null check (image_ref ~ '^img:[0-9a-f]{64}$'),
    -- Dense from 0 within a product; 0 is the cover
    position           integer not null check (position >= 0),
    created_at         timestamptz,
    origin_device_id   uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id),
    foreign key (business_id, product_id) references public.products (business_id, id) on delete cascade
);
create index product_images_product on public.product_images (business_id, product_id);
select private.track_table('public.product_images');

-- ───────────────────────────── Places ─────────────────────────────

create table public.secteurs (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    nom                text not null check (char_length(nom) between 1 and 200),
    commune_name       text not null check (char_length(commune_name) between 1 and 200),
    wilaya_name        text check (char_length(wilaya_name) <= 200),
    description        text check (char_length(description) <= 1000),
    created_at         timestamptz,
    version            integer not null default 1 check (version > 0),
    origin_device_id   uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id)
);
select private.track_table('public.secteurs');

create table public.quartiers (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    nom                text not null check (char_length(nom) between 1 and 200),
    secteur_id         uuid not null,
    created_at         timestamptz,
    version            integer not null default 1 check (version > 0),
    origin_device_id   uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id),
    foreign key (business_id, secteur_id) references public.secteurs (business_id, id)
);
create index quartiers_secteur on public.quartiers (business_id, secteur_id);
select private.track_table('public.quartiers');

-- ───────────────────────────── Settings ─────────────────────────────

-- One row per business, under the uuid every phone gives it (BUSINESS_SETTINGS_UUID): what a rep's phone needs to
-- sell and to print a correct bon, read from the printing code (docs/p2_plan.md §5, Q3). Left out on purpose:
-- cost_method (costs stay on the manager's phone) and remise_max_pct (reps give no remise).
create table public.business_settings_shared (
    business_id             uuid not null references public.businesses (id) on delete cascade,
    id                      uuid not null,
    -- The bon's header. A blank name prints « DISTRONIQ », as today. logo_ref's file goes to Storage in P4.
    business_name           text check (char_length(business_name) <= 200),
    business_phone          text check (char_length(business_phone) <= 200),
    logo_ref                text check (logo_ref ~ '^img:[0-9a-f]{64}$'),
    -- How amounts print: a MoneyFormat key
    money_format            text not null default 'spaces' check (money_format in ('spaces', 'commas', 'dots')),
    -- « Autoriser le stock négatif »; on a rep's phone the strict rule checks the camion only
    allow_negative_stock    boolean not null default true,
    -- What a rep may do (PD4). No Room column yet: the manager's upload leaves them as they are, and changing them
    -- from a phone needs a schema version on main first.
    rep_can_create_clients  boolean not null default true,
    rep_can_sell_on_credit  boolean not null default true,
    rep_can_change_price    boolean not null default false,
    rep_can_give_remise     boolean not null default false,
    created_at              timestamptz,
    version                 integer not null default 1 check (version > 0),
    origin_device_id        uuid,
    client_updated_at       timestamptz,
    server_seq              bigint not null,
    updated_at              timestamptz not null,
    deleted_at              timestamptz,
    primary key (business_id, id),
    unique (business_id)
);
select private.track_table('public.business_settings_shared');

-- ───────────────────────────── Camions ─────────────────────────────

-- Where stock is (docs/sync_plan.md §4.4): the dépôt, and one camion per rep (D3). A chargement names its camion (P2.3).
-- rep_id is the rep's user id, with no reference to auth.users: the camion and what was sold from it outlive the
-- rep's account.
create table public.stock_locations (
    business_id        uuid not null references public.businesses (id) on delete cascade,
    id                 uuid not null,
    kind               text not null check (kind in ('depot', 'camion')),
    rep_id             uuid,
    name               text not null check (char_length(name) between 1 and 200),
    created_at         timestamptz,
    version            integer not null default 1 check (version > 0),
    origin_device_id   uuid,
    client_updated_at  timestamptz,
    server_seq         bigint not null,
    updated_at         timestamptz not null,
    deleted_at         timestamptz,
    primary key (business_id, id),
    -- A camion is a rep's; the dépôt is no one's
    check ((kind = 'camion') = (rep_id is not null))
);
-- One dépôt per business, and one camion per rep, among the rows not deleted
create unique index stock_locations_one_depot on public.stock_locations (business_id)
    where kind = 'depot' and deleted_at is null;
create unique index stock_locations_one_camion_per_rep on public.stock_locations (business_id, rep_id)
    where kind = 'camion' and deleted_at is null;
select private.track_table('public.stock_locations');

-- ───────────────────────────── Who reads ─────────────────────────────

-- Every active member of the business, whatever the role; nobody writes through the API.
grant select on public.categories, public.sous_categories, public.marques, public.products, public.product_barcodes,
                public.product_images, public.secteurs, public.quartiers, public.business_settings_shared,
                public.stock_locations
    to authenticated;

create policy "categories: members read" on public.categories for select to authenticated
    using ((select private.is_member(business_id)));
create policy "sous_categories: members read" on public.sous_categories for select to authenticated
    using ((select private.is_member(business_id)));
create policy "marques: members read" on public.marques for select to authenticated
    using ((select private.is_member(business_id)));
create policy "products: members read" on public.products for select to authenticated
    using ((select private.is_member(business_id)));
create policy "product_barcodes: members read" on public.product_barcodes for select to authenticated
    using ((select private.is_member(business_id)));
create policy "product_images: members read" on public.product_images for select to authenticated
    using ((select private.is_member(business_id)));
create policy "secteurs: members read" on public.secteurs for select to authenticated
    using ((select private.is_member(business_id)));
create policy "quartiers: members read" on public.quartiers for select to authenticated
    using ((select private.is_member(business_id)));
create policy "business_settings_shared: members read" on public.business_settings_shared for select to authenticated
    using ((select private.is_member(business_id)));
create policy "stock_locations: members read" on public.stock_locations for select to authenticated
    using ((select private.is_member(business_id)));
