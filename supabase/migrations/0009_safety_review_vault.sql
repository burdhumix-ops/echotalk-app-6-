-- EchoTalks Safety Vault Migration 0009
-- Additive & strictly zero-trust review queue for flagged content.
-- Fails immediately if public.vault_cases already exists.

do $$
begin
    if to_regclass('public.vault_cases') is not null then
        raise exception 'Table public.vault_cases already exists; aborting 0009_safety_review_vault.sql';
    end if;
end $$;

-- ============================================================================
-- 1. ACCOUNT STATE COLUMN ON public.profiles
-- ============================================================================

alter table public.profiles
    add column if not exists account_state text not null default 'active';

alter table public.profiles
    drop constraint if exists profiles_account_state_check;

alter table public.profiles
    add constraint profiles_account_state_check check (
        account_state in ('active', 'warned', 'disabled_under_review', 'permanently_blocked')
    );

-- Protect account_state from any direct client INSERT/UPDATE tampering
create or replace function public.protect_profile_sensitive_columns()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
    if public.is_service_or_db_admin() then
        return new;
    end if;

    if tg_op = 'INSERT' then
        if new.role is distinct from 'member' then
            raise exception 'Client cannot assign privileged profile role' using errcode = '42501';
        end if;
        if coalesce(new.is_verified, false) <> false
           or coalesce(new.verification_status, 'none') <> 'none'
           or coalesce(new.likes_count, 0) <> 0
           or coalesce(new.account_state, 'active') <> 'active' then
            raise exception 'Client cannot assign privileged verification, likes, or account_state fields' using errcode = '42501';
        end if;
        return new;
    end if;

    if tg_op = 'UPDATE' then
        if new.role is distinct from old.role then
            raise exception 'Modifying profile role from client session is not permitted' using errcode = '42501';
        end if;
        if new.account_state is distinct from old.account_state then
            raise exception 'Modifying profile account_state from client session is not permitted' using errcode = '42501';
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

-- Refuse self-reactivation when account is disabled_under_review or permanently_blocked
create or replace function public.reactivate_own_profile()
returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
    v_was_deactivated boolean := false;
    v_account_state text := 'active';
begin
    if v_uid is null then
        raise exception 'Authentication required';
    end if;

    select is_deactivated, account_state
      into v_was_deactivated, v_account_state
      from public.profiles
     where id = v_uid;

    if coalesce(v_account_state, 'active') in ('disabled_under_review', 'permanently_blocked') then
        raise exception 'This account is unavailable. Contact support.' using errcode = '42501';
    end if;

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

-- Helper for client auth gate (email / Google / restored session)
create or replace function public.check_my_account_state()
returns text
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
    v_state text;
begin
    if v_uid is null then
        return 'active';
    end if;

    select account_state
      into v_state
      from public.profiles
     where id = v_uid;

    return coalesce(v_state, 'active');
end;
$$;

revoke all on function public.check_my_account_state() from public, anon;
grant execute on function public.check_my_account_state() to authenticated, service_role;

-- ============================================================================
-- 2. SAFETY VAULT TABLES (ZERO DIRECT CLIENT ACCESS)
-- ============================================================================

create table public.vault_reviewers (
    user_id uuid primary key references public.profiles(id) on delete cascade,
    role text not null check (role in ('reviewer', 'senior_reviewer')),
    granted_by uuid references public.profiles(id) on delete set null,
    created_at timestamptz not null default timezone('utc', now())
);

alter table public.vault_reviewers enable row level security;
revoke all on table public.vault_reviewers from public, anon, authenticated;
grant select, insert, update, delete on table public.vault_reviewers to authenticated, service_role;

drop policy if exists "vault_reviewers_select_self_or_owner" on public.vault_reviewers;
create policy "vault_reviewers_select_self_or_owner" on public.vault_reviewers
    for select to authenticated
    using (user_id = auth.uid() or public.is_owner());

drop policy if exists "vault_reviewers_owner_insert" on public.vault_reviewers;
create policy "vault_reviewers_owner_insert" on public.vault_reviewers
    for insert to authenticated
    with check (public.is_owner());

drop policy if exists "vault_reviewers_owner_update" on public.vault_reviewers;
create policy "vault_reviewers_owner_update" on public.vault_reviewers
    for update to authenticated
    using (public.is_owner())
    with check (public.is_owner());

drop policy if exists "vault_reviewers_owner_delete" on public.vault_reviewers;
create policy "vault_reviewers_owner_delete" on public.vault_reviewers
    for delete to authenticated
    using (public.is_owner());

-- Seed existing owner profiles as senior_reviewer automatically
insert into public.vault_reviewers (user_id, role, granted_by)
select id, 'senior_reviewer', id
  from public.profiles
 where role = 'owner'
on conflict (user_id) do nothing;

create table public.vault_cases (
    id uuid primary key default gen_random_uuid(),
    source text not null check (source in ('report', 'image_classifier')),
    category text not null,
    reason_code text not null check (
        reason_code in (
            'harassment',
            'hate_speech',
            'threats_violence',
            'sexual_explicit',
            'graphic_violence',
            'self_harm',
            'scam_impersonation',
            'spam_abuse',
            'csam',
            'no_violation'
        )
    ),
    status text not null default 'pending' check (
        status in (
            'pending',
            'warned',
            'disabled_under_review',
            'permanently_blocked',
            'dismissed',
            'appealed',
            'legal_report_pending'
        )
    ),
    severity text not null default 'medium' check (severity in ('low', 'medium', 'high')),
    subject_user_id uuid references public.profiles(id) on delete set null,
    reporter_user_id uuid references public.profiles(id) on delete set null,
    item_kind text not null check (item_kind in ('text', 'image')),
    item_ref text not null,
    item_sha256 text,
    item_text_preview text,
    context jsonb not null default '[]'::jsonb check (
        jsonb_typeof(context) = 'array' and jsonb_array_length(context) <= 10
    ),
    context_kind text check (context_kind in ('dm', 'room', 'profile')),
    message_id uuid,
    conversation_id uuid,
    room_id text,
    is_csam boolean not null default false,
    vault_media_path text,
    pending_block_requester_id uuid references public.profiles(id) on delete set null,
    pending_block_reason_code text,
    pending_block_note text,
    pending_block_requested_at timestamptz,
    created_at timestamptz not null default timezone('utc', now()),
    decided_at timestamptz,
    purge_after timestamptz not null default (timezone('utc', now()) + interval '90 days'),
    legal_hold boolean not null default false,
    constraint vault_cases_csam_zero_copy check (
        (not is_csam) or (vault_media_path is null)
    )
);

create index idx_vault_cases_status_sev_created
    on public.vault_cases (status, severity, created_at asc);

create index idx_vault_cases_purge_after
    on public.vault_cases (purge_after)
    where legal_hold = false;

create index idx_vault_cases_subject
    on public.vault_cases (subject_user_id, created_at desc);

alter table public.vault_cases enable row level security;
revoke all on table public.vault_cases from public, anon, authenticated;
grant all on table public.vault_cases to service_role;

create table public.vault_decisions (
    id uuid primary key default gen_random_uuid(),
    case_id uuid not null references public.vault_cases(id) on delete cascade,
    reviewer_id uuid references public.profiles(id) on delete set null,
    action text not null check (
        action in (
            'dismiss',
            'warning',
            'disable_under_review',
            'permanent_block',
            'escalate',
            'approve_block',
            'reverse_disable'
        )
    ),
    reason_code text not null check (
        reason_code in (
            'harassment',
            'hate_speech',
            'threats_violence',
            'sexual_explicit',
            'graphic_violence',
            'self_harm',
            'scam_impersonation',
            'spam_abuse',
            'csam',
            'no_violation'
        )
    ),
    note text not null check (char_length(trim(note)) between 1 and 500),
    approver_id uuid references public.profiles(id) on delete set null,
    created_at timestamptz not null default timezone('utc', now())
);

create index idx_vault_decisions_case_created
    on public.vault_decisions (case_id, created_at desc);

alter table public.vault_decisions enable row level security;
revoke all on table public.vault_decisions from public, anon, authenticated;
grant all on table public.vault_decisions to service_role;

create table public.vault_access_log (
    id uuid primary key default gen_random_uuid(),
    case_id uuid references public.vault_cases(id) on delete set null,
    actor_id uuid,
    action text not null,
    detail jsonb not null default '{}'::jsonb,
    created_at timestamptz not null default timezone('utc', now())
);

create index idx_vault_access_log_case_created
    on public.vault_access_log (case_id, created_at desc);

create index idx_vault_access_log_created
    on public.vault_access_log (created_at asc);

alter table public.vault_access_log enable row level security;
revoke all on table public.vault_access_log from public, anon, authenticated;
grant all on table public.vault_access_log to service_role;

-- Append-only enforcement on vault_access_log:
-- Blocks UPDATE for everyone; blocks DELETE for everyone except service_role/DB admin deleting rows > 2 years old.
create or replace function public.vault_access_log_append_only()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
    if tg_op = 'UPDATE' then
        raise exception 'vault_access_log is append-only; updates are prohibited' using errcode = '42501';
    end if;

    if tg_op = 'DELETE' then
        if public.is_service_or_db_admin()
           and old.created_at < (timezone('utc', now()) - interval '2 years') then
            return old;
        end if;
        raise exception 'vault_access_log is append-only; only purge of rows older than 2 years is permitted' using errcode = '42501';
    end if;

    return new;
end;
$$;

drop trigger if exists trg_vault_access_log_append_only on public.vault_access_log;
create trigger trg_vault_access_log_append_only
    before update or delete on public.vault_access_log
    for each row execute function public.vault_access_log_append_only();

-- ============================================================================
-- 3. ADDITIVE SAFETY COLUMNS & GUARDS ON MESSAGES
-- ============================================================================

alter table public.direct_messages
    add column if not exists safety_case_id uuid references public.vault_cases(id) on delete set null,
    add column if not exists safety_blurred boolean not null default false,
    add column if not exists safety_removed boolean not null default false;

alter table public.room_messages
    add column if not exists safety_case_id uuid references public.vault_cases(id) on delete set null,
    add column if not exists safety_blurred boolean not null default false,
    add column if not exists safety_removed boolean not null default false;

-- Update DM column guard (0007) to also lock safety_* columns from client tampering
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
       or new.safety_case_id is distinct from old.safety_case_id
       or new.safety_blurred is distinct from old.safety_blurred
       or new.safety_removed is distinct from old.safety_removed
    then
        raise exception 'Immutable direct message metadata, safety, or expiration columns cannot be modified';
    end if;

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

create or replace function public.enforce_room_message_safety_columns()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
    if public.is_service_or_db_admin() then
        return new;
    end if;

    if new.safety_case_id is distinct from old.safety_case_id
       or new.safety_blurred is distinct from old.safety_blurred
       or new.safety_removed is distinct from old.safety_removed then
        raise exception 'Safety moderation columns cannot be modified by clients' using errcode = '42501';
    end if;

    return new;
end;
$$;

drop trigger if exists trg_room_messages_safety_guard on public.room_messages;
create trigger trg_room_messages_safety_guard
    before update on public.room_messages
    for each row execute function public.enforce_room_message_safety_columns();

-- ============================================================================
-- 4. PRIVATE REVIEW VAULT STORAGE BUCKET
-- ============================================================================

insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values (
    'review-vault',
    'review-vault',
    false,
    5242880,
    array['image/jpeg', 'image/png', 'image/webp']
)
on conflict (id) do update
set public = false,
    file_size_limit = excluded.file_size_limit,
    allowed_mime_types = excluded.allowed_mime_types;

-- Reviewers may sign/fetch a review-vault object ONLY after vault_reveal_item logs a 'reveal' row,
-- and NEVER for CSAM cases (which have no stored copy anyway).
drop policy if exists "review_vault_revealed_only" on storage.objects;
create policy "review_vault_revealed_only" on storage.objects
    for select to authenticated
    using (
        bucket_id = 'review-vault'
        and public.is_admin_or_owner()
        and exists (
            select 1
            from public.vault_reviewers vr
            where vr.user_id = auth.uid()
        )
        and exists (
            select 1
            from public.vault_cases vc
            where vc.vault_media_path = name
              and vc.is_csam = false
              and exists (
                  select 1
                  from public.vault_access_log val
                  where val.case_id = vc.id
                    and val.actor_id = auth.uid()
                    and val.action = 'reveal'
              )
        )
    );

-- ============================================================================
-- 5. SECURITY-DEFINER REVIEWER HELPERS & VAULT RPCs
-- ============================================================================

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

revoke all on function public.vault_current_reviewer_role() from public, anon;
grant execute on function public.vault_current_reviewer_role() to authenticated;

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

revoke all on function public.require_vault_reviewer(boolean) from public, anon, authenticated;

-- User-facing safety report submission (text / DM / room / profile)
-- Captures up to 10 context messages (5 before + 5 after) for reported DM or room messages only.
create or replace function public.vault_submit_report(
    p_subject_user_id uuid,
    p_reason_code text,
    p_item_kind text default 'text',
    p_item_ref text default '',
    p_item_text text default '',
    p_context_kind text default 'profile',
    p_message_id uuid default null,
    p_conversation_id uuid default null,
    p_room_id text default null
)
returns uuid
language plpgsql
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
    v_case_id uuid;
    v_category text;
    v_severity text;
    v_ref text;
    v_context jsonb := '[]'::jsonb;
    v_target_created timestamptz;
    v_before jsonb := '[]'::jsonb;
    v_after jsonb := '[]'::jsonb;
begin
    if v_uid is null then
        raise exception 'Authentication required' using errcode = '42501';
    end if;
    if p_subject_user_id is null then
        raise exception 'Subject user id is required' using errcode = '22023';
    end if;
    if p_subject_user_id = v_uid then
        raise exception 'You cannot report your own account' using errcode = '22023';
    end if;
    if p_reason_code not in (
        'harassment', 'hate_speech', 'threats_violence', 'sexual_explicit',
        'graphic_violence', 'self_harm', 'scam_impersonation', 'spam_abuse',
        'csam', 'no_violation'
    ) then
        raise exception 'Invalid reason code' using errcode = '22023';
    end if;
    if p_item_kind not in ('text', 'image') then
        raise exception 'Invalid item kind' using errcode = '22023';
    end if;

    v_category := case
        when p_reason_code = 'csam' then 'csam'
        when p_reason_code = 'sexual_explicit' then 'sexual'
        when p_reason_code = 'graphic_violence' then 'graphic'
        when p_reason_code in ('spam_abuse', 'scam_impersonation') then 'spam'
        else 'safety'
    end;

    v_severity := case
        when p_reason_code in ('csam', 'hate_speech', 'threats_violence', 'sexual_explicit', 'graphic_violence', 'self_harm') then 'high'
        when p_reason_code in ('harassment', 'scam_impersonation') then 'medium'
        else 'low'
    end;

    v_ref := coalesce(nullif(trim(p_item_ref), ''), coalesce(p_message_id::text, p_subject_user_id::text));

    -- Capture text-only context (max 5 before + 5 after) when a DM or room message is reported
    if p_context_kind = 'dm' and p_conversation_id is not null and p_message_id is not null then
        if not exists (
            select 1 from public.conversation_participants cp
            where cp.conversation_id = p_conversation_id and cp.user_id = v_uid
        ) then
            raise exception 'Not a participant in this conversation' using errcode = '42501';
        end if;

        select dm.created_at
          into v_target_created
          from public.direct_messages dm
         where dm.id = p_message_id
           and dm.conversation_id = p_conversation_id
           and dm.unsent_at is null;

        if v_target_created is not null then
            select coalesce(jsonb_agg(sub.entry order by sub.created_at asc), '[]'::jsonb)
              into v_before
              from (
                  select jsonb_build_object(
                             'sender', dm.sender_name,
                             'text', left(dm.content, 400),
                             'created_at', dm.created_at
                         ) as entry,
                         dm.created_at
                    from public.direct_messages dm
                   where dm.conversation_id = p_conversation_id
                     and dm.unsent_at is null
                     and dm.created_at < v_target_created
                   order by dm.created_at desc
                   limit 5
              ) sub;

            select coalesce(jsonb_agg(sub.entry order by sub.created_at asc), '[]'::jsonb)
              into v_after
              from (
                  select jsonb_build_object(
                             'sender', dm.sender_name,
                             'text', left(dm.content, 400),
                             'created_at', dm.created_at
                         ) as entry,
                         dm.created_at
                    from public.direct_messages dm
                   where dm.conversation_id = p_conversation_id
                     and dm.unsent_at is null
                     and dm.created_at > v_target_created
                   order by dm.created_at asc
                   limit 5
              ) sub;

            v_context := v_before || v_after;
        end if;
    elsif p_context_kind = 'room' and p_room_id is not null and p_message_id is not null then
        select rm.created_at
          into v_target_created
          from public.room_messages rm
         where rm.id = p_message_id
           and rm.room_id = p_room_id;

        if v_target_created is not null then
            select coalesce(jsonb_agg(sub.entry order by sub.created_at asc), '[]'::jsonb)
              into v_before
              from (
                  select jsonb_build_object(
                             'sender', rm.sender_name,
                             'text', left(rm.content, 400),
                             'created_at', rm.created_at
                         ) as entry,
                         rm.created_at
                    from public.room_messages rm
                   where rm.room_id = p_room_id
                     and rm.created_at < v_target_created
                   order by rm.created_at desc
                   limit 5
              ) sub;

            select coalesce(jsonb_agg(sub.entry order by sub.created_at asc), '[]'::jsonb)
              into v_after
              from (
                  select jsonb_build_object(
                             'sender', rm.sender_name,
                             'text', left(rm.content, 400),
                             'created_at', rm.created_at
                         ) as entry,
                         rm.created_at
                    from public.room_messages rm
                   where rm.room_id = p_room_id
                     and rm.created_at > v_target_created
                   order by rm.created_at asc
                   limit 5
              ) sub;

            v_context := v_before || v_after;
        end if;
    end if;

    insert into public.vault_cases (
        source,
        category,
        reason_code,
        status,
        severity,
        subject_user_id,
        reporter_user_id,
        item_kind,
        item_ref,
        item_text_preview,
        context,
        context_kind,
        message_id,
        conversation_id,
        room_id,
        is_csam,
        legal_hold,
        created_at,
        purge_after
    )
    values (
        'report',
        v_category,
        p_reason_code,
        'pending',
        v_severity,
        p_subject_user_id,
        v_uid,
        p_item_kind,
        v_ref,
        left(coalesce(p_item_text, ''), 1000),
        v_context,
        p_context_kind,
        p_message_id,
        p_conversation_id,
        p_room_id,
        false,
        false,
        timezone('utc', now()),
        timezone('utc', now()) + interval '90 days'
    )
    returning id into v_case_id;

    insert into public.vault_access_log (case_id, actor_id, action, detail)
    values (
        v_case_id,
        v_uid,
        'report_created',
        jsonb_build_object('reason_code', p_reason_code, 'context_kind', p_context_kind)
    );

    return v_case_id;
end;
$$;

revoke all on function public.vault_submit_report(uuid, text, text, text, text, text, uuid, uuid, text) from public, anon;
grant execute on function public.vault_submit_report(uuid, text, text, text, text, text, uuid, uuid, text) to authenticated;

-- Helper: log reviewer decision/view action & return case summary list WITHOUT reporter_user_id
create or replace function public.vault_list_cases(
    p_status text default null,
    p_category text default null,
    p_page integer default 0
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
    v_offset integer := greatest(0, coalesce(p_page, 0)) * 30;
    v_rows jsonb := '[]'::jsonb;
    v_pending_count integer := 0;
    v_second_approval_count integer := 0;
begin
    perform public.require_vault_reviewer(false);

    select count(*)
      into v_pending_count
      from public.vault_cases vc
     where vc.status in ('pending', 'legal_report_pending')
       and vc.pending_block_requester_id is null;

    select count(*)
      into v_second_approval_count
      from public.vault_cases vc
     where vc.pending_block_requester_id is not null
       and vc.status <> 'permanently_blocked';

    select coalesce(jsonb_agg(item), '[]'::jsonb)
      into v_rows
      from (
          select jsonb_build_object(
                     'id', vc.id,
                     'source', vc.source,
                     'category', vc.category,
                     'reason_code', vc.reason_code,
                     'status', vc.status,
                     'severity', vc.severity,
                     'subject_user_id', vc.subject_user_id,
                     'subject_username', coalesce(nullif(p.username, ''), p.display_name, 'Unknown'),
                     'item_kind', vc.item_kind,
                     'is_csam', vc.is_csam,
                     'needs_second_approval', (vc.pending_block_requester_id is not null and vc.status <> 'permanently_blocked'),
                     'created_at', vc.created_at,
                     'decided_at', vc.decided_at,
                     'legal_hold', vc.legal_hold
                 ) as item
            from public.vault_cases vc
            left join public.profiles p on p.id = vc.subject_user_id
           where (
                 p_status is null
                 or (p_status = 'second_approval' and vc.pending_block_requester_id is not null and vc.status <> 'permanently_blocked')
                 or (p_status = 'appeals' and (
                        vc.status = 'appealed'
                        or (vc.decided_at is not null and vc.decided_at >= timezone('utc', now()) - interval '14 days' and vc.status in ('warned', 'disabled_under_review', 'permanently_blocked'))
                    ))
                 or (p_status = 'recently_decided' and vc.decided_at is not null)
                 or (p_status = 'pending' and vc.status in ('pending', 'legal_report_pending') and vc.pending_block_requester_id is null)
                 or (vc.status = p_status)
           )
             and (p_category is null or vc.category = p_category)
           order by
                 case vc.severity when 'high' then 0 when 'medium' then 1 else 2 end asc,
                 vc.created_at asc
           limit 30 offset v_offset
      ) q;

    insert into public.vault_access_log (case_id, actor_id, action, detail)
    values (
        null,
        v_uid,
        'list',
        jsonb_build_object('status', p_status, 'category', p_category, 'page', coalesce(p_page, 0))
    );

    return jsonb_build_object(
        'cases', v_rows,
        'pending_count', v_pending_count,
        'second_approval_count', v_second_approval_count
    );
end;
$$;

revoke all on function public.vault_list_cases(text, text, integer) from public, anon;
grant execute on function public.vault_list_cases(text, text, integer) to authenticated;

create or replace function public.vault_get_case(p_case_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
    v_case public.vault_cases%rowtype;
    v_subject public.profiles%rowtype;
    v_prior_warnings integer := 0;
    v_account_age_days integer := 0;
    v_decisions jsonb := '[]'::jsonb;
begin
    perform public.require_vault_reviewer(false);

    select *
      into v_case
      from public.vault_cases
     where id = p_case_id;

    if not found then
        raise exception 'Case not found' using errcode = 'P0002';
    end if;

    select *
      into v_subject
      from public.profiles
     where id = v_case.subject_user_id;

    if found then
        v_account_age_days := greatest(
            0,
            floor(extract(epoch from (timezone('utc', now()) - v_subject.created_at)) / 86400.0)::integer
        );
    end if;

    select count(*)
      into v_prior_warnings
      from public.vault_decisions vd
      join public.vault_cases vc on vc.id = vd.case_id
     where vc.subject_user_id = v_case.subject_user_id
       and vd.action = 'warning';

    select coalesce(jsonb_agg(
        jsonb_build_object(
            'id', vd.id,
            'reviewer_id', vd.reviewer_id,
            'action', vd.action,
            'reason_code', vd.reason_code,
            'note', vd.note,
            'approver_id', vd.approver_id,
            'created_at', vd.created_at
        ) order by vd.created_at desc
    ), '[]'::jsonb)
      into v_decisions
      from public.vault_decisions vd
     where vd.case_id = p_case_id;

    insert into public.vault_access_log (case_id, actor_id, action, detail)
    values (
        p_case_id,
        v_uid,
        'view',
        jsonb_build_object('is_csam', v_case.is_csam)
    );

    -- NEVER return reporter_user_id; NEVER expose CSAM path or media reference
    return jsonb_build_object(
        'id', v_case.id,
        'source', v_case.source,
        'category', v_case.category,
        'reason_code', v_case.reason_code,
        'status', v_case.status,
        'severity', v_case.severity,
        'subject_user_id', v_case.subject_user_id,
        'item_kind', v_case.item_kind,
        'item_ref', case when v_case.is_csam then '[CSAM_BLOCKED]' else v_case.item_ref end,
        'item_sha256', v_case.item_sha256,
        'item_text_preview', case when v_case.is_csam then null else v_case.item_text_preview end,
        'context', case when v_case.is_csam then '[]'::jsonb else v_case.context end,
        'context_kind', v_case.context_kind,
        'is_csam', v_case.is_csam,
        'has_vault_copy', (not v_case.is_csam and v_case.vault_media_path is not null),
        'pending_block_requester_id', v_case.pending_block_requester_id,
        'pending_block_reason_code', v_case.pending_block_reason_code,
        'pending_block_note', v_case.pending_block_note,
        'pending_block_requested_at', v_case.pending_block_requested_at,
        'created_at', v_case.created_at,
        'decided_at', v_case.decided_at,
        'purge_after', v_case.purge_after,
        'legal_hold', v_case.legal_hold,
        'subject_summary', jsonb_build_object(
            'username', coalesce(nullif(v_subject.username, ''), v_subject.display_name, 'Deleted User'),
            'account_age_days', v_account_age_days,
            'prior_warnings', v_prior_warnings,
            'account_state', coalesce(v_subject.account_state, 'active')
        ),
        'decisions', v_decisions
    );
end;
$$;

revoke all on function public.vault_get_case(uuid) from public, anon;
grant execute on function public.vault_get_case(uuid) to authenticated;

create or replace function public.vault_reveal_item(p_case_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
    v_case public.vault_cases%rowtype;
begin
    perform public.require_vault_reviewer(false);

    select *
      into v_case
      from public.vault_cases
     where id = p_case_id;

    if not found then
        raise exception 'Case not found' using errcode = 'P0002';
    end if;

    -- CSAM RULE 7: NEVER display CSAM to anyone, including reviewers and owner
    if v_case.is_csam then
        insert into public.vault_access_log (case_id, actor_id, action, detail)
        values (p_case_id, v_uid, 'reveal_blocked_csam', jsonb_build_object('blocked', true));
        raise exception 'CSAM content is strictly blocked and cannot be displayed' using errcode = '42501';
    end if;

    insert into public.vault_access_log (case_id, actor_id, action, detail)
    values (p_case_id, v_uid, 'reveal', jsonb_build_object('item_kind', v_case.item_kind));

    return jsonb_build_object(
        'case_id', v_case.id,
        'item_kind', v_case.item_kind,
        'item_ref', v_case.item_ref,
        'item_text_preview', v_case.item_text_preview,
        'vault_media_path', v_case.vault_media_path
    );
end;
$$;

revoke all on function public.vault_reveal_item(uuid) from public, anon;
grant execute on function public.vault_reveal_item(uuid) to authenticated;

create or replace function public.vault_link_case_message(
    p_case_id uuid,
    p_message_id uuid
)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
    v_updated integer := 0;
begin
    if v_uid is null or p_case_id is null or p_message_id is null then
        return false;
    end if;

    update public.vault_cases
       set message_id = p_message_id
     where id = p_case_id
       and subject_user_id = v_uid
       and message_id is null;

    get diagnostics v_updated = row_count;
    return v_updated > 0;
end;
$$;

revoke all on function public.vault_link_case_message(uuid, uuid) from public, anon;
grant execute on function public.vault_link_case_message(uuid, uuid) to authenticated;

create or replace function public.vault_apply_message_outcome(
    p_case public.vault_cases,
    p_remove_media boolean,
    p_unblur_only boolean
)
returns void
language plpgsql
security definer
set search_path = public
as $$
begin
    if p_case.message_id is null and p_case.id is null then
        return;
    end if;

    if p_unblur_only then
        update public.direct_messages
           set safety_blurred = false
         where id = p_case.message_id
            or safety_case_id = p_case.id;

        update public.room_messages
           set safety_blurred = false
         where id = p_case.message_id
            or safety_case_id = p_case.id;
    elsif p_remove_media then
        update public.direct_messages
           set safety_blurred = false,
               safety_removed = true,
               media_url = null,
               content = case
                   when message_type in ('image', 'doodle') then '[Media removed by Safety Review]'
                   else content
               end
         where id = p_case.message_id
            or safety_case_id = p_case.id;

        update public.room_messages
           set safety_blurred = false,
               safety_removed = true,
               media_url = null,
               content = case
                   when message_type = 'image' then '[Media removed by Safety Review]'
                   else content
               end
         where id = p_case.message_id
            or safety_case_id = p_case.id;
    end if;
end;
$$;

revoke all on function public.vault_apply_message_outcome(public.vault_cases, boolean, boolean) from public, anon, authenticated;

create or replace function public.vault_decide(
    p_case_id uuid,
    p_action text,
    p_reason_code text,
    p_note text
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
    v_case public.vault_cases%rowtype;
    v_clean_note text := trim(coalesce(p_note, ''));
    v_new_status text;
    v_new_account_state text;
    v_now timestamptz := timezone('utc', now());
begin
    perform public.require_vault_reviewer(false);

    if p_action = 'permanent_block' then
        raise exception 'Use vault_request_block and second-reviewer approval for permanent blocks' using errcode = '22023';
    end if;
    if p_action not in ('dismiss', 'warning', 'disable_under_review', 'escalate') then
        raise exception 'Unsupported decision action: %', p_action using errcode = '22023';
    end if;
    if p_reason_code not in (
        'harassment', 'hate_speech', 'threats_violence', 'sexual_explicit',
        'graphic_violence', 'self_harm', 'scam_impersonation', 'spam_abuse',
        'csam', 'no_violation'
    ) then
        raise exception 'Invalid reason code' using errcode = '22023';
    end if;
    if char_length(v_clean_note) = 0 or char_length(v_clean_note) > 500 then
        raise exception 'Note must be between 1 and 500 characters' using errcode = '22023';
    end if;

    select *
      into v_case
      from public.vault_cases
     where id = p_case_id
     for update;

    if not found then
        raise exception 'Case not found' using errcode = 'P0002';
    end if;

    if v_uid = v_case.subject_user_id or v_uid = v_case.reporter_user_id then
        raise exception 'Reviewer cannot decide a case where they are the subject or reporter' using errcode = '42501';
    end if;

    v_new_status := case p_action
        when 'dismiss' then 'dismissed'
        when 'warning' then 'warned'
        when 'disable_under_review' then 'disabled_under_review'
        when 'escalate' then 'pending'
    end;

    insert into public.vault_decisions (case_id, reviewer_id, action, reason_code, note)
    values (p_case_id, v_uid, p_action, p_reason_code, v_clean_note);

    if p_action = 'escalate' then
        update public.vault_cases
           set severity = 'high',
               reason_code = p_reason_code,
               legal_hold = true
         where id = p_case_id;
    else
        update public.vault_cases
           set status = v_new_status,
               reason_code = p_reason_code,
               decided_at = v_now,
               purge_after = v_now + interval '30 days',
               pending_block_requester_id = null,
               pending_block_reason_code = null,
               pending_block_note = null,
               pending_block_requested_at = null
         where id = p_case_id;
    end if;

    if p_action = 'warning' then
        v_new_account_state := 'warned';
        update public.profiles
           set account_state = case when account_state = 'active' then 'warned' else account_state end,
               updated_at = v_now
         where id = v_case.subject_user_id;
        perform public.vault_apply_message_outcome(v_case, true, false);
    elsif p_action = 'disable_under_review' then
        v_new_account_state := 'disabled_under_review';
        update public.profiles
           set account_state = case when account_state <> 'permanently_blocked' then 'disabled_under_review' else account_state end,
               is_online = false,
               updated_at = v_now
         where id = v_case.subject_user_id;
        perform public.vault_apply_message_outcome(v_case, true, false);
    elsif p_action = 'dismiss' then
        perform public.vault_apply_message_outcome(v_case, false, true);
    end if;

    insert into public.vault_access_log (case_id, actor_id, action, detail)
    values (
        p_case_id,
        v_uid,
        'decide_' || p_action,
        jsonb_build_object('reason_code', p_reason_code, 'new_status', v_new_status)
    );

    return jsonb_build_object('case_id', p_case_id, 'status', v_new_status);
end;
$$;

revoke all on function public.vault_decide(uuid, text, text, text) from public, anon;
grant execute on function public.vault_decide(uuid, text, text, text) to authenticated;

create or replace function public.vault_request_block(
    p_case_id uuid,
    p_reason_code text,
    p_note text
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
    v_case public.vault_cases%rowtype;
    v_clean_note text := trim(coalesce(p_note, ''));
    v_now timestamptz := timezone('utc', now());
begin
    -- Only a senior_reviewer can request a permanent block
    perform public.require_vault_reviewer(true);

    if p_reason_code not in (
        'harassment', 'hate_speech', 'threats_violence', 'sexual_explicit',
        'graphic_violence', 'self_harm', 'scam_impersonation', 'spam_abuse',
        'csam', 'no_violation'
    ) then
        raise exception 'Invalid reason code' using errcode = '22023';
    end if;
    if char_length(v_clean_note) = 0 or char_length(v_clean_note) > 500 then
        raise exception 'Note must be between 1 and 500 characters' using errcode = '22023';
    end if;

    select *
      into v_case
      from public.vault_cases
     where id = p_case_id
     for update;

    if not found then
        raise exception 'Case not found' using errcode = 'P0002';
    end if;
    if v_uid = v_case.subject_user_id or v_uid = v_case.reporter_user_id then
        raise exception 'Reviewer cannot request block for a case where they are subject or reporter' using errcode = '42501';
    end if;

    insert into public.vault_decisions (case_id, reviewer_id, action, reason_code, note)
    values (p_case_id, v_uid, 'permanent_block', p_reason_code, v_clean_note);

    update public.vault_cases
       set pending_block_requester_id = v_uid,
           pending_block_reason_code = p_reason_code,
           pending_block_note = v_clean_note,
           pending_block_requested_at = v_now,
           reason_code = p_reason_code
     where id = p_case_id;

    insert into public.vault_access_log (case_id, actor_id, action, detail)
    values (p_case_id, v_uid, 'request_block', jsonb_build_object('reason_code', p_reason_code));

    return jsonb_build_object('case_id', p_case_id, 'pending_second_approval', true);
end;
$$;

revoke all on function public.vault_request_block(uuid, text, text) from public, anon;
grant execute on function public.vault_request_block(uuid, text, text) to authenticated;

create or replace function public.vault_approve_block(
    p_case_id uuid,
    p_note text default 'Approved permanent block on second review'
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
    v_case public.vault_cases%rowtype;
    v_clean_note text := trim(coalesce(nullif(p_note, ''), 'Approved permanent block on second review'));
    v_now timestamptz := timezone('utc', now());
    v_reason text;
begin
    perform public.require_vault_reviewer(false);

    if char_length(v_clean_note) > 500 then
        raise exception 'Note must not exceed 500 characters' using errcode = '22023';
    end if;

    select *
      into v_case
      from public.vault_cases
     where id = p_case_id
     for update;

    if not found then
        raise exception 'Case not found' using errcode = 'P0002';
    end if;
    if v_case.pending_block_requester_id is null then
        raise exception 'Case is not pending permanent block approval' using errcode = '22023';
    end if;
    if v_uid = v_case.pending_block_requester_id
       or v_uid = v_case.subject_user_id
       or v_uid = v_case.reporter_user_id then
        raise exception 'Second approver must differ from requester, reporter, and subject' using errcode = '42501';
    end if;

    v_reason := coalesce(v_case.pending_block_reason_code, v_case.reason_code);

    insert into public.vault_decisions (case_id, reviewer_id, action, reason_code, note, approver_id)
    values (p_case_id, v_uid, 'approve_block', v_reason, v_clean_note, v_uid);

    update public.vault_cases
       set status = 'permanently_blocked',
           reason_code = v_reason,
           decided_at = v_now,
           purge_after = v_now + interval '30 days'
     where id = p_case_id;

    update public.profiles
       set account_state = 'permanently_blocked',
           is_online = false,
           updated_at = v_now
     where id = v_case.subject_user_id;

    perform public.vault_apply_message_outcome(v_case, true, false);

    insert into public.vault_access_log (case_id, actor_id, action, detail)
    values (p_case_id, v_uid, 'approve_block', jsonb_build_object('requester_id', v_case.pending_block_requester_id));

    return jsonb_build_object('case_id', p_case_id, 'status', 'permanently_blocked');
end;
$$;

revoke all on function public.vault_approve_block(uuid, text) from public, anon;
grant execute on function public.vault_approve_block(uuid, text) to authenticated;

create or replace function public.vault_reverse_disable(
    p_case_id uuid,
    p_note text
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
    v_case public.vault_cases%rowtype;
    v_clean_note text := trim(coalesce(p_note, ''));
    v_now timestamptz := timezone('utc', now());
begin
    perform public.require_vault_reviewer(false);

    if char_length(v_clean_note) = 0 or char_length(v_clean_note) > 500 then
        raise exception 'Note must be between 1 and 500 characters' using errcode = '22023';
    end if;

    select *
      into v_case
      from public.vault_cases
     where id = p_case_id
     for update;

    if not found then
        raise exception 'Case not found' using errcode = 'P0002';
    end if;
    if v_uid = v_case.subject_user_id or v_uid = v_case.reporter_user_id then
        raise exception 'Reviewer cannot reverse a case where they are subject or reporter' using errcode = '42501';
    end if;

    insert into public.vault_decisions (case_id, reviewer_id, action, reason_code, note)
    values (p_case_id, v_uid, 'reverse_disable', 'no_violation', v_clean_note);

    update public.vault_cases
       set status = 'dismissed',
           decided_at = v_now,
           purge_after = v_now + interval '30 days'
     where id = p_case_id;

    -- Reversing a disable restores account_state to active and nothing else
    update public.profiles
       set account_state = 'active'
     where id = v_case.subject_user_id;

    insert into public.vault_access_log (case_id, actor_id, action, detail)
    values (p_case_id, v_uid, 'reverse_disable', jsonb_build_object('restored_account_state', 'active'));

    return jsonb_build_object('case_id', p_case_id, 'account_state', 'active');
end;
$$;

revoke all on function public.vault_reverse_disable(uuid, text) from public, anon;
grant execute on function public.vault_reverse_disable(uuid, text) to authenticated;

-- ============================================================================
-- 6. SCHEDULE DAILY VAULT PURGE (IF pg_cron IS AVAILABLE)
-- ============================================================================
-- Attempts to schedule daily purge SQL fallback via pg_cron if installed;
-- Edge Function vault-purge performs full storage + case purge on external/cron schedule.
do $$
begin
    if exists (select 1 from pg_extension where extname = 'pg_cron') then
        perform cron.schedule(
            'echotalks-safety-vault-log-trim',
            '15 3 * * *',
            $cmd$
            delete from public.vault_access_log
             where created_at < (timezone('utc', now()) - interval '2 years');
            $cmd$
        );
    end if;
exception when others then
    raise notice 'pg_cron not scheduled automatically; configure external daily scheduler for vault-purge Edge Function.';
end $$;
