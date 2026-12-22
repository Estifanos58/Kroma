/**
 * Upload-session expiry, status update, and Terms of Use validation helpers.
 */

import { serviceHeaders } from "../middleware/auth.js";
import { TERMS_VERSION } from "./constants.js";

export function isSessionExpired(session) {
  const parsed = Date.parse(session?.expires_at || "");
  if (!Number.isFinite(parsed)) return true;
  return Date.now() > parsed;
}

export async function markSessionStatus(sessionId, status, env) {
  await fetch(
    `${env.SUPABASE_URL}/rest/v1/upload_sessions?id=eq.${encodeURIComponent(sessionId)}`,
    {
      method: "PATCH",
      headers: serviceHeaders(env),
      body: JSON.stringify({ status }),
    },
  ).catch(() => {});
}

export function isTermsAccepted(body) {
  return body?.terms_accepted === true && String(body?.terms_version || "").trim() === TERMS_VERSION;
}

export async function fetchUploadSession(sessionId, env) {
  const resp = await fetch(
    `${env.SUPABASE_URL}/rest/v1/upload_sessions?id=eq.${encodeURIComponent(sessionId)}&select=*&limit=1`,
    { headers: serviceHeaders(env) },
  );
  if (!resp.ok) return { ok: false, status: 502, error: "Failed to load upload session." };
  const sessions = await resp.json().catch(() => []);
  const session = Array.isArray(sessions) ? sessions[0] : null;
  if (!session) return { ok: false, status: 404, error: "Upload session not found." };
  return { ok: true, session };
}
