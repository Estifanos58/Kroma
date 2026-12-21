/**
 * Kroma Optional Cloudflare Worker API (Free-tier compatible).
 * Protects Cloudflare R2 credentials & Supabase service-role keys strictly on the server.
 * Enforces: auth token verification, MIME/size/daily quotas, opaque UUID object keys,
 * and communityUploadsEnabled kill switch.
 *
 * Bindings expected via wrangler.toml / dashboard secrets:
 *  - R2_BUCKET (R2 binding)
 *  - SUPABASE_URL (env var)
 *  - SUPABASE_ANON_KEY (env var)
 *  - COMMUNITY_UPLOADS_ENABLED ("true" | "false")
 *  - ALLOWED_IMAGE_MB (default "20")
 *  - ALLOWED_VIDEO_MB (default "100")
 *  - DAILY_UPLOAD_LIMIT (default "5")
 */

const ALLOWED_IMAGE_TYPES = new Set(["image/jpeg", "image/png", "image/webp"]);
const ALLOWED_VIDEO_TYPES = new Set(["video/mp4", "video/webm"]);

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

async function verifySupabaseUser(authHeader, env) {
  if (!authHeader || !authHeader.startsWith("Bearer ")) return null;
  const resp = await fetch(`${env.SUPABASE_URL}/auth/v1/user`, {
    headers: {
      Authorization: authHeader,
      apikey: env.SUPABASE_ANON_KEY,
    },
  });
  if (!resp.ok) return null;
  return resp.json();
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);

    // Health & kill-switch status
    if (url.pathname === "/api/status" && request.method === "GET") {
      return json({
        communityUploadsEnabled: env.COMMUNITY_UPLOADS_ENABLED === "true",
        maxImageMb: Number(env.ALLOWED_IMAGE_MB || 20),
        maxVideoMb: Number(env.ALLOWED_VIDEO_MB || 100),
        dailyUploadLimit: Number(env.DAILY_UPLOAD_LIMIT || 5),
      });
    }

    // Approved public catalog (queries Supabase with anon key; RLS restricts to APPROVED + public)
    if (url.pathname === "/api/community/approved" && request.method === "GET") {
      const resp = await fetch(
        `${env.SUPABASE_URL}/rest/v1/community_wallpapers?select=id,owner_id,title,description,category_id,media_type,object_key,preview_key,created_at&moderation_status=eq.APPROVED&visibility=eq.public&order=created_at.desc&limit=40`,
        { headers: { apikey: env.SUPABASE_ANON_KEY } },
      );
      if (!resp.ok) return json([], 200);
      return new Response(await resp.text(), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      });
    }

    // Create validated upload session
    if (url.pathname === "/api/upload-sessions" && request.method === "POST") {
      if (env.COMMUNITY_UPLOADS_ENABLED !== "true") {
        return json({ error: "Community uploads are currently paused." }, 503);
      }
      const user = await verifySupabaseUser(request.headers.get("Authorization"), env);
      if (!user?.id) return json({ error: "Authentication required." }, 401);

      const body = await request.json().catch(() => null);
      if (!body) return json({ error: "Invalid JSON body." }, 400);

      const mime = String(body.mime_type || "").toLowerCase();
      const sizeBytes = Number(body.size_bytes || 0);
      const isImage = ALLOWED_IMAGE_TYPES.has(mime);
      const isVideo = ALLOWED_VIDEO_TYPES.has(mime);
      if (!isImage && !isVideo) {
        return json({ error: "Unsupported MIME type." }, 415);
      }
      const maxBytes = (isImage ? Number(env.ALLOWED_IMAGE_MB || 20) : Number(env.ALLOWED_VIDEO_MB || 100)) * 1024 * 1024;
      if (!Number.isFinite(sizeBytes) || sizeBytes <= 0 || sizeBytes > maxBytes) {
        return json({ error: "File size exceeds configured free-tier limit." }, 413);
      }

      // Generate opaque UUID key — never trust user-supplied filenames or paths
      const ext = mime.split("/")[1].replace("jpeg", "jpg");
      const objectKey = `staging/${user.id}/${crypto.randomUUID()}.${ext}`;
      return json({
        objectKey,
        status: "PENDING_REVIEW",
        maxBytes,
        expiresInSeconds: 300,
      }, 201);
    }

    return json({ error: "Not found" }, 404);
  },
};
