-- EchoTalks Migration 0005: Security Column-Level Guards & Performance Hardening
-- Non-destructive & idempotent: preserves all existing tables, rows, and policies.
-- Apply in Supabase Dashboard SQL Editor or via `supabase db push` AFTER 0001..0004.

-- ============================================================================
-- 1. COLUMN-LEVEL BEFORE UPDATE TRIGGERS FOR room_messages & direct_messages
-- ============================================================================

create or replace function public.enforce_room_message_update_columns()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
    v_role text := coalesce(current_setting('request.jwt.claim.role', true), '');
    v_uid uuid := auth.uid();
    v_is_admin boolean := public.is_admin_or_owner();
begin
    -- Service role / postgres maintenance bypasses interactive column checks
    if v_role = 'service_role' or current_user in ('postgres', 'supabase_admin') then
        return new;
    end if;

    -- Immutable identity and room ownership columns
    if new.id is distinct from old.id
       or new.room_id is distinct from old.room_id
       or new.sender_id is distinct from old.sender_id
       or new.created_at is distinct from old.created_at
    then
        raise exception 'Immutable room message identity columns cannot be modified';
    end if;

    -- Non-senders (who are not admins/owners) may only toggle reactions
    if v_uid is distinct from old.sender_id and not v_is_admin then
        if new.content is distinct from old.content
           or new.sender_name is distinct from old.sender_name
           or new.message_type is distinct from old.message_type
           or new.media_url is distinct from old.media_url
           or new.audio_duration is distinct from old.audio_duration
           or new.reply_to_id is distinct from old.reply_to_id
           or new.reply_to_sender is distinct from old.reply_to_sender
           or new.reply_to_text is distinct from old.reply_to_text
           or new.expires_at is distinct from old.expires_at
           or new.client_msg_id is distinct from old.client_msg_id
        then
            raise exception 'Only the author or an admin may edit room message content or expiry';
        end if;
    end if;

    return new;
end;
$$;

drop trigger if exists trg_room_messages_column_guard on public.room_messages;
create trigger trg_room_messages_column_guard
    before update on public.room_messages
    for each row execute function public.enforce_room_message_update_columns();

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

    -- Immutable DM metadata columns
    if new.id is distinct from old.id
       or new.conversation_id is distinct from old.conversation_id
       or new.sender_id is distinct from old.sender_id
       or new.sender_name is distinct from old.sender_name
       or new.message_type is distinct from old.message_type
       or new.media_url is distinct from old.media_url
       or new.is_view_once is distinct from old.is_view_once
       or new.client_msg_id is distinct from old.client_msg_id
       or new.created_at is distinct from old.created_at
    then
        raise exception 'Immutable direct message metadata columns cannot be modified';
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
-- 2. SAFE SELF-SERVICE ACCOUNT PRIVACY CLEANUP RPC
-- ============================================================================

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
        bio = '',
        avatar_url = '',
        banner_url = '',
        photos = '{}'::text[],
        updated_at = now()
    where id = v_uid;
end;
$$;

revoke all on function public.deactivate_own_profile() from public, anon;
grant execute on function public.deactivate_own_profile() to authenticated;

-- ============================================================================
-- 3. COMPOSITE PERFORMANCE INDEXES FOR HOT REALTIME & FEED QUERIES
-- ============================================================================

create index if not exists idx_room_messages_room_expires_created
    on public.room_messages (room_id, expires_at, created_at desc);

create index if not exists idx_direct_messages_conv_active_created
    on public.direct_messages (conversation_id, created_at desc)
    where unsent_at is null;

create index if not exists idx_call_sessions_callee_status_created
    on public.call_sessions (callee_id, status, created_at desc);
