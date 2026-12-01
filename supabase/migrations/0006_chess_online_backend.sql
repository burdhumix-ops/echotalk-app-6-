-- EchoTalks Online Chess Backend (Prompts 6 & 9 + Section 6.3)
-- Purely additive migration: NEVER modifies existing social, auth, or chat tables.
-- Server-authoritative design: clients have SELECT-only RLS policies; all writes occur via Edge Functions using service_role.

create extension if not exists pgcrypto;

-- 1. Rating snapshots per category
create table if not exists public.chess_ratings (
    user_id    uuid not null references auth.users(id) on delete cascade,
    category   text not null check (category in ('bullet','blitz','rapid','classical')),
    rating     int  not null default 1200 check (rating >= 100),
    peak       int  not null default 1200 check (peak >= 100),
    games      int  not null default 0 check (games >= 0),
    wins       int  not null default 0 check (wins >= 0),
    draws      int  not null default 0 check (draws >= 0),
    losses     int  not null default 0 check (losses >= 0),
    updated_at timestamptz not null default now(),
    primary key (user_id, category)
);

-- 2. Authoritative chess games
create table if not exists public.chess_games (
    id                 uuid primary key default gen_random_uuid(),
    white_id           uuid not null references auth.users(id),
    black_id           uuid not null references auth.users(id),
    category           text not null check (category in ('bullet','blitz','rapid','classical')),
    base_seconds       int  not null check (base_seconds > 0),
    increment_seconds  int  not null default 0 check (increment_seconds >= 0),
    rated              boolean not null default true,
    is_chess960        boolean not null default false,
    status             text not null default 'active' check (status in ('active','finished','aborted')),
    result             text check (result in ('white','black','draw',null)),
    end_reason         text,
    fen                text not null default 'rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1',
    ply                int  not null default 0,
    white_ms           int  not null,
    black_ms           int  not null,
    turn_started_at    timestamptz not null default now(),
    draw_offered_by    uuid references auth.users(id),
    winner_rating_delta int,
    loser_rating_delta  int,
    created_at         timestamptz not null default now(),
    finished_at        timestamptz,
    constraint chess_games_distinct_players check (white_id <> black_id)
);

create index if not exists idx_chess_games_players_finished
    on public.chess_games (white_id, black_id, rated, created_at desc);

create index if not exists idx_chess_games_status_updated
    on public.chess_games (status, turn_started_at desc);

-- 3. Authoritative chess move log (move_id enforces client retry idempotency)
create table if not exists public.chess_moves (
    game_id       uuid not null references public.chess_games(id) on delete cascade,
    ply           int  not null,
    move_id       uuid not null,
    player_id     uuid not null references auth.users(id),
    uci           text not null,
    san           text not null,
    fen_after     text not null,
    white_ms      int  not null,
    black_ms      int  not null,
    created_at    timestamptz not null default now(),
    primary key (game_id, ply),
    unique (game_id, move_id)
);

-- 4. Ranked matchmaking queue
create table if not exists public.chess_queue (
    user_id     uuid primary key references auth.users(id) on delete cascade,
    category    text not null check (category in ('bullet','blitz','rapid','classical')),
    base_sec    int  not null check (base_sec > 0),
    inc_sec     int  not null default 0 check (inc_sec >= 0),
    rating      int  not null,
    device_hash text,
    joined_at   timestamptz not null default now()
);

-- 5. Casual friend / code / open room challenges
create table if not exists public.chess_challenges (
    id              uuid primary key default gen_random_uuid(),
    kind            text not null check (kind in ('friend','code','open_room')),
    from_user       uuid not null references auth.users(id),
    to_user         uuid references auth.users(id),
    room_id         text,
    code            text unique,
    category        text not null check (category in ('bullet','blitz','rapid','classical')),
    base_seconds    int  not null check (base_seconds > 0),
    inc_seconds     int  not null default 0 check (inc_seconds >= 0),
    color_pref      text not null default 'random' check (color_pref in ('white','black','random')),
    is_chess960     boolean not null default false,
    status          text not null default 'pending' check (status in ('pending','accepted','declined','expired')),
    game_id         uuid references public.chess_games(id),
    expires_at      timestamptz not null,
    created_at      timestamptz not null default now()
);

create index if not exists idx_chess_challenges_code on public.chess_challenges (code) where status = 'pending';
create index if not exists idx_chess_challenges_to_user on public.chess_challenges (to_user, status, expires_at);

-- 6. Append-only audit log for every finish & owner correction (Prompt 6 & Prompt 9)
create table if not exists public.chess_audit_log (
    id          uuid primary key default gen_random_uuid(),
    game_id     uuid references public.chess_games(id) on delete set null,
    actor_id    uuid references auth.users(id),
    action      text not null,
    reason      text not null,
    details     jsonb not null default '{}'::jsonb,
    created_at  timestamptz not null default now()
);

create or replace function public.chess_prevent_audit_mutation()
returns trigger
language plpgsql
as $$
begin
    raise exception 'chess_audit_log is append-only; updates and deletes are prohibited';
end;
$$;

drop trigger if exists trg_chess_audit_no_update on public.chess_audit_log;
create trigger trg_chess_audit_no_update
before update or delete on public.chess_audit_log
for each row execute function public.chess_prevent_audit_mutation();

-- 7. Fair-play review flags (non-banning manual review signal table, Prompt 9)
create table if not exists public.chess_fairplay_flags (
    id              uuid primary key default gen_random_uuid(),
    flag_type       text not null check (flag_type in (
        'early_resign_or_timeout',
        'repeated_pair_matching',
        'multi_account_device_hash',
        'sudden_rating_spike',
        'user_report'
    )),
    subject_user_id uuid references auth.users(id),
    partner_user_id uuid references auth.users(id),
    game_id         uuid references public.chess_games(id) on delete set null,
    severity        text not null default 'low' check (severity in ('low','medium','high')),
    details         jsonb not null default '{}'::jsonb,
    reviewed        boolean not null default false,
    created_at      timestamptz not null default now()
);

-- 8. User-submitted game reports (Prompt 9)
create table if not exists public.chess_reports (
    id          uuid primary key default gen_random_uuid(),
    game_id     uuid not null references public.chess_games(id) on delete cascade,
    reporter_id uuid not null references auth.users(id),
    reported_id uuid not null references auth.users(id),
    reason      text not null,
    created_at  timestamptz not null default now(),
    unique (game_id, reporter_id)
);

-- 9. Queue join/cancel anti-spam cooldowns (Prompt 9)
create table if not exists public.chess_queue_cooldowns (
    user_id        uuid primary key references auth.users(id) on delete cascade,
    cancel_count   int not null default 0,
    window_started timestamptz not null default now(),
    cooldown_until timestamptz
);

-- ============================================================================
-- STRICT ROW-LEVEL SECURITY (Clients: SELECT only. NO direct writes allowed!)
-- ============================================================================
alter table public.chess_ratings          enable row level security;
alter table public.chess_games            enable row level security;
alter table public.chess_moves            enable row level security;
alter table public.chess_queue            enable row level security;
alter table public.chess_challenges       enable row level security;
alter table public.chess_audit_log        enable row level security;
alter table public.chess_fairplay_flags   enable row level security;
alter table public.chess_reports          enable row level security;
alter table public.chess_queue_cooldowns  enable row level security;

drop policy if exists ratings_read on public.chess_ratings;
create policy ratings_read on public.chess_ratings
    for select to authenticated using (true);

drop policy if exists games_read on public.chess_games;
create policy games_read on public.chess_games
    for select to authenticated using (auth.uid() in (white_id, black_id));

drop policy if exists moves_read on public.chess_moves;
create policy moves_read on public.chess_moves
    for select to authenticated using (
        exists (
            select 1 from public.chess_games g
            where g.id = game_id and auth.uid() in (g.white_id, g.black_id)
        )
    );

drop policy if exists queue_read_own on public.chess_queue;
create policy queue_read_own on public.chess_queue
    for select to authenticated using (auth.uid() = user_id);

drop policy if exists challenges_read on public.chess_challenges;
create policy challenges_read on public.chess_challenges
    for select to authenticated using (
        auth.uid() in (from_user, to_user)
        or (kind = 'open_room' and status = 'pending')
    );

drop policy if exists reports_read_own on public.chess_reports;
create policy reports_read_own on public.chess_reports
    for select to authenticated using (auth.uid() = reporter_id);

-- ============================================================================
-- AUTHORITATIVE SERVER FUNCTIONS (service_role only)
-- ============================================================================

create or replace function public.chess_k_factor(
    p_rating int,
    p_games  int,
    p_peak   int default null
) returns int
language sql immutable
as $$
    select case
        when p_games < 30 then 40
        when coalesce(p_peak, p_rating) >= 2400 then 10
        else 20
    end;
$$;

create or replace function public.chess_elo(
    p_r int,
    p_opp int,
    p_score float8,
    p_k int,
    p_k_multiplier float8 default 1.0
) returns int
language sql immutable
as $$
    select greatest(
        100,
        round(p_r + (p_k * p_k_multiplier) * (p_score - 1.0 / (1.0 + power(10.0, (p_opp - p_r)::float8 / 400.0))))::int
    );
$$;

-- Matchmaking RPC: widens window ±100/15s up to ±400, excludes accepted friends,
-- excludes same-pair >= 2 rated games in last 24h, and optionally blocks identical device_hash.
create or replace function public.chess_try_match(p_user uuid)
returns uuid
language plpgsql security definer
set search_path = public
as $$
declare
    me   public.chess_queue%rowtype;
    opp  public.chess_queue%rowtype;
    gid  uuid;
    win  int;
    w    uuid;
    b    uuid;
begin
    select * into me from public.chess_queue where user_id = p_user for update;
    if not found then
        return null;
    end if;

    win := least(400, 100 + floor(extract(epoch from (now() - me.joined_at)) / 15)::int * 100);

    select q.* into opp
    from public.chess_queue q
    where q.user_id <> me.user_id
      and q.category = me.category
      and q.base_sec = me.base_sec
      and q.inc_sec  = me.inc_sec
      and abs(q.rating - me.rating) <= win
      and not exists (
          select 1 from public.friendships f
          where f.status = 'accepted'
            and ((f.user_a = me.user_id and f.user_b = q.user_id)
              or (f.user_a = q.user_id and f.user_b = me.user_id))
      )
      and (
          me.device_hash is null or q.device_hash is null or me.device_hash <> q.device_hash
      )
      and (
          select count(*) from public.chess_games g
          where g.rated = true
            and g.created_at > now() - interval '24 hours'
            and ((g.white_id = me.user_id and g.black_id = q.user_id)
              or (g.white_id = q.user_id and g.black_id = me.user_id))
      ) < 2
    order by q.joined_at asc
    limit 1
    for update skip locked;

    if not found then
        return null;
    end if;

    delete from public.chess_queue where user_id in (me.user_id, opp.user_id);

    if random() < 0.5 then
        w := me.user_id; b := opp.user_id;
    else
        w := opp.user_id; b := me.user_id;
    end if;

    insert into public.chess_games (white_id, black_id, category, base_seconds, increment_seconds, rated, white_ms, black_ms)
    values (w, b, me.category, me.base_sec, me.inc_sec, true, me.base_sec * 1000, me.base_sec * 1000)
    returning id into gid;

    insert into public.chess_audit_log (game_id, actor_id, action, reason, details)
    values (
        gid,
        p_user,
        'match_created',
        'ranked_matchmaking',
        jsonb_build_object('white_id', w, 'black_id', b, 'category', me.category, 'window', win)
    );

    return gid;
end;
$$;

-- Atomic single-transaction game finish + Elo update + fair-play audit logging
create or replace function public.chess_finish_game(
    p_game_id uuid,
    p_result  text,
    p_reason  text,
    p_actor   uuid default null
) returns jsonb
language plpgsql security definer
set search_path = public
as $$
declare
    g           public.chess_games%rowtype;
    w_row       public.chess_ratings%rowtype;
    b_row       public.chess_ratings%rowtype;
    w_score     float8;
    b_score     float8;
    w_k         int;
    b_k         int;
    w_new       int;
    b_new       int;
    w_delta     int := 0;
    b_delta     int := 0;
    pair_games  int := 0;
    k_mult      float8 := 1.0;
begin
    if p_result not in ('white','black','draw') then
        raise exception 'Invalid chess result: %', p_result;
    end if;

    select * into g from public.chess_games where id = p_game_id for update;
    if not found then
        raise exception 'Chess game not found';
    end if;

    if g.status <> 'active' then
        return jsonb_build_object(
            'already_finished', true,
            'status', g.status,
            'result', g.result,
            'end_reason', g.end_reason
        );
    end if;

    if g.rated then
        insert into public.chess_ratings (user_id, category) values (g.white_id, g.category) on conflict do nothing;
        insert into public.chess_ratings (user_id, category) values (g.black_id, g.category) on conflict do nothing;

        select * into w_row from public.chess_ratings where user_id = g.white_id and category = g.category for update;
        select * into b_row from public.chess_ratings where user_id = g.black_id and category = g.category for update;

        -- Prompt 9: diminishing rating gain on 2nd rated match between same pair in 24h
        select count(*) into pair_games
        from public.chess_games og
        where og.id <> g.id
          and og.rated = true
          and og.status = 'finished'
          and og.created_at > now() - interval '24 hours'
          and ((og.white_id = g.white_id and og.black_id = g.black_id)
            or (og.white_id = g.black_id and og.black_id = g.white_id));

        if pair_games >= 1 then
            k_mult := 0.5;
        end if;

        w_score := case when p_result = 'white' then 1.0 when p_result = 'draw' then 0.5 else 0.0 end;
        b_score := 1.0 - w_score;

        w_k := public.chess_k_factor(w_row.rating, w_row.games, w_row.peak);
        b_k := public.chess_k_factor(b_row.rating, b_row.games, b_row.peak);

        w_new := public.chess_elo(w_row.rating, b_row.rating, w_score, w_k, k_mult);
        b_new := public.chess_elo(b_row.rating, w_row.rating, b_score, b_k, k_mult);

        w_delta := w_new - w_row.rating;
        b_delta := b_new - b_row.rating;

        update public.chess_ratings
        set rating     = w_new,
            peak       = greatest(peak, w_new),
            games      = games + 1,
            wins       = wins + case when p_result = 'white' then 1 else 0 end,
            draws      = draws + case when p_result = 'draw' then 1 else 0 end,
            losses     = losses + case when p_result = 'black' then 1 else 0 end,
            updated_at = now()
        where user_id = g.white_id and category = g.category;

        update public.chess_ratings
        set rating     = b_new,
            peak       = greatest(peak, b_new),
            games      = games + 1,
            wins       = wins + case when p_result = 'black' then 1 else 0 end,
            draws      = draws + case when p_result = 'draw' then 1 else 0 end,
            losses     = losses + case when p_result = 'white' then 1 else 0 end,
            updated_at = now()
        where user_id = g.black_id and category = g.category;
    end if;

    update public.chess_games
    set status              = 'finished',
        result              = p_result,
        end_reason          = p_reason,
        finished_at         = now(),
        winner_rating_delta = case when p_result = 'white' then w_delta when p_result = 'black' then b_delta else w_delta end,
        loser_rating_delta  = case when p_result = 'white' then b_delta when p_result = 'black' then w_delta else b_delta end
    where id = g.id;

    insert into public.chess_audit_log (game_id, actor_id, action, reason, details)
    values (
        g.id,
        p_actor,
        'game_finished',
        p_reason,
        jsonb_build_object(
            'result', p_result,
            'rated', g.rated,
            'ply', g.ply,
            'white_delta', w_delta,
            'black_delta', b_delta,
            'k_multiplier', k_mult
        )
    );

    -- Flag repeated short resign/timeout (<= 3 plies) for non-banning admin review
    if g.ply <= 3 and p_reason in ('resign','timeout') then
        insert into public.chess_fairplay_flags (flag_type, subject_user_id, partner_user_id, game_id, severity, details)
        values (
            'early_resign_or_timeout',
            coalesce(p_actor, case when p_result = 'white' then g.black_id else g.white_id end),
            case when p_result = 'white' then g.white_id else g.black_id end,
            g.id,
            'medium',
            jsonb_build_object('ply', g.ply, 'reason', p_reason)
        );
    end if;

    return jsonb_build_object(
        'already_finished', false,
        'game_id', g.id,
        'result', p_result,
        'end_reason', p_reason,
        'white_delta', w_delta,
        'black_delta', b_delta
    );
end;
$$;

-- Owner-only manual result correction requiring non-empty reason and logged permanently
create or replace function public.chess_owner_correct_result(
    p_game_id    uuid,
    p_new_result text,
    p_owner_id   uuid,
    p_reason     text
) returns jsonb
language plpgsql security definer
set search_path = public
as $$
declare
    owner_role text;
    g          public.chess_games%rowtype;
begin
    if coalesce(trim(p_reason), '') = '' then
        raise exception 'Explicit non-empty audit reason is required for owner corrections';
    end if;
    if p_new_result not in ('white','black','draw') then
        raise exception 'Invalid result value';
    end if;

    select role into owner_role from public.profiles where id = p_owner_id;
    if owner_role <> 'owner' then
        raise exception 'Forbidden: only owner may correct chess game results';
    end if;

    select * into g from public.chess_games where id = p_game_id for update;
    if not found then
        raise exception 'Game not found';
    end if;

    update public.chess_games
    set status      = 'finished',
        result      = p_new_result,
        end_reason  = 'owner_correction',
        finished_at = coalesce(finished_at, now())
    where id = g.id;

    insert into public.chess_audit_log (game_id, actor_id, action, reason, details)
    values (
        g.id,
        p_owner_id,
        'owner_correct_result',
        trim(p_reason),
        jsonb_build_object('previous_result', g.result, 'new_result', p_new_result, 'previous_status', g.status)
    );

    return jsonb_build_object('ok', true, 'game_id', g.id, 'new_result', p_new_result);
end;
$$;

revoke all on function public.chess_try_match(uuid) from public, anon, authenticated;
grant execute on function public.chess_try_match(uuid) to service_role;

revoke all on function public.chess_finish_game(uuid, text, text, uuid) from public, anon, authenticated;
grant execute on function public.chess_finish_game(uuid, text, text, uuid) to service_role;

revoke all on function public.chess_owner_correct_result(uuid, text, uuid, text) from public, anon, authenticated;
grant execute on function public.chess_owner_correct_result(uuid, text, uuid, text) to service_role;

-- Realtime publication (safe idempotent DO block)
do $$
begin
    if not exists (select 1 from pg_publication_tables where pubname = 'supabase_realtime' and tablename = 'chess_games') then
        alter publication supabase_realtime add table public.chess_games;
    end if;
    if not exists (select 1 from pg_publication_tables where pubname = 'supabase_realtime' and tablename = 'chess_moves') then
        alter publication supabase_realtime add table public.chess_moves;
    end if;
    if not exists (select 1 from pg_publication_tables where pubname = 'supabase_realtime' and tablename = 'chess_challenges') then
        alter publication supabase_realtime add table public.chess_challenges;
    end if;
end $$;
