-- P2.6's client debts (public.client_debts, supabase/pilot/migrations/20261213220000_pilot_debts_times.sql), on a
-- plain PostgreSQL: run.sh. The documents go in through private.push_document, as the phones will send them.
-- Every check prints "ok: …"; the first failure stops the script.

\set ON_ERROR_STOP on
set client_min_messages = notice;
\ir as_user.sql

-- ── People and their phones ──
-- Business A: owner a1, manager a2, rep A a3, rep B a4. Business B: owner b1
insert into auth.users (id) values
    ('6d000000-0000-4000-8000-0000000000a1'), ('6d000000-0000-4000-8000-0000000000a2'),
    ('6d000000-0000-4000-8000-0000000000a3'), ('6d000000-0000-4000-8000-0000000000a4'),
    ('6d000000-0000-4000-8000-0000000000b1');
insert into public.businesses (id, name) values
    ('6d00000a-0000-4000-8000-00000000000a', 'Distribution Pilote'),
    ('6d00000b-0000-4000-8000-00000000000b', 'Autre Distribution');
insert into public.memberships (business_id, user_id, role, status) values
    ('6d00000a-0000-4000-8000-00000000000a', '6d000000-0000-4000-8000-0000000000a1', 'owner', 'active'),
    ('6d00000a-0000-4000-8000-00000000000a', '6d000000-0000-4000-8000-0000000000a2', 'manager', 'active'),
    ('6d00000a-0000-4000-8000-00000000000a', '6d000000-0000-4000-8000-0000000000a3', 'rep', 'active'),
    ('6d00000a-0000-4000-8000-00000000000a', '6d000000-0000-4000-8000-0000000000a4', 'rep', 'active'),
    ('6d00000b-0000-4000-8000-00000000000b', '6d000000-0000-4000-8000-0000000000b1', 'owner', 'active');
insert into public.devices (id, business_id, user_id, installation_id, key_hash, key_spki)
select ('6d0000de-0000-4000-8000-0000000000' || right(u.id::text, 2))::uuid,
       case when right(u.id::text, 2) = 'b1' then '6d00000b-0000-4000-8000-00000000000b'::uuid
            else '6d00000a-0000-4000-8000-00000000000a'::uuid end,
       u.id, ('6d0000ee-0000-4000-8000-0000000000' || right(u.id::text, 2))::uuid, 'key-' || u.id, '\x00'
from auth.users u where u.id::text like '6d000000-%';

-- The documents' uuids: d0…<two hex digits>
create function pg_temp.u(p_n text) returns uuid language sql immutable as $$
    select ('d0000000-0000-4000-8000-0000000000' || p_n)::uuid
$$;

-- Sends one document from a user's phone (a1, a2, a3, a4); fails unless the answer is p_status
create function pg_temp.push(p_who text, p_kind text, p_doc jsonb, p_status text default 'accepted') returns void
language plpgsql as $$
declare
    v_answer jsonb := private.push_document(('6d000000-0000-4000-8000-0000000000' || p_who)::uuid,
                                            ('6d0000de-0000-4000-8000-0000000000' || p_who)::uuid, p_kind, p_doc);
begin
    if v_answer ->> 'status' <> p_status then
        raise exception 'expected %, got %', p_status, v_answer;
    end if;
end
$$;

-- A sale of one line: total, paid
create function pg_temp.vente(p_id text, p_client text, p_total numeric, p_paid numeric, p_line text,
                              p_version int default 1, p_extra jsonb default '{}') returns jsonb
language sql immutable as $$
    select jsonb_build_object(
        'row', jsonb_build_object('id', pg_temp.u(p_id), 'client_id', pg_temp.u(p_client), 'source', 'depot',
                                  'total', p_total, 'montant_paye', p_paid, 'status', 'pending',
                                  'created_at', '2026-12-13T09:00:00Z', 'version', p_version) || p_extra,
        'items', jsonb_build_array(jsonb_build_object('id', pg_temp.u(p_line), 'product_id', pg_temp.u('01'),
                                                      'product_name', 'Jus orange 1L', 'unit_type', 'pièce',
                                                      'quantity', 1, 'unit_price', p_total, 'total_price', p_total)))
$$;

create function pg_temp.payment(p_id text, p_client text, p_amount numeric) returns jsonb language sql immutable as $$
    select jsonb_build_object('row', jsonb_build_object('id', pg_temp.u(p_id), 'client_id', pg_temp.u(p_client),
                                                        'amount', p_amount, 'created_at', '2026-12-13T10:00:00Z', 'version', 1))
$$;

-- The phone's own formula (ClientDao.recomputeBalanceOnly), written as Room has it, over the server's tables: a
-- document deleted on the server is gone on the phone
create function pg_temp.phone_balances(p_business uuid) returns table (client_id uuid, balance numeric)
language sql stable as $$
    select c.id,
          (select coalesce(sum(total), 0.0) - coalesce(sum(montant_paye), 0.0)
             from public.ventes          where business_id = p_business and client_id = c.id and deleted_at is null)
        - (select coalesce(sum(amount), 0.0)
             from public.client_payments where business_id = p_business and client_id = c.id and deleted_at is null)
        - (select coalesce(sum(total), 0.0)
             from public.retour_client   where business_id = p_business and client_id = c.id and deleted_at is null)
    from public.clients c where c.business_id = p_business
$$;

-- What a phone of business A gets since p_since, as the owner's: "C1 900, C2 250" (clients 10, 11, 12 named C1–C3)
create function pg_temp.debts(p_since bigint default 0) returns text language plpgsql as $$
declare
    v_text text;
begin
    perform pg_temp.as_user('6d000000-0000-4000-8000-0000000000a1');
    select string_agg('C' || (('x' || right(d.client_id::text, 2))::bit(8)::int - 15) || ' ' || d.balance::text, ', '
                      order by d.client_id)
    into v_text
    from public.client_debts('6d00000a-0000-4000-8000-00000000000a', p_since) d;
    perform pg_temp.as_postgres();
    return coalesce(v_text, 'nothing');
end
$$;

create function pg_temp.cursor() returns bigint language plpgsql as $$
declare
    v_seq bigint;
begin
    perform pg_temp.as_user('6d000000-0000-4000-8000-0000000000a1');
    select max(d.server_seq) into v_seq from public.client_debts('6d00000a-0000-4000-8000-00000000000a') d;
    perform pg_temp.as_postgres();
    return v_seq;
end
$$;

-- ── The figure ──
do $$
declare
    mismatches bigint;
begin
    -- The manager's catalogue and clients; C3 never buys
    perform pg_temp.push('a2', 'product', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('01'), 'name', 'Jus orange 1L', 'selling_price', 100, 'unit_type', 'pièce', 'version', 1)));
    perform pg_temp.push('a2', 'client', jsonb_build_object('row', jsonb_build_object('id', pg_temp.u('10'), 'name', 'Supérette Nour', 'version', 1)));
    perform pg_temp.push('a2', 'client', jsonb_build_object('row', jsonb_build_object('id', pg_temp.u('11'), 'name', 'Alimentation Amine', 'version', 1)));
    perform pg_temp.push('a2', 'client', jsonb_build_object('row', jsonb_build_object('id', pg_temp.u('12'), 'name', 'Épicerie du Parc', 'version', 1)));
    assert pg_temp.debts() = 'C1 0.00, C2 0.00, C3 0.00', pg_temp.debts();

    -- C1: the manager's dépôt sale on credit (1 000, 200 paid), rep A's bon (500, nothing paid), rep A's encaissement
    -- (300), the manager's return (100). C2: rep B's two bons, one paid (400), one not (250)
    perform pg_temp.push('a2', 'vente', pg_temp.vente('20', '10', 1000, 200, '21'));
    perform pg_temp.push('a3', 'vente', pg_temp.vente('22', '10', 500, 0, '23', 1, '{"source": "camion"}'));
    perform pg_temp.push('a3', 'client_payment', pg_temp.payment('24', '10', 300));
    perform pg_temp.push('a2', 'retour_client', jsonb_build_object(
        'row', jsonb_build_object('id', pg_temp.u('25'), 'client_id', pg_temp.u('10'), 'date', '2026-12-13', 'total', 100,
                                  'emplacement', 'depot', 'created_at', '2026-12-13T11:00:00Z', 'version', 1),
        'items', jsonb_build_array(jsonb_build_object('id', pg_temp.u('26'), 'product_id', pg_temp.u('01'),
                                                      'product_name', 'Jus orange 1L', 'unit_type', 'pièce',
                                                      'quantity', 1, 'unit_price', 100, 'total_price', 100))));
    perform pg_temp.push('a4', 'vente', pg_temp.vente('27', '11', 400, 400, '28', 1, '{"source": "camion"}'));
    perform pg_temp.push('a4', 'vente', pg_temp.vente('29', '11', 250, 0, '2a', 1, '{"source": "camion"}'));

    assert pg_temp.debts() = 'C1 900.00, C2 250.00, C3 0.00', pg_temp.debts();
    perform pg_temp.as_user('6d000000-0000-4000-8000-0000000000a1');
    select count(*) into mismatches
    from pg_temp.phone_balances('6d00000a-0000-4000-8000-00000000000a') f
    full join public.client_debts('6d00000a-0000-4000-8000-00000000000a') d using (client_id)
    where f.balance is distinct from d.balance;
    perform pg_temp.as_postgres();
    assert mismatches = 0;
    raise notice 'ok: each client''s debt is the phone''s own formula on the same documents (900 = 800 on credit at the dépôt + 500 by rep A - 300 paid - 100 returned), the manager''s and every rep''s counted; a client who never bought is at 0';
end $$;

-- ── What changed, and only that ──
do $$
declare
    seen bigint := pg_temp.cursor();
begin
    assert pg_temp.debts(seen) = 'nothing';

    -- The manager's sale, edited: 600 paid now
    perform pg_temp.push('a2', 'vente', pg_temp.vente('20', '10', 1000, 600, '21', 2));
    assert pg_temp.debts(seen) = 'C1 500.00', pg_temp.debts(seen);
    seen := pg_temp.cursor();
    -- ... then moved to C3: both clients change
    perform pg_temp.push('a2', 'vente', pg_temp.vente('20', '12', 1000, 600, '21', 3));
    assert pg_temp.debts(seen) = 'C1 100.00, C3 400.00', pg_temp.debts(seen);
    seen := pg_temp.cursor();
    -- The manager's return, deleted: it no longer counts
    perform pg_temp.push('a2', 'retour_client', jsonb_build_object('row', jsonb_build_object(
        'id', pg_temp.u('25'), 'deleted_at', '2026-12-13T14:00:00Z')));
    assert pg_temp.debts(seen) = 'C1 200.00', pg_temp.debts(seen);
    seen := pg_temp.cursor();
    -- An edit the debt does not see (the sale's number): nothing to send
    perform pg_temp.push('a2', 'vente', pg_temp.vente('20', '12', 1000, 600, '21', 4, '{"numero": "V-0042"}'));
    assert pg_temp.debts(seen) = 'nothing', pg_temp.debts(seen);
    assert pg_temp.debts() = 'C1 200.00, C2 250.00, C3 400.00', pg_temp.debts();
    raise notice 'ok: asked with the last number it got, a phone receives only the debts that changed: a sale edited, a sale moved to another client (both), a return deleted; an edit that leaves the debt as it was sends nothing';

    -- In pages, oldest first: a phone asks again from the last number until fewer come back
    perform pg_temp.as_user('6d000000-0000-4000-8000-0000000000a3');
    assert (select count(*) from public.client_debts('6d00000a-0000-4000-8000-00000000000a', 0, 2)) = 2;
    assert (select count(*) from public.client_debts('6d00000a-0000-4000-8000-00000000000a',
            (select max(d.server_seq) from public.client_debts('6d00000a-0000-4000-8000-00000000000a', 0, 2) d), 2)) = 1;
    perform pg_temp.as_postgres();
    raise notice 'ok: the debts come in pages, oldest first, and the next page starts after the last number';
end $$;

-- ── Who reads it ──
do $$
begin
    -- Rep A gets every client's figure, rep B's client C2 included (PD3), and none of the documents behind C2's
    perform pg_temp.as_user('6d000000-0000-4000-8000-0000000000a3');
    assert (select count(*) from public.client_debts('6d00000a-0000-4000-8000-00000000000a')) = 3;
    assert (select balance from public.client_debts('6d00000a-0000-4000-8000-00000000000a') where client_id = pg_temp.u('11')) = 250;
    assert (select count(*) from public.ventes where client_id = pg_temp.u('11')) = 0;
    begin
        perform count(*) from private.client_balances;
        raise exception 'a rep read the debts table';
    exception when insufficient_privilege then null;
    end;
    -- Another business's owner, and no one signed in
    perform pg_temp.as_user('6d000000-0000-4000-8000-0000000000b1');
    begin
        perform count(*) from public.client_debts('6d00000a-0000-4000-8000-00000000000a');
        raise exception 'another business''s owner read the debts';
    exception when insufficient_privilege then null;
    end;
    perform pg_temp.as_anon();
    begin
        perform count(*) from public.client_debts('6d00000a-0000-4000-8000-00000000000a');
        raise exception 'anon read the debts';
    exception when insufficient_privilege then null;
    end;
    perform pg_temp.as_postgres();
    raise notice 'ok: a rep reads every client''s debt (rep B''s client too) and no row of the documents behind it; another business''s member and anon read nothing';
end $$;

-- ── Two uploads at once ──
-- The first upload's transaction is held open while a second one, started after it, tries to commit. Returns what a
-- phone gets, asking once in between and once after both, from the number it had before.
create extension if not exists dblink with schema extensions;
create function pg_temp.race(p_first jsonb, p_second jsonb, p_second_id uuid) returns text language plpgsql as $$
declare
    v_link    text := format('host=localhost port=%s dbname=%s user=postgres', current_setting('port'), current_database());
    v_send    text := 'select private.push_document(''6d000000-0000-4000-8000-0000000000a2'', '
                      '''6d0000de-0000-4000-8000-0000000000a2'', ''client_payment'', %L)::text';
    v_seen    bigint := pg_temp.cursor();
    v_waited  boolean := false;
begin
    perform extensions.dblink_connect('first', v_link);
    perform extensions.dblink_connect('second', v_link);
    perform extensions.dblink_exec('first', 'begin');
    perform * from extensions.dblink('first', format(v_send, p_first::text)) as t(answer text);
    perform extensions.dblink_send_query('second', format(v_send, p_second::text));
    for i in 1..80 loop
        perform pg_stat_clear_snapshot();
        if exists (select 1 from pg_stat_activity a where a.wait_event_type = 'Lock' and a.wait_event = 'advisory'
                   and a.query like '%' || p_second_id || '%') then
            v_waited := true;
            exit;
        end if;
        perform pg_sleep(0.025);
    end loop;
    -- A phone asks now, while the first is still open
    perform pg_temp.as_user('6d000000-0000-4000-8000-0000000000a1');
    v_seen := coalesce((select max(d.server_seq) from public.client_debts('6d00000a-0000-4000-8000-00000000000a', v_seen) d), v_seen);
    perform pg_temp.as_postgres();
    perform extensions.dblink_exec('first', 'commit');
    perform * from extensions.dblink_get_result('second') as t(answer text);
    perform extensions.dblink_disconnect('first');
    perform extensions.dblink_disconnect('second');
    return pg_temp.debts(v_seen) || case when v_waited then '' else ' (the second did not wait)' end;
end
$$;

do $$
declare
    got text;
begin
    -- Two clients: were the second let through, the phone would get its number, larger than the first's, and later
    -- ask past the first
    got := pg_temp.race(pg_temp.payment('30', '10', 50), pg_temp.payment('31', '11', 70), pg_temp.u('31'));
    assert got = 'C1 150.00, C2 180.00', got;
    -- One client: the second counts the first's payment, which it could not see before the first ended
    got := pg_temp.race(pg_temp.payment('32', '12', 30), pg_temp.payment('33', '12', 20), pg_temp.u('33'));
    assert got = 'C3 350.00', got;
    raise notice 'ok: two uploads at once: the second waits for the first to end, so a phone asking in between misses neither client''s new debt, and one client''s debt counts both';
end $$;
drop extension dblink;

-- The two test businesses go, their debts with them, and their people
delete from public.businesses where id in ('6d00000a-0000-4000-8000-00000000000a', '6d00000b-0000-4000-8000-00000000000b');
do $$ begin
    assert (select count(*) from private.client_balances where business_id = '6d00000a-0000-4000-8000-00000000000a') = 0;
end $$;
delete from auth.users where id::text like '6d000000-%';
