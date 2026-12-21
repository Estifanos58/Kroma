-- Kroma Worker Security & Atomic Quota Migration
-- Adds atomic upload-session reservation RPC (eliminates concurrent quota/storage races)
-- and server-side storage usage aggregation RPC (avoids PostgREST row-limit undercounting).

-- Helper function: accurate project storage bytes (wallpapers + posters + active pending sessions)
create or replace function public.kroma_project_storage_bytes(p_now timestamptz default now())
returns bigint
language sql
security definer
set search_path = public
as $$
  select
    coalesce((
      select sum(coalesce(size_bytes, 0) + coalesce(poster_size_bytes, 0))
      from public.community_wallpapers
      where moderation_status in ('PENDING_REVIEW', 'APPROVED', 'HIDDEN')
    ), 0)::bigint
    +
    coalesce((
      select sum(coalesce(expected_size_bytes, 0) + coalesce(poster_size_bytes, 0))
      from public.upload_sessions
      where status in ('ISSUED', 'UPLOADED')
        and expires_at > p_now
    ), 0)::bigint;
$$;

revoke execute on function public.kroma_project_storage_bytes(timestamptz) from public, anon, authenticated;
grant execute on function public.kroma_project_storage_bytes(timestamptz) to service_role;

-- Atomic reservation RPC: serializes concurrent upload-session creation per project/user
-- using transaction-scoped advisory locks, checks active account state, daily quota,
-- and project storage threshold BEFORE inserting the upload_sessions row.
create or replace function public.kroma_reserve_upload_session(
  p_session_id uuid,
  p_owner_id uuid,
  p_object_key text,
  p_expected_mime text,
  p_expected_size_bytes bigint,
  p_poster_key text default null,
  p_poster_mime text default null,
  p_poster_size_bytes bigint default 0,
  p_expires_at timestamptz default (now() + interval '10 minutes'),
  p_daily_limit int default 5,
  p_storage_threshold_bytes bigint default 8589934592,
  p_terms_version text default '1.0'
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
  v_now timestamptz := now();
  v_since timestamptz := v_now - interval '24 hours';
  v_account_state text;
  v_wp_count bigint;
  v_pending_count bigint;
  v_used_today bigint;
  v_stored_bytes bigint;
  v_reserved_total bigint := coalesce(p_expected_size_bytes, 0) + coalesce(p_poster_size_bytes, 0);
begin
  -- Serialize concurrent storage-budget reservations across the project
  perform pg_advisory_xact_lock(741852963);

  select account_state
    into v_account_state
  from public.profiles
  where id = p_owner_id;

  if v_account_state is null or v_account_state <> 'active' then
    return jsonb_build_object('ok', false, 'status', 403, 'error', 'Account is not active.');
  end if;

  select count(*)
    into v_wp_count
  from public.community_wallpapers
  where owner_id = p_owner_id
    and created_at >= v_since;

  select count(*)
    into v_pending_count
  from public.upload_sessions
  where owner_id = p_owner_id
    and status in ('ISSUED', 'UPLOADED')
    and expires_at > v_now
    and created_at >= v_since;

  v_used_today := v_wp_count + v_pending_count;
  if v_used_today >= p_daily_limit then
    return jsonb_build_object(
      'ok', false,
      'status', 429,
      'error', format('Daily upload limit (%s) reached. Try again tomorrow.', p_daily_limit),
      'used_today', v_used_today
    );
  end if;

  v_stored_bytes := public.kroma_project_storage_bytes(v_now);
  if (v_stored_bytes + v_reserved_total) > p_storage_threshold_bytes then
    return jsonb_build_object(
      'ok', false,
      'status', 503,
      'error', 'Community storage safety threshold reached. Uploads are temporarily paused.',
      'stored_bytes', v_stored_bytes
    );
  end if;

  insert into public.upload_sessions (
    id, owner_id, object_key, expected_mime, expected_size_bytes,
    poster_key, poster_mime, poster_size_bytes, status, expires_at
  ) values (
    p_session_id, p_owner_id, p_object_key, p_expected_mime, p_expected_size_bytes,
    p_poster_key, p_poster_mime, coalesce(p_poster_size_bytes, 0), 'ISSUED', p_expires_at
  );

  update public.profiles
     set terms_version = p_terms_version,
         terms_accepted_at = v_now
   where id = p_owner_id;

  return jsonb_build_object(
    'ok', true,
    'status', 201,
    'session_id', p_session_id,
    'used_today', v_used_today + 1,
    'stored_bytes', v_stored_bytes + v_reserved_total
  );
end;
$$;

revoke execute on function public.kroma_reserve_upload_session(
  uuid, uuid, text, text, bigint, text, text, bigint, timestamptz, int, bigint, text
) from public, anon, authenticated;

grant execute on function public.kroma_reserve_upload_session(
  uuid, uuid, text, text, bigint, text, text, bigint, timestamptz, int, bigint, text
) to service_role;
