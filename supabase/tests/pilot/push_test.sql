-- P2.4's upload function (supabase/pilot/migrations/20261213180000_pilot_push.sql), on a plain PostgreSQL: run.sh.
-- The business's data is built through the function itself, as the manager's and the reps' phones will send it.
-- Every check prints "ok: …"; the first failure stops the script.

\set ON_ERROR_STOP on
set client_min_messages = notice;
\ir as_user.sql

-- ── People and their phones ──
-- Business A « Distribution Pilote »: owner a1, manager a2, rep A a3, rep B a4, a5 a rep who was removed, a6 an agent
-- Business B « Autre Distribution »: owner b1
insert into auth.users (id) values
    ('5e000000-0000-4000-8000-0000000000a1'), ('5e000000-0000-4000-8000-0000000000a2'),
    ('5e000000-0000-4000-8000-0000000000a3'), ('5e000000-0000-4000-8000-0000000000a4'),
    ('5e000000-0000-4000-8000-0000000000a5'), ('5e000000-0000-4000-8000-0000000000a6'),
    ('5e000000-0000-4000-8000-0000000000b1');
update public.profiles set display_name = 'Karim' where id = '5e000000-0000-4000-8000-0000000000a3';
insert into public.businesses (id, name) values
    ('5e00000a-0000-4000-8000-00000000000a', 'Distribution Pilote'),
    ('5e00000b-0000-4000-8000-00000000000b', 'Autre Distribution');
insert into public.memberships (business_id, user_id, role, status) values
    ('5e00000a-0000-4000-8000-00000000000a', '5e000000-0000-4000-8000-0000000000a1', 'owner', 'active'),
    ('5e00000a-0000-4000-8000-00000000000a', '5e000000-0000-4000-8000-0000000000a2', 'manager', 'active'),
    ('5e00000a-0000-4000-8000-00000000000a', '5e000000-0000-4000-8000-0000000000a3', 'rep', 'active'),
    ('5e00000a-0000-4000-8000-00000000000a', '5e000000-0000-4000-8000-0000000000a4', 'rep', 'active'),
    ('5e00000a-0000-4000-8000-00000000000a', '5e000000-0000-4000-8000-0000000000a5', 'rep', 'removed'),
    ('5e00000a-0000-4000-8000-00000000000a', '5e000000-0000-4000-8000-0000000000a6', 'agent', 'active'),
    ('5e00000b-0000-4000-8000-00000000000b', '5e000000-0000-4000-8000-0000000000b1', 'owner', 'active');
-- One phone each: device 5e0000de-…-<user's last two digits>, its installation id 5e0000ee-…
insert into public.devices (id, business_id, user_id, installation_id, key_hash, key_spki)
select ('5e0000de-0000-4000-8000-0000000000' || right(u.id::text, 2))::uuid,
       case when right(u.id::text, 2) = 'b1' then '5e00000b-0000-4000-8000-00000000000b'::uuid
            else '5e00000a-0000-4000-8000-00000000000a'::uuid end,
       u.id, ('5e0000ee-0000-4000-8000-0000000000' || right(u.id::text, 2))::uuid, 'key-' || u.id, '\x00'
from auth.users u where u.id::text like '5e000000-%';

-- Sends one document from a user's own phone
create function pg_temp.push(p_user text, p_kind text, p_doc jsonb) returns jsonb language sql as $$
    select private.push_document(p_user::uuid, ('5e0000de-0000-4000-8000-0000000000' || right(p_user, 2))::uuid,
                                 p_kind, p_doc)
$$;

-- The answer must have this status (and reason); returns it
create function pg_temp.expect(p_answer jsonb, p_status text, p_reason text default null) returns jsonb
language plpgsql as $$
begin
    if p_answer ->> 'status' is distinct from p_status or (p_reason is not null and p_answer ->> 'reason' is distinct from p_reason) then
        raise exception 'expected % %, got %', p_status, coalesce(p_reason, ''), p_answer;
    end if;
    return p_answer;
end
$$;

-- The uuids the documents use: e0…<two hex digits>
create function pg_temp.u(p_n text) returns text language sql immutable as $$
    select 'e0000000-0000-4000-8000-0000000000' || p_n
$$;

-- A sale line, a vente, a stamp
create function pg_temp.line(p_id text, p_product text, p_quantity numeric, p_price numeric) returns jsonb
language sql immutable as $$
    select jsonb_build_object('id', pg_temp.u(p_id), 'product_id', pg_temp.u(p_product), 'product_name', 'Jus orange 1L',
                              'unit_type', 'pièce', 'quantity', p_quantity, 'unit_price', p_price,
                              'total_price', p_quantity * p_price, 'created_at', '2026-12-13T08:00:00Z')
$$;
create function pg_temp.vente(p_id text, p_client text, p_total numeric, p_extra jsonb default '{}') returns jsonb
language sql immutable as $$
    select jsonb_build_object('id', pg_temp.u(p_id), 'client_id', pg_temp.u(p_client), 'source', 'camion',
                              'numero', 'V-6DED-0000' || p_id, 'total', p_total, 'montant_paye', 0, 'status', 'pending',
                              'created_at', '2026-12-13T09:00:00Z', 'version', 1,
                              'client_updated_at', '2026-12-13T09:00:00Z') || p_extra
$$;
create function pg_temp.stamp(p_id text, p_kind text, p_subject text) returns jsonb language sql immutable as $$
    select jsonb_build_object('id', pg_temp.u(p_id), 'kind', p_kind, 'subject_uuid', pg_temp.u(p_subject),
                              'wall_at', '2026-12-13T09:00:00Z', 'auto_time', true, 'elapsed_ms', 7200000,
                              'boot_count', 3)
$$;

-- ───────────── Every kind, accepted once ─────────────

do $$
declare
    a        uuid := '5e00000a-0000-4000-8000-00000000000a';
    manager  text := '5e000000-0000-4000-8000-0000000000a2';
    rep_a    text := '5e000000-0000-4000-8000-0000000000a3';
    answer   jsonb;
begin
    -- The manager's phone: master data first, as P4 sends it
    perform pg_temp.expect(pg_temp.push(manager, 'category', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('01'), 'name', 'Boissons', 'sort_order', 1, 'version', 1))), 'accepted');
    perform pg_temp.expect(pg_temp.push(manager, 'sous_categorie', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('02'), 'category_id', pg_temp.u('01'), 'name', 'Jus', 'version', 1))), 'accepted');
    perform pg_temp.expect(pg_temp.push(manager, 'marque', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('03'), 'name', 'Ifri', 'version', 1))), 'accepted');
    perform pg_temp.expect(pg_temp.push(manager, 'product', jsonb_build_object(
        'row', jsonb_build_object('id', pg_temp.u('04'), 'name', 'Jus orange 1L', 'selling_price', 120,
                                  'unit_type', 'pièce', 'category_id', pg_temp.u('01'), 'marque_id', pg_temp.u('03'),
                                  'version', 1, 'purchase_price', 95, 'supplier_name', 'Ifri SPA'),
        'barcodes', jsonb_build_array(jsonb_build_object('id', pg_temp.u('06'), 'code', '6130000000017', 'position', 0)),
        'images', jsonb_build_array(jsonb_build_object('id', pg_temp.u('07'), 'image_ref', 'img:' || repeat('ab', 32),
                                                       'position', 0)))), 'accepted');
    perform pg_temp.expect(pg_temp.push(manager, 'product', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('05'), 'name', 'Eau 1.5L', 'selling_price', 40, 'unit_type', 'carton', 'version', 1))), 'accepted');
    perform pg_temp.expect(pg_temp.push(manager, 'secteur', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('08'), 'nom', 'Centre', 'commune_name', 'Sétif', 'version', 1))), 'accepted');
    perform pg_temp.expect(pg_temp.push(manager, 'quartier', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('09'), 'nom', 'El Hidhab', 'secteur_id', pg_temp.u('08'), 'version', 1))), 'accepted');
    perform pg_temp.expect(pg_temp.push(manager, 'settings', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('f5'), 'business_name', 'Distribution Pilote', 'money_format', 'spaces', 'version', 1,
        'rep_can_give_remise', true))), 'accepted');
    perform pg_temp.expect(pg_temp.push(manager, 'client', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('10'), 'name', 'Supérette Nour', 'phone', '0550 11 22 33', 'secteur_id', pg_temp.u('08'),
        'customer_type', 'retail', 'version', 1))), 'accepted');
    perform pg_temp.expect(pg_temp.push(manager, 'chargement', jsonb_build_object(
        'session', jsonb_build_object('id', pg_temp.u('20'), 'session_date', '2026-12-13', 'created_at', '2026-12-13T07:00:00Z', 'version', 1),
        'row', jsonb_build_object('id', pg_temp.u('21'), 'session_id', pg_temp.u('20'), 'rep_id', rep_a,
                                  'created_at', '2026-12-13T07:00:00Z', 'version', 1),
        'items', jsonb_build_array(jsonb_build_object('id', pg_temp.u('22'), 'product_id', pg_temp.u('04'), 'quantity', 50,
                                                      'direction', 'vers_camion', 'product_name', 'Jus orange 1L',
                                                      'unit_type', 'pièce')))), 'accepted');
    -- The manager's own dépôt sale, payment and return (PD2)
    perform pg_temp.expect(pg_temp.push(manager, 'vente', jsonb_build_object(
        'row', pg_temp.vente('30', '10', 240, '{"source": "depot"}'),
        'items', jsonb_build_array(pg_temp.line('31', '04', 2, 120)))), 'accepted');
    perform pg_temp.expect(pg_temp.push(manager, 'client_payment', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('32'), 'client_id', pg_temp.u('10'), 'amount', 100, 'created_at', '2026-12-13T10:00:00Z',
        'version', 1))), 'accepted');
    perform pg_temp.expect(pg_temp.push(manager, 'retour_client', jsonb_build_object(
        'row', jsonb_build_object('id', pg_temp.u('33'), 'client_id', pg_temp.u('10'), 'vente_id', pg_temp.u('30'),
                                  'date', '2026-12-13', 'total', 120, 'emplacement', 'depot',
                                  'created_at', '2026-12-13T11:00:00Z', 'version', 1),
        'items', jsonb_build_array(pg_temp.line('34', '04', 1, 120) || jsonb_build_object('vente_item_id', pg_temp.u('31'))))),
        'accepted');

    -- Rep A's phone: a client they created, their tournée, a bon, an encaissement, a return, each with its stamp
    perform pg_temp.expect(pg_temp.push(rep_a, 'client', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('11'), 'name', 'Alimentation Amine', 'secteur_id', pg_temp.u('08'), 'version', 1))), 'accepted');
    perform pg_temp.expect(pg_temp.push(rep_a, 'tournee', jsonb_build_object(
        'row', jsonb_build_object('id', pg_temp.u('40'), 'nom', 'Centre', 'status', 'ouverte',
                                  'date_debut', '2026-12-13T08:00:00Z', 'created_at', '2026-12-13T08:00:00Z', 'version', 1),
        'clients', jsonb_build_array(jsonb_build_object('id', pg_temp.u('41'), 'client_id', pg_temp.u('10'), 'status', 'a_visiter')),
        'secteurs', jsonb_build_array(jsonb_build_object('id', pg_temp.u('42'), 'secteur_id', pg_temp.u('08'), 'secteur_name', 'Centre')),
        'stamps', jsonb_build_array(pg_temp.stamp('43', 'tournee_start', '40')))), 'accepted');
    perform pg_temp.expect(pg_temp.push(rep_a, 'vente', jsonb_build_object(
        'row', pg_temp.vente('50', '11', 280, jsonb_build_object('tournee_id', pg_temp.u('40'))),
        'items', jsonb_build_array(pg_temp.line('51', '04', 2, 120), pg_temp.line('52', '05', 1, 40)),
        'stamps', jsonb_build_array(pg_temp.stamp('53', 'bon', '50') || '{"lat": 36.19, "lng": 5.41, "accuracy_m": 12}'))),
        'accepted');
    perform pg_temp.expect(pg_temp.push(rep_a, 'client_payment', jsonb_build_object(
        'row', jsonb_build_object('id', pg_temp.u('54'), 'client_id', pg_temp.u('11'), 'amount', 200,
                                  'created_at', '2026-12-13T09:30:00Z', 'version', 1),
        'stamps', jsonb_build_array(pg_temp.stamp('55', 'encaissement', '54')))), 'accepted');
    perform pg_temp.expect(pg_temp.push(rep_a, 'retour_client', jsonb_build_object(
        'row', jsonb_build_object('id', pg_temp.u('56'), 'client_id', pg_temp.u('11'), 'vente_id', pg_temp.u('50'),
                                  'tournee_id', pg_temp.u('40'), 'date', '2026-12-13', 'total', 40,
                                  'emplacement', 'camion', 'created_at', '2026-12-13T09:40:00Z', 'version', 1),
        'items', jsonb_build_array(pg_temp.line('57', '05', 1, 40) || jsonb_build_object('vente_item_id', pg_temp.u('52'))),
        'stamps', jsonb_build_array(pg_temp.stamp('58', 'retour', '56')))), 'accepted');

    assert (select count(*) from public.products where business_id = a) = 2;
    assert (select count(*) from public.product_barcodes where business_id = a) = 1
       and (select count(*) from public.product_images where business_id = a) = 1;
    assert (select count(*) from public.vente_items where business_id = a and vente_id = pg_temp.u('50')::uuid) = 2;
    assert (select count(*) from public.trust_stamps where business_id = a) = 4;
    assert (select count(*) from public.tournee_clients where business_id = a) = 1;
    raise notice 'ok: each of the 13 kinds is accepted once: the catalogue, places, settings, clients and chargements from the manager; a rep''s client, tournée, bon, encaissement and return, with their lines and stamps';

    -- Whose each row is, from the server
    assert (select created_by = rep_a::uuid and rep_id = rep_a::uuid from public.ventes where id = pg_temp.u('50')::uuid);
    assert (select bool_and(rep_id = rep_a::uuid) from public.vente_items where vente_id = pg_temp.u('50')::uuid);
    assert (select created_by = manager::uuid and rep_id is null from public.ventes where id = pg_temp.u('30')::uuid);
    assert (select created_by = rep_a::uuid from public.clients where id = pg_temp.u('11')::uuid);
    assert (select origin_device_id = '5e0000ee-0000-4000-8000-0000000000a3' from public.ventes where id = pg_temp.u('50')::uuid);
    raise notice 'ok: the server writes who sent each document: created_by the sender, rep_id the rep (null for the manager''s own), the sender''s phone when the row names none';

    -- No cost reaches the server, whatever the phone sends
    assert not exists (select 1 from information_schema.columns where table_schema = 'public' and table_name = 'products'
                       and column_name in ('purchase_price', 'supplier_name'));
    assert (select rep_can_give_remise = false and rep_can_create_clients from public.business_settings_shared where business_id = a);
    raise notice 'ok: a purchase price or supplier sent with a product is dropped; the rep switches (PD4) are not the phone''s to set';
end $$;

-- ───────────── The camion is the server's ─────────────

do $$
declare
    a        uuid := '5e00000a-0000-4000-8000-00000000000a';
    manager  text := '5e000000-0000-4000-8000-0000000000a2';
    rep_a    uuid := '5e000000-0000-4000-8000-0000000000a3';
    camion   uuid;
begin
    select id into camion from public.stock_locations where business_id = a and kind = 'camion' and rep_id = rep_a;
    assert camion is not null and (select name from public.stock_locations where id = camion and business_id = a) = 'Camion Karim';
    assert (select camion_id = camion and rep_id = rep_a from public.chargements where id = pg_temp.u('21')::uuid);
    -- A second chargement for rep A: the same camion
    perform pg_temp.expect(pg_temp.push(manager, 'chargement', jsonb_build_object(
        'row', jsonb_build_object('id', pg_temp.u('23'), 'session_id', pg_temp.u('20'), 'rep_id', rep_a,
                                  'created_at', '2026-12-13T12:00:00Z', 'version', 1),
        'items', jsonb_build_array(jsonb_build_object('id', pg_temp.u('24'), 'product_id', pg_temp.u('05'), 'quantity', 10,
                                                      'direction', 'vers_depot', 'product_name', 'Eau 1.5L',
                                                      'unit_type', 'carton')))), 'accepted');
    assert (select count(*) from public.stock_locations where business_id = a and kind = 'camion') = 1;
    assert (select camion_id from public.chargements where id = pg_temp.u('23')::uuid) = camion;
    -- A chargement made before the pilot names no rep: it has no camion and is no rep's
    perform pg_temp.expect(pg_temp.push(manager, 'chargement', jsonb_build_object(
        'row', jsonb_build_object('id', pg_temp.u('25'), 'session_id', pg_temp.u('20'), 'created_at', '2026-11-01T07:00:00Z', 'version', 1))),
        'accepted');
    assert (select camion_id is null and rep_id is null from public.chargements where id = pg_temp.u('25')::uuid);
    -- A rep that is not one
    perform pg_temp.expect(pg_temp.push(manager, 'chargement', jsonb_build_object(
        'row', jsonb_build_object('id', pg_temp.u('26'), 'session_id', pg_temp.u('20'), 'rep_id', manager,
                                  'created_at', '2026-12-13T12:00:00Z', 'version', 1))), 'refused', 'unknown_rep');
    raise notice 'ok: a rep''s camion is created by the server on their first chargement, named after them; later chargements reuse it; one made before the pilot has none; a chargement for someone who is not a rep is refused';
end $$;

-- ───────────── The same document, sent again ─────────────

do $$
declare
    a       uuid := '5e00000a-0000-4000-8000-00000000000a';
    rep_a   text := '5e000000-0000-4000-8000-0000000000a3';
    doc     jsonb := jsonb_build_object(
        'row', pg_temp.vente('50', '11', 280, jsonb_build_object('tournee_id', pg_temp.u('40'))),
        'items', jsonb_build_array(pg_temp.line('51', '04', 2, 120), pg_temp.line('52', '05', 1, 40)),
        'stamps', jsonb_build_array(pg_temp.stamp('53', 'bon', '50') || '{"lat": 36.19, "lng": 5.41, "accuracy_m": 12}'));
    seq     bigint := (select server_seq from public.ventes where id = pg_temp.u('50')::uuid);
    changed jsonb;
begin
    perform pg_temp.expect(pg_temp.push(rep_a, 'vente', doc), 'duplicate');
    -- the same again, with its lines in another order and its numbers written differently
    perform pg_temp.expect(pg_temp.push(rep_a, 'vente', jsonb_set(doc, '{items}', jsonb_build_array(
        pg_temp.line('52', '05', 1.000, 40.00), pg_temp.line('51', '04', 2, 120)))), 'duplicate');
    assert (select count(*) from public.ventes where id = pg_temp.u('50')::uuid) = 1;
    assert (select count(*) from public.vente_items where vente_id = pg_temp.u('50')::uuid) = 2;
    assert (select server_seq from public.ventes where id = pg_temp.u('50')::uuid) = seq;
    raise notice 'ok: the same bon sent 3 times: one row, the same 2 lines, the same server number; duplicate twice';

    -- A changed copy of a rep's sent bon: the server keeps its own, and keeps the copy for the manager
    changed := jsonb_set(doc, '{items,0,quantity}', '5');
    perform pg_temp.expect(pg_temp.push(rep_a, 'vente', changed), 'conflict', 'locked');
    perform pg_temp.expect(pg_temp.push(rep_a, 'vente', jsonb_set(changed, '{row,version}', '2')), 'conflict', 'locked');
    assert (select quantity from public.vente_items where id = pg_temp.u('51')::uuid) = 2;
    assert (select server_seq from public.ventes where id = pg_temp.u('50')::uuid) = seq;
    assert (select count(*) from public.sync_conflicts where subject_uuid = pg_temp.u('50')::uuid and reason = 'locked') = 2;
    assert (select sent -> 'items' -> 0 ->> 'quantity' from public.sync_conflicts
            where subject_uuid = pg_temp.u('50')::uuid order by created_at, server_seq limit 1)::numeric = 5;
    -- Sent again, the same conflicting copy is not kept twice
    perform pg_temp.expect(pg_temp.push(rep_a, 'vente', changed), 'conflict', 'locked');
    assert (select count(*) from public.sync_conflicts where subject_uuid = pg_temp.u('50')::uuid) = 2;
    -- Nor can a rep delete a sent bon
    perform pg_temp.expect(pg_temp.push(rep_a, 'vente', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('50'), 'deleted_at', '2026-12-13T13:00:00Z'))), 'conflict', 'locked');
    assert (select deleted_at is null from public.ventes where id = pg_temp.u('50')::uuid);
    raise notice 'ok: a changed copy of a rep''s sent bon, or its delete, is a conflict (locked): the server''s copy is unchanged, the sent one kept once for the manager';
end $$;

-- ───────────── The manager's own documents stay editable (Q9); chargements do not ─────────────

do $$
declare
    a        uuid := '5e00000a-0000-4000-8000-00000000000a';
    owner    text := '5e000000-0000-4000-8000-0000000000a1';
    manager  text := '5e000000-0000-4000-8000-0000000000a2';
    answer   jsonb;
    seq      bigint := (select server_seq from public.ventes where id = pg_temp.u('30')::uuid);
begin
    -- Vente: 2 → 3 cartons, a new line, version 2
    answer := pg_temp.expect(pg_temp.push(manager, 'vente', jsonb_build_object(
        'row', pg_temp.vente('30', '10', 400, '{"source": "depot", "version": 2}'),
        'items', jsonb_build_array(pg_temp.line('31', '04', 3, 120), pg_temp.line('35', '05', 1, 40)))), 'accepted');
    assert (answer ->> 'version')::int = 2 and (answer ->> 'server_seq')::bigint > seq;
    assert (select total from public.ventes where id = pg_temp.u('30')::uuid) = 400;
    assert (select quantity from public.vente_items where id = pg_temp.u('31')::uuid) = 3;
    assert (select count(*) from private.document_history where subject_uuid = pg_temp.u('30')::uuid and reason = 'edited'
            and version = 1 and (content -> 'row' ->> 'total')::numeric = 240) = 1;
    -- Then one line removed, version 3: the line is kept, marked
    perform pg_temp.expect(pg_temp.push(manager, 'vente', jsonb_build_object(
        'row', pg_temp.vente('30', '10', 360, '{"source": "depot", "version": 3}'),
        'items', jsonb_build_array(pg_temp.line('31', '04', 3, 120)))), 'accepted');
    assert (select deleted_at is not null from public.vente_items where id = pg_temp.u('35')::uuid);
    -- An older version arriving late changes nothing
    perform pg_temp.expect(pg_temp.push(manager, 'vente', jsonb_build_object(
        'row', pg_temp.vente('30', '10', 240, '{"source": "depot", "version": 2}'),
        'items', jsonb_build_array(pg_temp.line('31', '04', 2, 120)))), 'conflict', 'stale_version');
    assert (select total from public.ventes where id = pg_temp.u('30')::uuid) = 360;
    -- Someone else, even the owner, does not edit the manager's document
    perform pg_temp.expect(pg_temp.push(owner, 'vente', jsonb_build_object(
        'row', pg_temp.vente('30', '10', 999, '{"source": "depot", "version": 9}'),
        'items', jsonb_build_array(pg_temp.line('31', '04', 1, 120)))), 'conflict', 'not_author');
    raise notice 'ok: the manager''s own vente, edited, is accepted as a new version: header and lines replaced, a removed line kept marked, the old copy in the history';
    raise notice 'ok: an older version arriving late is a conflict (stale_version); another user, even the owner, gets not_author';

    -- Payment and return, edited the same way
    perform pg_temp.expect(pg_temp.push(manager, 'client_payment', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('32'), 'client_id', pg_temp.u('10'), 'amount', 150, 'created_at', '2026-12-13T10:00:00Z',
        'version', 2))), 'accepted');
    assert (select amount from public.client_payments where id = pg_temp.u('32')::uuid) = 150;
    perform pg_temp.expect(pg_temp.push(manager, 'retour_client', jsonb_build_object(
        'row', jsonb_build_object('id', pg_temp.u('33'), 'client_id', pg_temp.u('10'), 'vente_id', pg_temp.u('30'),
                                  'date', '2026-12-13', 'total', 240, 'emplacement', 'depot',
                                  'created_at', '2026-12-13T11:00:00Z', 'version', 2),
        'items', jsonb_build_array(pg_temp.line('34', '04', 2, 120) || jsonb_build_object('vente_item_id', pg_temp.u('31'))))),
        'accepted');
    assert (select quantity from public.retour_client_items where id = pg_temp.u('34')::uuid) = 2;
    assert (select count(*) from private.document_history where subject_uuid in (pg_temp.u('32')::uuid, pg_temp.u('33')::uuid)) = 2;
    -- And deleted: marked, lines too, the last copy in the history
    answer := pg_temp.expect(pg_temp.push(manager, 'client_payment', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('32'), 'deleted_at', '2026-12-13T14:00:00Z'))), 'accepted');
    assert (select deleted_at is not null from public.client_payments where id = pg_temp.u('32')::uuid);
    assert (select count(*) from private.document_history where subject_uuid = pg_temp.u('32')::uuid and reason = 'deleted') = 1;
    perform pg_temp.expect(pg_temp.push(manager, 'client_payment', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('32'), 'deleted_at', '2026-12-13T14:00:00Z'))), 'duplicate');
    perform pg_temp.expect(pg_temp.push(manager, 'retour_client', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('33'), 'deleted_at', '2026-12-13T14:00:00Z'))), 'accepted');
    assert (select deleted_at is not null from public.retour_client_items where id = pg_temp.u('34')::uuid);
    raise notice 'ok: the manager''s payment and return, edited, are new versions; deleted, they are marked with their lines and their last copy kept; a second delete is a duplicate';

    -- A sent chargement is locked: changed or deleted, it is a conflict
    perform pg_temp.expect(pg_temp.push(manager, 'chargement', jsonb_build_object(
        'row', jsonb_build_object('id', pg_temp.u('21'), 'session_id', pg_temp.u('20'), 'rep_id', '5e000000-0000-4000-8000-0000000000a3',
                                  'created_at', '2026-12-13T07:00:00Z', 'version', 2),
        'items', jsonb_build_array(jsonb_build_object('id', pg_temp.u('22'), 'product_id', pg_temp.u('04'), 'quantity', 40,
                                                      'direction', 'vers_camion', 'product_name', 'Jus orange 1L',
                                                      'unit_type', 'pièce')))), 'conflict', 'locked');
    perform pg_temp.expect(pg_temp.push(manager, 'chargement', jsonb_build_object(
        'row', jsonb_build_object('id', pg_temp.u('21'), 'session_id', pg_temp.u('20'), 'rep_id', '5e000000-0000-4000-8000-0000000000a4',
                                  'created_at', '2026-12-13T07:00:00Z', 'version', 1),
        'items', jsonb_build_array(jsonb_build_object('id', pg_temp.u('22'), 'product_id', pg_temp.u('04'), 'quantity', 50,
                                                      'direction', 'vers_camion', 'product_name', 'Jus orange 1L',
                                                      'unit_type', 'pièce')))), 'conflict', 'locked');
    perform pg_temp.expect(pg_temp.push(manager, 'chargement', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('21'), 'deleted_at', '2026-12-13T14:00:00Z'))), 'conflict', 'locked');
    assert (select quantity from public.chargement_items where id = pg_temp.u('22')::uuid) = 50;
    assert (select deleted_at is null and rep_id = '5e000000-0000-4000-8000-0000000000a3' from public.chargements where id = pg_temp.u('21')::uuid);
    raise notice 'ok: a sent chargement, changed, given to another camion or deleted, is a conflict (locked): it is corrected by a new chargement or a déchargement';
end $$;

-- ───────────── A rep's tournée: its rep goes on writing it ─────────────

do $$
declare
    rep_a   text := '5e000000-0000-4000-8000-0000000000a3';
    rep_b   text := '5e000000-0000-4000-8000-0000000000a4';
    visited jsonb := jsonb_build_object(
        'row', jsonb_build_object('id', pg_temp.u('40'), 'nom', 'Centre', 'status', 'fermée',
                                  'date_debut', '2026-12-13T08:00:00Z', 'date_fin', '2026-12-13T16:00:00Z',
                                  'created_at', '2026-12-13T08:00:00Z', 'version', 3),
        'clients', jsonb_build_array(
            jsonb_build_object('id', pg_temp.u('41'), 'client_id', pg_temp.u('10'), 'status', 'visite',
                               'visited_at', '2026-12-13T09:00:00Z'),
            jsonb_build_object('id', pg_temp.u('44'), 'client_id', pg_temp.u('11'), 'status', 'visite', 'order_index', 1)),
        'secteurs', jsonb_build_array(jsonb_build_object('id', pg_temp.u('42'), 'secteur_id', pg_temp.u('08'), 'secteur_name', 'Centre')),
        'stamps', jsonb_build_array(pg_temp.stamp('43', 'tournee_start', '40'), pg_temp.stamp('45', 'visit', '41'),
                                    pg_temp.stamp('46', 'visit', '44'), pg_temp.stamp('47', 'tournee_close', '40')));
begin
    perform pg_temp.expect(pg_temp.push(rep_a, 'tournee', visited), 'accepted');
    assert (select status = 'fermée' and date_fin is not null from public.tournees where id = pg_temp.u('40')::uuid);
    assert (select count(*) from public.tournee_clients where tournee_id = pg_temp.u('40')::uuid and deleted_at is null) = 2;
    assert (select count(*) from public.trust_stamps where subject_uuid in (pg_temp.u('40')::uuid, pg_temp.u('41')::uuid, pg_temp.u('44')::uuid)) = 4;
    assert (select bool_and(rep_id = rep_a::uuid) from public.trust_stamps where kind = 'visit');
    perform pg_temp.expect(pg_temp.push(rep_a, 'tournee', visited), 'duplicate');
    raise notice 'ok: rep A''s tournée, visited and closed, is accepted as a new version, with its new visit and close stamps; sent again, a duplicate';

    -- A stamp is never rewritten
    perform pg_temp.expect(pg_temp.push(rep_a, 'tournee', jsonb_set(jsonb_set(visited, '{row,version}', '4'),
                                                                     '{stamps,0,wall_at}', '"2026-12-13T05:00:00Z"')),
                           'conflict', 'stamp_changed');
    assert (select wall_at from public.trust_stamps where id = pg_temp.u('43')::uuid) = '2026-12-13T09:00:00Z';
    -- A stamp naming another document, or of a kind the document does not carry
    perform pg_temp.expect(pg_temp.push(rep_a, 'client_payment', jsonb_build_object(
        'row', jsonb_build_object('id', pg_temp.u('60'), 'client_id', pg_temp.u('11'), 'amount', 10,
                                  'created_at', '2026-12-13T09:30:00Z', 'version', 1),
        'stamps', jsonb_build_array(pg_temp.stamp('61', 'encaissement', '54')))), 'refused', 'invalid_document');
    perform pg_temp.expect(pg_temp.push(rep_a, 'client_payment', jsonb_build_object(
        'row', jsonb_build_object('id', pg_temp.u('60'), 'client_id', pg_temp.u('11'), 'amount', 10,
                                  'created_at', '2026-12-13T09:30:00Z', 'version', 1),
        'stamps', jsonb_build_array(pg_temp.stamp('61', 'bon', '60')))), 'refused', 'invalid_document');
    -- Rep B does not write rep A's tournée
    perform pg_temp.expect(pg_temp.push(rep_b, 'tournee', jsonb_set(visited, '{row,version}', '9')), 'conflict', 'not_author');
    raise notice 'ok: a stamp already sent cannot be rewritten (stamp_changed); a stamp naming another document or of a foreign kind is refused; rep B cannot write rep A''s tournée';
end $$;

-- ───────────── What the phone must not choose ─────────────

do $$
declare
    a        uuid := '5e00000a-0000-4000-8000-00000000000a';
    b        uuid := '5e00000b-0000-4000-8000-00000000000b';
    manager  text := '5e000000-0000-4000-8000-0000000000a2';
    rep_a    text := '5e000000-0000-4000-8000-0000000000a3';
    rep_b    text := '5e000000-0000-4000-8000-0000000000a4';
begin
    perform pg_temp.expect(pg_temp.push(rep_a, 'vente', jsonb_build_object(
        'row', pg_temp.vente('62', '11', 120, jsonb_build_object('created_by', rep_b, 'rep_id', rep_b, 'business_id', b,
                                                                  'server_seq', 1, 'origin_device_id', '5e0000ee-0000-4000-8000-0000000000a3')),
        'items', jsonb_build_array(pg_temp.line('63', '04', 1, 120) || jsonb_build_object('rep_id', rep_b, 'vente_id', pg_temp.u('30'))))),
        'accepted');
    assert (select created_by = rep_a::uuid and rep_id = rep_a::uuid and business_id = a
            from public.ventes where id = pg_temp.u('62')::uuid);
    assert (select vente_id = pg_temp.u('62')::uuid and rep_id = rep_a::uuid from public.vente_items where id = pg_temp.u('63')::uuid);
    assert not exists (select 1 from public.ventes where business_id = b);
    -- A manager's forged rep_id on their own sale does not make it a rep's
    perform pg_temp.expect(pg_temp.push(manager, 'vente', jsonb_build_object(
        'row', pg_temp.vente('64', '10', 120, jsonb_build_object('source', 'depot', 'rep_id', rep_a)),
        'items', jsonb_build_array(pg_temp.line('65', '04', 1, 120)))), 'accepted');
    assert (select rep_id is null and created_by = manager::uuid from public.ventes where id = pg_temp.u('64')::uuid);
    raise notice 'ok: a forged created_by, rep_id, business or server number is replaced by the true one; a line always goes under the document it came with';

    -- A line uuid that is another document's is refused, and nothing is written
    perform pg_temp.expect(pg_temp.push(rep_b, 'vente', jsonb_build_object(
        'row', pg_temp.vente('66', '11', 120),
        'items', jsonb_build_array(pg_temp.line('51', '04', 1, 120)))), 'refused', 'invalid_document');
    assert not exists (select 1 from public.ventes where id = pg_temp.u('66')::uuid);
    assert (select vente_id = pg_temp.u('50')::uuid and rep_id = rep_a::uuid from public.vente_items where id = pg_temp.u('51')::uuid);
    raise notice 'ok: a line uuid that belongs to another document is refused, and nothing of the document is written';
end $$;

-- ───────────── Who may send what ─────────────

do $$
declare
    rep_a    text := '5e000000-0000-4000-8000-0000000000a3';
    removed  text := '5e000000-0000-4000-8000-0000000000a5';
    agent    text := '5e000000-0000-4000-8000-0000000000a6';
    other    text := '5e000000-0000-4000-8000-0000000000b1';
    kind     text;
begin
    foreach kind in array array['chargement', 'product', 'category', 'sous_categorie', 'marque', 'secteur', 'quartier', 'settings'] loop
        perform pg_temp.expect(pg_temp.push(rep_a, kind, jsonb_build_object('row', jsonb_build_object('id', pg_temp.u('70')))),
                               'refused', 'not_allowed');
    end loop;
    perform pg_temp.expect(pg_temp.push(agent, 'vente', jsonb_build_object('row', pg_temp.vente('70', '10', 1))), 'refused', 'not_allowed');
    perform pg_temp.expect(pg_temp.push(rep_a, 'purchase_order', jsonb_build_object('row', jsonb_build_object('id', pg_temp.u('70')))),
                           'refused', 'unknown_kind');
    raise notice 'ok: a rep''s chargement, catalogue row, place or settings is refused (not_allowed), as is anything from an agent; an unknown kind is refused';

    perform pg_temp.expect(pg_temp.push(removed, 'vente', jsonb_build_object('row', pg_temp.vente('70', '10', 1))), 'refused', 'not_member');
    perform pg_temp.expect(private.push_document(rep_a::uuid, '5e0000de-0000-4000-8000-0000000000a4', 'vente',
                                                 jsonb_build_object('row', pg_temp.vente('70', '10', 1))), 'refused', 'not_member');
    perform pg_temp.expect(private.push_document(rep_a::uuid, gen_random_uuid(), 'vente',
                                                 jsonb_build_object('row', pg_temp.vente('70', '10', 1))), 'refused', 'not_member');
    update public.devices set status = 'revoked' where id = '5e0000de-0000-4000-8000-0000000000a4';
    perform pg_temp.expect(pg_temp.push('5e000000-0000-4000-8000-0000000000a4', 'vente', jsonb_build_object('row', pg_temp.vente('70', '10', 1))),
                           'refused', 'not_member');
    update public.devices set status = 'active' where id = '5e0000de-0000-4000-8000-0000000000a4';
    -- Another business's member sends to their own business: the client it names is not there
    perform pg_temp.expect(pg_temp.push(other, 'vente', jsonb_build_object('row', pg_temp.vente('70', '10', 1))),
                           'retry_later', 'unknown_reference');
    raise notice 'ok: a removed member, another user''s phone, an unknown or revoked phone are refused (not_member); a document goes only to the sender''s own business';

    -- Clients: a rep changes only the phone, address, GPS, photo and note, and deletes none
    perform pg_temp.expect(pg_temp.push(rep_a, 'client', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('10'), 'name', 'Renommé par le vendeur', 'phone', '0661 00 00 00', 'latitude', 36.2, 'longitude', 5.4,
        'customer_type', 'wholesale', 'version', 2))), 'accepted');
    assert (select name = 'Supérette Nour' and customer_type = 'retail' and phone = '0661 00 00 00' and latitude = 36.2
                   and version = 2 from public.clients where id = pg_temp.u('10')::uuid);
    perform pg_temp.expect(pg_temp.push(rep_a, 'client', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('10'), 'name', 'Autre nom', 'phone', '0661 00 00 00', 'latitude', 36.2, 'longitude', 5.4,
        'version', 2))), 'duplicate');
    perform pg_temp.expect(pg_temp.push(rep_a, 'client', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('10'), 'deleted_at', '2026-12-13T15:00:00Z'))), 'refused', 'not_allowed');
    raise notice 'ok: a rep''s edit of a client changes only its phone, address, GPS, photo and note; a rep cannot delete a client';
end $$;

-- ───────────── Master data: the last write wins, an old copy does not ─────────────

do $$
declare
    manager  text := '5e000000-0000-4000-8000-0000000000a2';
    seq      bigint;
begin
    perform pg_temp.expect(pg_temp.push(manager, 'product', jsonb_build_object(
        'row', jsonb_build_object('id', pg_temp.u('04'), 'name', 'Jus orange 1L', 'selling_price', 130,
                                  'unit_type', 'pièce', 'category_id', pg_temp.u('01'), 'marque_id', pg_temp.u('03'), 'version', 2),
        'barcodes', jsonb_build_array(jsonb_build_object('id', pg_temp.u('06'), 'code', '6130000000017', 'position', 0),
                                      jsonb_build_object('id', pg_temp.u('0b'), 'code', '6130000000024', 'position', 1)),
        'images', '[]'::jsonb)), 'accepted');
    assert (select selling_price from public.products where id = pg_temp.u('04')::uuid) = 130;
    assert (select count(*) from public.product_barcodes where product_id = pg_temp.u('04')::uuid and deleted_at is null) = 2;
    assert (select deleted_at is not null from public.product_images where id = pg_temp.u('07')::uuid);
    seq := (select server_seq from public.products where id = pg_temp.u('04')::uuid);
    -- A copy older than the server's (a restored backup) changes nothing
    perform pg_temp.expect(pg_temp.push(manager, 'product', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('04'), 'name', 'Jus orange 1L', 'selling_price', 120, 'unit_type', 'pièce', 'version', 1))),
        'conflict', 'stale_version');
    assert (select selling_price = 130 and server_seq = seq from public.products where id = pg_temp.u('04')::uuid);
    -- Deleted then restored (the Corbeille)
    perform pg_temp.expect(pg_temp.push(manager, 'marque', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('03'), 'deleted_at', '2026-12-13T15:00:00Z'))), 'accepted');
    assert (select deleted_at is not null from public.marques where id = pg_temp.u('03')::uuid);
    perform pg_temp.expect(pg_temp.push(manager, 'marque', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('03'), 'name', 'Ifri', 'version', 2))), 'accepted');
    assert (select deleted_at is null from public.marques where id = pg_temp.u('03')::uuid);
    -- A delete of what the server never had: nothing to do
    perform pg_temp.expect(pg_temp.push(manager, 'secteur', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('7f'), 'deleted_at', '2026-12-13T15:00:00Z'))), 'duplicate');
    raise notice 'ok: a product''s new price and codes replace the old (a removed photo kept, marked); an older copy is a conflict (stale_version); a delete marks it, a restore brings it back';
end $$;

-- ───────────── Order: what the server does not hold yet ─────────────

do $$
declare
    rep_a  text := '5e000000-0000-4000-8000-0000000000a3';
    sale   jsonb := jsonb_build_object('row', pg_temp.vente('80', '12', 120),
                                       'items', jsonb_build_array(pg_temp.line('81', '04', 1, 120)),
                                       'stamps', jsonb_build_array(pg_temp.stamp('82', 'bon', '80')));
    answer jsonb;
begin
    answer := pg_temp.expect(pg_temp.push(rep_a, 'vente', sale), 'retry_later', 'unknown_reference');
    assert answer ->> 'detail' = 'client_id', answer::text;
    assert not exists (select 1 from public.ventes where id = pg_temp.u('80')::uuid)
       and not exists (select 1 from public.trust_stamps where id = pg_temp.u('82')::uuid);
    perform pg_temp.expect(pg_temp.push(rep_a, 'client', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('12'), 'name', 'Kiosque Ryad', 'version', 1))), 'accepted');
    perform pg_temp.expect(pg_temp.push(rep_a, 'vente', sale), 'accepted');
    -- An unknown product: its line names it
    answer := pg_temp.expect(pg_temp.push(rep_a, 'vente', jsonb_build_object('row', pg_temp.vente('83', '12', 120),
        'items', jsonb_build_array(pg_temp.line('84', '9f', 1, 120)))), 'retry_later', 'unknown_reference');
    assert answer ->> 'detail' = 'product_id', answer::text;
    raise notice 'ok: a bon naming a client the server does not hold yet answers retry_later (unknown_reference: client_id), and is accepted once the client is sent';
end $$;

-- ───────────── Flags, not refusals ─────────────

do $$
declare
    a      uuid := '5e00000a-0000-4000-8000-00000000000a';
    rep_a  text := '5e000000-0000-4000-8000-0000000000a3';
    rep_b  text := '5e000000-0000-4000-8000-0000000000a4';
    answer jsonb;
    flags  bigint;
    conflicts bigint;
begin
    -- The product is at 130 now; rep A's phone still had 120, and gave a remise
    answer := pg_temp.expect(pg_temp.push(rep_a, 'vente', jsonb_build_object(
        'row', pg_temp.vente('85', '11', 220, '{"remise": 20, "remise_pct": 8.33}'),
        'items', jsonb_build_array(pg_temp.line('86', '04', 2, 120)))), 'accepted');
    assert answer -> 'flags' = '["price_differs", "remise"]'::jsonb, answer::text;
    assert (select detail -> 'lines' -> 0 ->> 'selling_price' from public.document_flags
            where subject_uuid = pg_temp.u('85')::uuid and flag = 'price_differs')::numeric = 130;
    -- Rep B's phone numbers a bon as rep A's did
    answer := pg_temp.expect(pg_temp.push(rep_b, 'vente', jsonb_build_object(
        'row', pg_temp.vente('87', '11', 130, jsonb_build_object('numero', 'V-6DED-000085')),
        'items', jsonb_build_array(pg_temp.line('88', '04', 1, 130)))), 'accepted');
    assert answer -> 'flags' = '["duplicate_numero"]'::jsonb, answer::text;
    assert (select rep_id from public.document_flags where subject_uuid = pg_temp.u('87')::uuid) = rep_b::uuid;
    -- The manager turns client creation off for reps; a rep's new client is still taken, flagged
    update public.business_settings_shared set rep_can_create_clients = false where business_id = a;
    answer := pg_temp.expect(pg_temp.push(rep_b, 'client', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('13'), 'name', 'Épicerie du coin', 'version', 1))), 'accepted');
    assert answer -> 'flags' = '["client_not_allowed"]'::jsonb, answer::text;
    update public.business_settings_shared set rep_can_create_clients = true where business_id = a;
    -- The manager's own sale at another price: no flag
    answer := pg_temp.expect(pg_temp.push('5e000000-0000-4000-8000-0000000000a2', 'vente', jsonb_build_object(
        'row', pg_temp.vente('89', '10', 100, '{"source": "depot"}'),
        'items', jsonb_build_array(pg_temp.line('8a', '04', 1, 100)))), 'accepted');
    assert answer -> 'flags' = '[]'::jsonb, answer::text;
    raise notice 'ok: a rep''s price that differs from the product''s, a rep''s remise, a numero two bons share and a client a rep may not create are accepted and flagged for the manager; the manager''s own prices are not flagged';

    -- Reps do not read the flags or the conflicts; the manager reads them all
    flags := (select count(*) from public.document_flags where business_id = a);
    conflicts := (select count(*) from public.sync_conflicts where business_id = a);
    assert flags >= 4 and conflicts >= 4;
    perform pg_temp.as_user(rep_a::uuid);
    assert (select count(*) from public.document_flags) = 0 and (select count(*) from public.sync_conflicts) = 0;
    perform pg_temp.as_user('5e000000-0000-4000-8000-0000000000a2');
    assert (select count(*) from public.document_flags) = flags and (select count(*) from public.sync_conflicts) = conflicts;
    perform pg_temp.as_postgres();
    raise notice 'ok: the manager reads the flags and the conflicting copies; reps read neither';
end $$;

-- ───────────── All or nothing, and the limits ─────────────

do $$
declare
    rep_a  text := '5e000000-0000-4000-8000-0000000000a3';
    answer jsonb;
    many   jsonb;
begin
    -- The second line is refused by the table: nothing of the bon stays, not its first line, not its stamp
    answer := pg_temp.expect(pg_temp.push(rep_a, 'vente', jsonb_build_object(
        'row', pg_temp.vente('90', '11', 120),
        'items', jsonb_build_array(pg_temp.line('91', '04', 1, 120), pg_temp.line('92', '04', 0, 120)),
        'stamps', jsonb_build_array(pg_temp.stamp('93', 'bon', '90')))), 'refused', 'invalid_value');
    assert answer ->> 'detail' = 'vente_items_quantity_check', answer::text;
    assert not exists (select 1 from public.ventes where id = pg_temp.u('90')::uuid)
       and not exists (select 1 from public.vente_items where id = pg_temp.u('91')::uuid)
       and not exists (select 1 from public.trust_stamps where id = pg_temp.u('93')::uuid);
    raise notice 'ok: a bon whose second line fails leaves nothing behind: no header, no first line, no stamp';

    -- 301 lines
    many := (select jsonb_agg(jsonb_build_object('id', gen_random_uuid(), 'product_id', pg_temp.u('04'),
                                                 'product_name', 'Jus', 'unit_type', 'pièce', 'quantity', 1,
                                                 'unit_price', 130, 'total_price', 130))
             from generate_series(1, 301));
    perform pg_temp.expect(pg_temp.push(rep_a, 'vente', jsonb_build_object('row', pg_temp.vente('94', '11', 39130),
                                                                            'items', many)), 'refused', 'too_many_lines');
    perform pg_temp.expect(pg_temp.push(rep_a, 'vente', jsonb_build_object('row', pg_temp.vente('94', '11', 38000),
                                                                            'items', many - 300)), 'accepted');
    -- No uuid, a broken one, a date that is not one, a name too long
    perform pg_temp.expect(pg_temp.push(rep_a, 'vente', '{"row": {"total": 1}}'), 'refused', 'invalid_document');
    perform pg_temp.expect(pg_temp.push(rep_a, 'vente', jsonb_build_object('row', pg_temp.vente('95', '11', 1),
        'items', jsonb_build_array(pg_temp.line('96', '04', 1, 1) || '{"id": "not-a-uuid"}'))), 'refused', 'invalid_document');
    perform pg_temp.expect(pg_temp.push(rep_a, 'vente', jsonb_build_object('row', pg_temp.vente('95', '11', 1, '{"created_at": "hier"}'))),
                           'refused', 'invalid_value');
    perform pg_temp.expect(pg_temp.push(rep_a, 'client', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('14'), 'name', repeat('x', 201), 'version', 1))), 'refused', 'invalid_value');
    raise notice 'ok: 301 lines are refused (too_many_lines), 300 are taken; a document without a uuid, a line with a broken one, a date that is not one or a name over 200 characters is refused';
end $$;

-- ───────────── Fenced ─────────────

do $$
begin
    perform pg_temp.as_user('5e000000-0000-4000-8000-0000000000a1');
    begin
        perform private.push_document('5e000000-0000-4000-8000-0000000000a1', '5e0000de-0000-4000-8000-0000000000a1', 'vente', '{}');
        raise exception 'a signed-in owner ran push_document';
    exception when insufficient_privilege then null;
    end;
    begin
        perform private.camion_of('5e00000a-0000-4000-8000-00000000000a', '5e000000-0000-4000-8000-0000000000a4');
        raise exception 'a signed-in owner created a camion';
    exception when insufficient_privilege then null;
    end;
    begin
        perform count(*) from private.document_history;
        raise exception 'a signed-in owner read the history';
    exception when insufficient_privilege then null;
    end;
    perform pg_temp.as_anon();
    begin
        perform private.push_document('5e000000-0000-4000-8000-0000000000a1', '5e0000de-0000-4000-8000-0000000000a1', 'vente', '{}');
        raise exception 'anon ran push_document';
    exception when insufficient_privilege then null;
    end;
    perform pg_temp.as_postgres();
    raise notice 'ok: only the Edge Function''s connection runs push_document and camion_of; no signed-in user, not even the owner, nor anon, and no one reads the history';
end $$;

-- The two test businesses go, and their people
delete from public.businesses where id in ('5e00000a-0000-4000-8000-00000000000a', '5e00000b-0000-4000-8000-00000000000b');
delete from auth.users where id::text like '5e000000-%';
