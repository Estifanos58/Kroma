/**
 * Safety reporting and user blocking routes.
 */

import { requireActiveUser, serviceHeaders } from "../middleware/auth.js";
import { json, UUID_RE } from "../middleware/http.js";

export async function handleSafetyRoutes(request, url, env, authHeader) {
  const path = url.pathname;
  const method = request.method;

  if (path === "/api/reports" && method === "POST") {
    const auth = await requireActiveUser(request, env, authHeader);
    if (auth.error) return auth.error;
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
      headers: { ...serviceHeaders(env), Prefer: "return=representation" },
      body: JSON.stringify({
        reporter_id: auth.user.id,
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
    const auth = await requireActiveUser(request, env, authHeader);
    if (auth.error) return auth.error;
    const resp = await fetch(
      `${env.SUPABASE_URL}/rest/v1/wallpaper_reports?reporter_id=eq.${encodeURIComponent(auth.user.id)}&order=created_at.desc&limit=50`,
      { headers: serviceHeaders(env) },
    );
    if (!resp.ok) return json({ error: "Failed to fetch reports." }, 502, request, env, true);
    return json(await resp.json().catch(() => []), 200, request, env, true);
  }

  if (path === "/api/blocks" && method === "GET") {
    const auth = await requireActiveUser(request, env, authHeader);
    if (auth.error) return auth.error;
    const resp = await fetch(
      `${env.SUPABASE_URL}/rest/v1/user_blocks?blocker_id=eq.${encodeURIComponent(auth.user.id)}&select=blocked_id,created_at`,
      { headers: serviceHeaders(env) },
    );
    if (!resp.ok) return json({ error: "Failed to fetch blocked users." }, 502, request, env, true);
    return json(await resp.json().catch(() => []), 200, request, env, true);
  }

  if (path === "/api/blocks" && method === "POST") {
    const auth = await requireActiveUser(request, env, authHeader);
    if (auth.error) return auth.error;
    const body = await request.json().catch(() => null);
    const blockedId = String(body?.blocked_id || "").trim();
    if (!UUID_RE.test(blockedId) || blockedId === auth.user.id) {
      return json({ error: "Invalid blocked_id." }, 400, request, env, true);
    }
    const resp = await fetch(`${env.SUPABASE_URL}/rest/v1/user_blocks`, {
      method: "POST",
      headers: serviceHeaders(env),
      body: JSON.stringify({ blocker_id: auth.user.id, blocked_id: blockedId }),
    });
    if (!resp.ok && resp.status !== 409) {
      return json({ error: "Failed to block user." }, 502, request, env, true);
    }
    return json({ blocked: true, blockedId }, 201, request, env, true);
  }

  const unblockMatch = path.match(/^\/api\/blocks\/([0-9a-f-]+)$/i);
  if (unblockMatch && method === "DELETE") {
    const blockedId = unblockMatch[1];
    const auth = await requireActiveUser(request, env, authHeader);
    if (auth.error) return auth.error;
    if (!UUID_RE.test(blockedId)) return json({ error: "Invalid user ID." }, 400, request, env, true);
    const delResp = await fetch(
      `${env.SUPABASE_URL}/rest/v1/user_blocks?blocker_id=eq.${encodeURIComponent(auth.user.id)}&blocked_id=eq.${encodeURIComponent(blockedId)}`,
      { method: "DELETE", headers: serviceHeaders(env) },
    );
    if (!delResp.ok) {
      return json({ error: "Failed to unblock user." }, 502, request, env, true);
    }
    return json({ unblocked: true, blockedId }, 200, request, env, true);
  }

  return null;
}
