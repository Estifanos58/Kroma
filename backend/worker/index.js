/**
 * Kroma Optional Cloudflare Worker API (Free-tier compatible, hardened).
 * Thin router delegating to modular middleware, services, and route handlers.
 *
 * Bindings expected via wrangler.toml / dashboard secrets:
 *  - R2_BUCKET (R2 binding)
 *  - SUPABASE_URL, SUPABASE_ANON_KEY (env vars)
 *  - SUPABASE_SERVICE_ROLE_KEY (secret — server side ONLY, never ship in APK!)
 *  - COMMUNITY_UPLOADS_ENABLED, ALLOWED_IMAGE_MB, ALLOWED_VIDEO_MB,
 *    DAILY_UPLOAD_LIMIT, PROJECT_STORAGE_THRESHOLD_GB, ALLOWED_ORIGIN (optional)
 */

import { countUploadsLast24h, estimateStoredBytes, isAccountActive } from "./quota.js";
import { corsPreflight, json } from "./middleware/http.js";
import { TERMS_VERSION } from "./services/constants.js";
import { streamBodyToR2WithLimit } from "./services/r2.js";
import { handleStatusRoutes } from "./routes/status.js";
import { handleCommunityRoutes } from "./routes/community.js";
import { handleUploadRoutes } from "./routes/uploads.js";
import { handleMediaRoutes } from "./routes/media.js";
import { handleSafetyRoutes } from "./routes/safety.js";
import { handleModerationRoutes } from "./routes/moderation.js";

export {
  countUploadsLast24h,
  estimateStoredBytes,
  isAccountActive,
  streamBodyToR2WithLimit,
  TERMS_VERSION,
};

const ROUTE_HANDLERS = [
  handleStatusRoutes,
  handleCommunityRoutes,
  handleUploadRoutes,
  handleMediaRoutes,
  handleSafetyRoutes,
  handleModerationRoutes,
];

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    const authHeader = request.headers.get("Authorization");

    if (request.method === "OPTIONS") {
      return corsPreflight(request, env);
    }

    for (const handler of ROUTE_HANDLERS) {
      const response = await handler(request, url, env, authHeader, ctx);
      if (response) return response;
    }

    return json({ error: "Not found" }, 404, request, env);
  },
};
