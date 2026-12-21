-- Kroma Optional Community Backend Schema (Supabase Postgres + Row Level Security)
-- Free-tier friendly design per Master Plan Section 4.3 & Section 6.2.
-- Pending & rejected items are NEVER discoverable via ordinary client queries.

create extension if not exists "pgcrypto";

create table if not exists public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  display_name text not null check (char_length(display_name) between 2 and 60),
  avatar_url text,
  role text not null default 'user' check (role in ('user', 'moderator', 'admin')),
  account_state text not null default 'active' check (account_state in ('active', 'suspended')),
  created_at timestamptz not null default now()
);

create table if not exists public.community_wallpapers (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references public.profiles(id) on delete cascade,
  title text not null check (char_length(title) between 3 and 120),
  description text not null default '',
  media_type text not null check (media_type in ('IMAGE', 'VIDEO')),
  object_key text not null unique,
  preview_key text,
  mime_type text not null check (mime_type in ('image/jpeg', 'image/png', 'image/webp', 'video/mp4', 'video/webm')),
  width int,
  height int,
  duration_ms bigint default 0,
  size_bytes bigint not null check (size_bytes > 0 and size_bytes <= 104857600),
  category_id text not null,
  tags text[] not null default '{}',
  visibility text not null default 'public' check (visibility in ('public', 'private')),
  moderation_status text not null default 'PENDING_REVIEW'
    check (moderation_status in ('PENDING_REVIEW', 'APPROVED', 'REJECTED', 'HIDDEN', 'REMOVED')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.wallpaper_rights (
  wallpaper_id uuid primary key references public.community_wallpapers(id) on delete cascade,
  declaration_version text not null,
  accepted_at timestamptz not null default now(),
  license_name text not null default 'Creator License',
  attribution_text text not null default ''
);

create table if not exists public.wallpaper_likes (
  user_id uuid not null references public.profiles(id) on delete cascade,
  wallpaper_id uuid not null references public.community_wallpapers(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (user_id, wallpaper_id)
);

create table if not exists public.wallpaper_reports (
  id uuid primary key default gen_random_uuid(),
  reporter_id uuid references public.profiles(id) on delete set null,
  target_id text not null,
  target_type text not null check (target_type in ('wallpaper', 'user')),
  reason text not null,
  details text not null default '',
  status text not null default 'OPEN' check (status in ('OPEN', 'REVIEWED', 'RESOLVED', 'DISMISSED')),
  created_at timestamptz not null default now()
);

create table if not exists public.user_blocks (
  blocker_id uuid not null references public.profiles(id) on delete cascade,
  blocked_id uuid not null references public.profiles(id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (blocker_id, blocked_id)
);

create table if not exists public.moderation_actions (
  id uuid primary key default gen_random_uuid(),
  moderator_id uuid not null references public.profiles(id),
  target_id text not null,
  action text not null,
  reason text not null,
  previous_status text,
  new_status text,
  created_at timestamptz not null default now()
);

create table if not exists public.upload_sessions (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references public.profiles(id) on delete cascade,
  object_key text not null unique,
  expected_mime text not null,
  expected_size_bytes bigint not null,
  status text not null default 'ISSUED' check (status in ('ISSUED', 'UPLOADED', 'FAILED', 'EXPIRED')),
  expires_at timestamptz not null,
  created_at timestamptz not null default now()
);

-- Enable Row Level Security on ALL tables
alter table public.profiles enable row level security;
alter table public.community_wallpapers enable row level security;
alter table public.wallpaper_rights enable row level security;
alter table public.wallpaper_likes enable row level security;
alter table public.wallpaper_reports enable row level security;
alter table public.user_blocks enable row level security;
alter table public.moderation_actions enable row level security;
alter table public.upload_sessions enable row level security;

-- Public read ONLY approved & public wallpapers
create policy "approved_public_wallpapers_read"
  on public.community_wallpapers for select
  using (
    (moderation_status = 'APPROVED' and visibility = 'public')
    or auth.uid() = owner_id
  );

create policy "owner_insert_pending_wallpaper"
  on public.community_wallpapers for insert
  with check (auth.uid() = owner_id and moderation_status = 'PENDING_REVIEW');

create policy "owner_delete_own_wallpaper"
  on public.community_wallpapers for delete
  using (auth.uid() = owner_id);

create policy "user_blocks_self_only"
  on public.user_blocks for all
  using (auth.uid() = blocker_id)
  with check (auth.uid() = blocker_id);

create policy "likes_owner_write"
  on public.wallpaper_likes for all
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);

create policy "reports_insert_authenticated"
  on public.wallpaper_reports for insert
  with check (auth.uid() = reporter_id);

create policy "upload_sessions_owner_read"
  on public.upload_sessions for select
  using (auth.uid() = owner_id);
