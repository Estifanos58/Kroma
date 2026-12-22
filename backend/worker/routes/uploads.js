/**
 * Upload session reservation, streaming R2 PUT uploads (main + poster), and idempotent finalize routes.
 */

import { countUploadsLast24h, estimateStoredBytes, reserveUploadSessionAtomic } from "../quota.js";
import { requireActiveUser, serviceHeaders } from "../middleware/auth.js";
import { json, UUID_RE } from "../middleware/http.js";
import {
  ALLOWED_IMAGE_TYPES,
  ALLOWED_POSTER_TYPES,
  ALLOWED_VIDEO_TYPES,
  MAX_POSTER_BYTES,
  RIGHTS_DECLARATION_VERSION,
  SESSION_TTL_SECONDS,
  TERMS_VERSION,
} from "../services/constants.js";
import { buildMediaUrl, streamBodyToR2WithLimit } from "../services/r2.js";
import {
  fetchUploadSession,
  isSessionExpired,
  isTermsAccepted,
  markSessionStatus,
} from "../services/sessions.js";

async function handleCreateUploadSession(request, url, env, authHeader) {
  if (env.COMMUNITY_UPLOADS_ENABLED !== "true") {
    return json({ error: "Community uploads are currently paused." }, 503, request, env, true);
  }
  const auth = await requireActiveUser(
    request,
    env,
    authHeader,
    "Your account is not active or is suspended from uploading.",
  );
  if (auth.error) return auth.error;
  if (!env.R2_BUCKET) {
    return json({ error: "R2 storage binding is not configured." }, 503, request, env, true);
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

  const ext = mime.split("/")[1].replace("jpeg", "jpg");
  const sessionId = crypto.randomUUID();
  const objectKey = `staging/${auth.user.id}/${crypto.randomUUID()}.${ext}`;
  const posterKey = posterMime
    ? `staging/${auth.user.id}/${crypto.randomUUID()}_poster.${posterMime.split("/")[1].replace("jpeg", "jpg")}`
    : null;
  const expiresAt = new Date(Date.now() + SESSION_TTL_SECONDS * 1000).toISOString();
  const dailyLimit = Number(env.DAILY_UPLOAD_LIMIT || 5);
  const thresholdBytes = Number(env.PROJECT_STORAGE_THRESHOLD_GB || 8) * 1024 * 1024 * 1024;

  let reserved;
  try {
    reserved = await reserveUploadSessionAtomic({
      sessionId,
      ownerId: auth.user.id,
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
    let usedToday;
    let storedBytes;
    try {
      [usedToday, storedBytes] = await Promise.all([
        countUploadsLast24h(auth.user.id, env),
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
    const insertResp = await fetch(`${env.SUPABASE_URL}/rest/v1/upload_sessions`, {
      method: "POST",
      headers: { ...serviceHeaders(env), Prefer: "return=representation" },
      body: JSON.stringify({
        id: sessionId,
        owner_id: auth.user.id,
        object_key: objectKey,
        expected_mime: mime,
        expected_size_bytes: Math.floor(sizeBytes),
        poster_key: posterKey,
        poster_mime: posterMime,
        poster_size_bytes: posterSizeBytes,
        status: "ISSUED",
        expires_at: expiresAt,
      }),
    });
    if (!insertResp.ok) {
      return json({ error: "Failed to persist upload session." }, 502, request, env, true);
    }
    await fetch(`${env.SUPABASE_URL}/rest/v1/profiles?id=eq.${encodeURIComponent(auth.user.id)}`, {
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

async function handlePosterUpload(sessionId, request, env, authHeader) {
  if (!UUID_RE.test(sessionId)) return json({ error: "Invalid session ID." }, 400, request, env, true);
  const auth = await requireActiveUser(request, env, authHeader);
  if (auth.error) return auth.error;
  if (!env.R2_BUCKET) return json({ error: "R2 storage binding not configured." }, 503, request, env, true);

  const loaded = await fetchUploadSession(sessionId, env);
  if (!loaded.ok) return json({ error: loaded.error }, loaded.status, request, env, true);
  const session = loaded.session;
  if (session.owner_id !== auth.user.id) return json({ error: "Forbidden." }, 403, request, env, true);
  if (!session.poster_key || !session.poster_mime) {
    return json({ error: "Upload session does not include a video poster." }, 400, request, env, true);
  }
  if (session.status !== "ISSUED" && session.status !== "UPLOADED") {
    return json({ error: "Upload session already finalized or expired." }, 409, request, env, true);
  }
  if (isSessionExpired(session)) {
    await markSessionStatus(sessionId, "EXPIRED", env);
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
      httpMetadata: { contentType: session.poster_mime, cacheControl: "private, max-age=3600" },
      customMetadata: { ownerId: auth.user.id, sessionId, kind: "poster" },
    },
  );
  if (!putRes.ok) return json({ error: putRes.error }, putRes.status, request, env, true);
  return json({ sessionId, posterKey: session.poster_key, uploadedBytes: putRes.uploadedBytes }, 200, request, env, true);
}

async function handleBinaryUpload(sessionId, request, env, authHeader) {
  if (!UUID_RE.test(sessionId)) return json({ error: "Invalid session ID." }, 400, request, env, true);
  const auth = await requireActiveUser(request, env, authHeader);
  if (auth.error) return auth.error;
  if (!env.R2_BUCKET) return json({ error: "R2 storage binding not configured." }, 503, request, env, true);

  const loaded = await fetchUploadSession(sessionId, env);
  if (!loaded.ok) return json({ error: loaded.error }, loaded.status, request, env, true);
  const session = loaded.session;
  if (session.owner_id !== auth.user.id) return json({ error: "Forbidden." }, 403, request, env, true);
  if (session.status !== "ISSUED") {
    return json({ error: "Upload session already used or expired." }, 409, request, env, true);
  }
  if (isSessionExpired(session)) {
    await markSessionStatus(sessionId, "EXPIRED", env);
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
      httpMetadata: { contentType: session.expected_mime, cacheControl: "private, max-age=3600" },
      customMetadata: { ownerId: auth.user.id, sessionId },
    },
  );
  if (!putRes.ok) return json({ error: putRes.error }, putRes.status, request, env, true);

  await markSessionStatus(sessionId, "UPLOADED", env);
  return json({ sessionId, objectKey: session.object_key, uploadedBytes: putRes.uploadedBytes }, 200, request, env, true);
}

async function handleFinalizeSession(sessionId, request, url, env, authHeader) {
  if (!UUID_RE.test(sessionId)) return json({ error: "Invalid session ID." }, 400, request, env, true);
  const auth = await requireActiveUser(request, env, authHeader);
  if (auth.error) return auth.error;
  if (!env.R2_BUCKET) return json({ error: "R2 storage binding not configured." }, 503, request, env, true);

  const body = await request.json().catch(() => null);
  if (!body) return json({ error: "Invalid JSON body." }, 400, request, env, true);

  const title = String(body.title || "").trim();
  const description = String(body.description || "").trim().slice(0, 600);
  const categoryId = String(body.category_id || "photography").trim().slice(0, 40);
  const licenseName = String(body.license_name || "Creator License").trim().slice(0, 80);
  const attribution = String(body.attribution_text || "").trim().slice(0, 200);
  const width = Number(body.width || 0) || null;
  const height = Number(body.height || 0) || null;
  const durationMs = Number(body.duration_ms || 0) || 0;
  const tags = Array.isArray(body.tags)
    ? body.tags.map((t) => String(t).trim().slice(0, 24)).filter(Boolean).slice(0, 8)
    : [];

  if (title.length < 3 || title.length > 120) {
    return json({ error: "Title must be between 3 and 120 characters." }, 400, request, env, true);
  }
  if (body.rights_accepted !== true) {
    return json({ error: "You must confirm you own the rights to publish this media." }, 400, request, env, true);
  }
  if (!isTermsAccepted(body)) {
    return json({ error: `Terms of Use (version ${TERMS_VERSION}) must be accepted to publish.` }, 400, request, env, true);
  }

  const loaded = await fetchUploadSession(sessionId, env);
  if (!loaded.ok) return json({ error: loaded.error }, loaded.status, request, env, true);
  const session = loaded.session;
  if (session.owner_id !== auth.user.id) return json({ error: "Forbidden." }, 403, request, env, true);

  const existingWpResp = await fetch(
    `${env.SUPABASE_URL}/rest/v1/community_wallpapers?session_id=eq.${encodeURIComponent(sessionId)}&select=id,object_key,preview_key,moderation_status&limit=1`,
    { headers: serviceHeaders(env) },
  );
  const existingRows = existingWpResp.ok ? await existingWpResp.json().catch(() => []) : [];
  const existingWp = Array.isArray(existingRows) ? existingRows[0] : null;

  if (!existingWp) {
    if (session.status !== "ISSUED" && session.status !== "UPLOADED") {
      return json({ error: "Session already finalized or expired." }, 409, request, env, true);
    }
    if (isSessionExpired(session)) {
      await markSessionStatus(sessionId, "EXPIRED", env);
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
      headers: { ...serviceHeaders(env), Prefer: "return=representation" },
      body: JSON.stringify({
        session_id: sessionId,
        owner_id: auth.user.id,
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

  const acceptedAtIso = new Date().toISOString();
  const rightsResp = await fetch(`${env.SUPABASE_URL}/rest/v1/wallpaper_rights`, {
    method: "POST",
    headers: { ...serviceHeaders(env), Prefer: "resolution=merge-duplicates" },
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

  await fetch(`${env.SUPABASE_URL}/rest/v1/profiles?id=eq.${encodeURIComponent(auth.user.id)}`, {
    method: "PATCH",
    headers: serviceHeaders(env),
    body: JSON.stringify({
      terms_version: TERMS_VERSION,
      terms_accepted_at: acceptedAtIso,
    }),
  }).catch(() => {});

  const finalizePatch = await fetch(
    `${env.SUPABASE_URL}/rest/v1/upload_sessions?id=eq.${encodeURIComponent(sessionId)}`,
    {
      method: "PATCH",
      headers: serviceHeaders(env),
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

export async function handleUploadRoutes(request, url, env, authHeader) {
  const path = url.pathname;
  const method = request.method;

  if (path === "/api/upload-sessions" && method === "POST") {
    return handleCreateUploadSession(request, url, env, authHeader);
  }
  const posterUploadMatch = path.match(/^\/api\/uploads\/([0-9a-f-]+)\/poster$/i);
  if (posterUploadMatch && method === "PUT") {
    return handlePosterUpload(posterUploadMatch[1], request, env, authHeader);
  }
  const uploadMatch = path.match(/^\/api\/uploads\/([0-9a-f-]+)$/i);
  if (uploadMatch && method === "PUT") {
    return handleBinaryUpload(uploadMatch[1], request, env, authHeader);
  }
  const finalizeMatch = path.match(/^\/api\/upload-sessions\/([0-9a-f-]+)\/finalize$/i);
  if (finalizeMatch && method === "POST") {
    return handleFinalizeSession(finalizeMatch[1], request, url, env, authHeader);
  }
  return null;
}
