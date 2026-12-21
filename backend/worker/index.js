/**
 * Kroma Optional Cloudflare Worker API (Free-tier compatible, hardened).
 * Protects Cloudflare R2 credentials & Supabase service-role keys strictly on the server.
 * Enforces:
 *  - JWT authentication & server-side profile role checks
 *  - Server-side Terms of Use acceptance & version recording
 *  - Fail-closed daily upload quota & 8 GB storage cap (including active pending sessions)
 *  - Session expiry enforcement on binary PUT, poster PUT, and finalize
 *  - Streaming R2 uploads with incremental byte-limit enforcement (no full-body RAM buffering)
 *  - Video poster upload, verification, promotion, and cleanup
 *  - Idempotent, safely recoverable finalization and moderation ordering
 *  - Public /api/media access gated against APPROVED + public DB state (blocks HIDDEN/REJECTED)
 *
 * Bindings expected via wrangler.toml / dashboard secrets:
 *  - R2_BUCKET (R2 binding)
 *  - SUPABASE_URL (env var)
 *  - SUPABASE_ANON_KEY (env var)
 *  - SUPABASE_SERVICE_ROLE_KEY (secret — server side ONLY, never ship in APK!)
 *  - COMMUNITY_UPLOADS_ENABLED ("true" | "false")
 *  - ALLOWED_IMAGE_MB (default "20")
 *  - ALLOWED_VIDEO_MB (default "100")
 *  - DAILY_UPLOAD_LIMIT (default "5")
 *  - PROJECT_STORAGE_THRESHOLD_GB (default "8")
 *  - ALLOWED_ORIGIN (optional, e.g. "https://kroma.example" — omit to block cross-origin browser calls)
 */

import {
  countUploadsLast24h,
  estimateStoredBytes,
  isAccountActive,
  requireServiceRoleHeaders,
  reserveUploadSessionAtomic,
} from "./quota.js";

export { countUploadsLast24h, estimateStoredBytes, isAccountActive };

const ALLOWED_IMAGE_TYPES = new Set(["image/jpeg", "image/png", "image/webp"]);
const ALLOWED_VIDEO_TYPES = new Set(["video/mp4", "video/webm"]);
const ALLOWED_POSTER_TYPES = new Set(["image/jpeg", "image/png", "image/webp"]);
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const SESSION_TTL_SECONDS = 600;
const SIZE_TOLERANCE_BYTES = 1024;
const MAX_POSTER_BYTES = 5 * 1024 * 1024;
const RIGHTS_DECLARATION_VERSION = "1.0";
export const TERMS_VERSION = "1.0";

function baseHeaders(request, env, isAuthenticated = false) {
  const headers = {
    "X-Content-Type-Options": "nosniff",
    "Referrer-Policy": "no-referrer",
  };
  const reqOrigin = request.headers.get("Origin");
  if (reqOrigin && env.ALLOWED_ORIGIN && reqOrigin === env.ALLOWED_ORIGIN) {
    headers["Access-Control-Allow-Origin"] = env.ALLOWED_ORIGIN;
    headers["Access-Control-Allow-Methods"] = "GET, POST, PUT, DELETE, OPTIONS";
    headers["Access-Control-Allow-Headers"] = "Authorization, Content-Type";
    headers["Vary"] = "Origin";
  } else if (!isAuthenticated && reqOrigin && !env.ALLOWED_ORIGIN) {
    headers["Vary"] = "Origin";
  }
  return headers;
}

function json(data, status = 200, request = null, env = {}, isAuthenticated = false) {
  const extra = request ? baseHeaders(request, env, isAuthenticated) : { "X-Content-Type-Options": "nosniff" };
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      ...extra,
      "Content-Type": "application/json",
    },
  });
}

function serviceHeaders(env) {
  return requireServiceRoleHeaders(env);
}

function ensureServiceRoleConfigured(request, env, isAuthenticated = true) {
  if (!env?.SUPABASE_SERVICE_ROLE_KEY || !String(env.SUPABASE_SERVICE_ROLE_KEY).trim()) {
    return json({ error: "Server storage credentials are not configured." }, 503, request, env, isAuthenticated);
  }
  if (!env?.SUPABASE_URL || !String(env.SUPABASE_URL).trim()) {
    return json({ error: "Community database URL is not configured." }, 503, request, env, isAuthenticated);
  }
  return null;
}

async function verifySupabaseUser(authHeader, env) {
  if (!authHeader || !authHeader.startsWith("Bearer ")) return null;
  if (!env.SUPABASE_URL || !env.SUPABASE_ANON_KEY) return null;
  const resp = await fetch(`${env.SUPABASE_URL}/auth/v1/user`, {
    headers: {
      Authorization: authHeader,
      apikey: env.SUPABASE_ANON_KEY,
    },
  });
  if (!resp.ok) return null;
  return resp.json();
}

async function fetchProfile(userId, env) {
  const url = `${env.SUPABASE_URL}/rest/v1/profiles?id=eq.${encodeURIComponent(userId)}&select=id,display_name,role,account_state,terms_version&limit=1`;
  const resp = await fetch(url, { headers: serviceHeaders(env) });
  if (!resp.ok) return null;
  const rows = await resp.json().catch(() => []);
  return Array.isArray(rows) && rows.length > 0 ? rows[0] : null;
}

function isSafeObjectKey(key) {
  if (!key || typeof key !== "string") return false;
  if (key.includes("..") || key.startsWith("/") || key.includes("\\")) return false;
  return key.startsWith("staging/") || key.startsWith("public/");
}

function buildMediaUrl(requestUrl, key) {
  return `${requestUrl.origin}/api/media/${key.split("/").map(encodeURIComponent).join("/")}`;
}

function isSessionExpired(session) {
  const parsed = Date.parse(session?.expires_at || "");
  if (!Number.isFinite(parsed)) return true;
  return Date.now() > parsed;
}

async function markSessionStatus(sessionId, status, env, authHeader) {
  await fetch(
    `${env.SUPABASE_URL}/rest/v1/upload_sessions?id=eq.${encodeURIComponent(sessionId)}`,
    {
      method: "PATCH",
      headers: serviceHeaders(env, authHeader),
      body: JSON.stringify({ status }),
    },
  ).catch(() => {});
}

function isTermsAccepted(body) {
  return body?.terms_accepted === true && String(body?.terms_version || "").trim() === TERMS_VERSION;
}

/**
 * Streams an incoming request body straight into R2 while enforcing an upper byte limit
 * chunk-by-chunk — avoids buffering 20–100 MB payloads in Worker memory.
 */
export async function streamBodyToR2WithLimit(
  bucket,
  objectKey,
  request,
  expectedMaxBytes,
  options = {},
) {
  const hardLimit = Number(expectedMaxBytes) + SIZE_TOLERANCE_BYTES;
  const contentLengthHeader = request.headers.get("Content-Length");
  if (contentLengthHeader !== null) {
    const declared = Number(contentLengthHeader);
    if (!Number.isFinite(declared) || declared <= 0 || declared > hardLimit) {
      return { ok: false, status: 413, error: "Uploaded payload size does not match session limit." };
    }
  }
  if (!request.body) {
    return { ok: false, status: 400, error: "Empty upload stream." };
  }

  let byteCount = 0;
  let limitExceeded = false;

  const countingStream = new TransformStream({
    transform(chunk, controller) {
      const len = chunk?.byteLength || 0;
      byteCount += len;
      if (byteCount > hardLimit) {
        limitExceeded = true;
        controller.error(new Error("SIZE_LIMIT_EXCEEDED"));
        return;
      }
      controller.enqueue(chunk);
    },
  });

  const limitedBody = request.body.pipeThrough(countingStream);

  try {
    await bucket.put(objectKey, limitedBody, options);
  } catch (err) {
    await bucket.delete(objectKey).catch(() => {});
    if (limitExceeded || String(err?.message || "").includes("SIZE_LIMIT_EXCEEDED")) {
      return { ok: false, status: 413, error: "Uploaded stream exceeded session size limit." };
    }
    return { ok: false, status: 502, error: "Storage write failed during streaming upload." };
  }

  if (byteCount <= 0) {
    await bucket.delete(objectKey).catch(() => {});
    return { ok: false, status: 400, error: "Uploaded payload was empty." };
  }

  return { ok: true, uploadedBytes: byteCount };
}

async function copyR2Object(bucket, srcKey, dstKey, cacheControl) {
  const obj = await bucket.get(srcKey);
  if (!obj) return false;
  await bucket.put(dstKey, obj.body, {
    httpMetadata: {
      contentType: obj.httpMetadata?.contentType || "application/octet-stream",
      cacheControl,
    },
    customMetadata: obj.customMetadata,
  });
  return true;
}

async function isPublicKeyApproved(rawKey, env) {
  if (!env.SUPABASE_URL || !env.SUPABASE_SERVICE_ROLE_KEY) return { ok: false, status: 503 };
  const encoded = encodeURIComponent(rawKey);
  const queryUrl =
    `${env.SUPABASE_URL}/rest/v1/community_wallpapers` +
    `?or=(object_key.eq.${encoded},preview_key.eq.${encoded})` +
    `&moderation_status=eq.APPROVED&visibility=eq.public&select=id&limit=1`;
  const resp = await fetch(queryUrl, { headers: serviceHeaders(env) });
  if (!resp.ok) return { ok: false, status: 503 };
  const rows = await resp.json().catch(() => null);
  if (!Array.isArray(rows) || rows.length === 0) return { ok: false, status: 404 };
  return { ok: true, status: 200 };
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const path = url.pathname;
    const method = request.method;
    const authHeader = request.headers.get("Authorization");

    if (method === "OPTIONS") {
      return new Response(null, { status: 204, headers: baseHeaders(request, env, true) });
    }

    // 1. Health, kill-switch & fail-closed free-tier quota status
    if (path === "/api/status" && method === "GET") {
      const thresholdGb = Number(env.PROJECT_STORAGE_THRESHOLD_GB || 8);
      const thresholdBytes = thresholdGb * 1024 * 1024 * 1024;
      let storageBytes = null;
      let storageCheckFailed = false;
      let storageHealthy = false;

      if (env.SUPABASE_URL && env.SUPABASE_SERVICE_ROLE_KEY) {
        try {
          storageBytes = await estimateStoredBytes(env);
          storageHealthy = storageBytes < thresholdBytes;
        } catch {
          storageCheckFailed = true;
          storageHealthy = false;
        }
      } else {
        storageCheckFailed = true;
        storageHealthy = false;
      }

      return json({
        communityUploadsEnabled: env.COMMUNITY_UPLOADS_ENABLED === "true" && storageHealthy,
        killSwitchActive: env.COMMUNITY_UPLOADS_ENABLED !== "true",
        storageCheckFailed,
        storageThresholdReached: !storageHealthy,
        storageUsedBytes: storageBytes ?? 0,
        storageThresholdGb: thresholdGb,
        maxImageMb: Number(env.ALLOWED_IMAGE_MB || 20),
        maxVideoMb: Number(env.ALLOWED_VIDEO_MB || 100),
        maxPosterMb: 5,
        dailyUploadLimit: Number(env.DAILY_UPLOAD_LIMIT || 5),
        termsVersion: TERMS_VERSION,
      }, 200, request, env);
    }

    // 2. Authenticated user profile + quota (requires service-role key, fails closed if quota check fails)
    if (path === "/api/me" && method === "GET") {
      const cfgErr = ensureServiceRoleConfigured(request, env, true);
      if (cfgErr) return cfgErr;
      const user = await verifySupabaseUser(authHeader, env);
      if (!user?.id) return json({ error: "Authentication required." }, 401, request, env, true);
      const profile = await fetchProfile(user.id, env);
      if (!isAccountActive(profile)) {
        return json({ error: "Your account is not active." }, 403, request, env, true);
      }
      let usedToday;
      try {
        usedToday = await countUploadsLast24h(user.id, env);
      } catch {
        return json({ error: "Quota service unavailable. Try again shortly." }, 503, request, env, true);
      }
      return json({
        id: user.id,
        email: user.email || "",
        displayName: profile?.display_name || user.email?.split("@")[0] || "Creator",
        role: profile?.role || "user",
        accountState: profile.account_state,
        termsVersion: profile?.terms_version || null,
        uploadsUsedToday: usedToday,
        dailyUploadLimit: Number(env.DAILY_UPLOAD_LIMIT || 5),
      }, 200, request, env, true);
    }

    // 3. Approved public feed (RLS-safe, enriched with display name, license, likes count, and real media URLs)
    if (path === "/api/community/approved" && method === "GET") {
      if (!env.SUPABASE_URL || !env.SUPABASE_ANON_KEY) {
        return json({ error: "Community backend not configured." }, 503, request, env);
      }
      const limit = Math.min(Math.max(Number(url.searchParams.get("limit") || 40), 1), 60);
      const category = url.searchParams.get("category");
      let restUrl = `${env.SUPABASE_URL}/rest/v1/community_wallpapers?select=id,owner_id,title,description,category_id,tags,media_type,object_key,preview_key,moderation_status,visibility,created_at,profiles(display_name),wallpaper_rights(license_name),wallpaper_likes(count)&moderation_status=eq.APPROVED&visibility=eq.public&order=created_at.desc&limit=${limit}`;
      if (category) {
        restUrl += `&category_id=eq.${encodeURIComponent(category)}`;
      }
      const resp = await fetch(restUrl, {
        headers: { apikey: env.SUPABASE_ANON_KEY },
      });
      if (!resp.ok) {
        return json({ error: "Failed to load community feed." }, 502, request, env);
      }
      const rows = await resp.json().catch(() => []);
      const mapped = (Array.isArray(rows) ? rows : []).map((row) => ({
        id: row.id,
        owner_id: row.owner_id,
        owner_name: row.profiles?.display_name || "Creator",
        title: row.title,
        description: row.description || "",
        category_id: row.category_id,
        tags: Array.isArray(row.tags) ? row.tags : [],
        media_type: row.media_type,
        preview_url: row.preview_key
          ? buildMediaUrl(url, row.preview_key)
          : (row.media_type === "IMAGE" ? buildMediaUrl(url, row.object_key) : ""),
        download_url: buildMediaUrl(url, row.object_key),
        moderation_status: row.moderation_status,
        visibility: row.visibility,
        likes_count: Array.isArray(row.wallpaper_likes) ? (row.wallpaper_likes[0]?.count || 0) : 0,
        license_name: Array.isArray(row.wallpaper_rights)
          ? (row.wallpaper_rights[0]?.license_name || "Creator License")
          : (row.wallpaper_rights?.license_name || "Creator License"),
        created_at: row.created_at,
      }));
      return json(mapped, 200, request, env);
    }

    // 4. Owner's own uploads (includes PENDING_REVIEW, HIDDEN, REJECTED)
    if (path === "/api/community/my-uploads" && method === "GET") {
      const cfgErr = ensureServiceRoleConfigured(request, env, true);
      if (cfgErr) return cfgErr;
      const user = await verifySupabaseUser(authHeader, env);
      if (!user?.id) return json({ error: "Authentication required." }, 401, request, env, true);
      const profile = await fetchProfile(user.id, env);
      if (!isAccountActive(profile)) {
        return json({ error: "Your account is not active." }, 403, request, env, true);
      }
      const restUrl = `${env.SUPABASE_URL}/rest/v1/community_wallpapers?owner_id=eq.${encodeURIComponent(user.id)}&select=id,owner_id,title,description,category_id,tags,media_type,object_key,preview_key,moderation_status,visibility,created_at,wallpaper_rights(license_name),wallpaper_likes(count)&order=created_at.desc&limit=60`;
      const resp = await fetch(restUrl, { headers: serviceHeaders(env) });
      if (!resp.ok) return json({ error: "Failed to load your uploads." }, 502, request, env, true);
      const rows = await resp.json().catch(() => []);
      const mapped = (Array.isArray(rows) ? rows : []).map((row) => ({
        id: row.id,
        owner_id: row.owner_id,
        owner_name: "You",
        title: row.title,
        description: row.description || "",
        category_id: row.category_id,
        tags: Array.isArray(row.tags) ? row.tags : [],
        media_type: row.media_type,
        preview_url: row.preview_key
          ? buildMediaUrl(url, row.preview_key)
          : (row.media_type === "IMAGE" ? buildMediaUrl(url, row.object_key) : ""),
        moderation_status: row.moderation_status,
        visibility: row.visibility,
        likes_count: Array.isArray(row.wallpaper_likes) ? (row.wallpaper_likes[0]?.count || 0) : 0,
        license_name: Array.isArray(row.wallpaper_rights)
          ? (row.wallpaper_rights[0]?.license_name || "Creator License")
          : (row.wallpaper_rights?.license_name || "Creator License"),
        created_at: row.created_at,
      }));
      return json(mapped, 200, request, env, true);
    }

    // 5. Delete own wallpaper (DB delete FIRST so failures never orphan metadata pointing to gone objects)
    const deleteMatch = path.match(/^\/api\/community\/wallpapers\/([0-9a-f-]+)$/i);
    if (deleteMatch && method === "DELETE") {
      const cfgErr = ensureServiceRoleConfigured(request, env, true);
      if (cfgErr) return cfgErr;
      const wallpaperId = deleteMatch[1];
      if (!UUID_RE.test(wallpaperId)) return json({ error: "Invalid wallpaper ID." }, 400, request, env, true);
      const user = await verifySupabaseUser(authHeader, env);
      if (!user?.id) return json({ error: "Authentication required." }, 401, request, env, true);
      const profile = await fetchProfile(user.id, env, authHeader);
      if (!isAccountActive(profile)) {
        return json({ error: "Your account is not active." }, 403, request, env, true);
      }
      const isMod = profile?.role === "moderator" || profile?.role === "admin";

      const lookupResp = await fetch(
        `${env.SUPABASE_URL}/rest/v1/community_wallpapers?id=eq.${encodeURIComponent(wallpaperId)}&select=id,owner_id,object_key,preview_key&limit=1`,
        { headers: serviceHeaders(env, authHeader) },
      );
      if (!lookupResp.ok) return json({ error: "Failed to look up wallpaper." }, 502, request, env, true);
      const rows = await lookupResp.json().catch(() => []);
      const row = Array.isArray(rows) ? rows[0] : null;
      if (!row) return json({ error: "Wallpaper not found." }, 404, request, env, true);
      if (row.owner_id !== user.id && !isMod) {
        return json({ error: "Forbidden." }, 403, request, env, true);
      }

      const delResp = await fetch(
        `${env.SUPABASE_URL}/rest/v1/community_wallpapers?id=eq.${encodeURIComponent(wallpaperId)}`,
        { method: "DELETE", headers: serviceHeaders(env, authHeader) },
      );
      if (!delResp.ok) return json({ error: "Failed to delete wallpaper record." }, 502, request, env, true);

      if (env.R2_BUCKET) {
        if (row.object_key) await env.R2_BUCKET.delete(row.object_key).catch(() => {});
        if (row.preview_key && row.preview_key !== row.object_key) {
          await env.R2_BUCKET.delete(row.preview_key).catch(() => {});
        }
      }
      return json({ deleted: true, id: wallpaperId }, 200, request, env, true);
    }

    // 6. Toggle like
    const likeMatch = path.match(/^\/api\/community\/wallpapers\/([0-9a-f-]+)\/like$/i);
    if (likeMatch && method === "POST") {
      const cfgErr = ensureServiceRoleConfigured(request, env, true);
      if (cfgErr) return cfgErr;
      const wallpaperId = likeMatch[1];
      if (!UUID_RE.test(wallpaperId)) return json({ error: "Invalid wallpaper ID." }, 400, request, env, true);
      const user = await verifySupabaseUser(authHeader, env);
      if (!user?.id) return json({ error: "Authentication required." }, 401, request, env, true);
      const profile = await fetchProfile(user.id, env, authHeader);
      if (!isAccountActive(profile)) {
        return json({ error: "Your account is not active." }, 403, request, env, true);
      }

      const checkResp = await fetch(
        `${env.SUPABASE_URL}/rest/v1/wallpaper_likes?user_id=eq.${encodeURIComponent(user.id)}&wallpaper_id=eq.${encodeURIComponent(wallpaperId)}&select=wallpaper_id&limit=1`,
        { headers: serviceHeaders(env, authHeader) },
      );
      if (!checkResp.ok) return json({ error: "Unable to check like state." }, 502, request, env, true);
      const existing = await checkResp.json().catch(() => []);
      if (Array.isArray(existing) && existing.length > 0) {
        await fetch(
          `${env.SUPABASE_URL}/rest/v1/wallpaper_likes?user_id=eq.${encodeURIComponent(user.id)}&wallpaper_id=eq.${encodeURIComponent(wallpaperId)}`,
          { method: "DELETE", headers: serviceHeaders(env, authHeader) },
        );
        return json({ liked: false, wallpaperId }, 200, request, env, true);
      }
      const ins = await fetch(`${env.SUPABASE_URL}/rest/v1/wallpaper_likes`, {
        method: "POST",
        headers: serviceHeaders(env, authHeader),
        body: JSON.stringify({ user_id: user.id, wallpaper_id: wallpaperId }),
      });
      if (!ins.ok) return json({ error: "Unable to record like." }, 502, request, env, true);
      return json({ liked: true, wallpaperId }, 200, request, env, true);
    }

    // 7. Create validated upload session (enforces service role, active account, terms, atomic quota/storage reservation)
    if (path === "/api/upload-sessions" && method === "POST") {
      if (env.COMMUNITY_UPLOADS_ENABLED !== "true") {
        return json({ error: "Community uploads are currently paused." }, 503, request, env, true);
      }
      const cfgErr = ensureServiceRoleConfigured(request, env, true);
      if (cfgErr) return cfgErr;
      if (!env.R2_BUCKET) {
        return json({ error: "R2 storage binding is not configured." }, 503, request, env, true);
      }
      const user = await verifySupabaseUser(authHeader, env);
      if (!user?.id) return json({ error: "Authentication required." }, 401, request, env, true);

      const profile = await fetchProfile(user.id, env, authHeader);
      if (!isAccountActive(profile)) {
        return json({ error: "Your account is not active or is suspended from uploading." }, 403, request, env, true);
      }

      const body = await request.json().catch(() => null);
      if (!body) return json({ error: "Invalid JSON body." }, 400, request, env, true);

      if (!isTermsAccepted(body)) {
        return json({ error: `Terms of Use (version ${TERMS_VERSION}) must be accepted before uploading.` }, 400, request, env, true);
      }

      const mime = String(body.mime_type || "").toLowerCase().trim();
      const sizeBytes = Number(body.size_bytes || 0);
      const isImage = ALLOWED_IMAGE_TYPES.has(mime);
      const isVideo = ALLOWED_VIDEO_TYPES.has(mime);
      if (!isImage && !isVideo) {
        return json({ error: "Unsupported MIME type." }, 415, request, env, true);
      }
      const maxBytes = (isImage ? Number(env.ALLOWED_IMAGE_MB || 20) : Number(env.ALLOWED_VIDEO_MB || 100)) * 1024 * 1024;
      if (!Number.isFinite(sizeBytes) || sizeBytes <= 0 || sizeBytes > maxBytes) {
        return json({ error: "File size exceeds configured free-tier limit." }, 413, request, env, true);
      }

      let posterMime = null;
      let posterSizeBytes = 0;
      if (isVideo && body.poster_mime) {
        const candidatePosterMime = String(body.poster_mime).toLowerCase().trim();
        const candidatePosterSize = Number(body.poster_size_bytes || 0);
        if (!ALLOWED_POSTER_TYPES.has(candidatePosterMime)) {
          return json({ error: "Unsupported video poster MIME type." }, 415, request, env, true);
        }
        if (!Number.isFinite(candidatePosterSize) || candidatePosterSize <= 0 || candidatePosterSize > MAX_POSTER_BYTES) {
          return json({ error: "Video poster exceeds 5 MB limit." }, 413, request, env, true);
        }
        posterMime = candidatePosterMime;
        posterSizeBytes = Math.floor(candidatePosterSize);
      }

      // Generate opaque UUID object keys — never trust client filenames
      const ext = mime.split("/")[1].replace("jpeg", "jpg");
      const sessionId = crypto.randomUUID();
      const objectKey = `staging/${user.id}/${crypto.randomUUID()}.${ext}`;
      const posterKey = posterMime
        ? `staging/${user.id}/${crypto.randomUUID()}_poster.${posterMime.split("/")[1].replace("jpeg", "jpg")}`
        : null;
      const expiresAt = new Date(Date.now() + SESSION_TTL_SECONDS * 1000).toISOString();
      const dailyLimit = Number(env.DAILY_UPLOAD_LIMIT || 5);
      const thresholdBytes = Number(env.PROJECT_STORAGE_THRESHOLD_GB || 8) * 1024 * 1024 * 1024;

      // Preferred: concurrency-safe advisory-locked atomic SQL RPC (migration 004)
      let reserved;
      try {
        reserved = await reserveUploadSessionAtomic({
          sessionId,
          ownerId: user.id,
          objectKey,
          mime,
          sizeBytes: Math.floor(sizeBytes),
          posterKey,
          posterMime,
          posterSizeBytes,
          expiresAt,
          dailyLimit,
          thresholdBytes,
          termsVersion: TERMS_VERSION,
        }, env);
      } catch {
        return json({ error: "Quota and storage reservation failed. Uploads temporarily paused." }, 503, request, env, true);
      }

      if (reserved.usedRpc) {
        if (!reserved.ok) {
          return json({ error: reserved.error }, reserved.status, request, env, true);
        }
      } else {
        // Fallback ONLY when RPC returns 404 (pre-004 schema): fail-closed paginated check + insert
        let usedToday;
        let storedBytes;
        try {
          [usedToday, storedBytes] = await Promise.all([
            countUploadsLast24h(user.id, env),
            estimateStoredBytes(env),
          ]);
        } catch {
          return json({ error: "Quota and storage verification failed. Uploads temporarily paused." }, 503, request, env, true);
        }
        if (usedToday >= dailyLimit) {
          return json({ error: `Daily upload limit (${dailyLimit}) reached. Try again tomorrow.` }, 429, request, env, true);
        }
        if (storedBytes + sizeBytes + posterSizeBytes > thresholdBytes) {
          return json({ error: "Community storage safety threshold reached. Uploads are temporarily paused." }, 503, request, env, true);
        }

        const insertPayload = {
          id: sessionId,
          owner_id: user.id,
          object_key: objectKey,
          expected_mime: mime,
          expected_size_bytes: Math.floor(sizeBytes),
          poster_key: posterKey,
          poster_mime: posterMime,
          poster_size_bytes: posterSizeBytes,
          status: "ISSUED",
          expires_at: expiresAt,
        };
        const insertResp = await fetch(`${env.SUPABASE_URL}/rest/v1/upload_sessions`, {
          method: "POST",
          headers: { ...serviceHeaders(env), Prefer: "return=representation" },
          body: JSON.stringify(insertPayload),
        });
        if (!insertResp.ok) {
          return json({ error: "Failed to persist upload session." }, 502, request, env, true);
        }
        await fetch(`${env.SUPABASE_URL}/rest/v1/profiles?id=eq.${encodeURIComponent(user.id)}`, {
          method: "PATCH",
          headers: serviceHeaders(env),
          body: JSON.stringify({
            terms_version: TERMS_VERSION,
            terms_accepted_at: new Date().toISOString(),
          }),
        }).catch(() => {});
      }

      return json({
        sessionId,
        objectKey,
        uploadUrl: `${url.origin}/api/uploads/${sessionId}`,
        posterKey,
        posterUploadUrl: posterKey ? `${url.origin}/api/uploads/${sessionId}/poster` : null,
        status: "ISSUED",
        maxBytes,
        expiresAt,
        expiresInSeconds: SESSION_TTL_SECONDS,
      }, 201, request, env, true);
    }

    // 8a. Streaming video poster PUT upload endpoint
    const posterUploadMatch = path.match(/^\/api\/uploads\/([0-9a-f-]+)\/poster$/i);
    if (posterUploadMatch && method === "PUT") {
      const sessionId = posterUploadMatch[1];
      if (!UUID_RE.test(sessionId)) return json({ error: "Invalid session ID." }, 400, request, env, true);
      const cfgErr = ensureServiceRoleConfigured(request, env, true);
      if (cfgErr) return cfgErr;
      if (!env.R2_BUCKET) return json({ error: "R2 storage binding not configured." }, 503, request, env, true);

      const user = await verifySupabaseUser(authHeader, env);
      if (!user?.id) return json({ error: "Authentication required." }, 401, request, env, true);
      const profile = await fetchProfile(user.id, env);
      if (!isAccountActive(profile)) {
        return json({ error: "Your account is not active." }, 403, request, env, true);
      }

      const sResp = await fetch(
        `${env.SUPABASE_URL}/rest/v1/upload_sessions?id=eq.${encodeURIComponent(sessionId)}&select=*&limit=1`,
        { headers: serviceHeaders(env, authHeader) },
      );
      if (!sResp.ok) return json({ error: "Failed to load upload session." }, 502, request, env, true);
      const sessions = await sResp.json().catch(() => []);
      const session = Array.isArray(sessions) ? sessions[0] : null;
      if (!session) return json({ error: "Upload session not found." }, 404, request, env, true);
      if (session.owner_id !== user.id) return json({ error: "Forbidden." }, 403, request, env, true);
      if (!session.poster_key || !session.poster_mime) {
        return json({ error: "Upload session does not include a video poster." }, 400, request, env, true);
      }
      if (session.status !== "ISSUED" && session.status !== "UPLOADED") {
        return json({ error: "Upload session already finalized or expired." }, 409, request, env, true);
      }
      if (isSessionExpired(session)) {
        await markSessionStatus(sessionId, "EXPIRED", env, authHeader);
        return json({ error: "Upload session expired." }, 410, request, env, true);
      }

      const contentType = (request.headers.get("Content-Type") || "").split(";")[0].trim().toLowerCase();
      if (contentType !== session.poster_mime) {
        return json({ error: `Content-Type mismatch. Expected ${session.poster_mime}.` }, 415, request, env, true);
      }

      const putRes = await streamBodyToR2WithLimit(
        env.R2_BUCKET,
        session.poster_key,
        request,
        Number(session.poster_size_bytes || MAX_POSTER_BYTES),
        {
          httpMetadata: {
            contentType: session.poster_mime,
            cacheControl: "private, max-age=3600",
          },
          customMetadata: {
            ownerId: user.id,
            sessionId,
            kind: "poster",
          },
        },
      );
      if (!putRes.ok) {
        return json({ error: putRes.error }, putRes.status, request, env, true);
      }
      return json({
        sessionId,
        posterKey: session.poster_key,
        uploadedBytes: putRes.uploadedBytes,
      }, 200, request, env, true);
    }

    // 8b. Streaming binary R2 upload endpoint tied to an issued session
    const uploadMatch = path.match(/^\/api\/uploads\/([0-9a-f-]+)$/i);
    if (uploadMatch && method === "PUT") {
      const sessionId = uploadMatch[1];
      if (!UUID_RE.test(sessionId)) return json({ error: "Invalid session ID." }, 400, request, env, true);
      const cfgErr = ensureServiceRoleConfigured(request, env, true);
      if (cfgErr) return cfgErr;
      if (!env.R2_BUCKET) return json({ error: "R2 storage binding not configured." }, 503, request, env, true);

      const user = await verifySupabaseUser(authHeader, env);
      if (!user?.id) return json({ error: "Authentication required." }, 401, request, env, true);
      const profile = await fetchProfile(user.id, env);
      if (!isAccountActive(profile)) {
        return json({ error: "Your account is not active." }, 403, request, env, true);
      }

      const sResp = await fetch(
        `${env.SUPABASE_URL}/rest/v1/upload_sessions?id=eq.${encodeURIComponent(sessionId)}&select=*&limit=1`,
        { headers: serviceHeaders(env, authHeader) },
      );
      if (!sResp.ok) return json({ error: "Failed to load upload session." }, 502, request, env, true);
      const sessions = await sResp.json().catch(() => []);
      const session = Array.isArray(sessions) ? sessions[0] : null;
      if (!session) return json({ error: "Upload session not found." }, 404, request, env, true);
      if (session.owner_id !== user.id) return json({ error: "Forbidden." }, 403, request, env, true);
      if (session.status !== "ISSUED") {
        return json({ error: "Upload session already used or expired." }, 409, request, env, true);
      }
      if (isSessionExpired(session)) {
        await markSessionStatus(sessionId, "EXPIRED", env, authHeader);
        return json({ error: "Upload session expired." }, 410, request, env, true);
      }

      const contentType = (request.headers.get("Content-Type") || "").split(";")[0].trim().toLowerCase();
      if (contentType !== session.expected_mime) {
        return json({ error: `Content-Type mismatch. Expected ${session.expected_mime}.` }, 415, request, env, true);
      }

      const putRes = await streamBodyToR2WithLimit(
        env.R2_BUCKET,
        session.object_key,
        request,
        Number(session.expected_size_bytes),
        {
          httpMetadata: {
            contentType: session.expected_mime,
            cacheControl: "private, max-age=3600",
          },
          customMetadata: {
            ownerId: user.id,
            sessionId,
          },
        },
      );
      if (!putRes.ok) {
        return json({ error: putRes.error }, putRes.status, request, env, true);
      }

      await markSessionStatus(sessionId, "UPLOADED", env, authHeader);
      return json({
        sessionId,
        objectKey: session.object_key,
        uploadedBytes: putRes.uploadedBytes,
      }, 200, request, env, true);
    }

    // 9. Idempotent, expiry-checked, recoverable finalize upload endpoint
    const finalizeMatch = path.match(/^\/api\/upload-sessions\/([0-9a-f-]+)\/finalize$/i);
    if (finalizeMatch && method === "POST") {
      const sessionId = finalizeMatch[1];
      if (!UUID_RE.test(sessionId)) return json({ error: "Invalid session ID." }, 400, request, env, true);
      const cfgErr = ensureServiceRoleConfigured(request, env, true);
      if (cfgErr) return cfgErr;
      if (!env.R2_BUCKET) return json({ error: "R2 storage binding not configured." }, 503, request, env, true);

      const user = await verifySupabaseUser(authHeader, env);
      if (!user?.id) return json({ error: "Authentication required." }, 401, request, env, true);
      const profile = await fetchProfile(user.id, env);
      if (!isAccountActive(profile)) {
        return json({ error: "Your account is not active." }, 403, request, env, true);
      }

      const body = await request.json().catch(() => null);
      if (!body) return json({ error: "Invalid JSON body." }, 400, request, env, true);

      const title = String(body.title || "").trim();
      const description = String(body.description || "").trim().slice(0, 600);
      const categoryId = String(body.category_id || "photography").trim().slice(0, 40);
      const licenseName = String(body.license_name || "Creator License").trim().slice(0, 80);
      const attribution = String(body.attribution_text || "").trim().slice(0, 200);
      const rightsAccepted = body.rights_accepted === true;
      const width = Number(body.width || 0) || null;
      const height = Number(body.height || 0) || null;
      const durationMs = Number(body.duration_ms || 0) || 0;
      const tags = Array.isArray(body.tags)
        ? body.tags.map((t) => String(t).trim().slice(0, 24)).filter(Boolean).slice(0, 8)
        : [];

      if (title.length < 3 || title.length > 120) {
        return json({ error: "Title must be between 3 and 120 characters." }, 400, request, env, true);
      }
      if (!rightsAccepted) {
        return json({ error: "You must confirm you own the rights to publish this media." }, 400, request, env, true);
      }
      if (!isTermsAccepted(body)) {
        return json({ error: `Terms of Use (version ${TERMS_VERSION}) must be accepted to publish.` }, 400, request, env, true);
      }

      const sResp = await fetch(
        `${env.SUPABASE_URL}/rest/v1/upload_sessions?id=eq.${encodeURIComponent(sessionId)}&select=*&limit=1`,
        { headers: serviceHeaders(env, authHeader) },
      );
      if (!sResp.ok) return json({ error: "Failed to load upload session." }, 502, request, env, true);
      const sessions = await sResp.json().catch(() => []);
      const session = Array.isArray(sessions) ? sessions[0] : null;
      if (!session) return json({ error: "Upload session not found." }, 404, request, env, true);
      if (session.owner_id !== user.id) return json({ error: "Forbidden." }, 403, request, env, true);

      // Idempotent recovery: check if a wallpaper was already created for this session_id
      const existingWpResp = await fetch(
        `${env.SUPABASE_URL}/rest/v1/community_wallpapers?session_id=eq.${encodeURIComponent(sessionId)}&select=id,object_key,preview_key,moderation_status&limit=1`,
        { headers: serviceHeaders(env, authHeader) },
      );
      const existingRows = existingWpResp.ok ? await existingWpResp.json().catch(() => []) : [];
      const existingWp = Array.isArray(existingRows) ? existingRows[0] : null;

      if (!existingWp) {
        if (session.status !== "ISSUED" && session.status !== "UPLOADED") {
          return json({ error: "Session already finalized or expired." }, 409, request, env, true);
        }
        if (isSessionExpired(session)) {
          await markSessionStatus(sessionId, "EXPIRED", env, authHeader);
          return json({ error: "Upload session expired before finalization." }, 410, request, env, true);
        }
      }

      const objHead = await env.R2_BUCKET.head(session.object_key);
      if (!objHead && !existingWp) {
        return json({ error: "Uploaded object not found in storage. Complete the PUT upload first." }, 400, request, env, true);
      }

      let posterHead = null;
      if (session.poster_key && !existingWp) {
        posterHead = await env.R2_BUCKET.head(session.poster_key);
        if (!posterHead) {
          return json({ error: "Uploaded video poster not found in storage. Upload poster before finalizing." }, 400, request, env, true);
        }
      }

      const mediaType = ALLOWED_VIDEO_TYPES.has(session.expected_mime) ? "VIDEO" : "IMAGE";
      const previewKey = mediaType === "VIDEO" ? (session.poster_key || null) : session.object_key;
      let created = existingWp;

      if (!created) {
        const wpResp = await fetch(`${env.SUPABASE_URL}/rest/v1/community_wallpapers`, {
          method: "POST",
          headers: { ...serviceHeaders(env, authHeader), Prefer: "return=representation" },
          body: JSON.stringify({
            session_id: sessionId,
            owner_id: user.id,
            title,
            description,
            media_type: mediaType,
            object_key: session.object_key,
            preview_key: previewKey,
            mime_type: session.expected_mime,
            poster_mime: session.poster_mime || null,
            poster_size_bytes: posterHead?.size ?? Number(session.poster_size_bytes || 0),
            width,
            height,
            duration_ms: durationMs,
            size_bytes: objHead.size,
            category_id: categoryId,
            tags,
            visibility: "public",
            moderation_status: "PENDING_REVIEW",
          }),
        });
        if (!wpResp.ok) {
          return json({ error: "Failed to save wallpaper metadata." }, 502, request, env, true);
        }
        const wpRows = await wpResp.json().catch(() => []);
        created = Array.isArray(wpRows) ? wpRows[0] : null;
        if (!created?.id) return json({ error: "Unexpected response creating wallpaper." }, 502, request, env, true);
      }

      // Persist rights & server-side terms record; if it fails, leave session retryable (do NOT mark FINALIZED)
      const acceptedAtIso = new Date().toISOString();
      const rightsResp = await fetch(`${env.SUPABASE_URL}/rest/v1/wallpaper_rights`, {
        method: "POST",
        headers: { ...serviceHeaders(env, authHeader), Prefer: "resolution=merge-duplicates" },
        body: JSON.stringify({
          wallpaper_id: created.id,
          declaration_version: RIGHTS_DECLARATION_VERSION,
          terms_version: TERMS_VERSION,
          terms_accepted_at: acceptedAtIso,
          license_name: licenseName,
          attribution_text: attribution || title,
        }),
      });
      if (!rightsResp.ok && rightsResp.status !== 409) {
        return json({ error: "Failed to record rights and terms declaration. Safe to retry finalize." }, 502, request, env, true);
      }

      await fetch(`${env.SUPABASE_URL}/rest/v1/profiles?id=eq.${encodeURIComponent(user.id)}`, {
        method: "PATCH",
        headers: serviceHeaders(env, authHeader),
        body: JSON.stringify({
          terms_version: TERMS_VERSION,
          terms_accepted_at: acceptedAtIso,
        }),
      }).catch(() => {});

      const finalizePatch = await fetch(
        `${env.SUPABASE_URL}/rest/v1/upload_sessions?id=eq.${encodeURIComponent(sessionId)}`,
        {
          method: "PATCH",
          headers: serviceHeaders(env, authHeader),
          body: JSON.stringify({ status: "FINALIZED" }),
        },
      );
      if (!finalizePatch.ok) {
        return json({ error: "Failed to mark upload session finalized. Safe to retry." }, 502, request, env, true);
      }

      const finalPreviewKey = created.preview_key || previewKey;
      return json({
        id: created.id,
        moderationStatus: created.moderation_status || "PENDING_REVIEW",
        previewUrl: finalPreviewKey ? buildMediaUrl(url, finalPreviewKey) : "",
        recovered: Boolean(existingWp),
      }, existingWp ? 200 : 201, request, env, true);
    }

    // 10. Serve R2 media safely (staging requires owner/mod; public verifies APPROVED + public in DB)
    if (path.startsWith("/api/media/") && method === "GET") {
      if (!env.R2_BUCKET) return json({ error: "Storage unavailable." }, 503, request, env);
      const rawKey = path.slice("/api/media/".length).split("/").map(decodeURIComponent).join("/");
      if (!isSafeObjectKey(rawKey)) return json({ error: "Invalid media key." }, 400, request, env);

      if (rawKey.startsWith("staging/")) {
        const user = await verifySupabaseUser(authHeader, env);
        if (!user?.id) return json({ error: "Authentication required for pending media." }, 401, request, env, true);
        const keyOwnerId = rawKey.split("/")[1];
        if (keyOwnerId !== user.id) {
          const profile = await fetchProfile(user.id, env, authHeader);
          if (profile?.role !== "moderator" && profile?.role !== "admin") {
            return json({ error: "Forbidden." }, 403, request, env, true);
          }
        }
      } else if (rawKey.startsWith("public/")) {
        const approval = await isPublicKeyApproved(rawKey, env);
        if (!approval.ok) {
          return json(
            { error: approval.status === 503 ? "Media access check unavailable." : "Media not available." },
            approval.status,
            request,
            env,
          );
        }
      }

      const obj = await env.R2_BUCKET.get(rawKey);
      if (!obj) return json({ error: "Media not found." }, 404, request, env);
      const headers = new Headers(baseHeaders(request, env, rawKey.startsWith("staging/")));
      headers.set("Content-Type", obj.httpMetadata?.contentType || "application/octet-stream");
      headers.set(
        "Cache-Control",
        rawKey.startsWith("public/") ? "public, max-age=300" : "private, max-age=300",
      );
      return new Response(obj.body, { status: 200, headers });
    }

    // 11. Reports
    if (path === "/api/reports" && method === "POST") {
      const cfgErr = ensureServiceRoleConfigured(request, env, true);
      if (cfgErr) return cfgErr;
      const user = await verifySupabaseUser(authHeader, env);
      if (!user?.id) return json({ error: "Authentication required." }, 401, request, env, true);
      const profile = await fetchProfile(user.id, env);
      if (!isAccountActive(profile)) {
        return json({ error: "Your account is not active." }, 403, request, env, true);
      }
      const body = await request.json().catch(() => null);
      if (!body) return json({ error: "Invalid JSON body." }, 400, request, env, true);

      const targetId = String(body.target_id || "").trim().slice(0, 160);
      const targetType = body.target_type === "user" ? "user" : "wallpaper";
      const reason = String(body.reason || "").trim().slice(0, 120);
      const details = String(body.details || "").trim().slice(0, 600);
      if (!targetId || !reason) {
        return json({ error: "target_id and reason are required." }, 400, request, env, true);
      }

      const resp = await fetch(`${env.SUPABASE_URL}/rest/v1/wallpaper_reports`, {
        method: "POST",
        headers: { ...serviceHeaders(env, authHeader), Prefer: "return=representation" },
        body: JSON.stringify({
          reporter_id: user.id,
          target_id: targetId,
          target_type: targetType,
          reason,
          details,
          status: "OPEN",
        }),
      });
      if (!resp.ok) return json({ error: "Failed to save report." }, 502, request, env, true);
      const rows = await resp.json().catch(() => []);
      return json(Array.isArray(rows) ? rows[0] : { status: "OPEN" }, 201, request, env, true);
    }

    if (path === "/api/reports/mine" && method === "GET") {
      const cfgErr = ensureServiceRoleConfigured(request, env, true);
      if (cfgErr) return cfgErr;
      const user = await verifySupabaseUser(authHeader, env);
      if (!user?.id) return json({ error: "Authentication required." }, 401, request, env, true);
      const profile = await fetchProfile(user.id, env);
      if (!isAccountActive(profile)) {
        return json({ error: "Your account is not active." }, 403, request, env, true);
      }
      const resp = await fetch(
        `${env.SUPABASE_URL}/rest/v1/wallpaper_reports?reporter_id=eq.${encodeURIComponent(user.id)}&order=created_at.desc&limit=50`,
        { headers: serviceHeaders(env) },
      );
      if (!resp.ok) return json({ error: "Failed to fetch reports." }, 502, request, env, true);
      return json(await resp.json().catch(() => []), 200, request, env, true);
    }

    // 12. Blocks
    if (path === "/api/blocks" && method === "GET") {
      const cfgErr = ensureServiceRoleConfigured(request, env, true);
      if (cfgErr) return cfgErr;
      const user = await verifySupabaseUser(authHeader, env);
      if (!user?.id) return json({ error: "Authentication required." }, 401, request, env, true);
      const profile = await fetchProfile(user.id, env);
      if (!isAccountActive(profile)) {
        return json({ error: "Your account is not active." }, 403, request, env, true);
      }
      const resp = await fetch(
        `${env.SUPABASE_URL}/rest/v1/user_blocks?blocker_id=eq.${encodeURIComponent(user.id)}&select=blocked_id,created_at`,
        { headers: serviceHeaders(env) },
      );
      if (!resp.ok) return json({ error: "Failed to fetch blocked users." }, 502, request, env, true);
      return json(await resp.json().catch(() => []), 200, request, env, true);
    }

    if (path === "/api/blocks" && method === "POST") {
      const cfgErr = ensureServiceRoleConfigured(request, env, true);
      if (cfgErr) return cfgErr;
      const user = await verifySupabaseUser(authHeader, env);
      if (!user?.id) return json({ error: "Authentication required." }, 401, request, env, true);
      const profile = await fetchProfile(user.id, env);
      if (!isAccountActive(profile)) {
        return json({ error: "Your account is not active." }, 403, request, env, true);
      }
      const body = await request.json().catch(() => null);
      const blockedId = String(body?.blocked_id || "").trim();
      if (!UUID_RE.test(blockedId) || blockedId === user.id) {
        return json({ error: "Invalid blocked_id." }, 400, request, env, true);
      }
      const resp = await fetch(`${env.SUPABASE_URL}/rest/v1/user_blocks`, {
        method: "POST",
        headers: serviceHeaders(env),
        body: JSON.stringify({ blocker_id: user.id, blocked_id: blockedId }),
      });
      if (!resp.ok && resp.status !== 409) {
        return json({ error: "Failed to block user." }, 502, request, env, true);
      }
      return json({ blocked: true, blockedId }, 201, request, env, true);
    }

    const unblockMatch = path.match(/^\/api\/blocks\/([0-9a-f-]+)$/i);
    if (unblockMatch && method === "DELETE") {
      const cfgErr = ensureServiceRoleConfigured(request, env, true);
      if (cfgErr) return cfgErr;
      const blockedId = unblockMatch[1];
      if (!UUID_RE.test(blockedId)) return json({ error: "Invalid user ID." }, 400, request, env, true);
      const user = await verifySupabaseUser(authHeader, env);
      if (!user?.id) return json({ error: "Authentication required." }, 401, request, env, true);
      const profile = await fetchProfile(user.id, env);
      if (!isAccountActive(profile)) {
        return json({ error: "Your account is not active." }, 403, request, env, true);
      }
      const delResp = await fetch(
        `${env.SUPABASE_URL}/rest/v1/user_blocks?blocker_id=eq.${encodeURIComponent(user.id)}&blocked_id=eq.${encodeURIComponent(blockedId)}`,
        { method: "DELETE", headers: serviceHeaders(env) },
      );
      if (!delResp.ok) {
        return json({ error: "Failed to unblock user." }, 502, request, env, true);
      }
      return json({ unblocked: true, blockedId }, 200, request, env, true);
    }

    // 13. Moderation queue & safely recoverable auditable actions (moderator/admin ONLY)
    if (path === "/api/moderation/queue" && method === "GET") {
      const cfgErr = ensureServiceRoleConfigured(request, env, true);
      if (cfgErr) return cfgErr;
      const user = await verifySupabaseUser(authHeader, env);
      if (!user?.id) return json({ error: "Authentication required." }, 401, request, env, true);
      const profile = await fetchProfile(user.id, env);
      if (!isAccountActive(profile)) {
        return json({ error: "Your account is not active." }, 403, request, env, true);
      }
      if (profile?.role !== "moderator" && profile?.role !== "admin") {
        return json({ error: "Moderator privileges required." }, 403, request, env, true);
      }
      const resp = await fetch(
        `${env.SUPABASE_URL}/rest/v1/community_wallpapers?moderation_status=eq.PENDING_REVIEW&select=id,owner_id,title,description,category_id,tags,media_type,object_key,preview_key,moderation_status,visibility,created_at,profiles(display_name),wallpaper_rights(license_name,declaration_version,terms_version)&order=created_at.asc&limit=50`,
        { headers: serviceHeaders(env) },
      );
      if (!resp.ok) return json({ error: "Failed to load moderation queue." }, 502, request, env, true);
      const rows = await resp.json().catch(() => []);
      const mapped = (Array.isArray(rows) ? rows : []).map((row) => ({
        id: row.id,
        owner_id: row.owner_id,
        owner_name: row.profiles?.display_name || "Creator",
        title: row.title,
        description: row.description || "",
        category_id: row.category_id,
        tags: Array.isArray(row.tags) ? row.tags : [],
        media_type: row.media_type,
        preview_url: row.preview_key
          ? buildMediaUrl(url, row.preview_key)
          : (row.media_type === "IMAGE" ? buildMediaUrl(url, row.object_key) : ""),
        moderation_status: row.moderation_status,
        visibility: row.visibility,
        likes_count: 0,
        license_name: Array.isArray(row.wallpaper_rights)
          ? (row.wallpaper_rights[0]?.license_name || "Creator License")
          : (row.wallpaper_rights?.license_name || "Creator License"),
        created_at: row.created_at,
      }));
      return json(mapped, 200, request, env, true);
    }

    if (path === "/api/moderation/actions" && method === "POST") {
      const cfgErr = ensureServiceRoleConfigured(request, env, true);
      if (cfgErr) return cfgErr;
      const user = await verifySupabaseUser(authHeader, env);
      if (!user?.id) return json({ error: "Authentication required." }, 401, request, env, true);
      const profile = await fetchProfile(user.id, env);
      if (!isAccountActive(profile)) {
        return json({ error: "Your account is not active." }, 403, request, env, true);
      }
      if (profile?.role !== "moderator" && profile?.role !== "admin") {
        return json({ error: "Moderator privileges required." }, 403, request, env, true);
      }

      const body = await request.json().catch(() => null);
      const targetId = String(body?.target_id || "").trim();
      const action = String(body?.action || "").toUpperCase().trim();
      const reason = String(body?.reason || "").trim().slice(0, 300);
      if (!UUID_RE.test(targetId)) return json({ error: "Invalid target_id." }, 400, request, env, true);

      const statusMap = {
        APPROVE: "APPROVED",
        REJECT: "REJECTED",
        HIDE: "HIDDEN",
        REMOVE: "REMOVED",
      };
      const newStatus = statusMap[action];
      if (!newStatus) return json({ error: "Invalid moderation action." }, 400, request, env, true);

      const lookupResp = await fetch(
        `${env.SUPABASE_URL}/rest/v1/community_wallpapers?id=eq.${encodeURIComponent(targetId)}&select=id,object_key,preview_key,moderation_status,visibility&limit=1`,
        { headers: serviceHeaders(env, authHeader) },
      );
      if (!lookupResp.ok) return json({ error: "Failed to load target wallpaper." }, 502, request, env, true);
      const rows = await lookupResp.json().catch(() => []);
      const row = Array.isArray(rows) ? rows[0] : null;
      if (!row) return json({ error: "Target wallpaper not found." }, 404, request, env, true);

      let nextObjectKey = row.object_key;
      let nextPreviewKey = row.preview_key;
      let nextVisibility = row.visibility || "public";
      const stagedToDeleteAfterPatch = [];
      const copiedToRollbackOnFailure = [];

      if (env.R2_BUCKET && row.object_key) {
        if (newStatus === "APPROVED") {
          nextVisibility = "public";
          if (row.object_key.startsWith("staging/")) {
            const publicKey = `public/${row.object_key.slice("staging/".length)}`;
            const copied = await copyR2Object(env.R2_BUCKET, row.object_key, publicKey, "public, max-age=300");
            if (!copied) return json({ error: "Staged R2 object missing; cannot approve." }, 409, request, env, true);
            copiedToRollbackOnFailure.push(publicKey);
            stagedToDeleteAfterPatch.push(row.object_key);
            nextObjectKey = publicKey;
          }
          if (row.preview_key && row.preview_key !== row.object_key && row.preview_key.startsWith("staging/")) {
            const publicPreviewKey = `public/${row.preview_key.slice("staging/".length)}`;
            const copiedPoster = await copyR2Object(env.R2_BUCKET, row.preview_key, publicPreviewKey, "public, max-age=300");
            if (!copiedPoster) {
              for (const k of copiedToRollbackOnFailure) await env.R2_BUCKET.delete(k).catch(() => {});
              return json({ error: "Staged video poster missing; cannot approve." }, 409, request, env, true);
            }
            copiedToRollbackOnFailure.push(publicPreviewKey);
            stagedToDeleteAfterPatch.push(row.preview_key);
            nextPreviewKey = publicPreviewKey;
          } else if (row.preview_key === row.object_key) {
            nextPreviewKey = nextObjectKey;
          }
        } else if (newStatus === "HIDDEN") {
          nextVisibility = "private";
          if (row.object_key.startsWith("public/")) {
            const stagingKey = `staging/${row.object_key.slice("public/".length)}`;
            const copied = await copyR2Object(env.R2_BUCKET, row.object_key, stagingKey, "private, max-age=300");
            if (copied) {
              copiedToRollbackOnFailure.push(stagingKey);
              stagedToDeleteAfterPatch.push(row.object_key);
              nextObjectKey = stagingKey;
            }
          }
          if (row.preview_key && row.preview_key !== row.object_key && row.preview_key.startsWith("public/")) {
            const stagingPreview = `staging/${row.preview_key.slice("public/".length)}`;
            const copiedPoster = await copyR2Object(env.R2_BUCKET, row.preview_key, stagingPreview, "private, max-age=300");
            if (copiedPoster) {
              copiedToRollbackOnFailure.push(stagingPreview);
              stagedToDeleteAfterPatch.push(row.preview_key);
              nextPreviewKey = stagingPreview;
            }
          } else if (row.preview_key === row.object_key) {
            nextPreviewKey = nextObjectKey;
          }
        } else if (newStatus === "REJECTED" || newStatus === "REMOVED") {
          nextVisibility = "private";
          stagedToDeleteAfterPatch.push(row.object_key);
          if (row.preview_key && row.preview_key !== row.object_key) {
            stagedToDeleteAfterPatch.push(row.preview_key);
          }
        }
      } else if (newStatus === "HIDDEN" || newStatus === "REJECTED" || newStatus === "REMOVED") {
        nextVisibility = "private";
      }

      // Persist DB status change FIRST before deleting any source/public R2 object
      const patchResp = await fetch(
        `${env.SUPABASE_URL}/rest/v1/community_wallpapers?id=eq.${encodeURIComponent(targetId)}`,
        {
          method: "PATCH",
          headers: serviceHeaders(env, authHeader),
          body: JSON.stringify({
            moderation_status: newStatus,
            visibility: nextVisibility,
            object_key: nextObjectKey,
            preview_key: nextPreviewKey,
          }),
        },
      );
      if (!patchResp.ok) {
        if (env.R2_BUCKET) {
          for (const k of copiedToRollbackOnFailure) {
            await env.R2_BUCKET.delete(k).catch(() => {});
          }
        }
        return json({ error: "Failed to update moderation status. No source media was deleted." }, 502, request, env, true);
      }

      // Safe cleanup AFTER DB status committed
      if (env.R2_BUCKET) {
        for (const k of stagedToDeleteAfterPatch) {
          await env.R2_BUCKET.delete(k).catch(() => {});
        }
      }

      const auditResp = await fetch(`${env.SUPABASE_URL}/rest/v1/moderation_actions`, {
        method: "POST",
        headers: serviceHeaders(env, authHeader),
        body: JSON.stringify({
          moderator_id: user.id,
          target_id: targetId,
          action,
          reason: reason || `Moderator action: ${action}`,
          previous_status: row.moderation_status,
          new_status: newStatus,
        }),
      });

      return json({
        id: targetId,
        previousStatus: row.moderation_status,
        newStatus,
        visibility: nextVisibility,
        auditRecorded: auditResp.ok,
      }, 200, request, env, true);
    }

    return json({ error: "Not found" }, 404, request, env);
  },
};
