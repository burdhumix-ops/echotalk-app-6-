# EchoTalks Safety Review Vault — Setup & Operations Guide

## 1. Database Migration
Apply `supabase/migrations/0009_safety_review_vault.sql` to your Supabase project:

- Checks that `public.vault_cases` does not already exist (aborts safely if present).
- Adds `profiles.account_state` (`'active' | 'warned' | 'disabled_under_review' | 'permanently_blocked'`, default `'active'`) protected from client writes.
- Updates `public.reactivate_own_profile()` and adds `public.check_my_account_state()` to refuse `disabled_under_review` and `permanently_blocked` accounts with `"This account is unavailable. Contact support."`.
- Creates RLS-locked tables with zero direct client table access (`vault_cases`, `vault_decisions`, append-only `vault_access_log`, and `vault_reviewers`).
- Automatically seeds existing `owner` profiles into `vault_reviewers` as `senior_reviewer`.
- Creates private storage bucket `review-vault` (service-role access only).
- Adds safety columns (`safety_case_id`, `safety_blurred`, `safety_removed`) on `direct_messages` and `room_messages` and security-definer RPCs (`vault_list_cases`, `vault_get_case`, `vault_reveal_item`, `vault_decide`, `vault_request_block`, `vault_approve_block`, `vault_reverse_disable`, `vault_submit_report`, `vault_link_case_message`).

## 2. Assigning Reviewers
Only the project `owner` (or SQL editor with service role) can add or update reviewers in `public.vault_reviewers`:

```sql
insert into public.vault_reviewers (user_id, role, granted_by)
values ('<reviewer-profile-uuid>', 'reviewer', '<owner-profile-uuid>')
on conflict (user_id) do update set role = excluded.role;
```

- `reviewer`: can view cases, reveal flagged items, dismiss, warn, disable under review, escalate, and reverse disables.
- `senior_reviewer`: can do all of the above plus request a `permanent_block` (`vault_request_block`), which requires a different reviewer (`approver_id != requester_id`) to call `vault_approve_block`.

## 3. Deploying Edge Functions
Deploy the functions listed in `supabase/config.toml`:

```bash
supabase functions deploy vault-image-intake
supabase functions deploy vault-purge
supabase functions deploy login-with-username
```

## 4. Required & Optional Supabase Secrets
Configure these secrets in your Supabase project (`supabase secrets set KEY=VALUE`):

| Secret | Default / Allowed | Purpose |
|---|---|---|
| `IMAGE_VENDOR` | Unset (returns `"classifier not configured"`) | `"google_vision"` or `"sightengine"`. No vendor is guessed when unset. |
| `GOOGLE_CLOUD_VISION_API_KEY` | — | Required if `IMAGE_VENDOR=google_vision` (also accepts `IMAGE_CLASSIFIER_API_KEY`). |
| `SIGHTENGINE_API_USER` | — | Required if `IMAGE_VENDOR=sightengine`. |
| `SIGHTENGINE_API_SECRET` | — | Required if `IMAGE_VENDOR=sightengine`. |
| `VAULT_BACKUP_ENABLED` | `"false"` | If `"true"`, copies non-CSAM flagged images into private `review-vault` bucket with matching retention. |
| `LEGAL_REPORT_ENDPOINT` | — | HTTPS webhook receiving `{ case_id, sha256, timestamp }` immediately on CSAM detection. If missing/failing, case stays blocked with status `legal_report_pending`. |
| `CSAM_HASH_CHECK_ENDPOINT` | — | Optional HTTPS endpoint returning `{ "match": true/false }` for SHA-256 hash lookup. |
| `VAULT_PURGE_SECRET` | — | Shared secret accepted in `x-purge-secret` header by `vault-purge` when invoked from an external cron scheduler. |

## 5. Retention & Daily Purge Scheduler (`vault-purge`)
Retention defaults:
- Decided cases: purged **30 days** after `decided_at`.
- Pending cases: purged **90 days** after `created_at`.
- `legal_hold = true`: skipped by purge.
- `vault_access_log`: rows older than **2 years** are purged.

Migration `0009_safety_review_vault.sql` schedules the daily 2-year `vault_access_log` SQL trim via `pg_cron` when that extension is available. Because `vault-purge` also deletes matching storage objects from `review-vault` and writes one `"purge"` audit log entry per run, configure a **daily external scheduler** (or `pg_cron` + `pg_net` job) to call `vault-purge`:

```bash
curl -X POST "https://<project-ref>.supabase.co/functions/v1/vault-purge" \
  -H "Content-Type: application/json" \
  -H "x-purge-secret: <VAULT_PURGE_SECRET>"
```
