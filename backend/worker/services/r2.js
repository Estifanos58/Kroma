/**
 * Cloudflare R2 streaming upload, safe object-key checks, object copy, and DB-gated public lookup.
 */

import { serviceHeaders } from "../middleware/auth.js";
import { SIZE_TOLERANCE_BYTES } from "./constants.js";

export function isSafeObjectKey(key) {
  if (!key || typeof key !== "string") return false;
  if (key.includes("..") || key.startsWith("/") || key.includes("\\")) return false;
  return key.startsWith("staging/") || key.startsWith("public/");
}

export function buildMediaUrl(requestUrl, key) {
  return `${requestUrl.origin}/api/media/${key.split("/").map(encodeURIComponent).join("/")}`;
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

export async function copyR2Object(bucket, srcKey, dstKey, cacheControl) {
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

export async function isPublicKeyApproved(rawKey, env) {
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
