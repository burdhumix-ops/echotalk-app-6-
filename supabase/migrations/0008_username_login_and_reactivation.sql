-- EchoTalks Migration 0008: Username Login, Rate Limits, Reversible Deactivation & Account Deletion Guards
-- Additive & idempotent: preserves existing users, messages, and policies.
-- Apply in Supabase Dashboard SQL Editor or via `supabase db push` AFTER 0001..0007.

-- ============================================================================
-- 1. USERNAME FORMAT & CASE-INSENSITIVE UNIQUE INDEX (DUPLICATE-SAFE)
-- ============================================================================

alter table public.profiles
    drop constraint if exists profiles_username_format;

-- Allow 3-20 lowercase letters, numbers, dots, and underscores (normalized to lowercase)
alter table public.profiles
    add constraint profiles_username_format check (
        username is null or username ~ '^[a-z0-9._]{3,20}$'
    );

do $$
begin
    if exists (
        select 1
        from public.profiles
        where username is not null
        group by lower(username)
        having count(*) > 1
    ) then
        raise notice 'Skipping idx_profiles_username_lower creation: duplicate case-insensitive usernames exist in public.profiles.';
    else
        execute 'create unique index if not exists idx_profiles_username_lower on public.profiles (lower(username)) where username is not null';
    end if;
end $$;

-- Security-definer username availability check (covers hidden/deactivated profiles without exposing emails or rows)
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

-- Service-role exact lowercase username lookup (avoids LIKE wildcard matching on '_')
create or replace function public.admin_lookup_uid_by_username(p_username text)
returns uuid
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_clean text := lower(trim(leading '@' from coalesce(p_username, '')));
    v_uid uuid;
begin
    if not public.is_service_or_db_admin() then
        raise exception 'Service role required' using errcode = '42501';
    end if;

    if v_clean !~ '^[a-z0-9._]{3,20}$' then
        return null;
    end if;

    select id
      into v_uid
      from public.profiles
     where lower(username) = v_clean
     limit 1;

    return v_uid;
end;
$$;

revoke all on function public.admin_lookup_uid_by_username(text) from public, anon, authenticated;
grant execute on function public.admin_lookup_uid_by_username(text) to service_role;

-- ============================================================================
-- 2. REVERSIBLE ACCOUNT DEACTIVATION & AUTO-REACTIVATION
-- ============================================================================

alter table public.profiles
    add column if not exists is_deactivated boolean not null default false;

-- Update profile visibility RLS so deactivated profiles remain hidden from discovery/queries
drop policy if exists "profiles_select_visible" on public.profiles;
create policy "profiles_select_visible" on public.profiles
    for select to authenticated
    using (
        id = auth.uid()
        or (
            visibility_public = true
            and is_deactivated = false
            and not public.is_blocked_between(auth.uid(), id)
        )
        or public.is_admin_or_owner()
    );

-- Preserve profile data while hiding the profile completely during reversible deactivation
create or replace function public.deactivate_own_profile()
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
begin
    if v_uid is null then
        raise exception 'Authentication required';
    end if;

    delete from public.device_tokens where user_id = v_uid;

    update public.profiles
    set is_online = false,
        ghost_mode = true,
        visibility_public = false,
        show_online_status = false,
        is_deactivated = true,
        updated_at = now()
    where id = v_uid;
end;
$$;

revoke all on function public.deactivate_own_profile() from public, anon;
grant execute on function public.deactivate_own_profile() to authenticated;

-- Auto-reactivate on next sign-in; returns TRUE if profile was previously deactivated
create or replace function public.reactivate_own_profile()
returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
    v_was_deactivated boolean := false;
begin
    if v_uid is null then
        raise exception 'Authentication required';
    end if;

    select is_deactivated
      into v_was_deactivated
      from public.profiles
     where id = v_uid;

    if coalesce(v_was_deactivated, false) then
        update public.profiles
           set is_deactivated = false,
               visibility_public = true,
               ghost_mode = false,
               show_online_status = true,
               is_online = true,
               last_seen_at = now(),
               updated_at = now()
         where id = v_uid;
        return true;
    end if;

    return false;
end;
$$;

revoke all on function public.reactivate_own_profile() from public, anon;
grant execute on function public.reactivate_own_profile() to authenticated;

-- ============================================================================
-- 3. RATE LIMITING STORE FOR USERNAME LOGIN (SERVICE ROLE ONLY)
-- ============================================================================

create table if not exists public.login_rate_limits (
    key_type text not null check (key_type in ('username', 'ip')),
    key_hash text not null,
    attempts integer not null default 0 check (attempts >= 0),
    window_started_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    primary key (key_type, key_hash)
);

alter table public.login_rate_limits enable row level security;
revoke all on table public.login_rate_limits from public, anon, authenticated;
grant all on table public.login_rate_limits to service_role;

-- Returns 0 if attempt is allowed (and increments counter in current 10-min window),
-- or positive retry_after_seconds if limit (default 10 attempts / 600s) is exceeded.
create or replace function public.consume_login_rate_limit(
    p_key_type text,
    p_key_hash text,
    p_max_attempts integer default 10,
    p_window_seconds integer default 600
)
returns integer
language plpgsql
security definer
set search_path = public
as $$
declare
    v_now timestamptz := now();
    v_row public.login_rate_limits%rowtype;
    v_elapsed integer;
begin
    if not public.is_service_or_db_admin() then
        raise exception 'Service role required' using errcode = '42501';
    end if;

    insert into public.login_rate_limits (key_type, key_hash, attempts, window_started_at, updated_at)
    values (p_key_type, p_key_hash, 0, v_now, v_now)
    on conflict (key_type, key_hash) do nothing;

    select *
      into v_row
      from public.login_rate_limits
     where key_type = p_key_type
       and key_hash = p_key_hash
       for update;

    v_elapsed := greatest(0, floor(extract(epoch from (v_now - v_row.window_started_at)))::integer);

    if v_elapsed >= p_window_seconds then
        update public.login_rate_limits
           set attempts = 1,
               window_started_at = v_now,
               updated_at = v_now
         where key_type = p_key_type
           and key_hash = p_key_hash;
        return 0;
    end if;

    if v_row.attempts >= p_max_attempts then
        return greatest(1, p_window_seconds - v_elapsed);
    end if;

    update public.login_rate_limits
       set attempts = v_row.attempts + 1,
           updated_at = v_now
     where key_type = p_key_type
       and key_hash = p_key_hash;

    return 0;
end;
$$;

revoke all on function public.consume_login_rate_limit(text, text, integer, integer) from public, anon, authenticated;
grant execute on function public.consume_login_rate_limit(text, text, integer, integer) to service_role;

create or replace function public.reset_login_rate_limit(
    p_key_type text,
    p_key_hash text
)
returns void
language plpgsql
security definer
set search_path = public
as $$
begin
    if not public.is_service_or_db_admin() then
        raise exception 'Service role required' using errcode = '42501';
    end if;

    delete from public.login_rate_limits
     where key_type = p_key_type
       and key_hash = p_key_hash;
end;
$$;

revoke all on function public.reset_login_rate_limit(text, text) from public, anon, authenticated;
grant execute on function public.reset_login_rate_limit(text, text) to service_role;

-- ============================================================================
-- 4. ACCOUNT DELETION SUPPORT FOR APPEND-ONLY CHESS TABLES (SERVICE ROLE ONLY)
-- ============================================================================

-- Ensure service-role / DB maintenance can clean references on account deletion
-- while preserving append-only protection against all client roles.
create or replace function public.chess_prevent_audit_mutation()
returns trigger
language plpgsql
as $$
begin
    if public.is_service_or_db_admin() then
        if tg_op = 'DELETE' then
            return old;
        end if;
        return new;
    end if;
    raise exception 'chess_audit_log is append-only; updates and deletes are prohibited';
end;
$$;

create or replace function public.admin_purge_user_account_data(target_uid uuid)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
    v_conv_ids uuid[];
begin
    if not public.is_service_or_db_admin() then
        raise exception 'Service role required' using errcode = '42501';
    end if;
    if target_uid is null then
        return;
    end if;

    -- 1. Notifications & Preferences
    delete from public.device_tokens where user_id = target_uid;
    delete from public.user_preferences where user_id = target_uid;

    -- 2. Social graph
    delete from public.user_blocks where blocker_id = target_uid or blocked_id = target_uid;
    delete from public.profile_likes where liker_id = target_uid or liked_id = target_uid;
    delete from public.friendships where user_a = target_uid or user_b = target_uid;

    -- 3. Direct messages & conversations
    select coalesce(array_agg(conversation_id), '{}'::uuid[])
      into v_conv_ids
      from public.conversation_participants
     where user_id = target_uid;

    delete from public.direct_messages where sender_id = target_uid;
    delete from public.conversation_participants where user_id = target_uid;

    if array_length(v_conv_ids, 1) is not null then
        delete from public.direct_conversations dc
         where dc.id = any(v_conv_ids)
           and (
               (select count(*) from public.conversation_participants cp where cp.conversation_id = dc.id) < 2
               or not exists (select 1 from public.direct_messages dm where dm.conversation_id = dc.id)
           );
    end if;

    -- 4. Rooms & calls
    delete from public.room_messages where sender_id = target_uid;
    delete from public.room_kicks where user_id = target_uid or kicked_by = target_uid;
    update public.rooms set created_by = null where created_by = target_uid;
    delete from public.call_sessions where caller_id = target_uid or callee_id = target_uid;

    -- 5. Arcade & Online Chess foreign-key cleanup
    delete from public.arcade_sessions
     where (challenger_id = target_uid or opponent_id = target_uid)
       and winner is null;
    update public.arcade_sessions
       set challenger_id = case when challenger_id = target_uid then null else challenger_id end,
           challenger_name = case when challenger_id = target_uid then 'Deleted User' else challenger_name end,
           opponent_id = case when opponent_id = target_uid then null else opponent_id end,
           opponent_name = case when opponent_id = target_uid then 'Deleted User' else opponent_name end
     where challenger_id = target_uid or opponent_id = target_uid;

    delete from public.chess_queue where user_id = target_uid;
    delete from public.chess_queue_cooldowns where user_id = target_uid;
    delete from public.chess_ratings where user_id = target_uid;
    delete from public.chess_challenges where from_user = target_uid or to_user = target_uid;
    delete from public.chess_reports where reporter_id = target_uid or reported_id = target_uid;
    delete from public.chess_fairplay_flags where subject_user_id = target_uid or partner_user_id = target_uid;
    update public.chess_audit_log set actor_id = null where actor_id = target_uid;
    delete from public.chess_moves
     where player_id = target_uid
        or game_id in (select id from public.chess_games where white_id = target_uid or black_id = target_uid);
    delete from public.chess_games where white_id = target_uid or black_id = target_uid;

    -- 6. Profile row (auth.users is deleted immediately afterward via auth.admin.deleteUser)
    delete from public.profiles where id = target_uid;
end;
$$;

revoke all on function public.admin_purge_user_account_data(uuid) from public, anon, authenticated;
grant execute on function public.admin_purge_user_account_data(uuid) to service_role;
