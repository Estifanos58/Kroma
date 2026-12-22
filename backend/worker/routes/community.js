/**
 * Community feed, owner uploads, deletion (DB-first), and like toggle routes.
 */

import { requireActiveUser, serviceHeaders } from "../middleware/auth.js";
import { json, UUID_RE } from "../middleware/http.js";
import { mapCommunityRow } from "../services/mappers.js";

export async function handleCommunityRoutes(request, url, env, authHeader, ctx) {
  const path = url.pathname;
  const method = request.method;

  if (path === "/api/community/approved" && method === "GET") {
    if (!env.SUPABASE_URL || !env.SUPABASE_ANON_KEY) {
      return json({ error: "Community backend not configured." }, 503, request, env);
    }
    const edgeCache = typeof caches !== "undefined" && caches?.default ? caches.default : null;
    const cacheKey = new Request(url.toString(), { method: "GET" });
    if (edgeCache) {
      const cached = await edgeCache.match(cacheKey);
      if (cached) return cached;
    }

    const limit = Math.min(Math.max(Number(url.searchParams.get("limit") || 40), 1), 60);
    const category = url.searchParams.get("category");
    let restUrl = `${env.SUPABASE_URL}/rest/v1/community_wallpapers?select=id,owner_id,title,description,category_id,tags,media_type,object_key,preview_key,moderation_status,visibility,created_at,profiles(display_name),wallpaper_rights(license_name),wallpaper_likes(count)&moderation_status=eq.APPROVED&visibility=eq.public&order=created_at.desc&limit=${limit}`;
    if (category) {
      restUrl += `&category_id=eq.${encodeURIComponent(category)}`;
    }
    const resp = await fetch(restUrl, { headers: { apikey: env.SUPABASE_ANON_KEY } });
    if (!resp.ok) {
      return json({ error: "Failed to load community feed." }, 502, request, env);
    }
    const rows = await resp.json().catch(() => []);
    const mapped = (Array.isArray(rows) ? rows : []).map((row) =>
      mapCommunityRow(row, url, { includeDownloadUrl: true }),
    );
    const response = json(mapped, 200, request, env);
    response.headers.set("Cache-Control", "public, max-age=120, s-maxage=300");
    if (edgeCache) {
      const putPromise = edgeCache.put(cacheKey, response.clone()).catch(() => {});
      if (ctx?.waitUntil) ctx.waitUntil(putPromise);
      else await putPromise;
    }
    return response;
  }

  if (path === "/api/community/my-uploads" && method === "GET") {
    const auth = await requireActiveUser(request, env, authHeader);
    if (auth.error) return auth.error;
    const restUrl = `${env.SUPABASE_URL}/rest/v1/community_wallpapers?owner_id=eq.${encodeURIComponent(auth.user.id)}&select=id,owner_id,title,description,category_id,tags,media_type,object_key,preview_key,moderation_status,visibility,created_at,wallpaper_rights(license_name),wallpaper_likes(count)&order=created_at.desc&limit=60`;
    const resp = await fetch(restUrl, { headers: serviceHeaders(env) });
    if (!resp.ok) return json({ error: "Failed to load your uploads." }, 502, request, env, true);
    const rows = await resp.json().catch(() => []);
    const mapped = (Array.isArray(rows) ? rows : []).map((row) =>
      mapCommunityRow(row, url, { forceOwnerName: "You" }),
    );
    return json(mapped, 200, request, env, true);
  }

  const deleteMatch = path.match(/^\/api\/community\/wallpapers\/([0-9a-f-]+)$/i);
  if (deleteMatch && method === "DELETE") {
    const wallpaperId = deleteMatch[1];
    const auth = await requireActiveUser(request, env, authHeader);
    if (auth.error) return auth.error;
    if (!UUID_RE.test(wallpaperId)) return json({ error: "Invalid wallpaper ID." }, 400, request, env, true);

    const isMod = auth.profile?.role === "moderator" || auth.profile?.role === "admin";
    const lookupResp = await fetch(
      `${env.SUPABASE_URL}/rest/v1/community_wallpapers?id=eq.${encodeURIComponent(wallpaperId)}&select=id,owner_id,object_key,preview_key&limit=1`,
      { headers: serviceHeaders(env) },
    );
    if (!lookupResp.ok) return json({ error: "Failed to look up wallpaper." }, 502, request, env, true);
    const rows = await lookupResp.json().catch(() => []);
    const row = Array.isArray(rows) ? rows[0] : null;
    if (!row) return json({ error: "Wallpaper not found." }, 404, request, env, true);
    if (row.owner_id !== auth.user.id && !isMod) {
      return json({ error: "Forbidden." }, 403, request, env, true);
    }

    // DB delete FIRST so failures never orphan metadata pointing to deleted R2 objects
    const delResp = await fetch(
      `${env.SUPABASE_URL}/rest/v1/community_wallpapers?id=eq.${encodeURIComponent(wallpaperId)}`,
      { method: "DELETE", headers: serviceHeaders(env) },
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

  const likeMatch = path.match(/^\/api\/community\/wallpapers\/([0-9a-f-]+)\/like$/i);
  if (likeMatch && method === "POST") {
    const wallpaperId = likeMatch[1];
    const auth = await requireActiveUser(request, env, authHeader);
    if (auth.error) return auth.error;
    if (!UUID_RE.test(wallpaperId)) return json({ error: "Invalid wallpaper ID." }, 400, request, env, true);

    const checkResp = await fetch(
      `${env.SUPABASE_URL}/rest/v1/wallpaper_likes?user_id=eq.${encodeURIComponent(auth.user.id)}&wallpaper_id=eq.${encodeURIComponent(wallpaperId)}&select=wallpaper_id&limit=1`,
      { headers: serviceHeaders(env) },
    );
    if (!checkResp.ok) return json({ error: "Unable to check like state." }, 502, request, env, true);
    const existing = await checkResp.json().catch(() => []);
    if (Array.isArray(existing) && existing.length > 0) {
      await fetch(
        `${env.SUPABASE_URL}/rest/v1/wallpaper_likes?user_id=eq.${encodeURIComponent(auth.user.id)}&wallpaper_id=eq.${encodeURIComponent(wallpaperId)}`,
        { method: "DELETE", headers: serviceHeaders(env) },
      );
      return json({ liked: false, wallpaperId }, 200, request, env, true);
    }
    const ins = await fetch(`${env.SUPABASE_URL}/rest/v1/wallpaper_likes`, {
      method: "POST",
      headers: serviceHeaders(env),
      body: JSON.stringify({ user_id: auth.user.id, wallpaper_id: wallpaperId }),
    });
    if (!ins.ok) return json({ error: "Unable to record like." }, 502, request, env, true);
    return json({ liked: true, wallpaperId }, 200, request, env, true);
  }

  return null;
}
