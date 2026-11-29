-- The same phone, reinstalled or its data cleared, gets its seat back at once, without a counted transfer
-- (2026-11-29: the owner's M34 used up its 3 monthly transfers in one morning of reinstalls).
--
-- A reinstall and Android's « Clear data » both give the app a new installation id and a new Keystore key, and keep
-- Settings.Secure.ANDROID_ID. LIC-01 (20261117140000) gave the seat back for free only after 48 hours of silence from
-- the old installation, because android_id and model are sent by the phone and could be copied. Right after a
-- reinstall the old installation checked in hours ago, so every reinstall cost a transfer.
--
-- At the « normal » tier the copy is not possible: the attestation shows Google's chain, a key in the TEE or StrongBox,
-- a locked bootloader, a verified boot, and the release app's signing certificate, so the ANDROID_ID comes from the
-- genuine app on an unmodified system. One package has one installation per phone and user, so a new installation with
-- the same ANDROID_ID and model means the old one is gone. When both the new activation and the device holding the seat
-- are « normal », the seat is given back at once; otherwise (an unlocked or unattested phone, an emulator) LIC-01's
-- 48 hours still apply. Two genuine phones have different ANDROID_IDs, so sharing an account between them still costs a
-- transfer each time. The residual risk is a leaked attestation key that passes for « normal » until it is revoked.
--
-- Only activate_device changes; the Edge Function already passes the tier.

create or replace function private.activate_device(
    p_user             uuid,
    p_business         uuid,
    p_installation     uuid,
    p_key_hash         text,
    p_key_spki         bytea,
    p_android_id_hint  text,
    p_model            text,
    p_os_version       text,
    p_app_version      text,
    p_attestation      jsonb,
    p_policy_tier      text,
    p_transfer         boolean,
    p_replace          uuid default null
) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
    v_business   uuid := p_business;
    v_list       uuid[];
    v_sub        public.subscriptions;
    v_plan       public.plans;
    v_current    public.devices;
    v_freed      public.devices;
    v_active     int;
    v_transfers  int;
    v_counted    boolean;
    v_device     uuid;
begin
    if v_business is null then
        select array_agg(m.business_id) into v_list
        from public.memberships m where m.user_id = p_user and m.status = 'active';
        if coalesce(cardinality(v_list), 0) = 0 then
            return jsonb_build_object('status', 'no_business');
        elsif cardinality(v_list) > 1 then
            return jsonb_build_object('status', 'choose_business');
        end if;
        v_business := v_list[1];
    elsif not exists (select 1 from public.memberships m
                      where m.business_id = v_business and m.user_id = p_user and m.status = 'active') then
        return jsonb_build_object('status', 'not_member');
    end if;

    select * into v_sub from public.subscriptions s where s.business_id = v_business for update;
    select * into v_plan from public.plans p where p.id = v_sub.plan_id;

    select * into v_current from public.devices d where d.installation_id = p_installation for update;

    -- The same installation, active in this business, with a new key (the Keystore lost the old one).
    if v_current.id is not null and v_current.business_id = v_business and v_current.status = 'active' then
        update public.devices d
        set user_id = p_user, key_hash = p_key_hash, key_spki = p_key_spki, android_id_hint = p_android_id_hint,
            model = p_model, os_version = p_os_version, app_version = p_app_version,
            attestation = p_attestation, policy_tier = p_policy_tier, last_seen_at = now()
        where d.id = v_current.id;
        return jsonb_build_object('status', 'activated', 'device_id', v_current.id, 'rekeyed', true);
    end if;

    select count(*) into v_active from public.devices d where d.business_id = v_business and d.status = 'active';

    if v_active >= coalesce(v_sub.max_devices, v_plan.max_devices) then
        -- The same phone, reinstalled or its data cleared: its old installation gives its seat back, and no transfer is
        -- counted. At once when both installations are « normal » (see the header); otherwise only once the old one has
        -- been silent for 48 hours, as android_id and model could then be copied (LIC-01, audit 2026-11-09).
        select * into v_freed from public.devices d
        where d.business_id = v_business and d.status = 'active'
          and p_android_id_hint is not null and d.android_id_hint = p_android_id_hint
          and d.model is not distinct from p_model
          and ((p_policy_tier = 'normal' and d.policy_tier = 'normal') or d.last_seen_at < now() - interval '48 hours')
        order by d.last_seen_at desc
        limit 1;
        if v_freed.id is not null then
            update public.devices d set status = 'released', released_at = now() where d.id = v_freed.id;
            v_counted := false;
        elsif not p_transfer then
            return jsonb_build_object(
                'status', 'seat_taken',
                'devices', (select jsonb_agg(jsonb_build_object('id', d.id, 'model', d.model, 'last_seen_at', d.last_seen_at)
                                             order by d.last_seen_at desc)
                            from public.devices d where d.business_id = v_business and d.status = 'active'));
        else
            select count(*) into v_transfers from private.device_transfers t
            where t.business_id = v_business and t.counted and t.at > now() - interval '30 days';
            if v_transfers >= v_plan.transfers_per_month then
                return jsonb_build_object(
                    'status', 'transfer_limit',
                    'next_at', (select min(t.at) + interval '30 days' from private.device_transfers t
                                where t.business_id = v_business and t.counted and t.at > now() - interval '30 days'));
            end if;
            -- The device the user chose, or the one seen least recently.
            select * into v_freed from public.devices d
            where d.business_id = v_business and d.status = 'active' and (p_replace is null or d.id = p_replace)
            order by d.last_seen_at asc
            limit 1;
            if v_freed.id is null then
                return jsonb_build_object('status', 'seat_taken');
            end if;
            update public.devices d set status = 'revoked', released_at = now() where d.id = v_freed.id;
            v_counted := true;
        end if;
    end if;

    if v_current.id is not null then
        update public.devices d
        set business_id = v_business, user_id = p_user, key_hash = p_key_hash, key_spki = p_key_spki,
            android_id_hint = p_android_id_hint, model = p_model, os_version = p_os_version,
            app_version = p_app_version, attestation = p_attestation, policy_tier = p_policy_tier,
            status = 'active', activated_at = now(), last_seen_at = now(), released_at = null
        where d.id = v_current.id
        returning d.id into v_device;
    else
        insert into public.devices (business_id, user_id, installation_id, key_hash, key_spki, android_id_hint,
                                    model, os_version, app_version, attestation, policy_tier)
        values (v_business, p_user, p_installation, p_key_hash, p_key_spki, p_android_id_hint,
                p_model, p_os_version, p_app_version, p_attestation, p_policy_tier)
        returning id into v_device;
    end if;

    if v_freed.id is not null then
        insert into private.device_transfers (business_id, from_device, to_device, counted)
        values (v_business, v_freed.id, v_device, v_counted);
    end if;

    return jsonb_build_object('status', 'activated', 'device_id', v_device);
end
$$;
