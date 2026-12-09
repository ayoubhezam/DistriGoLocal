-- A business's newest code reopens it on a new phone, as its key does (docs/activation_codes.md, owner 2026-12-09).
--
-- Before: only the key (the code that created the business) brought it to a new phone; a renewal code was spent.
-- A merchant who had renewed and then lost the phone typed the code on hand, the newest, and was refused, and an
-- e-mail account that paid with a code had no key at all. Now the code a business used last opens it too, whether
-- it is a renewal or the key itself; older renewal codes stay refused (code_used), so a code passed on to someone
-- else stops working once the merchant renews.
--
-- "Newest": the business's used code with the latest redeemed_at (then the greatest id, so exactly one), revoked
-- ones counted: revoking the newest code does not bring an older one back. The usual seat rules follow, in
-- license-activate: one phone, 3 transfers per 30 days; and the attempt limits before it, unchanged.
--
-- « Saisir un code » (renew_with_code) is unchanged: a used code, key or renewal, adds no days twice.

-- A code bringing its business to this account: an owner membership, and the business's other anonymous members
-- without an active phone leave it, their sessions gone with their old phones. What redeem_code's key branch did.
create function private.join_with_code(p_business uuid, p_user uuid) returns jsonb
language plpgsql security definer set search_path = '' as $$
begin
    insert into public.memberships (business_id, user_id, role) values (p_business, p_user, 'owner')
    on conflict (business_id, user_id) do update set status = 'active';
    update public.memberships m set status = 'removed'
    where m.business_id = p_business and m.user_id <> p_user and m.status = 'active'
      and exists (select 1 from auth.users u where u.id = m.user_id and u.is_anonymous)
      and not exists (select 1 from public.devices d
                      where d.user_id = m.user_id and d.business_id = m.business_id and d.status = 'active');
    return jsonb_build_object('status', 'joined', 'business_id', p_business);
end
$$;

-- Whether p_code is its business's newest used code.
create function private.is_newest_code(p_code private.activation_codes) returns boolean
language sql stable security definer set search_path = '' as $$
    select not exists (
        select 1 from private.activation_codes n
        where n.business_id = p_code.business_id and n.use is not null and n.id <> p_code.id
          and (n.redeemed_at, n.id) > (p_code.redeemed_at, p_code.id))
$$;

-- The code an activation brings (license-activate's activation_code), in its transaction. Returns
--   created  {business_id, plan, days}  a new code: the business is made with it, and the code is its key
--   joined   {business_id}              the business's key, or its newest code: its business, on this phone too
--   renewed  {business_id, valid_to}    a new code for an account that already has a business: time added
--   code_needs_business                 a new code without a company, and none given: ask its name and phone
--   code_used                           an older renewal code: a newer one has replaced it
--   bad_code, code_expired, choose_business
-- The caller then activates the phone in that business, and rolls everything back if that fails.
create or replace function private.redeem_code(
    p_user           uuid,
    p_code           text,
    p_business_name  text default null,
    p_contact_phone  text default null
) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_code      private.activation_codes;
    v_members   uuid[];
    v_name      text;
    v_business  public.businesses;
    v_today     date;
begin
    if not private.code_well_formed(private.normalize_code(p_code)) then
        return jsonb_build_object('status', 'bad_code');
    end if;
    -- Locked: two phones redeeming one new code make one business, not two.
    select * into v_code from private.activation_codes c where c.digest = private.code_digest(p_code) for update;
    if v_code.id is null or v_code.revoked_at is not null then
        return jsonb_build_object('status', 'bad_code');
    end if;

    if v_code.use is not null then
        -- Its business was deleted with its account: the code opens nothing.
        if v_code.business_id is null then
            return jsonb_build_object('status', 'bad_code');
        end if;
        if v_code.use = 'key' or private.is_newest_code(v_code) then
            return private.join_with_code(v_code.business_id, p_user);
        end if;
        return jsonb_build_object('status', 'code_used');
    end if;

    if v_code.expires_on is not null and private.local_today('Africa/Algiers') > v_code.expires_on then
        return jsonb_build_object('status', 'code_expired');
    end if;

    -- The same lock as create_business: one account makes one business, however many requests race.
    perform pg_advisory_xact_lock(hashtext('create_business:' || p_user::text));
    select array_agg(m.business_id) into v_members
    from public.memberships m where m.user_id = p_user and m.status = 'active';
    if cardinality(v_members) > 1 then
        return jsonb_build_object('status', 'choose_business');
    elsif cardinality(v_members) = 1 then
        -- Already a business (an expired trial, say): the code pays for it.
        return private.apply_code_renewal(v_code, v_members[1], p_user);
    end if;

    v_name := coalesce(v_code.business_name, nullif(trim(p_business_name), ''));
    if v_name is null then
        return jsonb_build_object('status', 'code_needs_business');
    end if;
    insert into public.businesses (name, created_by, contact_phone)
    values (v_name, p_user, nullif(trim(p_contact_phone), ''))
    returning * into v_business;
    insert into public.memberships (business_id, user_id, role) values (v_business.id, p_user, 'owner');
    -- Ends yesterday, so extend_subscription counts the code's days from today.
    v_today := private.local_today(v_business.time_zone);
    insert into public.subscriptions (business_id, plan_id, valid_from, valid_to)
    values (v_business.id, v_code.plan_id, v_today, v_today - 1);
    perform private.extend_subscription(v_business.id, v_code.days, v_code.plan_id,
                                        'Code, lot « ' || v_code.batch || ' »', 'code', v_code.id::text);
    update private.activation_codes c
    set use = 'key', business_id = v_business.id, redeemed_at = now(), redeemed_by = p_user
    where c.id = v_code.id;
    return jsonb_build_object('status', 'created', 'business_id', v_business.id, 'plan', v_code.plan_id,
                              'days', v_code.days);
end
$$;

-- As for the rest of private: only the Edge Functions (as postgres) and Supabase Studio reach it.
revoke execute on function private.join_with_code(uuid, uuid), private.is_newest_code(private.activation_codes)
    from public, anon, authenticated;
