-- EchoTalks Official Owner Linking & Creation Script (Idempotent)
-- ============================================================================
-- INSTRUCTIONS FOR SUPABASE DASHBOARD:
-- 1. Open your Supabase Dashboard: https://supabase.com/dashboard/project/tifdmhqhoeiqcbqjcchu
-- 2. Open the SQL Editor (left sidebar -> SQL Editor -> "+ New query").
-- 3. Paste this entire script and click "Run".
-- 
-- WHAT THIS SCRIPT DOES:
-- - Locates Zavier's account by email (checks 'zavier.echotalk@gmail.com' and 'crtergarbl@gmail.com').
-- - If no auth.users row exists yet, creates one with password 'ZavierOwnerPassword#2026!'.
-- - Immediately confirms the email in auth.users (email_confirmed_at = now()) so login works
--   instantly without waiting for email confirmation tokens or hitting SMTP rate limits.
-- - Links the user in public.profiles with:
--     * username: 'zavier' (@zavier)
--     * display_name: 'Zavier'
--     * role: 'owner'
--     * is_official_owner: true
--     * is_verified: true (blue tick)
--     * verification_status: 'approved'
--     * country: 'United States' (US, id_verified)
--     * age: 29
--     * profile_completed: true
--     * onboarding_completed: true
-- - Grants 'senior_reviewer' permissions in public.vault_reviewers for Safety Vault.
-- - Initializes public.profile_identity_limits and public.user_preferences.
-- - Logs OFFICIAL_OWNER_LINKED in public.owner_audit_log.
-- ============================================================================

do $$
declare
    v_primary_email text := 'zavier.echotalk@gmail.com';
    v_secondary_email text := 'crtergarbl@gmail.com';
    v_owner_uid uuid;
    v_known_uid uuid := '8bafecf0-9484-4dbb-8717-1076fba1b33d'::uuid;
begin
    -- Temporarily set owner transfer flag to satisfy trigger invariants
    perform set_config('echotalk.owner_transfer_active', 'true', true);

    -- 1. Search for existing auth user
    select id
      into v_owner_uid
      from auth.users
     where lower(email) in (lower(v_primary_email), lower(v_secondary_email))
     order by case when lower(email) = lower(v_primary_email) then 1 else 2 end
     limit 1;

    -- 2. If not found, create the user directly in auth.users
    if v_owner_uid is null then
        v_owner_uid := v_known_uid;
        insert into auth.users (
            id,
            instance_id,
            email,
            encrypted_password,
            email_confirmed_at,
            confirmed_at,
            raw_app_meta_data,
            raw_user_meta_data,
            aud,
            role,
            created_at,
            updated_at
        )
        values (
            v_owner_uid,
            '00000000-0000-0000-0000-000000000000',
            v_primary_email,
            crypt('ZavierOwnerPassword#2026!', gen_salt('bf')),
            timezone('utc', now()),
            timezone('utc', now()),
            '{"provider":"email","providers":["email"]}',
            '{"full_name":"Zavier"}',
            'authenticated',
            'authenticated',
            timezone('utc', now()),
            timezone('utc', now())
        )
        on conflict (id) do update
            set email_confirmed_at = coalesce(auth.users.email_confirmed_at, timezone('utc', now())),
                confirmed_at = coalesce(auth.users.confirmed_at, timezone('utc', now())),
                updated_at = timezone('utc', now());
    else
        -- Confirm email so password sign-in and username sign-in work immediately
        update auth.users
           set email_confirmed_at = coalesce(email_confirmed_at, timezone('utc', now())),
               confirmed_at = coalesce(confirmed_at, timezone('utc', now())),
               updated_at = timezone('utc', now())
         where id = v_owner_uid;
    end if;

    -- 3. Clear 'zavier' username and owner role from any other accounts
    update public.profiles
       set username = 'user_' || left(id::text, 8),
           updated_at = timezone('utc', now())
     where lower(username) = 'zavier'
       and id <> v_owner_uid;

    update public.profiles
       set is_official_owner = false,
           role = case when role = 'owner' then 'admin' else role end,
           updated_at = timezone('utc', now())
     where (is_official_owner = true or role = 'owner')
       and id <> v_owner_uid;

    -- 4. Upsert Zavier's Official Owner profile
    insert into public.profiles (
        id,
        username,
        display_name,
        role,
        is_official_owner,
        is_verified,
        verification_status,
        account_state,
        profile_completed,
        onboarding_completed,
        visibility_public,
        is_deactivated,
        bio,
        gender,
        age,
        age_declared,
        country,
        country_code,
        country_declared,
        country_verification,
        country_verified_at,
        created_at,
        updated_at
    )
    values (
        v_owner_uid,
        'zavier',
        'Zavier',
        'owner',
        true,
        true,
        'approved',
        'active',
        true,
        true,
        true,
        false,
        'Official EchoTalks App Owner & Founder.',
        'Non-Binary',
        29,
        true,
        'United States',
        'US',
        true,
        'id_verified',
        timezone('utc', now()),
        timezone('utc', now()),
        timezone('utc', now())
    )
    on conflict (id) do update
        set username = 'zavier',
            display_name = 'Zavier',
            role = 'owner',
            is_official_owner = true,
            is_verified = true,
            verification_status = 'approved',
            account_state = 'active',
            is_deactivated = false,
            profile_completed = true,
            onboarding_completed = true,
            bio = coalesce(nullif(trim(public.profiles.bio), ''), 'Official EchoTalks App Owner & Founder.'),
            age = coalesce(public.profiles.age, 29),
            age_declared = true,
            country = coalesce(nullif(trim(public.profiles.country), ''), 'United States'),
            country_code = coalesce(nullif(trim(public.profiles.country_code), ''), 'US'),
            country_declared = true,
            country_verification = case
                when public.profiles.country_verification in ('none', '') then 'id_verified'
                else public.profiles.country_verification
            end,
            updated_at = timezone('utc', now());

    -- 5. Ensure profile_identity_limits exists
    if exists (select 1 from information_schema.tables where table_schema = 'public' and table_name = 'profile_identity_limits') then
        insert into public.profile_identity_limits (user_id, age_set_at, age_change_count, country_set_at, country_change_count)
        values (v_owner_uid, timezone('utc', now()), 0, timezone('utc', now()), 0)
        on conflict (user_id) do nothing;
    end if;

    -- 6. Ensure user_preferences exists
    insert into public.user_preferences (user_id)
    values (v_owner_uid)
    on conflict (user_id) do nothing;

    -- 7. Grant Safety Vault Senior Reviewer role
    if exists (select 1 from information_schema.tables where table_schema = 'public' and table_name = 'vault_reviewers') then
        insert into public.vault_reviewers (user_id, role, granted_by)
        values (v_owner_uid, 'senior_reviewer', v_owner_uid)
        on conflict (user_id) do update
            set role = 'senior_reviewer',
                granted_by = excluded.granted_by;
    end if;

    -- 8. Record audit log entry
    if exists (select 1 from information_schema.tables where table_schema = 'public' and table_name = 'owner_audit_log') then
        insert into public.owner_audit_log (actor_id, action, target_user_id, detail)
        values (
            v_owner_uid,
            'OFFICIAL_OWNER_LINKED',
            v_owner_uid,
            jsonb_build_object(
                'username', 'zavier',
                'role', 'owner',
                'is_official_owner', true,
                'email', v_primary_email
            )
        );
    end if;

    raise notice 'SUCCESS: Zavier official owner account linked for UID %', v_owner_uid;
end $$;
