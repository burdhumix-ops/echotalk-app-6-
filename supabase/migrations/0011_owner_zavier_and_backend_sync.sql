-- EchoTalks Migration 0011: Official Owner Safety Vault Immunity & Backend Role Sync
-- Additive & idempotent: apply AFTER 0001..0010.

-- ============================================================================
-- 1. KEEP server_set_profile_role IN SYNC WITH OFFICIAL OWNER & SINGLE-OWNER INDEX
-- ============================================================================

create or replace function public.server_set_profile_role(
    target_user_id uuid,
    new_role text
)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
    v_exists boolean := false;
begin
    if not public.is_service_or_db_admin() then
        raise exception 'Role assignment requires service_role or database admin privileges' using errcode = '42501';
    end if;

    if new_role not in ('member', 'admin', 'owner') then
        raise exception 'Invalid role: %', new_role using errcode = '22023';
    end if;

    select exists (select 1 from public.profiles where id = target_user_id)
      into v_exists;

    if not v_exists then
        raise exception 'Profile not found for user id: %', target_user_id using errcode = 'P0002';
    end if;

    perform set_config('echotalk.owner_transfer_active', 'true', true);

    if new_role = 'owner' then
        -- Demote any prior official owner first so idx_profiles_single_official_owner stays satisfied
        update public.profiles
           set is_official_owner = false,
               role = case when role = 'owner' then 'admin' else role end,
               updated_at = timezone('utc', now())
         where (is_official_owner = true or role = 'owner')
           and id <> target_user_id;

        update public.profiles
           set role = 'owner',
               is_official_owner = true,
               is_verified = true,
               verification_status = 'approved',
               account_state = 'active',
               is_deactivated = false,
               updated_at = timezone('utc', now())
         where id = target_user_id;

        insert into public.vault_reviewers (user_id, role, granted_by)
        values (target_user_id, 'senior_reviewer', target_user_id)
        on conflict (user_id) do update
            set role = 'senior_reviewer',
                granted_by = excluded.granted_by;
    else
        update public.profiles
           set role = new_role,
               is_official_owner = false,
               updated_at = timezone('utc', now())
         where id = target_user_id;
    end if;

    insert into public.owner_audit_log (actor_id, action, target_user_id, detail)
    values (
        target_user_id,
        'SERVER_ROLE_UPDATED',
        target_user_id,
        jsonb_build_object('new_role', new_role, 'is_official_owner', (new_role = 'owner'))
    );
end;
$$;

revoke all on function public.server_set_profile_role(uuid, text) from public, anon, authenticated;
grant execute on function public.server_set_profile_role(uuid, text) to service_role;

-- ============================================================================
-- 2. SAFETY VAULT SANCTION IMMUNITY FOR OFFICIAL OWNER
-- ============================================================================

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
    v_subject_is_owner boolean := false;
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

    if p_action <> 'dismiss' and v_case.subject_user_id is not null then
        select (is_official_owner = true or role = 'owner')
          into v_subject_is_owner
          from public.profiles
         where id = v_case.subject_user_id;

        if coalesce(v_subject_is_owner, false) then
            raise exception 'Official owner account cannot be sanctioned or blocked via Safety Vault.' using errcode = '42501';
        end if;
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
        update public.profiles
           set account_state = case when account_state = 'active' then 'warned' else account_state end,
               updated_at = v_now
         where id = v_case.subject_user_id;
        perform public.vault_apply_message_outcome(v_case, true, false);
    elsif p_action = 'disable_under_review' then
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
    v_subject_is_owner boolean := false;
    v_now timestamptz := timezone('utc', now());
begin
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

    if v_case.subject_user_id is not null then
        select (is_official_owner = true or role = 'owner')
          into v_subject_is_owner
          from public.profiles
         where id = v_case.subject_user_id;

        if coalesce(v_subject_is_owner, false) then
            raise exception 'Official owner account cannot be sanctioned or blocked via Safety Vault.' using errcode = '42501';
        end if;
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
    v_subject_is_owner boolean := false;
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

    if v_case.subject_user_id is not null then
        select (is_official_owner = true or role = 'owner')
          into v_subject_is_owner
          from public.profiles
         where id = v_case.subject_user_id;

        if coalesce(v_subject_is_owner, false) then
            raise exception 'Official owner account cannot be sanctioned or blocked via Safety Vault.' using errcode = '42501';
        end if;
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
    v_subject_is_owner boolean := false;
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

    if v_case.subject_user_id is not null then
        select (is_official_owner = true or role = 'owner')
          into v_subject_is_owner
          from public.profiles
         where id = v_case.subject_user_id;

        if coalesce(v_subject_is_owner, false) and not public.is_owner() then
            raise exception 'Official owner status cannot be altered by another reviewer.' using errcode = '42501';
        end if;
    end if;

    insert into public.vault_decisions (case_id, reviewer_id, action, reason_code, note)
    values (p_case_id, v_uid, 'reverse_disable', 'no_violation', v_clean_note);

    update public.vault_cases
       set status = 'dismissed',
           decided_at = v_now,
           purge_after = v_now + interval '30 days'
     where id = p_case_id;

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
-- 3. PREVENT ACCIDENTAL DEACTIVATION OR PURGE OF SOLE OFFICIAL OWNER
-- ============================================================================

create or replace function public.deactivate_own_profile()
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
    v_is_owner boolean := false;
begin
    if v_uid is null then
        raise exception 'Authentication required';
    end if;

    select (is_official_owner = true or role = 'owner')
      into v_is_owner
      from public.profiles
     where id = v_uid;

    if coalesce(v_is_owner, false) then
        raise exception 'Transfer ownership before deactivating the Official Owner account.' using errcode = '42501';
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

create or replace function public.admin_purge_user_account_data(target_uid uuid)
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
    v_conv_ids uuid[];
    v_is_owner boolean := false;
begin
    if not public.is_service_or_db_admin() then
        raise exception 'Service role required' using errcode = '42501';
    end if;
    if target_uid is null then
        return;
    end if;

    select (is_official_owner = true or role = 'owner')
      into v_is_owner
      from public.profiles
     where id = target_uid;

    if coalesce(v_is_owner, false) then
        raise exception 'Transfer ownership before deleting the Official Owner account.' using errcode = '42501';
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
