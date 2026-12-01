# EchoTalks Online Chess Backend Setup Guide

This guide explains how to deploy the authoritative Online Chess backend in Supabase without affecting any existing social, chat, or calling tables.

## 1. Run the SQL Migration
1. Open your Supabase Dashboard -> **SQL Editor** (or use `supabase db push` via the Supabase CLI).
2. Run `/supabase/migrations/0006_chess_online_backend.sql`.
3. Verify that these new tables were created:
   - `public.chess_ratings`
   - `public.chess_games`
   - `public.chess_moves`
   - `public.chess_queue`
   - `public.chess_challenges`
   - `public.chess_audit_log` (append-only)
   - `public.chess_fairplay_flags` (review queue)
   - `public.chess_reports`
   - `public.chess_queue_cooldowns`

## 2. Deploy Edge Functions
Run the following commands from the repository root using the Supabase CLI:

```bash
supabase functions deploy submit_move
supabase functions deploy resign
supabase functions deploy offer_draw
supabase functions deploy accept_draw
supabase functions deploy claim_timeout
supabase functions deploy abort
supabase functions deploy join_queue
supabase functions deploy leave_queue
supabase functions deploy create_challenge
supabase functions deploy accept_challenge
supabase functions deploy report_game
supabase functions deploy owner_correct_result
supabase functions deploy send-push-notification
```

## 3. Secrets & Push Alerts
- No client-side service role keys are ever used or stored in the Android app.
- For friend challenge push notifications (`chess_challenge`), ensure `FCM_SERVICE_ACCOUNT_JSON` is already set in **Supabase -> Project Settings -> Edge Functions -> Secrets**.
- The Android client requires zero extra environment variables beyond `SUPABASE_URL` and `SUPABASE_ANON_KEY`.
