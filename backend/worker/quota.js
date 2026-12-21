/**
 * Kroma Worker quota, storage pagination, service-role auth, and account-state helpers.
 * Strictly requires SUPABASE_SERVICE_ROLE_KEY for privileged operations — never falls back
 * to the anonymous key.
 */

export const STORAGE_PAGE_SIZE = 500;
const MAX_PAGINATION_PAGES = 200;

export function requireServiceRoleHeaders(env) {
  const key = env?.SUPABASE_SERVICE_ROLE_KEY;
  if (!key || typeof key !== "string" || !key.trim()) {
    const err = new Error("SERVICE_ROLE_KEY_MISSING");
    err.code = "SERVICE_ROLE_KEY_MISSING";
    throw err;
  }
  if (!env?.SUPABASE_URL || typeof env.SUPABASE_URL !== "string" || !env.SUPABASE_URL.trim()) {
    const err = new Error("SUPABASE_URL_MISSING");
    err.code = "SUPABASE_URL_MISSING";
    throw err;
  }
  return {
    apikey: key,
    Authorization: `Bearer ${key}`,
    "Content-Type": "application/json",
  };
}

/**
 * Only explicitly active accounts may perform uploads, likes, reports, blocks, deletions, or moderation.
 * Rejects missing profiles, suspended, banned, disabled, or unknown account states.
 */
export function isAccountActive(profile) {
  if (!profile || typeof profile !== "object") return false;
  return String(profile.account_state || "").trim().toLowerCase() === "active";
}

export async function fetchExactCount(url, headers) {
  const resp = await fetch(url, { headers: { ...headers, Prefer: "count=exact" } });
  if (!resp.ok) {
    throw new Error(`COUNT_QUERY_FAILED_${resp.status}`);
  }
  const contentRange = resp.headers.get("content-range") || "";
  const totalPart = contentRange.split("/")[1];
  if (totalPart !== undefined && totalPart !== "*") {
    const parsed = Number(totalPart);
    if (Number.isFinite(parsed) && parsed >= 0) return parsed;
  }
  const rows = await resp.json();
  if (!Array.isArray(rows)) {
    throw new Error("COUNT_QUERY_INVALID_BODY");
  }
  return rows.length;
}

/**
 * Fetches every row from a PostgREST endpoint across all pages using Range headers.
 * Throws if any page fails, returns malformed JSON, or hits the safety ceiling without finishing,
 * preventing silent undercounting of storage usage past PostgREST's default row cap.
 */
export async function fetchAllPages(
  url,
  headers,
  pageSize = STORAGE_PAGE_SIZE,
  maxPages = MAX_PAGINATION_PAGES,
) {
  const allRows = [];
  for (let page = 0; page < maxPages; page++) {
    const start = page * pageSize;
    const end = start + pageSize - 1;
    const resp = await fetch(url, {
      headers: {
        ...headers,
        Range: `${start}-${end}`,
        "Range-Unit": "items",
        Prefer: "count=exact",
      },
    });
    if (!resp.ok && resp.status !== 206) {
      throw new Error(`PAGED_QUERY_FAILED_${resp.status}`);
    }
    const rows = await resp.json();
    if (!Array.isArray(rows)) {
      throw new Error("PAGED_QUERY_INVALID_BODY");
    }
    allRows.push(...rows);

    const contentRange = resp.headers.get("content-range") || "";
    const totalStr = contentRange.split("/")[1];
    if (totalStr !== undefined && totalStr !== "*") {
      const total = Number(totalStr);
      if (Number.isFinite(total) && allRows.length >= total) {
        return allRows;
      }
    } else if (rows.length < pageSize) {
      return allRows;
    }
    if (rows.length === 0) {
      return allRows;
    }
  }
  throw new Error("PAGED_QUERY_TRUNCATED");
}

/**
 * Fail-closed daily upload quota count.
 * Counts BOTH persisted community_wallpapers in the last 24h AND active non-expired pending upload_sessions.
 */
export async function countUploadsLast24h(userId, env) {
  const headers = requireServiceRoleHeaders(env);
  const nowMs = Date.now();
  const sinceIso = new Date(nowMs - 24 * 60 * 60 * 1000).toISOString();
  const nowIso = new Date(nowMs).toISOString();

  const wallpapersUrl =
    `${env.SUPABASE_URL}/rest/v1/community_wallpapers` +
    `?owner_id=eq.${encodeURIComponent(userId)}&created_at=gte.${encodeURIComponent(sinceIso)}&select=id`;
  const pendingSessionsUrl =
    `${env.SUPABASE_URL}/rest/v1/upload_sessions` +
    `?owner_id=eq.${encodeURIComponent(userId)}&status=in.(ISSUED,UPLOADED)` +
    `&expires_at=gt.${encodeURIComponent(nowIso)}&created_at=gte.${encodeURIComponent(sinceIso)}&select=id`;

  const [wallpaperCount, pendingCount] = await Promise.all([
    fetchExactCount(wallpapersUrl, headers),
    fetchExactCount(pendingSessionsUrl, headers),
  ]);
  return wallpaperCount + pendingCount;
}

/**
 * Fail-closed project storage usage calculation.
 * Uses the server-side SQL aggregation RPC when available, and otherwise paginates every row
 * via Range headers so storage bytes are never silently truncated at PostgREST's row cap.
 */
export async function estimateStoredBytes(env, pageSize = STORAGE_PAGE_SIZE) {
  const headers = requireServiceRoleHeaders(env);
  const nowIso = new Date().toISOString();

  // Preferred path: atomic SQL sum RPC from migration 004
  const rpcResp = await fetch(`${env.SUPABASE_URL}/rest/v1/rpc/kroma_project_storage_bytes`, {
    method: "POST",
    headers,
    body: JSON.stringify({ p_now: nowIso }),
  });
  if (rpcResp.ok) {
    const val = await rpcResp.json().catch(() => null);
    if (typeof val === "number" && Number.isFinite(val) && val >= 0) {
      return val;
    }
    if (typeof val === "string" && /^\d+$/.test(val.trim())) {
      return Number(val.trim());
    }
    throw new Error("STORAGE_RPC_INVALID_RESPONSE");
  }
  if (rpcResp.status !== 404) {
    throw new Error(`STORAGE_RPC_FAILED_${rpcResp.status}`);
  }

  // Fallback for pre-004 databases: strictly paginated queries (never single unpaginated GET)
  const wallpapersUrl =
    `${env.SUPABASE_URL}/rest/v1/community_wallpapers` +
    `?moderation_status=in.(PENDING_REVIEW,APPROVED,HIDDEN)&select=size_bytes,poster_size_bytes&order=id.asc`;
  const pendingSessionsUrl =
    `${env.SUPABASE_URL}/rest/v1/upload_sessions` +
    `?status=in.(ISSUED,UPLOADED)&expires_at=gt.${encodeURIComponent(nowIso)}&select=expected_size_bytes,poster_size_bytes&order=id.asc`;

  const [wpRows, sessRows] = await Promise.all([
    fetchAllPages(wallpapersUrl, headers, pageSize),
    fetchAllPages(pendingSessionsUrl, headers, pageSize),
  ]);

  const wallpaperBytes = wpRows.reduce(
    (sum, r) => sum + Number(r.size_bytes || 0) + Number(r.poster_size_bytes || 0),
    0,
  );
  const reservedBytes = sessRows.reduce(
    (sum, r) => sum + Number(r.expected_size_bytes || 0) + Number(r.poster_size_bytes || 0),
    0,
  );
  return wallpaperBytes + reservedBytes;
}

/**
 * Concurrency-safe upload-session reservation via migration 004 advisory-locked SQL RPC.
 * Returns { usedRpc: true, ok, status, error } when RPC exists, or { usedRpc: false } only if
 * the database has not yet applied migration 004 (HTTP 404). Any other error throws fail-closed.
 */
export async function reserveUploadSessionAtomic(params, env) {
  const headers = requireServiceRoleHeaders(env);
  const rpcResp = await fetch(`${env.SUPABASE_URL}/rest/v1/rpc/kroma_reserve_upload_session`, {
    method: "POST",
    headers,
    body: JSON.stringify({
      p_session_id: params.sessionId,
      p_owner_id: params.ownerId,
      p_object_key: params.objectKey,
      p_expected_mime: params.mime,
      p_expected_size_bytes: params.sizeBytes,
      p_poster_key: params.posterKey,
      p_poster_mime: params.posterMime,
      p_poster_size_bytes: params.posterSizeBytes,
      p_expires_at: params.expiresAt,
      p_daily_limit: params.dailyLimit,
      p_storage_threshold_bytes: params.thresholdBytes,
      p_terms_version: params.termsVersion,
    }),
  });

  if (rpcResp.status === 404) {
    return { usedRpc: false };
  }
  if (!rpcResp.ok) {
    throw new Error(`RESERVE_RPC_FAILED_${rpcResp.status}`);
  }
  const result = await rpcResp.json().catch(() => null);
  if (!result || typeof result.ok !== "boolean") {
    throw new Error("RESERVE_RPC_INVALID_BODY");
  }
  return {
    usedRpc: true,
    ok: result.ok,
    status: Number(result.status || (result.ok ? 201 : 503)),
    error: result.error || "Upload reservation rejected.",
  };
}
