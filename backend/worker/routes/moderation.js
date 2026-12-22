/**
 * Moderator/admin queue and safely recoverable auditable moderation actions.
 */

import { requireModerator, serviceHeaders } from "../middleware/auth.js";
import { json, UUID_RE } from "../middleware/http.js";
import { mapCommunityRow } from "../services/mappers.js";
import { copyR2Object } from "../services/r2.js";

const MODERATION_STATUS_MAP = {
  APPROVE: "APPROVED",
  REJECT: "REJECTED",
  HIDE: "HIDDEN",
  REMOVE: "REMOVED",
};

export async function handleModerationRoutes(request, url, env, authHeader) {
  const path = url.pathname;
  const method = request.method;

  if (path === "/api/moderation/queue" && method === "GET") {
    const auth = await requireModerator(request, env, authHeader);
    if (auth.error) return auth.error;
    const resp = await fetch(
      `${env.SUPABASE_URL}/rest/v1/community_wallpapers?moderation_status=eq.PENDING_REVIEW&select=id,owner_id,title,description,category_id,tags,media_type,object_key,preview_key,moderation_status,visibility,created_at,profiles(display_name),wallpaper_rights(license_name,declaration_version,terms_version)&order=created_at.asc&limit=50`,
      { headers: serviceHeaders(env) },
    );
    if (!resp.ok) return json({ error: "Failed to load moderation queue." }, 502, request, env, true);
    const rows = await resp.json().catch(() => []);
    const mapped = (Array.isArray(rows) ? rows : []).map((row) =>
      mapCommunityRow(row, url, { includeLikes: false }),
    );
    return json(mapped, 200, request, env, true);
  }

  if (path === "/api/moderation/actions" && method === "POST") {
    const auth = await requireModerator(request, env, authHeader);
    if (auth.error) return auth.error;

    const body = await request.json().catch(() => null);
    const targetId = String(body?.target_id || "").trim();
    const action = String(body?.action || "").toUpperCase().trim();
    const reason = String(body?.reason || "").trim().slice(0, 300);
    if (!UUID_RE.test(targetId)) return json({ error: "Invalid target_id." }, 400, request, env, true);

    const newStatus = MODERATION_STATUS_MAP[action];
    if (!newStatus) return json({ error: "Invalid moderation action." }, 400, request, env, true);

    const lookupResp = await fetch(
      `${env.SUPABASE_URL}/rest/v1/community_wallpapers?id=eq.${encodeURIComponent(targetId)}&select=id,object_key,preview_key,moderation_status,visibility&limit=1`,
      { headers: serviceHeaders(env) },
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
        headers: serviceHeaders(env),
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

    if (env.R2_BUCKET) {
      for (const k of stagedToDeleteAfterPatch) {
        await env.R2_BUCKET.delete(k).catch(() => {});
      }
    }

    const auditResp = await fetch(`${env.SUPABASE_URL}/rest/v1/moderation_actions`, {
      method: "POST",
      headers: serviceHeaders(env),
      body: JSON.stringify({
        moderator_id: auth.user.id,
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

  return null;
}
