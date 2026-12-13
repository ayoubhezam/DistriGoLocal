-- Costs never leave the manager's phone, not even to the server (docs/sync_plan.md §12.2). Included by the pilot
-- tests that check it: \ir cost_columns.sql
--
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
