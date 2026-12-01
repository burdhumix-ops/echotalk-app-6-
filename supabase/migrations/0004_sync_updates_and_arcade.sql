-- EchoTalks Migration 0004: Arcade Chess Slate Sync, DM/Room Parity & Hardening
-- Non-destructive & idempotent: preserves all existing tables, rows, and policies.
-- Apply in Supabase Dashboard SQL Editor or via `supabase db push` AFTER 0001, 0002, and 0003.

-- ============================================================================
-- 1. EXTEND public.arcade_sessions WITH FULL TOURNAMENT SLATE STATE
-- ============================================================================

alter table public.arcade_sessions
    add column if not exists current_fen text not null default 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1',
    add column if not exists move_history jsonb not null default '[]'::jsonb,
    add column if not exists white_time_ms bigint not null default 300000,
    add column if not exists black_time_ms bigint not null default 300000,
    add column if not exists last_move_from_row integer,
    add column if not exists last_move_from_col integer,
    add column if not exists last_move_to_row integer,
    add column if not exists last_move_to_col integer;

alter table public.arcade_sessions
    drop constraint if exists arcade_sessions_clocks_non_negative;

alter table public.arcade_sessions
    add constraint arcade_sessions_clocks_non_negative
    check (white_time_ms >= 0 and black_time_ms >= 0);

drop trigger if exists trg_arcade_sessions_updated_at on public.arcade_sessions;
create trigger trg_arcade_sessions_updated_at
    before update on public.arcade_sessions
    for each row execute function public.touch_updated_at();

-- ============================================================================
-- 2. BACKFILL / ENSURE REALTIME PUBLICATION COVERAGE
-- ============================================================================

do $$
begin
    if exists (select 1 from pg_publication where pubname = 'supabase_realtime') then
        begin
            alter publication supabase_realtime add table public.arcade_sessions;
        exception when duplicate_object then null;
        end;
        begin
            alter publication supabase_realtime add table public.friendships;
        exception when duplicate_object then null;
        end;
    end if;
end $$;

-- ============================================================================
-- 3. CONVERSATION PARTICIPANT FLAGS & VIEW-ONCE / REACTION SAFETY
-- ============================================================================

-- Allow inserting own friendship acceptance or updating status only by participants (already enforced in 0001);
-- Add index to accelerate archived/pinned conversation lookups per user.
create index if not exists idx_conv_participants_user_flags
    on public.conversation_participants (user_id, pinned, archived);

-- Add index for active arcade sessions sorted by updated_at
create index if not exists idx_arcade_sessions_updated_at
    on public.arcade_sessions (updated_at desc);

-- Normalize any legacy UI-cased dm_permissions rows safely without breaking constraint
update public.profiles
set dm_permissions = case
    when lower(dm_permissions) in ('approved connections', 'friends_only', 'friends') then 'friends'
    when lower(dm_permissions) = 'nobody' then 'nobody'
    else 'everyone'
end
where dm_permissions not in ('everyone', 'friends', 'nobody');
