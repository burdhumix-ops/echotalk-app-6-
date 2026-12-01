-- EchoTalks Migration 0007: Server-Enforced Direct Message 24-Hour Expiration
-- Additive & idempotent: preserves existing DMs, room behavior, and view-once mechanics.
-- Review before applying in Supabase SQL Editor or `supabase db push` AFTER 0001..0006.

-- ============================================================================
-- 1. ADDITIVE EXPIRATION COLUMN & COMPOSITE INDEXES
-- ============================================================================

alter table public.direct_messages
    add column if not exists expires_at timestamptz;

update public.direct_messages
   set expires_at = coalesce(created_at, now()) + interval '24 hours'
 where expires_at is null;

alter table public.direct_messages
    alter column expires_at set default (now() + interval '24 hours'),
    alter column expires_at set not null;

create index if not exists idx_direct_messages_expires_at
    on public.direct_messages (expires_at);

create index if not exists idx_direct_messages_conv_expires_created
    on public.direct_messages (conversation_id, expires_at, created_at desc)
    where unsent_at is null;

-- ============================================================================
-- 2. SERVER-CONTROLLED EXPIRATION ASSIGNMENT & ANTI-TAMPER GUARD
-- ============================================================================

create or replace function public.set_direct_message_expiry()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
    if new.created_at is null then
        new.created_at := now();
    end if;

    -- Always enforce 24-hour server retention regardless of any client payload timestamp.
    new.expires_at := new.created_at + interval '24 hours';
    return new;
end;
$$;

drop trigger if exists trg_direct_message_expiry on public.direct_messages;
create trigger trg_direct_message_expiry
    before insert on public.direct_messages
    for each row execute function public.set_direct_message_expiry();

-- Extend the existing direct_messages BEFORE UPDATE column guard (from 0005)
-- to reject any client attempt to alter expires_at while preserving view-once and reactions.
create or replace function public.enforce_direct_message_update_columns()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
    v_role text := coalesce(current_setting('request.jwt.claim.role', true), '');
    v_uid uuid := auth.uid();
begin
    if v_role = 'service_role' or current_user in ('postgres', 'supabase_admin') then
        return new;
    end if;

    -- Immutable DM metadata and server-enforced retention columns
    if new.id is distinct from old.id
       or new.conversation_id is distinct from old.conversation_id
       or new.sender_id is distinct from old.sender_id
       or new.sender_name is distinct from old.sender_name
       or new.message_type is distinct from old.message_type
       or new.media_url is distinct from old.media_url
       or new.is_view_once is distinct from old.is_view_once
       or new.client_msg_id is distinct from old.client_msg_id
       or new.created_at is distinct from old.created_at
       or new.expires_at is distinct from old.expires_at
    then
        raise exception 'Immutable direct message metadata or expiration columns cannot be modified';
    end if;

    -- Recipients (non-senders) may only update reactions, delivery status, and viewed flag
    if v_uid is distinct from old.sender_id then
        if new.content is distinct from old.content
           or new.edited_at is distinct from old.edited_at
           or new.unsent_at is distinct from old.unsent_at
           or new.audio_duration is distinct from old.audio_duration
           or new.audio_waveform is distinct from old.audio_waveform
           or new.challenge_data is distinct from old.challenge_data
           or new.sticker_pack_id is distinct from old.sticker_pack_id
           or new.reply_to_id is distinct from old.reply_to_id
           or new.reply_to_sender is distinct from old.reply_to_sender
           or new.reply_to_text is distinct from old.reply_to_text
           or new.is_forwarded is distinct from old.is_forwarded
           or new.forwarded_from is distinct from old.forwarded_from
        then
            raise exception 'Recipients can only update delivery_status, viewed, or reactions';
        end if;
    end if;

    return new;
end;
$$;

drop trigger if exists trg_direct_messages_column_guard on public.direct_messages;
create trigger trg_direct_messages_column_guard
    before update on public.direct_messages
    for each row execute function public.enforce_direct_message_update_columns();

-- ============================================================================
-- 3. RLS QUERY FILTERING & EXPIRED MESSAGE CLEANUP RPC
-- ============================================================================

drop policy if exists "dm_select_participant" on public.direct_messages;
create policy "dm_select_participant" on public.direct_messages
    for select to authenticated
    using (
        public.is_conversation_participant(conversation_id)
        and unsent_at is null
        and expires_at > now()
    );

drop policy if exists "dm_update_participant" on public.direct_messages;
create policy "dm_update_participant" on public.direct_messages
    for update to authenticated
    using (
        public.is_conversation_participant(conversation_id)
        and unsent_at is null
        and expires_at > now()
    )
    with check (
        public.is_conversation_participant(conversation_id)
        and expires_at > now()
    );

create or replace function public.prune_expired_direct_messages(max_batch integer default 200)
returns integer
language plpgsql
security definer
set search_path = public
as $$
declare
    v_deleted integer := 0;
    v_limit integer := greatest(1, least(coalesce(max_batch, 200), 1000));
begin
    if auth.uid() is null and not public.is_service_or_db_admin() then
        raise exception 'Authentication required';
    end if;

    with doomed as (
        select id
        from public.direct_messages
        where expires_at <= now()
        order by expires_at asc
        limit v_limit
    )
    delete from public.direct_messages dm
    using doomed d
    where dm.id = d.id;

    get diagnostics v_deleted = row_count;
    return v_deleted;
end;
$$;

revoke all on function public.prune_expired_direct_messages(integer) from public, anon;
grant execute on function public.prune_expired_direct_messages(integer) to authenticated, service_role;
