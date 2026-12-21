-- Kroma Community Backend Completion Migration
-- Completes RLS policies, profile bootstrap trigger, moderator access, quota indexes,
-- and safe read access for rights/reports/moderation audit logs.

-- Auto-create profile row on Supabase Auth signup (always lowest-privilege 'user' role)
create or replace function public.handle_new_user()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
  fallback_name text;
begin
  fallback_name := coalesce(
    nullif(trim(new.raw_user_meta_data ->> 'display_name'), ''),
    nullif(split_part(coalesce(new.email, ''), '@', 1), ''),
    'Creator'
  );
  insert into public.profiles (id, display_name, role, account_state)
  values (new.id, left(fallback_name, 60), 'user', 'active')
  on conflict (id) do nothing;
  return new;
end;
$$;

drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created
  after insert on auth.users
  for each row execute procedure public.handle_new_user();

-- Helper function checking moderator/admin role safely
create or replace function public.is_moderator_or_admin()
returns boolean
language sql
stable
security definer
set search_path = public
as $$
  select exists (
    select 1 from public.profiles
    where id = auth.uid()
      and role in ('moderator', 'admin')
      and account_state = 'active'
  );
$$;

-- Profiles RLS: public read of active creator display names; self update WITHOUT role/state escalation
drop policy if exists "profiles_public_read" on public.profiles;
create policy "profiles_public_read"
  on public.profiles for select
  using (account_state = 'active' or auth.uid() = id or public.is_moderator_or_admin());

drop policy if exists "profiles_self_insert" on public.profiles;
create policy "profiles_self_insert"
  on public.profiles for insert
  with check (auth.uid() = id and role = 'user' and account_state = 'active');

drop policy if exists "profiles_self_update_safe" on public.profiles;
create policy "profiles_self_update_safe"
  on public.profiles for update
  using (auth.uid() = id)
  with check (
    auth.uid() = id
    and role = (select p.role from public.profiles p where p.id = auth.uid())
    and account_state = (select p.account_state from public.profiles p where p.id = auth.uid())
  );

-- Community wallpapers: moderators/admins can review and update moderation status
drop policy if exists "moderator_read_all_wallpapers" on public.community_wallpapers;
create policy "moderator_read_all_wallpapers"
  on public.community_wallpapers for select
  using (public.is_moderator_or_admin());

drop policy if exists "moderator_update_wallpapers" on public.community_wallpapers;
create policy "moderator_update_wallpapers"
  on public.community_wallpapers for update
  using (public.is_moderator_or_admin())
  with check (public.is_moderator_or_admin());

-- Rights declarations: readable with parent wallpaper; insertable only by owner
drop policy if exists "rights_read_visible" on public.wallpaper_rights;
create policy "rights_read_visible"
  on public.wallpaper_rights for select
  using (
    exists (
      select 1 from public.community_wallpapers w
      where w.id = wallpaper_id
        and ((w.moderation_status = 'APPROVED' and w.visibility = 'public') or w.owner_id = auth.uid() or public.is_moderator_or_admin())
    )
  );

drop policy if exists "rights_insert_owner" on public.wallpaper_rights;
create policy "rights_insert_owner"
  on public.wallpaper_rights for insert
  with check (
    exists (
      select 1 from public.community_wallpapers w
      where w.id = wallpaper_id and w.owner_id = auth.uid()
    )
  );

-- Likes: readable publicly for approved wallpapers
drop policy if exists "likes_public_read" on public.wallpaper_likes;
create policy "likes_public_read"
  on public.wallpaper_likes for select
  using (
    exists (
      select 1 from public.community_wallpapers w
      where w.id = wallpaper_id
        and ((w.moderation_status = 'APPROVED' and w.visibility = 'public') or w.owner_id = auth.uid())
    )
  );

-- Reports: reporter sees own reports; moderators/admins see and update all
drop policy if exists "reports_select_own_or_mod" on public.wallpaper_reports;
create policy "reports_select_own_or_mod"
  on public.wallpaper_reports for select
  using (auth.uid() = reporter_id or public.is_moderator_or_admin());

drop policy if exists "reports_update_mod" on public.wallpaper_reports;
create policy "reports_update_mod"
  on public.wallpaper_reports for update
  using (public.is_moderator_or_admin())
  with check (public.is_moderator_or_admin());

-- Moderation audit log: strictly moderator/admin only
drop policy if exists "moderation_actions_mod_only_select" on public.moderation_actions;
create policy "moderation_actions_mod_only_select"
  on public.moderation_actions for select
  using (public.is_moderator_or_admin());

drop policy if exists "moderation_actions_mod_only_insert" on public.moderation_actions;
create policy "moderation_actions_mod_only_insert"
  on public.moderation_actions for insert
  with check (public.is_moderator_or_admin() and auth.uid() = moderator_id);

-- Upload sessions: owners can insert/read their own session rows (Worker also validates via service role)
drop policy if exists "upload_sessions_owner_insert" on public.upload_sessions;
create policy "upload_sessions_owner_insert"
  on public.upload_sessions for insert
  with check (auth.uid() = owner_id and status = 'ISSUED');

-- Performance & free-tier quota indexes
create index if not exists idx_community_wallpapers_feed
  on public.community_wallpapers (moderation_status, visibility, created_at desc);

create index if not exists idx_community_wallpapers_owner_created
  on public.community_wallpapers (owner_id, created_at desc);

create index if not exists idx_upload_sessions_owner_created
  on public.upload_sessions (owner_id, created_at desc);

create index if not exists idx_reports_status_created
  on public.wallpaper_reports (status, created_at desc);

-- Add preview_url helper view or updated_at trigger
create or replace function public.touch_updated_at()
returns trigger
language plpgsql
as $$
begin
  new.updated_at := now();
  return new;
end;
$$;

drop trigger if exists trg_community_wallpapers_updated_at on public.community_wallpapers;
create trigger trg_community_wallpapers_updated_at
  before update on public.community_wallpapers
  for each row execute procedure public.touch_updated_at();
