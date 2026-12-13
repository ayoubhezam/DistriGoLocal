-- P2.2's tables (supabase/pilot/migrations/20261213140000_pilot_catalogue.sql) and who may read and write them, on a
-- plain PostgreSQL: run.sh. Every check prints "ok: …"; the first failure stops the script.

\set ON_ERROR_STOP on
set client_min_messages = notice;
\ir as_user.sql

-- ── People ──
-- Business C « Distribution Pilote »: owner c1, manager c2, rep A c3, rep B c4, and c5, a rep who was removed
-- Business D « Autre Distribution »: owner d1, the other business's member
insert into auth.users (id) values
    ('5c000000-0000-4000-8000-0000000000c1'), ('5c000000-0000-4000-8000-0000000000c2'),
    ('5c000000-0000-4000-8000-0000000000c3'), ('5c000000-0000-4000-8000-0000000000c4'),
    ('5c000000-0000-4000-8000-0000000000c5'), ('5c000000-0000-4000-8000-0000000000d1');
insert into public.businesses (id, name) values
    ('5c00000c-0000-4000-8000-00000000000c', 'Distribution Pilote'),
    ('5c00000d-0000-4000-8000-00000000000d', 'Autre Distribution');
insert into public.memberships (business_id, user_id, role, status) values
    ('5c00000c-0000-4000-8000-00000000000c', '5c000000-0000-4000-8000-0000000000c1', 'owner', 'active'),
    ('5c00000c-0000-4000-8000-00000000000c', '5c000000-0000-4000-8000-0000000000c2', 'manager', 'active'),
    ('5c00000c-0000-4000-8000-00000000000c', '5c000000-0000-4000-8000-0000000000c3', 'rep', 'active'),
    ('5c00000c-0000-4000-8000-00000000000c', '5c000000-0000-4000-8000-0000000000c4', 'rep', 'active'),
    ('5c00000c-0000-4000-8000-00000000000c', '5c000000-0000-4000-8000-0000000000c5', 'rep', 'removed'),
    ('5c00000d-0000-4000-8000-00000000000d', '5c000000-0000-4000-8000-0000000000d1', 'owner', 'active');

-- The ten tables, the order a phone sends them in (a parent before what names it)
create function pg_temp.catalogue_tables() returns text[] language sql immutable as $$
    select array['categories', 'sous_categories', 'marques', 'products', 'product_barcodes', 'product_images',
                 'secteurs', 'quartiers', 'business_settings_shared', 'stock_locations']
$$;

-- One business's catalogue, places, settings and camions: a row or more in every table. The uuids are the same in
-- every business, as the settings row's is (BUSINESS_SETTINGS_UUID): each business keeps its own row under them.
create function pg_temp.fill(p_business uuid, p_rep_a uuid, p_rep_b uuid) returns void language plpgsql as $$
declare
    logo constant text := 'img:' || repeat('ab', 32);
begin
    insert into public.categories (business_id, id, name, sort_order)
    values (p_business, '0c000000-0000-4000-8000-000000000001', 'Boissons', 1);
    insert into public.sous_categories (business_id, id, category_id, name, sort_order)
    values (p_business, '0c000000-0000-4000-8000-000000000002', '0c000000-0000-4000-8000-000000000001', 'Jus', 1);
    insert into public.marques (business_id, id, name, sort_order)
    values (p_business, '0c000000-0000-4000-8000-000000000003', 'Ifri', 1);
    insert into public.products (business_id, id, name, barcode, selling_price, unit_type, pack_size, image_uri,
                                 category_id, category_name, sous_categorie_id, sous_categorie_name, marque_id,
                                 marque_name, version, origin_device_id)
    values (p_business, '0c000000-0000-4000-8000-000000000004', 'Jus orange 1L', '6130000000017', 120, 'pièce', 6,
            logo, '0c000000-0000-4000-8000-000000000001', 'Boissons', '0c000000-0000-4000-8000-000000000002', 'Jus',
            '0c000000-0000-4000-8000-000000000003', 'Ifri', 3, 'de000000-0000-4000-8000-000000000001');
    insert into public.product_barcodes (business_id, id, product_id, code, position)
    values (p_business, '0c000000-0000-4000-8000-000000000005', '0c000000-0000-4000-8000-000000000004',
            '6130000000017', 0);
    insert into public.product_images (business_id, id, product_id, image_ref, position)
    values (p_business, '0c000000-0000-4000-8000-000000000006', '0c000000-0000-4000-8000-000000000004', logo, 0);
    insert into public.secteurs (business_id, id, nom, commune_name, wilaya_name)
    values (p_business, '0c000000-0000-4000-8000-000000000007', 'Centre', 'Sétif', 'Sétif');
    insert into public.quartiers (business_id, id, nom, secteur_id)
    values (p_business, '0c000000-0000-4000-8000-000000000008', 'El Hidhab', '0c000000-0000-4000-8000-000000000007');
    insert into public.business_settings_shared (business_id, id, business_name, business_phone, logo_ref, money_format)
    values (p_business, '0c000000-0000-4000-8000-0000000000f5', 'Distribution', '0550 00 00 00', logo, 'spaces');
    insert into public.stock_locations (business_id, id, kind, name)
    values (p_business, '0c000000-0000-4000-8000-000000000009', 'depot', 'Dépôt');
    if p_rep_a is not null then
        insert into public.stock_locations (business_id, id, kind, rep_id, name) values
            (p_business, '0c000000-0000-4000-8000-00000000000a', 'camion', p_rep_a, 'Camion 1'),
            (p_business, '0c000000-0000-4000-8000-00000000000b', 'camion', p_rep_b, 'Camion 2');
    end if;
end
$$;

-- Rows in each table of one business, counted as the migrations' role (no row-level security)
create function pg_temp.rows_of(p_table text, p_business uuid) returns bigint language plpgsql as $$
declare
    n bigint;
begin
    execute format('select count(*) from public.%I where business_id = $1', p_table) into n using p_business;
    return n;
end
$$;

-- ───────────── The tables take their rows ─────────────

do $$
declare
    c      uuid := '5c00000c-0000-4000-8000-00000000000c';
    d      uuid := '5c00000d-0000-4000-8000-00000000000d';
    t      text;
begin
    perform pg_temp.fill(c, '5c000000-0000-4000-8000-0000000000c3', '5c000000-0000-4000-8000-0000000000c4');
    perform pg_temp.fill(d, null, null);
    -- A second product in C, then deleted: still there, marked, for the phones to pull
    insert into public.products (business_id, id, name, selling_price, unit_type)
    values (c, '0c000000-0000-4000-8000-0000000000aa', 'Ancien produit', 50, 'carton');
    delete from public.products where business_id = c and id = '0c000000-0000-4000-8000-0000000000aa';
    assert (select deleted_at is not null from public.products
            where business_id = c and id = '0c000000-0000-4000-8000-0000000000aa');

    foreach t in array pg_temp.catalogue_tables() loop
        assert pg_temp.rows_of(t, c) >= 1 and pg_temp.rows_of(t, d) >= 1, t;
    end loop;
    assert (select count(*) from public.business_settings_shared where id = '0c000000-0000-4000-8000-0000000000f5') = 2;
    raise notice 'ok: the 10 tables take a business''s catalogue, places, settings and camions; the same uuids in two businesses are two rows';

    -- Every one is a pilot table: server number and time, kept delete, pull index, row-level security
    foreach t in array pg_temp.catalogue_tables() loop
        assert (select count(*) from pg_trigger
                where tgrelid = format('public.%I', t)::regclass and not tgisinternal
                  and tgname in ('stamp_row', 'keep_deleted_row')) = 2, t || ' is not tracked';
        assert exists (select 1 from pg_indexes where schemaname = 'public' and indexname = t || '_pull'), t;
        assert (select relrowsecurity from pg_class where oid = format('public.%I', t)::regclass), t;
    end loop;
    raise notice 'ok: each is tracked as P2.1 set out: server number and time, a delete kept, the pull index, row-level security';
end $$;

-- ───────────── Who reads ─────────────

do $$
declare
    c          uuid := '5c00000c-0000-4000-8000-00000000000c';
    d          uuid := '5c00000d-0000-4000-8000-00000000000d';
    members    uuid[] := array['5c000000-0000-4000-8000-0000000000c1',   -- owner
                               '5c000000-0000-4000-8000-0000000000c2',   -- manager
                               '5c000000-0000-4000-8000-0000000000c3',   -- rep A
                               '5c000000-0000-4000-8000-0000000000c4']::uuid[];  -- rep B
    other      uuid := '5c000000-0000-4000-8000-0000000000d1';
    removed    uuid := '5c000000-0000-4000-8000-0000000000c5';
    t          text;
    who        uuid;
    in_c       bigint;
    in_d       bigint;
    seen       bigint;
begin
    foreach t in array pg_temp.catalogue_tables() loop
        perform pg_temp.as_postgres();
        in_c := pg_temp.rows_of(t, c);
        in_d := pg_temp.rows_of(t, d);

        foreach who in array members loop
            perform pg_temp.as_user(who);
            execute format('select count(*) from public.%I', t) into seen;
            assert seen = in_c, format('%s: %s read %s rows of %s', t, who, seen, in_c);
            execute format('select count(*) from public.%I where business_id = $1', t) into seen using d;
            assert seen = 0, format('%s: %s read business D', t, who);
        end loop;

        perform pg_temp.as_user(other);
        execute format('select count(*) from public.%I where business_id = $1', t) into seen using c;
        assert seen = 0, format('%s: the other business''s member read business C', t);
        execute format('select count(*) from public.%I', t) into seen;
        assert seen = in_d, format('%s: the other business''s member read %s of their %s rows', t, seen, in_d);

        perform pg_temp.as_user(removed);
        execute format('select count(*) from public.%I', t) into seen;
        assert seen = 0, format('%s: a removed rep read %s rows', t, seen);

        perform pg_temp.as_anon();
        begin
            execute format('select count(*) from public.%I', t) into seen;
            raise exception '%: anon read the table', t;
        exception when insufficient_privilege then null;
        end;
    end loop;
    perform pg_temp.as_postgres();

    -- The deleted product is read too, with its mark: that is how a phone learns of it
    perform pg_temp.as_user('5c000000-0000-4000-8000-0000000000c3');
    assert (select deleted_at is not null from public.products where id = '0c000000-0000-4000-8000-0000000000aa');
    perform pg_temp.as_postgres();

    raise notice 'ok: the owner, the manager, rep A and rep B read every row of their business, in all 10 tables, the deleted ones included';
    raise notice 'ok: the other business''s member reads none of them, only their own business''s';
    raise notice 'ok: a removed rep reads nothing, and anon reads no table at all';
end $$;

-- ───────────── Nobody writes through the API ─────────────

do $$
declare
    c          uuid := '5c00000c-0000-4000-8000-00000000000c';
    d          uuid := '5c00000d-0000-4000-8000-00000000000d';
    users      uuid[] := array['5c000000-0000-4000-8000-0000000000c1', '5c000000-0000-4000-8000-0000000000c2',
                               '5c000000-0000-4000-8000-0000000000c3', '5c000000-0000-4000-8000-0000000000c4',
                               '5c000000-0000-4000-8000-0000000000d1']::uuid[];
    t          text;
    who        uuid;
    i          int;
    statement  text;
    before     bigint[];
    seq_before bigint;
    writes     text[] := array[
        'insert into public.%I (business_id, id) values (''5c00000c-0000-4000-8000-00000000000c'', gen_random_uuid())',
        'update public.%I set business_id = business_id',
        'delete from public.%I'];
begin
    foreach t in array pg_temp.catalogue_tables() loop
        before := before || pg_temp.rows_of(t, c) || pg_temp.rows_of(t, d);
    end loop;
    seq_before := (select max(server_seq) from public.products);

    foreach t in array pg_temp.catalogue_tables() loop
        foreach statement in array writes loop
            -- the five signed-in users, then anon
            for i in 1 .. array_length(users, 1) + 1 loop
                if i <= array_length(users, 1) then
                    perform pg_temp.as_user(users[i]);
                else
                    perform pg_temp.as_anon();
                end if;
                begin
                    execute format(statement, t);
                    raise exception '% was allowed on % for user %', split_part(statement, ' ', 1), t, i;
                exception when insufficient_privilege then null;
                end;
            end loop;
        end loop;
    end loop;
    perform pg_temp.as_postgres();

    i := 1;
    foreach t in array pg_temp.catalogue_tables() loop
        assert pg_temp.rows_of(t, c) = before[i] and pg_temp.rows_of(t, d) = before[i + 1], t;
        i := i + 2;
    end loop;
    assert (select max(server_seq) from public.products) = seq_before;
    raise notice 'ok: insert, update and delete are refused in all 10 tables, for the owner, the manager, both reps, the other business''s member and anon; nothing changed';
end $$;

-- ───────────── No cost on the server ─────────────

-- Every column of every pilot table (a table tracked by P2.1's triggers) whose name looks like a cost: a purchase
-- price, a cost, a margin, a supplier.
create function pg_temp.cost_columns() returns setof text language sql stable as $$
    select c.table_name || '.' || c.column_name
    from information_schema.columns c
    where c.table_schema = 'public'
      and exists (select 1 from pg_trigger g
                  where g.tgrelid = format('public.%I', c.table_name)::regclass and g.tgname = 'stamp_row'
                    and g.tgfoid = 'private.stamp_row'::regproc)
      and c.column_name ~* '(purchase|cost|marge|margin|supplier|fournisseur|achat|cmup)'
$$;

do $$
declare
    found text[];
begin
    assert (select count(distinct c.table_name) from information_schema.columns c
            join pg_trigger g on g.tgrelid = format('public.%I', c.table_name)::regclass and g.tgname = 'stamp_row'
            where c.table_schema = 'public' and c.table_name = any (pg_temp.catalogue_tables())) = 10;
    found := array(select pg_temp.cost_columns());
    assert cardinality(found) = 0, 'cost columns: ' || array_to_string(found, ', ');

    -- The check itself: a cost column added to a pilot table later is caught
    create table public.pilot_cost_probe (
        business_id uuid not null references public.businesses (id) on delete cascade, id uuid not null,
        purchase_price numeric, server_seq bigint not null, updated_at timestamptz not null, deleted_at timestamptz,
        primary key (business_id, id));
    perform private.track_table('public.pilot_cost_probe');
    assert array(select pg_temp.cost_columns()) = array['pilot_cost_probe.purchase_price'];
    drop table public.pilot_cost_probe;

    raise notice 'ok: no pilot table has a column named like a cost (purchase, cost, marge, margin, supplier, fournisseur, achat, cmup), and the check catches one added later';
end $$;

-- ───────────── What each table holds to ─────────────

do $$
declare
    c      uuid := '5c00000c-0000-4000-8000-00000000000c';
    d      uuid := '5c00000d-0000-4000-8000-00000000000d';
    rep_a  uuid := '5c000000-0000-4000-8000-0000000000c3';
    s      public.business_settings_shared;
begin
    -- Settings: one row per business, PD4's switches as the owner confirmed them
    begin
        insert into public.business_settings_shared (business_id, id) values (c, gen_random_uuid());
        raise exception 'a second settings row was taken';
    exception when unique_violation then null;
    end;
    select * into s from public.business_settings_shared where business_id = c;
    assert s.rep_can_create_clients and s.rep_can_sell_on_credit and not s.rep_can_change_price
           and not s.rep_can_give_remise;
    assert s.allow_negative_stock and s.money_format = 'spaces';
    begin
        update public.business_settings_shared set money_format = 'euros' where business_id = c;
        raise exception 'an unknown money format was taken';
    exception when check_violation then null;
    end;
    raise notice 'ok: settings: one row per business; a rep may create clients and sell on credit, not change a price or give a remise (PD4)';

    -- A reference stays inside its business
    insert into public.categories (business_id, id, name) values (d, '0c000000-0000-4000-8000-0000000000d0', 'Rien qu''à D');
    begin
        insert into public.products (business_id, id, name, selling_price, unit_type, category_id)
        values (c, gen_random_uuid(), 'Mélangé', 10, 'carton', '0c000000-0000-4000-8000-0000000000d0');
        raise exception 'a product named another business''s category';
    exception when foreign_key_violation then null;
    end;
    begin
        insert into public.quartiers (business_id, id, nom, secteur_id) values (c, gen_random_uuid(), 'Perdu', gen_random_uuid());
        raise exception 'a quartier named no secteur';
    exception when foreign_key_violation then null;
    end;
    raise notice 'ok: a product, a quartier or a line can name only a row of its own business';

    -- A deleted category is kept, so the products naming it still hold
    delete from public.categories where business_id = c and id = '0c000000-0000-4000-8000-000000000001';
    assert (select deleted_at is not null from public.categories where business_id = c and id = '0c000000-0000-4000-8000-000000000001');
    assert (select category_id from public.products where business_id = c and id = '0c000000-0000-4000-8000-000000000004')
           = '0c000000-0000-4000-8000-000000000001';
    raise notice 'ok: a deleted category is kept, marked, and the products naming it keep their reference';

    -- Photos are ImageStore references, never a file's bytes; units are the app's three
    begin
        update public.product_images set image_ref = 'data:image/jpeg;base64,/9j/4AAQ' where business_id = c;
        raise exception 'a photo''s bytes were taken';
    exception when check_violation then null;
    end;
    begin
        update public.products set unit_type = 'litre' where business_id = c;
        raise exception 'an unknown unit was taken';
    exception when check_violation then null;
    end;
    begin
        update public.products set name = repeat('x', 201) where business_id = c;
        raise exception 'a name of 201 characters was taken';
    exception when check_violation then null;
    end;
    raise notice 'ok: a photo is an img: reference, never its bytes; a unit is carton, pièce or kg; a name holds 200 characters';

    -- Camions: one per rep, the dépôt no one's, one dépôt per business
    begin
        insert into public.stock_locations (business_id, id, kind, name) values (c, gen_random_uuid(), 'camion', 'Sans vendeur');
        raise exception 'a camion without a rep was taken';
    exception when check_violation then null;
    end;
    begin
        insert into public.stock_locations (business_id, id, kind, rep_id, name) values (c, gen_random_uuid(), 'depot', rep_a, 'Dépôt 2');
        raise exception 'a dépôt with a rep was taken';
    exception when check_violation then null;
    end;
    begin
        insert into public.stock_locations (business_id, id, kind, name) values (c, gen_random_uuid(), 'depot', 'Dépôt 2');
        raise exception 'a second dépôt was taken';
    exception when unique_violation then null;
    end;
    begin
        insert into public.stock_locations (business_id, id, kind, rep_id, name) values (c, gen_random_uuid(), 'camion', rep_a, 'Camion bis');
        raise exception 'a second camion for rep A was taken';
    exception when unique_violation then null;
    end;
    delete from public.stock_locations where business_id = c and id = '0c000000-0000-4000-8000-00000000000a';
    insert into public.stock_locations (business_id, id, kind, rep_id, name) values (c, gen_random_uuid(), 'camion', rep_a, 'Nouveau camion');
    assert (select count(*) from public.stock_locations where business_id = c and rep_id = rep_a) = 2;
    raise notice 'ok: one camion per rep and one dépôt per business; a deleted camion is kept, and its rep can be given a new one';
end $$;

-- ───────────── A business's deletion takes all of it ─────────────

do $$
declare
    gone  uuid := '5c0000ff-0000-4000-8000-0000000000ff';
    t     text;
begin
    insert into public.businesses (id, name) values (gone, 'Partie');
    perform pg_temp.fill(gone, '5c000000-0000-4000-8000-0000000000c3', '5c000000-0000-4000-8000-0000000000c4');
    delete from public.categories where business_id = gone;   -- marked, as a phone's delete would be
    delete from public.businesses where id = gone;
    foreach t in array pg_temp.catalogue_tables() loop
        assert pg_temp.rows_of(t, gone) = 0, t;
        assert pg_temp.rows_of(t, '5c00000c-0000-4000-8000-00000000000c') >= 1, t;
        assert pg_temp.rows_of(t, '5c00000d-0000-4000-8000-00000000000d') >= 1, t;
    end loop;
    raise notice 'ok: deleting a business (account deletion, retention) really removes its rows in all 10 tables, references and lines included, and no one else''s';
end $$;

-- The two test businesses go, and their people
delete from public.businesses where id in ('5c00000c-0000-4000-8000-00000000000c', '5c00000d-0000-4000-8000-00000000000d');
delete from auth.users where id::text like '5c000000-%';
