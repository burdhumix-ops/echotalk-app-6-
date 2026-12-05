-- EchoTalks Migration 0010: Official Owner Account (Zavier), Role Protection, Audit Log & Read-Only Preview RPCs
-- Additive & idempotent: preserves all existing users, rooms, messages, themes, and policies.
-- Apply AFTER 0001..0009 in Supabase Dashboard SQL Editor or via `supabase db push`.

-- ============================================================================
-- 1. OFFICIAL OWNER FLAG & SINGLE-OWNER INTEGRITY ON public.profiles
-- ============================================================================

alter table public.profiles
    add column if not exists is_official_owner boolean not null default false;

-- At most one official owner row may exist at any time
create unique index if not exists idx_profiles_single_official_owner
    on public.profiles (is_official_owner)
    where is_official_owner = true;

-- If a Zavier owner row already exists from prior manual setup without the flag, preserve it
update public.profiles
   set is_official_owner = true,
       is_verified = true,
       verification_status = 'approved',
       updated_at = timezone('utc', now())
 where lower(coalesce(username, '')) = 'zavier'
   and role = 'owner'
   and not exists (
       select 1 from public.profiles where is_official_owner = true
   );

-- Hardened owner check verified by authenticated Supabase Auth UID
create or replace function public.is_owner()
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select exists (
        select 1
        from public.profiles
        where id = auth.uid()
          and role = 'owner'
          and is_official_owner = true
          and coalesce(account_state, 'active') not in ('disabled_under_review', 'permanently_blocked')
    );
$$;

create or replace function public.is_admin_or_owner()
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select exists (
        select 1
        from public.profiles
        where id = auth.uid()
          and (
              (role = 'owner' and is_official_owner = true)
              or role = 'admin'
          )
          and coalesce(account_state, 'active') not in ('disabled_under_review', 'permanently_blocked')
    );
$$;

-- ============================================================================
-- 2. RESERVED USERNAME ('zavier') & COLUMN/ROW PROTECTION
-- ============================================================================

create or replace function public.check_username_available(candidate text)
returns boolean
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_clean text := lower(trim(leading '@' from coalesce(candidate, '')));
    v_uid uuid := auth.uid();
begin
    if v_clean !~ '^[a-z0-9._]{3,20}$' then
        return false;
    end if;

    -- Permanently reserve 'zavier' for the official owner account only
    if v_clean = 'zavier' then
        return exists (
            select 1
            from public.profiles p
            where p.id = v_uid
              and p.is_official_owner = true
              and p.role = 'owner'
        );
    end if;

    return not exists (
        select 1
        from public.profiles p
        where lower(p.username) = v_clean
          and (v_uid is null or p.id <> v_uid)
    );
end;
$$;

revoke all on function public.check_username_available(text) from public;
grant execute on function public.check_username_available(text) to authenticated, service_role;

-- Harden column protection trigger on public.profiles
create or replace function public.protect_profile_sensitive_columns()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
    v_transfer_active boolean := current_setting('echotalk.owner_transfer_active', true) = 'true';
    v_actor_uid uuid := auth.uid();
    v_is_service boolean := coalesce(auth.role(), '') = 'service_role';
begin
    if tg_op = 'INSERT' then
        if not public.is_service_or_db_admin() then
            if new.role is distinct from 'member' or coalesce(new.is_official_owner, false) <> false then
                raise exception 'Client cannot assign privileged profile role or official owner status' using errcode = '42501';
            end if;
            if coalesce(new.is_verified, false) <> false
               or coalesce(new.verification_status, 'none') <> 'none'
               or coalesce(new.likes_count, 0) <> 0
               or coalesce(new.account_state, 'active') <> 'active' then
                raise exception 'Client cannot assign privileged verification, likes, or account_state fields' using errcode = '42501';
            end if;
            if lower(coalesce(new.username, '')) = 'zavier' then
                raise exception 'The @zavier username is permanently reserved for the Official Owner.' using errcode = '42501';
            end if;
        end if;
        return new;
    end if;

    if tg_op = 'UPDATE' then
        -- Even through SECURITY DEFINER moderation/admin RPCs, ordinary admins/reviewers
        -- cannot alter the Official Owner's role, verification, or account state.
        if (old.is_official_owner = true or old.role = 'owner')
           and not v_transfer_active
           and not v_is_service
           and v_actor_uid is not null
           and v_actor_uid is distinct from old.id then
            if new.role is distinct from old.role
               or new.is_official_owner is distinct from old.is_official_owner
               or new.is_verified is distinct from old.is_verified
               or new.verification_status is distinct from old.verification_status
               or new.account_state is distinct from old.account_state
               or new.is_deactivated is distinct from old.is_deactivated then
                raise exception 'Official owner account permissions and status cannot be modified by another user or admin.' using errcode = '42501';
            end if;
        end if;

        if public.is_service_or_db_admin() or v_transfer_active then
            return new;
        end if;

        if new.role is distinct from old.role or new.is_official_owner is distinct from old.is_official_owner then
            raise exception 'Modifying profile role or owner status from client session is not permitted' using errcode = '42501';
        end if;
        if new.account_state is distinct from old.account_state then
            raise exception 'Modifying profile account_state from client session is not permitted' using errcode = '42501';
        end if;
        if lower(coalesce(new.username, '')) = 'zavier'
           and not (old.is_official_owner = true and old.role = 'owner') then
            raise exception 'The @zavier username is permanently reserved for the Official Owner.' using errcode = '42501';
        end if;
        if not public.is_admin_or_owner() then
            if new.is_verified is distinct from old.is_verified
               or new.verification_status is distinct from old.verification_status
               or new.likes_count is distinct from old.likes_count then
                raise exception 'Modifying verification or likes_count is not permitted' using errcode = '42501';
            end if;
        end if;
        return new;
    end if;

    return new;
end;
$$;

-- Prevent accidental client/admin deletion of official owner profile
create or replace function public.prevent_official_owner_delete()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
    if (old.is_official_owner = true or old.role = 'owner')
       and not public.is_service_or_db_admin() then
        raise exception 'Official owner profile cannot be deleted from client sessions.' using errcode = '42501';
    end if;
    return old;
end;
$$;

drop trigger if exists trg_prevent_official_owner_delete on public.profiles;
create trigger trg_prevent_official_owner_delete
    before delete on public.profiles
    for each row execute function public.prevent_official_owner_delete();

-- Protect owner from admin verification downgrade
create or replace function public.admin_set_profile_verification(
    target_user_id uuid,
    approved boolean
)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
    v_target_is_owner boolean := false;
begin
    if not public.is_admin_or_owner() then
        raise exception 'Only verified administrators or owners can update verification status' using errcode = '42501';
    end if;

    select (is_official_owner = true or role = 'owner')
      into v_target_is_owner
      from public.profiles
     where id = target_user_id;

    if coalesce(v_target_is_owner, false) and not public.is_owner() then
        raise exception 'Administrators cannot modify the Official Owner verification status.' using errcode = '42501';
    end if;

    update public.profiles
       set is_verified = approved,
           verification_status = case when approved then 'approved' else 'rejected' end,
           updated_at = timezone('utc', now())
     where id = target_user_id;
end;
$$;

revoke all on function public.admin_set_profile_verification(uuid, boolean) from public, anon;
grant execute on function public.admin_set_profile_verification(uuid, boolean) to authenticated;

-- Ensure Official Owner always holds senior_reviewer role in Safety Vault
create or replace function public.vault_current_reviewer_role()
returns text
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
    v_reviewer_role text;
begin
    if v_uid is null then
        return null;
    end if;

    if public.is_owner() then
        return 'senior_reviewer';
    end if;

    if not public.is_admin_or_owner() then
        return null;
    end if;

    select vr.role
      into v_reviewer_role
      from public.vault_reviewers vr
     where vr.user_id = v_uid;

    return v_reviewer_role;
end;
$$;

create or replace function public.require_vault_reviewer(p_require_senior boolean default false)
returns text
language plpgsql
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
    v_reviewer_role text;
begin
    if v_uid is null then
        raise exception 'Authentication required' using errcode = '42501';
    end if;

    if public.is_owner() then
        return 'senior_reviewer';
    end if;

    if not public.is_admin_or_owner() then
        raise exception 'Access denied: admin or owner role required' using errcode = '42501';
    end if;

    select vr.role
      into v_reviewer_role
      from public.vault_reviewers vr
     where vr.user_id = v_uid;

    if v_reviewer_role is null then
        raise exception 'Access denied: assigned safety reviewer role required' using errcode = '42501';
    end if;

    if p_require_senior and v_reviewer_role <> 'senior_reviewer' then
        raise exception 'Access denied: senior_reviewer role required' using errcode = '42501';
    end if;

    return v_reviewer_role;
end;
$$;

-- Update RLS policies on profiles for INSERT/UPDATE to preserve is_official_owner lock
drop policy if exists "profiles_insert_own" on public.profiles;
create policy "profiles_insert_own" on public.profiles
    for insert to authenticated
    with check (
        id = auth.uid()
        and role = 'member'
        and is_official_owner = false
        and is_verified = false
        and verification_status = 'none'
        and likes_count = 0
    );

drop policy if exists "profiles_update_own" on public.profiles;
create policy "profiles_update_own" on public.profiles
    for update to authenticated
    using (id = auth.uid())
    with check (
        id = auth.uid()
        and role = public.current_profile_role(id)
    );

-- ============================================================================
-- 3. OWNER AUDIT LOG TABLE (APPEND-ONLY)
-- ============================================================================

create table if not exists public.owner_audit_log (
    id uuid primary key default gen_random_uuid(),
    actor_id uuid references public.profiles(id) on delete set null,
    action text not null check (char_length(trim(action)) between 1 and 200),
    target_user_id uuid references public.profiles(id) on delete set null,
    detail jsonb not null default '{}'::jsonb,
    created_at timestamptz not null default timezone('utc', now())
);

create index if not exists idx_owner_audit_log_created
    on public.owner_audit_log (created_at desc);

alter table public.owner_audit_log enable row level security;
revoke all on table public.owner_audit_log from public, anon, authenticated;
grant select on table public.owner_audit_log to authenticated;
grant all on table public.owner_audit_log to service_role;

drop policy if exists "owner_audit_log_select_owner_only" on public.owner_audit_log;
create policy "owner_audit_log_select_owner_only" on public.owner_audit_log
    for select to authenticated
    using (public.is_owner());

create or replace function public.owner_audit_log_append_only()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
    if public.is_service_or_db_admin() then
        if tg_op = 'DELETE' then return old; end if;
        return new;
    end if;
    raise exception 'owner_audit_log is append-only; updates and deletes are prohibited' using errcode = '42501';
end;
$$;

drop trigger if exists trg_owner_audit_log_append_only on public.owner_audit_log;
create trigger trg_owner_audit_log_append_only
    before update or delete on public.owner_audit_log
    for each row execute function public.owner_audit_log_append_only();

-- ============================================================================
-- 4. OWNER CONTROL & READ-ONLY PREVIEW RPCs
-- ============================================================================

-- Lists eligible active profiles for read-only Owner Preview mode.
-- Excludes private messages, tokens, or credentials (returns public profile metadata only).
create or replace function public.owner_list_preview_users()
returns setof public.profiles
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
begin
    if not public.is_owner() then
        raise exception 'Only the verified Official Owner can list users for Preview Mode.' using errcode = '42501';
    end if;

    return query
    select p.*
      from public.profiles p
     where p.id <> v_uid
       and coalesce(p.is_deactivated, false) = false
       and coalesce(p.account_state, 'active') not in ('disabled_under_review', 'permanently_blocked')
     order by p.is_online desc, p.last_seen_at desc nulls last, p.display_name asc
     limit 100;
end;
$$;

revoke all on function public.owner_list_preview_users() from public, anon;
grant execute on function public.owner_list_preview_users() to authenticated;

-- Records important owner & read-only preview events into owner_audit_log.
create or replace function public.owner_log_preview_action(
    p_target_user_id uuid default null,
    p_action text default 'PREVIEW_EVENT'
)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
    v_clean_action text := left(trim(coalesce(nullif(p_action, ''), 'PREVIEW_EVENT')), 200);
begin
    if not public.is_owner() then
        raise exception 'Only the verified Official Owner can record owner audit events.' using errcode = '42501';
    end if;

    insert into public.owner_audit_log (actor_id, action, target_user_id)
    values (v_uid, v_clean_action, p_target_user_id);
end;
$$;

revoke all on function public.owner_log_preview_action(uuid, text) from public, anon;
grant execute on function public.owner_log_preview_action(uuid, text) to authenticated;

-- Fetches recent owner audit entries for Owner Command Center.
create or replace function public.owner_fetch_audit_log(
    p_limit integer default 50
)
returns table (
    id uuid,
    actor_id uuid,
    action text,
    target_user_id uuid,
    created_at timestamptz
)
language plpgsql
stable
security definer
set search_path = public
as $$
begin
    if not public.is_owner() then
        raise exception 'Only the verified Official Owner can view the owner audit log.' using errcode = '42501';
    end if;

    return query
    select oal.id, oal.actor_id, oal.action, oal.target_user_id, oal.created_at
      from public.owner_audit_log oal
     order by oal.created_at desc
     limit greatest(1, least(coalesce(p_limit, 50), 200));
end;
$$;

revoke all on function public.owner_fetch_audit_log(integer) from public, anon;
grant execute on function public.owner_fetch_audit_log(integer) to authenticated;

-- Explicit Official Owner-only ownership transfer RPC.
-- Admins cannot invoke this RPC or transfer/modify ownership.
create or replace function public.owner_transfer_ownership(
    p_target_user_id uuid
)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
    v_target public.profiles%rowtype;
begin
    if not public.is_owner() then
        raise exception 'Only the current Official Owner can transfer ownership.' using errcode = '42501';
    end if;

    if p_target_user_id is null or p_target_user_id = v_uid then
        raise exception 'Please select a valid other account to receive ownership.' using errcode = '22023';
    end if;

    select *
      into v_target
      from public.profiles
     where id = p_target_user_id
     for update;

    if not found then
        raise exception 'Target account was not found.' using errcode = 'P0002';
    end if;

    if coalesce(v_target.is_deactivated, false)
       or coalesce(v_target.account_state, 'active') in ('disabled_under_review', 'permanently_blocked') then
        raise exception 'Cannot transfer ownership to a deactivated or restricted account.' using errcode = '22023';
    end if;

    perform set_config('echotalk.owner_transfer_active', 'true', true);

    -- Demote previous official owner to admin first so partial unique index stays satisfied
    update public.profiles
       set is_official_owner = false,
           role = 'admin',
           updated_at = timezone('utc', now())
     where id = v_uid;

    -- Promote recipient as the sole Official Owner
    update public.profiles
       set is_official_owner = true,
           role = 'owner',
           is_verified = true,
           verification_status = 'approved',
           updated_at = timezone('utc', now())
     where id = p_target_user_id;

    insert into public.vault_reviewers (user_id, role, granted_by)
    values (p_target_user_id, 'senior_reviewer', v_uid)
    on conflict (user_id) do update
        set role = 'senior_reviewer',
            granted_by = excluded.granted_by;

    insert into public.owner_audit_log (actor_id, action, target_user_id, detail)
    values (
        v_uid,
        'OWNERSHIP_TRANSFERRED',
        p_target_user_id,
        jsonb_build_object('previous_owner_id', v_uid, 'new_owner_id', p_target_user_id)
    );
end;
$$;

revoke all on function public.owner_transfer_ownership(uuid) from public, anon;
grant execute on function public.owner_transfer_ownership(uuid) to authenticated;
