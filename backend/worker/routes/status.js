/**
 * Health, kill-switch, storage threshold status, and authenticated profile/quota routes.
 */

import { countUploadsLast24h, estimateStoredBytes } from "../quota.js";
import { requireActiveUser } from "../middleware/auth.js";
import { json } from "../middleware/http.js";
import { TERMS_VERSION } from "../services/constants.js";

export async function handleStatusRoutes(request, url, env, authHeader) {
  const path = url.pathname;
  const method = request.method;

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

  if (path === "/api/me" && method === "GET") {
    const auth = await requireActiveUser(request, env, authHeader);
    if (auth.error) return auth.error;
    let usedToday;
    try {
      usedToday = await countUploadsLast24h(auth.user.id, env);
    } catch {
      return json({ error: "Quota service unavailable. Try again shortly." }, 503, request, env, true);
    }
    return json({
      id: auth.user.id,
      email: auth.user.email || "",
      displayName: auth.profile?.display_name || auth.user.email?.split("@")[0] || "Creator",
      role: auth.profile?.role || "user",
      accountState: auth.profile.account_state,
      termsVersion: auth.profile?.terms_version || null,
      uploadsUsedToday: usedToday,
      dailyUploadLimit: Number(env.DAILY_UPLOAD_LIMIT || 5),
    }, 200, request, env, true);
  }

  return null;
}
