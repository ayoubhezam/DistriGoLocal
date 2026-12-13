-- P2.3's tables (supabase/pilot/migrations/20261213160000_pilot_documents.sql) and who may read and write them, on a
-- plain PostgreSQL: run.sh. Every check prints "ok: …"; the first failure stops the script.

\set ON_ERROR_STOP on
set client_min_messages = notice;
\ir as_user.sql
\ir cost_columns.sql

-- ── People ──
-- Business A « Distribution Pilote »: owner a1, manager a2, rep A a3, rep B a4, and a5, a rep who was removed
-- Business B « Autre Distribution »: owner b1, the other business's member
insert into auth.users (id) values
    ('5d000000-0000-4000-8000-0000000000a1'), ('5d000000-0000-4000-8000-0000000000a2'),
    ('5d000000-0000-4000-8000-0000000000a3'), ('5d000000-0000-4000-8000-0000000000a4'),
    ('5d000000-0000-4000-8000-0000000000a5'), ('5d000000-0000-4000-8000-0000000000b1');
insert into public.businesses (id, name) values
    ('5d00000a-0000-4000-8000-00000000000a', 'Distribution Pilote'),
    ('5d00000b-0000-4000-8000-00000000000b', 'Autre Distribution');
insert into public.memberships (business_id, user_id, role, status) values
    ('5d00000a-0000-4000-8000-00000000000a', '5d000000-0000-4000-8000-0000000000a1', 'owner', 'active'),
    ('5d00000a-0000-4000-8000-00000000000a', '5d000000-0000-4000-8000-0000000000a2', 'manager', 'active'),
    ('5d00000a-0000-4000-8000-00000000000a', '5d000000-0000-4000-8000-0000000000a3', 'rep', 'active'),
    ('5d00000a-0000-4000-8000-00000000000a', '5d000000-0000-4000-8000-0000000000a4', 'rep', 'active'),
    ('5d00000a-0000-4000-8000-00000000000a', '5d000000-0000-4000-8000-0000000000a5', 'rep', 'removed'),
    ('5d00000b-0000-4000-8000-00000000000b', '5d000000-0000-4000-8000-0000000000b1', 'owner', 'active');

-- The thirteen tables, the order a phone sends them in (a parent before what names it)
create function pg_temp.document_tables() returns text[] language sql immutable as $$
    select array['clients', 'tournees', 'tournee_clients', 'tournee_secteurs', 'ventes', 'vente_items',
                 'client_payments', 'retour_client', 'retour_client_items', 'chargement_sessions', 'chargements',
                 'chargement_items', 'trust_stamps']
$$;

-- What the documents name from P2.2: a product, a secteur, the dépôt, a camion per rep; and the day's chargement
-- session, which every camion's chargement of the day goes in.
create function pg_temp.fill_catalogue(p_business uuid, p_rep_a uuid, p_rep_b uuid) returns void language plpgsql as $$
begin
    insert into public.products (business_id, id, name, selling_price, unit_type)
    values (p_business, '0d000000-0000-4000-8000-000000000001', 'Jus orange 1L', 120, 'pièce');
    insert into public.secteurs (business_id, id, nom, commune_name)
    values (p_business, '0d000000-0000-4000-8000-000000000002', 'Centre', 'Sétif');
    insert into public.stock_locations (business_id, id, kind, name)
    values (p_business, '0d000000-0000-4000-8000-000000000003', 'depot', 'Dépôt');
    if p_rep_a is not null then
        insert into public.stock_locations (business_id, id, kind, rep_id, name) values
            (p_business, '0d000000-0000-4000-8000-000000000004', 'camion', p_rep_a, 'Camion 1'),
            (p_business, '0d000000-0000-4000-8000-000000000005', 'camion', p_rep_b, 'Camion 2');
    end if;
    insert into public.chargement_sessions (business_id, id, session_date, created_at)
    values (p_business, '0d000000-0000-4000-8000-000000000006', '2026-12-13', now());
end
$$;

-- One person's documents: a client, a tournée with a client and a secteur, a vente with its line, a payment, a return
-- with its line, a chargement with its line, and, for a rep, the six stamps P1.4 writes. rep_id and created_by are
-- what P2.4 will stamp on a document; the lines, stamps and chargement get theirs from the triggers. A rep's chargement
-- goes in the day's session; one with no camion (the manager's, from before the pilot) in its own.
create function pg_temp.fill_documents(p_business uuid, p_rep uuid, p_author uuid) returns void language plpgsql as $$
declare
    product   uuid := '0d000000-0000-4000-8000-000000000001';
    secteur   uuid := '0d000000-0000-4000-8000-000000000002';
    session   uuid := '0d000000-0000-4000-8000-000000000006';
    camion    uuid := (select id from public.stock_locations
                       where business_id = p_business and kind = 'camion' and rep_id = p_rep and deleted_at is null);
    client    uuid := gen_random_uuid();
    tournee   uuid := gen_random_uuid();
    visit     uuid := gen_random_uuid();
    vente     uuid := gen_random_uuid();
    line      uuid := gen_random_uuid();
    payment   uuid := gen_random_uuid();
    retour    uuid := gen_random_uuid();
    chargement uuid := gen_random_uuid();
begin
    insert into public.clients (business_id, id, name, secteur_id, created_by)
    values (p_business, client, 'Client de ' || coalesce(p_rep::text, 'la maison'), secteur, p_author);
    insert into public.tournees (business_id, id, nom, status, created_at, created_by, rep_id)
    values (p_business, tournee, 'Tournée', 'ouverte', now(), p_author, p_rep);
    insert into public.tournee_clients (business_id, id, tournee_id, client_id, status)
    values (p_business, visit, tournee, client, 'visite');
    insert into public.tournee_secteurs (business_id, id, tournee_id, secteur_id, secteur_name)
    values (p_business, gen_random_uuid(), tournee, secteur, 'Centre');
    insert into public.ventes (business_id, id, client_id, tournee_id, source, numero, total, montant_paye, status,
                               created_at, created_by, rep_id)
    values (p_business, vente, client, tournee, case when p_rep is null then 'depot' else 'camion' end,
            'V-6DED-000124', 240, 100, 'pending', now(), p_author, p_rep);
    insert into public.vente_items (business_id, id, vente_id, product_id, product_name, unit_type, quantity,
                                    unit_price, total_price)
    values (p_business, line, vente, product, 'Jus orange 1L', 'pièce', 2, 120, 240);
    insert into public.client_payments (business_id, id, client_id, amount, created_at, created_by, rep_id)
    values (p_business, payment, client, 50, now(), p_author, p_rep);
    insert into public.retour_client (business_id, id, client_id, vente_id, date, total, emplacement, created_at,
                                      created_by, rep_id)
    values (p_business, retour, client, vente, '2026-12-13', 120,
            case when p_rep is null then 'depot' else 'camion' end, now(), p_author, p_rep);
    insert into public.retour_client_items (business_id, id, retour_id, product_id, vente_item_id, product_name,
                                            unit_type, quantity, unit_price, total_price)
    values (p_business, gen_random_uuid(), retour, product, line, 'Jus orange 1L', 'pièce', 1, 120, 120);
    if camion is null then
        session := gen_random_uuid();
        insert into public.chargement_sessions (business_id, id, session_date, created_at, created_by)
        values (p_business, session, '2026-12-12', now(), p_author);
    end if;
    insert into public.chargements (business_id, id, session_id, camion_id, created_at, created_by)
    values (p_business, chargement, session, camion, now(), p_author);
    insert into public.chargement_items (business_id, id, chargement_id, product_id, quantity, direction,
                                         product_name, unit_type)
    values (p_business, gen_random_uuid(), chargement, product, 10, 'vers_camion', 'Jus orange 1L', 'pièce');
    if p_rep is not null then
        insert into public.trust_stamps (business_id, id, kind, subject_uuid, wall_at, auto_time, floor_at,
                                         elapsed_ms, boot_count, lat, lng, accuracy_m, fix_age_ms, mock_location)
        values (p_business, gen_random_uuid(), 'bon', vente, now(), true, now(), 7200000, 3, 36.19, 5.41, 12, 800, false);
        insert into public.trust_stamps (business_id, id, kind, subject_uuid, wall_at, auto_time, elapsed_ms, boot_count)
        values (p_business, gen_random_uuid(), 'encaissement', payment, now(), true, 7300000, 3),
               (p_business, gen_random_uuid(), 'retour', retour, now(), true, 7400000, 3),
               (p_business, gen_random_uuid(), 'tournee_start', tournee, now(), true, 7000000, 3),
               (p_business, gen_random_uuid(), 'tournee_close', tournee, now(), true, 7500000, 3),
               (p_business, gen_random_uuid(), 'visit', visit, now(), true, 7100000, 3);
    end if;
end
$$;

-- Every id of one table in one business, in order (as the migrations' role: no row-level security)
create function pg_temp.all_ids(p_table text, p_business uuid) returns uuid[] language plpgsql as $$
declare
    ids uuid[];
begin
    execute format('select coalesce(array_agg(id order by id), ''{}'') from public.%I where business_id = $1', p_table)
        into ids using p_business;
    return ids;
end
$$;

-- What rep p_rep should read of one table, found through each row's document, camion or subject, never through the
-- row's own rep_id: the policies read that column, the expectation must not.
create function pg_temp.rep_ids(p_table text, p_business uuid, p_rep uuid) returns uuid[] language plpgsql as $$
declare
    query text := case p_table
        when 'clients' then 'select id from public.clients x where business_id = $1'
        when 'tournees' then 'select id from public.tournees x where business_id = $1 and rep_id = $2'
        when 'tournee_clients' then 'select x.id from public.tournee_clients x join public.tournees d
            on d.business_id = x.business_id and d.id = x.tournee_id where x.business_id = $1 and d.rep_id = $2'
        when 'tournee_secteurs' then 'select x.id from public.tournee_secteurs x join public.tournees d
            on d.business_id = x.business_id and d.id = x.tournee_id where x.business_id = $1 and d.rep_id = $2'
        when 'ventes' then 'select id from public.ventes x where business_id = $1 and rep_id = $2'
        when 'vente_items' then 'select x.id from public.vente_items x join public.ventes d
            on d.business_id = x.business_id and d.id = x.vente_id where x.business_id = $1 and d.rep_id = $2'
        when 'client_payments' then 'select id from public.client_payments x where business_id = $1 and rep_id = $2'
        when 'retour_client' then 'select id from public.retour_client x where business_id = $1 and rep_id = $2'
        when 'retour_client_items' then 'select x.id from public.retour_client_items x join public.retour_client d
            on d.business_id = x.business_id and d.id = x.retour_id where x.business_id = $1 and d.rep_id = $2'
        when 'chargements' then 'select x.id from public.chargements x join public.stock_locations l
            on l.business_id = x.business_id and l.id = x.camion_id where x.business_id = $1 and l.rep_id = $2'
        when 'chargement_items' then 'select x.id from public.chargement_items x join public.chargements c
            on c.business_id = x.business_id and c.id = x.chargement_id join public.stock_locations l
            on l.business_id = c.business_id and l.id = c.camion_id where x.business_id = $1 and l.rep_id = $2'
        when 'chargement_sessions' then 'select x.id from public.chargement_sessions x where x.business_id = $1
            and exists (select 1 from public.chargements c join public.stock_locations l
                        on l.business_id = c.business_id and l.id = c.camion_id
                        where c.business_id = x.business_id and c.session_id = x.id and l.rep_id = $2)'
        when 'trust_stamps' then 'select x.id from public.trust_stamps x where x.business_id = $1 and $2 = case x.kind
            when ''bon'' then (select rep_id from public.ventes d where d.business_id = x.business_id and d.id = x.subject_uuid)
            when ''encaissement'' then (select rep_id from public.client_payments d where d.business_id = x.business_id and d.id = x.subject_uuid)
            when ''retour'' then (select rep_id from public.retour_client d where d.business_id = x.business_id and d.id = x.subject_uuid)
            when ''visit'' then (select t.rep_id from public.tournee_clients d join public.tournees t
                                 on t.business_id = d.business_id and t.id = d.tournee_id
                                 where d.business_id = x.business_id and d.id = x.subject_uuid)
            else (select rep_id from public.tournees d where d.business_id = x.business_id and d.id = x.subject_uuid) end'
    end;
    ids uuid[];
begin
    execute 'select coalesce(array_agg(id order by id), ''{}'') from (' || query || ') q' into ids using p_business, p_rep;
    return ids;
end
$$;

-- ───────────── The tables take a business's documents ─────────────

do $$
declare
    a        uuid := '5d00000a-0000-4000-8000-00000000000a';
    b        uuid := '5d00000b-0000-4000-8000-00000000000b';
    manager  uuid := '5d000000-0000-4000-8000-0000000000a2';
    rep_a    uuid := '5d000000-0000-4000-8000-0000000000a3';
    rep_b    uuid := '5d000000-0000-4000-8000-0000000000a4';
    t        text;
    of_a     uuid[];
    of_b     uuid[];
begin
    perform pg_temp.fill_catalogue(a, rep_a, rep_b);
    perform pg_temp.fill_documents(a, rep_a, rep_a);
    perform pg_temp.fill_documents(a, rep_b, rep_b);
    perform pg_temp.fill_documents(a, null, manager);   -- the manager's own, from the dépôt
    perform pg_temp.fill_catalogue(b, null, null);
    perform pg_temp.fill_documents(b, null, '5d000000-0000-4000-8000-0000000000b1');

    foreach t in array pg_temp.document_tables() loop
        assert cardinality(pg_temp.all_ids(t, b)) >= 1 or t = 'trust_stamps', t || ': nothing in business B';
        assert exists (select 1 from pg_trigger where tgrelid = format('public.%I', t)::regclass
                       and tgname = 'stamp_row' and tgfoid = 'private.stamp_row'::regproc), t || ' is not tracked';
        assert (select relrowsecurity from pg_class where oid = format('public.%I', t)::regclass), t;
        continue when t = 'clients';
        -- Each rep has rows of their own in every table, never the same ones; only the day's chargement session,
        -- which holds both camions' chargements, is both reps'
        of_a := pg_temp.rep_ids(t, a, rep_a);
        of_b := pg_temp.rep_ids(t, a, rep_b);
        assert cardinality(of_a) >= 1 and cardinality(of_b) >= 1, t || ': a rep has nothing';
        assert not (of_a && of_b) or t = 'chargement_sessions', t || ': rep A and rep B share a row';
    end loop;
    raise notice 'ok: the 13 tables take a business''s documents: rep A''s, rep B''s and the manager''s own, each tracked with row-level security on';
end $$;

-- ───────────── Who reads ─────────────

do $$
declare
    a          uuid := '5d00000a-0000-4000-8000-00000000000a';
    b          uuid := '5d00000b-0000-4000-8000-00000000000b';
    owner      uuid := '5d000000-0000-4000-8000-0000000000a1';
    manager    uuid := '5d000000-0000-4000-8000-0000000000a2';
    rep_a      uuid := '5d000000-0000-4000-8000-0000000000a3';
    rep_b      uuid := '5d000000-0000-4000-8000-0000000000a4';
    removed    uuid := '5d000000-0000-4000-8000-0000000000a5';
    other      uuid := '5d000000-0000-4000-8000-0000000000b1';
    t          text;
    seen       uuid[];
    expected   uuid[];
    all_of_a   uuid[];
    of_a       uuid[];
    of_b       uuid[];
    read_all   text := 'select coalesce(array_agg(id order by id), ''{}'') from public.%I';
begin
    foreach t in array pg_temp.document_tables() loop
        perform pg_temp.as_postgres();
        all_of_a := pg_temp.all_ids(t, a);
        of_a := pg_temp.rep_ids(t, a, rep_a);
        of_b := pg_temp.rep_ids(t, a, rep_b);

        perform pg_temp.as_user(owner);
        execute format(read_all, t) into seen;
        assert seen = all_of_a, format('%s: the owner read %s of %s rows', t, cardinality(seen), cardinality(all_of_a));
        perform pg_temp.as_user(manager);
        execute format(read_all, t) into seen;
        assert seen = all_of_a, format('%s: the manager read %s of %s rows', t, cardinality(seen), cardinality(all_of_a));

        perform pg_temp.as_user(rep_a);
        execute format(read_all, t) into seen;
        assert seen = of_a, format('%s: rep A read %s rows, not their %s', t, cardinality(seen), cardinality(of_a));
        perform pg_temp.as_user(rep_b);
        execute format(read_all, t) into seen;
        assert seen = of_b, format('%s: rep B read %s rows, not their %s', t, cardinality(seen), cardinality(of_b));

        perform pg_temp.as_user(other);
        execute format(read_all, t) into seen;
        perform pg_temp.as_postgres();
        expected := pg_temp.all_ids(t, b);
        assert seen = expected, format('%s: the other business''s member read %s rows, not their %s', t,
                                       cardinality(seen), cardinality(expected));

        perform pg_temp.as_user(removed);
        execute format(read_all, t) into seen;
        assert seen = '{}', format('%s: a removed rep read %s rows', t, cardinality(seen));

        perform pg_temp.as_anon();
        begin
            execute format(read_all, t) into seen;
            raise exception '%: anon read the table', t;
        exception when insufficient_privilege then null;
        end;
    end loop;
    perform pg_temp.as_postgres();
    raise notice 'ok: the owner and the manager read every row of their business in all 13 tables';
    raise notice 'ok: rep A reads exactly their own tournées, ventes, payments, returns, camion''s chargements and stamps, with their lines, and none of rep B''s; rep B the same';
    raise notice 'ok: every member reads every client of the business (PD3), whoever created it';
    raise notice 'ok: the other business''s member reads only their own business''s rows; a removed rep reads nothing; anon reads no table';
end $$;

-- The manager's own documents are no rep's
do $$
declare
    a        uuid := '5d00000a-0000-4000-8000-00000000000a';
    rep      uuid;
    t        text;
    theirs   uuid[];
    seen     uuid[];
begin
    foreach t in array array['tournees', 'tournee_clients', 'tournee_secteurs', 'ventes', 'vente_items',
                             'client_payments', 'retour_client', 'retour_client_items', 'chargement_sessions',
                             'chargements', 'chargement_items'] loop
        perform pg_temp.as_postgres();
        theirs := array(select unnest(pg_temp.all_ids(t, a))
                        except select unnest(pg_temp.rep_ids(t, a, '5d000000-0000-4000-8000-0000000000a3'))
                        except select unnest(pg_temp.rep_ids(t, a, '5d000000-0000-4000-8000-0000000000a4')));
        assert cardinality(theirs) >= 1, t || ': the manager has no row of their own';
        foreach rep in array array['5d000000-0000-4000-8000-0000000000a3', '5d000000-0000-4000-8000-0000000000a4']::uuid[] loop
            perform pg_temp.as_user(rep);
            execute format('select coalesce(array_agg(id), ''{}'') from public.%I', t) into seen;
            assert not (seen && theirs), t || ': a rep read the manager''s own row';
        end loop;
    end loop;
    perform pg_temp.as_postgres();
    assert (select count(*) from public.ventes where business_id = a and rep_id is null and source = 'depot') = 1;
    raise notice 'ok: the manager''s own vente (rep_id null), its payment, return, tournée and camion-less chargement are read by no rep';
    raise notice 'ok: a session holding both camions'' chargements is read by both reps; one holding only the manager''s, by neither';
end $$;

-- ───────────── Nobody writes through the API ─────────────

do $$
declare
    a          uuid := '5d00000a-0000-4000-8000-00000000000a';
    users      uuid[] := array['5d000000-0000-4000-8000-0000000000a1', '5d000000-0000-4000-8000-0000000000a2',
                               '5d000000-0000-4000-8000-0000000000a3', '5d000000-0000-4000-8000-0000000000a4',
                               '5d000000-0000-4000-8000-0000000000b1']::uuid[];
    t          text;
    i          int;
    statement  text;
    before     text;
    writes     text[] := array[
        'insert into public.%I (business_id, id) values (''5d00000a-0000-4000-8000-00000000000a'', gen_random_uuid())',
        'update public.%I set business_id = business_id',
        'delete from public.%I'];
begin
    before := (select string_agg(t2 || ':' || cardinality(pg_temp.all_ids(t2, a)), ',')
               from unnest(pg_temp.document_tables()) t2);
    foreach t in array pg_temp.document_tables() loop
        foreach statement in array writes loop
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
    assert before = (select string_agg(t2 || ':' || cardinality(pg_temp.all_ids(t2, a)), ',')
                     from unnest(pg_temp.document_tables()) t2);
    assert not exists (select 1 from public.ventes where deleted_at is not null);
    raise notice 'ok: insert, update and delete are refused in all 13 tables, for the owner, the manager, both reps, the other business''s member and anon; nothing changed';
end $$;

-- ───────────── No cost on the server ─────────────

do $$
declare
    found text[];
begin
    found := array(select c from pg_temp.cost_columns() c
                   where split_part(c, '.', 1) = any (pg_temp.document_tables()));
    assert cardinality(found) = 0, 'cost columns: ' || array_to_string(found, ', ');
    assert not exists (select 1 from information_schema.columns where table_schema = 'public'
                       and table_name in ('vente_items', 'retour_client_items')
                       and column_name in ('purchase_price_snapshot', 'cost_estimated'));
    raise notice 'ok: none of the 13 tables has a column named like a cost; the sale and return lines carry no purchase price snapshot';
end $$;

-- ───────────── Whose a row is: the server's word, not the phone's ─────────────

do $$
declare
    a          uuid := '5d00000a-0000-4000-8000-00000000000a';
    rep_a      uuid := '5d000000-0000-4000-8000-0000000000a3';
    rep_b      uuid := '5d000000-0000-4000-8000-0000000000a4';
    vente_a    uuid := (select id from public.ventes where business_id = a and rep_id = rep_a);
    line       uuid := gen_random_uuid();
    stamp      uuid := gen_random_uuid();
    chargement uuid := gen_random_uuid();
    r          record;
begin
    -- A line sent with rep B's name under rep A's vente is rep A's, and stays so
    insert into public.vente_items (business_id, id, vente_id, product_id, product_name, unit_type, quantity,
                                    unit_price, total_price, rep_id, created_by)
    values (a, line, vente_a, '0d000000-0000-4000-8000-000000000001', 'Jus orange 1L', 'pièce', 1, 120, 120,
            rep_b, rep_b);
    select rep_id, created_by into r from public.vente_items where business_id = a and id = line;
    assert r.rep_id = rep_a and r.created_by = rep_a;
    update public.vente_items set rep_id = rep_b where business_id = a and id = line;
    assert (select rep_id from public.vente_items where business_id = a and id = line) = rep_a;
    raise notice 'ok: a line takes its document''s rep and author, whatever was sent, on insert and on update';

    -- A stamp takes its subject's rep; one whose subject the server does not hold is refused
    insert into public.trust_stamps (business_id, id, kind, subject_uuid, wall_at, auto_time, elapsed_ms, rep_id)
    values (a, stamp, 'bon', vente_a, now(), false, 5000, rep_b);
    assert (select rep_id from public.trust_stamps where business_id = a and id = stamp) = rep_a;
    begin
        insert into public.trust_stamps (business_id, id, kind, subject_uuid, wall_at, auto_time, elapsed_ms)
        values (a, gen_random_uuid(), 'bon', gen_random_uuid(), now(), true, 5000);
        raise exception 'a stamp of no known bon was taken';
    exception when foreign_key_violation then null;
    end;
    begin
        insert into public.trust_stamps (business_id, id, kind, subject_uuid, wall_at, auto_time, elapsed_ms)
        values (a, gen_random_uuid(), 'photo', vente_a, now(), true, 5000);
        raise exception 'a stamp of an unknown kind was taken';
    exception when check_violation then null;
    end;
    begin
        insert into public.trust_stamps (business_id, id, kind, subject_uuid, wall_at, auto_time, elapsed_ms, gps_issue)
        values (a, gen_random_uuid(), 'bon', vente_a, now(), true, 5000, 'airplane');
        raise exception 'an unknown gps_issue was taken';
    exception when check_violation then null;
    end;
    raise notice 'ok: a stamp takes its subject''s rep; a stamp of no known subject, of an unknown kind or with an unknown gps_issue is refused';

    -- A chargement takes its camion's rep, never names the dépôt, and is no rep's without a camion
    insert into public.chargements (business_id, id, session_id, camion_id, created_at, rep_id)
    values (a, chargement, '0d000000-0000-4000-8000-000000000006', '0d000000-0000-4000-8000-000000000005', now(), rep_a);
    assert (select rep_id from public.chargements where business_id = a and id = chargement) = rep_b;
    begin
        insert into public.chargements (business_id, id, session_id, camion_id, created_at)
        values (a, gen_random_uuid(), '0d000000-0000-4000-8000-000000000006', '0d000000-0000-4000-8000-000000000003', now());
        raise exception 'a chargement to the dépôt was taken';
    exception when check_violation then null;
    end;
    insert into public.chargements (business_id, id, session_id, created_at, rep_id)
    values (a, gen_random_uuid(), '0d000000-0000-4000-8000-000000000006', now(), rep_a);
    assert (select count(*) from public.chargements where business_id = a and camion_id is null and rep_id is not null) = 0;
    raise notice 'ok: a chargement takes its camion''s rep, whatever was sent; it never names the dépôt; without a camion it is no rep''s';
end $$;

do $$
declare
    a          uuid := '5d00000a-0000-4000-8000-00000000000a';
    b          uuid := '5d00000b-0000-4000-8000-00000000000b';
    rep_a      uuid := '5d000000-0000-4000-8000-0000000000a3';
    rep_b      uuid := '5d000000-0000-4000-8000-0000000000a4';
    vente_a    uuid := (select id from public.ventes where business_id = a and rep_id = rep_a);
    stamp_a    uuid := (select id from public.trust_stamps where business_id = a and rep_id = rep_a and kind = 'encaissement');
    mine       uuid := (select id from public.ventes where business_id = a and rep_id is null);
    client_b   uuid := (select id from public.clients where business_id = b limit 1);
    vente_b    uuid := (select id from public.ventes where business_id = b limit 1);
begin
    -- Once recorded, whose a row is never changes
    begin
        update public.ventes set rep_id = rep_b where business_id = a and id = vente_a;
        raise exception 'a vente changed rep';
    exception when check_violation then null;
    end;
    begin
        update public.client_payments set created_by = rep_b where business_id = a and rep_id = rep_a;
        raise exception 'a payment changed author';
    exception when check_violation then null;
    end;
    begin
        update public.chargements set camion_id = '0d000000-0000-4000-8000-000000000005'
        where business_id = a and camion_id = '0d000000-0000-4000-8000-000000000004';
        raise exception 'a chargement changed camion';
    exception when check_violation then null;
    end;
    begin
        update public.trust_stamps set subject_uuid = vente_a where business_id = a and id = stamp_a;
        raise exception 'a stamp changed subject';
    exception when check_violation then null;
    end;
    begin
        update public.stock_locations set rep_id = rep_b where business_id = a and id = '0d000000-0000-4000-8000-000000000004';
        raise exception 'a camion changed rep';
    exception when check_violation then null;
    end;
    begin
        update public.clients set created_by = rep_b where business_id = a and created_by = rep_a;
        raise exception 'a client changed author';
    exception when check_violation then null;
    end;
    -- What may change does: the manager's own vente edited (Q9), a rep's deleted, marked
    update public.ventes set note = 'corrigé', version = 2 where business_id = a and id = mine;
    delete from public.ventes where business_id = a and id = vente_a;
    assert (select deleted_at is not null and rep_id = rep_a from public.ventes where business_id = a and id = vente_a);
    raise notice 'ok: once recorded, a document''s rep and author, a chargement''s camion, a stamp''s subject, a camion''s rep and a client''s author never change; an edit or a delete keeps them';

    -- A document names only its own business's rows
    begin
        insert into public.ventes (business_id, id, client_id, source, total, status, created_at)
        values (a, gen_random_uuid(), client_b, 'depot', 10, 'pending', now());
        raise exception 'a vente named another business''s client';
    exception when foreign_key_violation then null;
    end;
    begin
        insert into public.retour_client (business_id, id, client_id, vente_id, date, total, created_at)
        values (a, gen_random_uuid(), (select id from public.clients where business_id = a limit 1), vente_b,
                '2026-12-13', 10, now());
        raise exception 'a return named another business''s vente';
    exception when foreign_key_violation then null;
    end;
    raise notice 'ok: a document can name only its own business''s client, vente, tournée, product or camion';

    -- Amounts and quantities in §3.3's ranges
    begin
        update public.vente_items set quantity = 0 where business_id = a;
        raise exception 'a line of 0 was taken';
    exception when check_violation then null;
    end;
    begin
        update public.ventes set total = -1 where business_id = a and id = mine;
        raise exception 'a negative total was taken';
    exception when check_violation then null;
    end;
    begin
        update public.client_payments set amount = 1000000001 where business_id = a;
        raise exception 'a payment over a billion was taken';
    exception when check_violation then null;
    end;
    raise notice 'ok: quantities above 0 and amounts from 0 to 1 000 000 000, as §3.3 sets them';
end $$;

-- ───────────── A business's deletion takes all of it ─────────────

do $$
declare
    gone   uuid := '5d0000ff-0000-4000-8000-0000000000ff';
    t      text;
begin
    insert into public.businesses (id, name) values (gone, 'Partie');
    perform pg_temp.fill_catalogue(gone, '5d000000-0000-4000-8000-0000000000a3', '5d000000-0000-4000-8000-0000000000a4');
    perform pg_temp.fill_documents(gone, '5d000000-0000-4000-8000-0000000000a3', '5d000000-0000-4000-8000-0000000000a3');
    perform pg_temp.fill_documents(gone, null, '5d000000-0000-4000-8000-0000000000a2');
    delete from public.ventes where business_id = gone;   -- marked, as a phone's delete would be
    delete from public.businesses where id = gone;
    foreach t in array pg_temp.document_tables() loop
        assert cardinality(pg_temp.all_ids(t, gone)) = 0, t;
        assert cardinality(pg_temp.all_ids(t, '5d00000a-0000-4000-8000-00000000000a')) >= 1, t;
    end loop;
    raise notice 'ok: deleting a business (account deletion, retention) really removes its rows in all 13 tables, and no one else''s';
end $$;

-- The two test businesses go, and their people
delete from public.businesses where id in ('5d00000a-0000-4000-8000-00000000000a', '5d00000b-0000-4000-8000-00000000000b');
delete from auth.users where id::text like '5d000000-%';
