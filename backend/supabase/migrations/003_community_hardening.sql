-- Kroma Community Hardening Migration
-- Adds server-side terms acceptance records, video poster metadata,
-- idempotent upload session linking, expiry/quota indexes, and FINALIZED status.

-- Track accepted Terms of Use version on profiles (latest accepted) and per-upload rights rows
alter table public.profiles
  add column if not exists terms_version text,
  add column if not exists terms_accepted_at timestamptz;

alter table public.wallpaper_rights
  add column if not exists terms_version text,
  add column if not exists terms_accepted_at timestamptz;

-- Track video poster object metadata on upload sessions & community wallpapers
alter table public.upload_sessions
  add column if not exists poster_key text unique,
  add column if not exists poster_mime text,
  add column if not exists poster_size_bytes bigint not null default 0 check (poster_size_bytes >= 0 and poster_size_bytes <= 5242880);

alter table public.community_wallpapers
  add column if not exists session_id uuid unique references public.upload_sessions(id) on delete set null,
  add column if not exists poster_mime text,
  add column if not exists poster_size_bytes bigint not null default 0 check (poster_size_bytes >= 0 and poster_size_bytes <= 5242880);

-- Allow FINALIZED status on upload_sessions so retries stay recoverable & distinct from UPLOADED
alter table public.upload_sessions
  drop constraint if exists upload_sessions_status_check;

alter table public.upload_sessions
  add constraint upload_sessions_status_check
  check (status in ('ISSUED', 'UPLOADED', 'FINALIZED', 'FAILED', 'EXPIRED'));

-- Indexes for fail-closed quota/storage checks, expiry sweeps, and /api/media public access checks
create index if not exists idx_upload_sessions_status_expires
  on public.upload_sessions (status, expires_at);

create index if not exists idx_community_wallpapers_object_key_approved
  on public.community_wallpapers (object_key)
  where moderation_status = 'APPROVED' and visibility = 'public';

create index if not exists idx_community_wallpapers_preview_key_approved
  on public.community_wallpapers (preview_key)
  where moderation_status = 'APPROVED' and visibility = 'public' and preview_key is not null;

-- Prevent clients from directly mutating upload session status outside the Worker service role
revoke update, delete on public.upload_sessions from anon, authenticated;
