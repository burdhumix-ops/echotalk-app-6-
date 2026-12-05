-- EchoTalks Official Owner Linking Script (Idempotent)
-- ============================================================================
-- INSTRUCTIONS:
-- 1. First apply supabase/migrations/0010_owner_zavier_account.sql.
-- 2. Create (or identify) Zavier's real account in Supabase Dashboard:
--      Authentication -> Users -> "Add user" (with Zavier's private email & strong password).
--    Public sign-up never exposes @zavier; Zavier logs in via standard Supabase Auth.
-- 3. Replace 'REPLACE_WITH_ZAVIER_EMAIL@example.com' below with Zavier's actual Supabase Auth email
--    and run this script once in the Supabase SQL Editor.
-- ============================================================================

do $$
declare
    v_owner_email text := 'REPLACE_WITH_ZAVIER_EMAIL@example.com';
    v_owner_uid uuid;
begin
    if v_owner_email = 'REPLACE_WITH_ZAVIER_EMAIL@example.com' or trim(v_owner_email) = '' then
        raise exception 'Replace REPLACE_WITH_ZAVIER_EMAIL@example.com with the actual Supabase Auth email for Zavier before running.';
    end if;

    select id
      into v_owner_uid
      from auth.users
     where lower(email) = lower(trim(v_owner_email))
     limit 1;

    if v_owner_uid is null then
        raise exception 'No auth.users account found for email %. Create the user in Supabase Authentication -> Users first.', v_owner_email;
    end if;

    -- Ensure any other accidental holder of username 'zavier' is cleared before linking
    update public.profiles
       set username = 'user_' || left(id::text, 8),
           updated_at = timezone('utc', now())
     where lower(username) = 'zavier'
       and id <> v_owner_uid;

    -- Ensure no other profile holds official owner flag
    update public.profiles
       set is_official_owner = false,
           role = case when role = 'owner' then 'admin' else role end,
           updated_at = timezone('utc', now())
     where (is_official_owner = true or role = 'owner')
       and id <> v_owner_uid;

    -- Upsert Zavier's Official Owner profile linked to his real Supabase Auth UID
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
        is_deactivated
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
        false
    )
    on conflict (id) do update
        set username = 'zavier',
            display_name = case
                when coalesce(nullif(trim(public.profiles.display_name), ''), 'EchoTalker') = 'EchoTalker'
                    then 'Zavier'
                else public.profiles.display_name
            end,
            role = 'owner',
            is_official_owner = true,
            is_verified = true,
            verification_status = 'approved',
            account_state = 'active',
            is_deactivated = false,
            profile_completed = true,
            onboarding_completed = true,
            updated_at = timezone('utc', now());

    insert into public.user_preferences (user_id)
    values (v_owner_uid)
    on conflict (user_id) do nothing;

    insert into public.vault_reviewers (user_id, role, granted_by)
    values (v_owner_uid, 'senior_reviewer', v_owner_uid)
    on conflict (user_id) do update
        set role = 'senior_reviewer',
            granted_by = excluded.granted_by;

    insert into public.owner_audit_log (actor_id, action, target_user_id, detail)
    values (
        v_owner_uid,
        'OFFICIAL_OWNER_LINKED',
        v_owner_uid,
        jsonb_build_object('username', 'zavier', 'role', 'owner', 'is_official_owner', true)
    );
end $$;
