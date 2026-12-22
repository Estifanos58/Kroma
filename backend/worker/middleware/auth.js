/**
 * Server-side service-role validation, Supabase JWT verification, profile lookup,
 * active-account gating, and moderator role enforcement.
 */

import { isAccountActive, requireServiceRoleHeaders } from "../quota.js";
import { json } from "./http.js";

export function serviceHeaders(env) {
  return requireServiceRoleHeaders(env);
}

export function ensureServiceRoleConfigured(request, env, isAuthenticated = true) {
  if (!env?.SUPABASE_SERVICE_ROLE_KEY || !String(env.SUPABASE_SERVICE_ROLE_KEY).trim()) {
    return json({ error: "Server storage credentials are not configured." }, 503, request, env, isAuthenticated);
  }
  if (!env?.SUPABASE_URL || !String(env.SUPABASE_URL).trim()) {
    return json({ error: "Community database URL is not configured." }, 503, request, env, isAuthenticated);
  }
  return null;
}

export async function verifySupabaseUser(authHeader, env) {
  if (!authHeader || !authHeader.startsWith("Bearer ")) return null;
  if (!env.SUPABASE_URL || !env.SUPABASE_ANON_KEY) return null;
  const resp = await fetch(`${env.SUPABASE_URL}/auth/v1/user`, {
    headers: {
      Authorization: authHeader,
      apikey: env.SUPABASE_ANON_KEY,
    },
  });
  if (!resp.ok) return null;
  return resp.json();
}

export async function fetchProfile(userId, env) {
  const url = `${env.SUPABASE_URL}/rest/v1/profiles?id=eq.${encodeURIComponent(userId)}&select=id,display_name,role,account_state,terms_version&limit=1`;
  const resp = await fetch(url, { headers: serviceHeaders(env) });
  if (!resp.ok) return null;
  const rows = await resp.json().catch(() => []);
  return Array.isArray(rows) && rows.length > 0 ? rows[0] : null;
}

/**
 * Verifies service-role configuration, JWT authentication, and active account status.
 * Returns either `{ error }` (HTTP Response) or `{ user, profile }`.
 */
export async function requireActiveUser(request, env, authHeader, inactiveMessage = "Your account is not active.") {
  const cfgErr = ensureServiceRoleConfigured(request, env, true);
  if (cfgErr) return { error: cfgErr };
  const user = await verifySupabaseUser(authHeader, env);
  if (!user?.id) return { error: json({ error: "Authentication required." }, 401, request, env, true) };
  const profile = await fetchProfile(user.id, env);
  if (!isAccountActive(profile)) {
    return { error: json({ error: inactiveMessage }, 403, request, env, true) };
  }
  return { user, profile };
}

export async function requireModerator(request, env, authHeader) {
  const auth = await requireActiveUser(request, env, authHeader);
  if (auth.error) return auth;
  if (auth.profile?.role !== "moderator" && auth.profile?.role !== "admin") {
    return { error: json({ error: "Moderator privileges required." }, 403, request, env, true) };
  }
  return auth;
}
