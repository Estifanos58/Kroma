/**
 * Safe R2 media serving route: staging requires owner/mod; public checks APPROVED + public in DB.
 */

import { fetchProfile, verifySupabaseUser } from "../middleware/auth.js";
import { baseHeaders, json } from "../middleware/http.js";
import { isPublicKeyApproved, isSafeObjectKey } from "../services/r2.js";

export async function handleMediaRoutes(request, url, env, authHeader, ctx) {
  const path = url.pathname;
  if (!path.startsWith("/api/media/") || request.method !== "GET") return null;

  if (!env.R2_BUCKET) return json({ error: "Storage unavailable." }, 503, request, env);
  const rawKey = path.slice("/api/media/".length).split("/").map(decodeURIComponent).join("/");
  if (!isSafeObjectKey(rawKey)) return json({ error: "Invalid media key." }, 400, request, env);

  const isPublic = rawKey.startsWith("public/");
  if (rawKey.startsWith("staging/")) {
    const user = await verifySupabaseUser(authHeader, env);
    if (!user?.id) return json({ error: "Authentication required for pending media." }, 401, request, env, true);
    const keyOwnerId = rawKey.split("/")[1];
    if (keyOwnerId !== user.id) {
      const profile = await fetchProfile(user.id, env);
      if (profile?.role !== "moderator" && profile?.role !== "admin") {
        return json({ error: "Forbidden." }, 403, request, env, true);
      }
    }
  } else if (isPublic) {
    // Always verify DB approval before serving even cached public media so HIDDEN/REJECTED items never leak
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

  const edgeCache = isPublic && typeof caches !== "undefined" && caches?.default ? caches.default : null;
  const cacheKey = new Request(url.toString(), { method: "GET" });
  if (edgeCache) {
    const cached = await edgeCache.match(cacheKey);
    if (cached) return cached;
  }

  const obj = await env.R2_BUCKET.get(rawKey);
  if (!obj) return json({ error: "Media not found." }, 404, request, env);
  const headers = new Headers(baseHeaders(request, env, rawKey.startsWith("staging/")));
  headers.set("Content-Type", obj.httpMetadata?.contentType || "application/octet-stream");
  headers.set(
    "Cache-Control",
    isPublic ? "public, max-age=300, s-maxage=3600" : "private, max-age=300",
  );
  const response = new Response(obj.body, { status: 200, headers });
  if (edgeCache) {
    const putPromise = edgeCache.put(cacheKey, response.clone()).catch(() => {});
    if (ctx?.waitUntil) ctx.waitUntil(putPromise);
    else await putPromise;
  }
  return response;
}
