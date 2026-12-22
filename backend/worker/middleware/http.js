/**
 * Security headers, origin-restricted CORS, and JSON response helpers.
 */

export const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function baseHeaders(request, env, isAuthenticated = false) {
  const headers = {
    "X-Content-Type-Options": "nosniff",
    "Referrer-Policy": "no-referrer",
  };
  const reqOrigin = request.headers.get("Origin");
  if (reqOrigin && env.ALLOWED_ORIGIN && reqOrigin === env.ALLOWED_ORIGIN) {
    headers["Access-Control-Allow-Origin"] = env.ALLOWED_ORIGIN;
    headers["Access-Control-Allow-Methods"] = "GET, POST, PUT, DELETE, OPTIONS";
    headers["Access-Control-Allow-Headers"] = "Authorization, Content-Type";
    headers["Vary"] = "Origin";
  } else if (!isAuthenticated && reqOrigin && !env.ALLOWED_ORIGIN) {
    headers["Vary"] = "Origin";
  }
  return headers;
}

export function json(data, status = 200, request = null, env = {}, isAuthenticated = false) {
  const extra = request ? baseHeaders(request, env, isAuthenticated) : { "X-Content-Type-Options": "nosniff" };
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      ...extra,
      "Content-Type": "application/json",
    },
  });
}

export function corsPreflight(request, env) {
  return new Response(null, { status: 204, headers: baseHeaders(request, env, true) });
}
