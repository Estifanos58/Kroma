import assert from "node:assert/strict";
import { describe, it, beforeEach, afterEach } from "node:test";
import worker, { TERMS_VERSION, streamBodyToR2WithLimit } from "./index.js";

class MockR2Bucket {
  constructor() {
    this.objects = new Map();
  }
  async put(key, body, options = {}) {
    let bytes;
    if (body instanceof Uint8Array) {
      bytes = body;
    } else if (body instanceof ArrayBuffer) {
      bytes = new Uint8Array(body);
    } else if (body && typeof body.getReader === "function") {
      const reader = body.getReader();
      const chunks = [];
      while (true) {
        const { value, done } = await reader.read();
        if (done) break;
        chunks.push(value instanceof Uint8Array ? value : new Uint8Array(value));
      }
      const total = chunks.reduce((s, c) => s + c.byteLength, 0);
      bytes = new Uint8Array(total);
      let off = 0;
      for (const c of chunks) {
        bytes.set(c, off);
        off += c.byteLength;
      }
    } else {
      bytes = new TextEncoder().encode(String(body ?? ""));
    }
    this.objects.set(key, {
      bytes,
      size: bytes.byteLength,
      httpMetadata: options.httpMetadata || {},
      customMetadata: options.customMetadata || {},
    });
  }
  async get(key) {
    const entry = this.objects.get(key);
    if (!entry) return null;
    return {
      size: entry.size,
      httpMetadata: entry.httpMetadata,
      customMetadata: entry.customMetadata,
      body: new ReadableStream({
        start(controller) {
          controller.enqueue(entry.bytes);
          controller.close();
        },
      }),
    };
  }
  async head(key) {
    const entry = this.objects.get(key);
    if (!entry) return null;
    return { size: entry.size, httpMetadata: entry.httpMetadata };
  }
  async delete(key) {
    this.objects.delete(key);
  }
}

function makeEnv(bucket, overrides = {}) {
  return {
    R2_BUCKET: bucket,
    SUPABASE_URL: "https://supabase.test",
    SUPABASE_ANON_KEY: "anon-key",
    SUPABASE_SERVICE_ROLE_KEY: "service-role-key",
    COMMUNITY_UPLOADS_ENABLED: "true",
    ALLOWED_IMAGE_MB: "20",
    ALLOWED_VIDEO_MB: "100",
    DAILY_UPLOAD_LIMIT: "2",
    PROJECT_STORAGE_THRESHOLD_GB: "8",
    ...overrides,
  };
}

function jsonResp(data, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "Content-Type": "application/json", ...extraHeaders },
  });
}

function streamFromChunks(chunks) {
  return new ReadableStream({
    start(controller) {
      for (const c of chunks) controller.enqueue(c);
      controller.close();
    },
  });
}

describe("Kroma Cloudflare Worker Security & Reliability", () => {
  let originalFetch;
  let bucket;
  let env;

  beforeEach(() => {
    originalFetch = globalThis.fetch;
    bucket = new MockR2Bucket();
    env = makeEnv(bucket);
  });

  afterEach(() => {
    globalThis.fetch = originalFetch;
  });

  it("fails closed on /api/status when storage query fails", async () => {
    globalThis.fetch = async () => new Response("DB down", { status: 500 });
    const res = await worker.fetch(new Request("https://worker.test/api/status"), env);
    assert.equal(res.status, 200);
    const body = await res.json();
    assert.equal(body.communityUploadsEnabled, false);
    assert.equal(body.storageCheckFailed, true);
    assert.equal(body.storageThresholdReached, true);
  });

  it("rejects upload session when terms are not accepted or wrong version", async () => {
    globalThis.fetch = async (url) => {
      if (url.includes("/auth/v1/user")) return jsonResp({ id: "user-1", email: "u@test.dev" });
      if (url.includes("/rest/v1/profiles")) return jsonResp([{ id: "user-1", role: "user", account_state: "active" }]);
      return jsonResp([]);
    };

    const req = new Request("https://worker.test/api/upload-sessions", {
      method: "POST",
      headers: { Authorization: "Bearer tok", "Content-Type": "application/json" },
      body: JSON.stringify({ mime_type: "image/jpeg", size_bytes: 1024, terms_accepted: false, terms_version: TERMS_VERSION }),
    });
    const res = await worker.fetch(req, env);
    assert.equal(res.status, 400);
  });

  it("fails closed on /api/upload-sessions when quota query fails", async () => {
    globalThis.fetch = async (url) => {
      if (url.includes("/auth/v1/user")) return jsonResp({ id: "user-1", email: "u@test.dev" });
      if (url.includes("/rest/v1/profiles")) return jsonResp([{ id: "user-1", role: "user", account_state: "active" }]);
      if (url.includes("/rest/v1/rpc/")) return new Response("missing", { status: 404 });
      if (url.includes("/rest/v1/community_wallpapers")) return new Response("err", { status: 503 });
      return jsonResp([]);
    };

    const req = new Request("https://worker.test/api/upload-sessions", {
      method: "POST",
      headers: { Authorization: "Bearer tok", "Content-Type": "application/json" },
      body: JSON.stringify({ mime_type: "image/jpeg", size_bytes: 1024, terms_accepted: true, terms_version: TERMS_VERSION }),
    });
    const res = await worker.fetch(req, env);
    assert.equal(res.status, 503);
  });

  it("counts pending upload_sessions against daily quota limit", async () => {
    globalThis.fetch = async (url) => {
      if (url.includes("/auth/v1/user")) return jsonResp({ id: "user-1", email: "u@test.dev" });
      if (url.includes("/rest/v1/profiles")) return jsonResp([{ id: "user-1", role: "user", account_state: "active" }]);
      if (url.includes("/rest/v1/rpc/")) return new Response("missing", { status: 404 });
      if (url.includes("/rest/v1/community_wallpapers") && url.includes("select=id")) {
        return jsonResp([{ id: "w1" }], 200, { "content-range": "0-0/1" });
      }
      if (url.includes("/rest/v1/upload_sessions") && url.includes("select=id")) {
        return jsonResp([{ id: "s1" }], 200, { "content-range": "0-0/1" });
      }
      return jsonResp([]);
    };

    const req = new Request("https://worker.test/api/upload-sessions", {
      method: "POST",
      headers: { Authorization: "Bearer tok", "Content-Type": "application/json" },
      body: JSON.stringify({ mime_type: "image/jpeg", size_bytes: 1024, terms_accepted: true, terms_version: TERMS_VERSION }),
    });
    const res = await worker.fetch(req, env);
    assert.equal(res.status, 429);
  });

  it("enforces session expiry on both PUT and finalize and marks session EXPIRED", async () => {
    const sessionId = "11111111-1111-1111-1111-111111111111";
    const patchedStatuses = [];
    globalThis.fetch = async (url, init = {}) => {
      if (url.includes("/auth/v1/user")) return jsonResp({ id: "user-1" });
      if (url.includes("/rest/v1/profiles")) return jsonResp([{ id: "user-1", role: "user", account_state: "active" }]);
      if (url.includes("/rest/v1/upload_sessions") && init.method === "PATCH") {
        patchedStatuses.push(JSON.parse(init.body).status);
        return jsonResp({});
      }
      if (url.includes("/rest/v1/upload_sessions")) {
        return jsonResp([{
          id: sessionId,
          owner_id: "user-1",
          object_key: "staging/user-1/obj.jpg",
          expected_mime: "image/jpeg",
          expected_size_bytes: 1024,
          status: "ISSUED",
          expires_at: new Date(Date.now() - 60_000).toISOString(),
        }]);
      }
      if (url.includes("/rest/v1/community_wallpapers?session_id=")) return jsonResp([]);
      return jsonResp([]);
    };

    const putRes = await worker.fetch(new Request(`https://worker.test/api/uploads/${sessionId}`, {
      method: "PUT",
      headers: { Authorization: "Bearer tok", "Content-Type": "image/jpeg" },
      body: new Uint8Array(10),
    }), env);
    assert.equal(putRes.status, 410);

    const finRes = await worker.fetch(new Request(`https://worker.test/api/upload-sessions/${sessionId}/finalize`, {
      method: "POST",
      headers: { Authorization: "Bearer tok", "Content-Type": "application/json" },
      body: JSON.stringify({
        title: "Expired Upload",
        rights_accepted: true,
        terms_accepted: true,
        terms_version: TERMS_VERSION,
      }),
    }), env);
    assert.equal(finRes.status, 410);
    assert.deepEqual(patchedStatuses, ["EXPIRED", "EXPIRED"]);
  });

  it("streams uploads and aborts oversized payloads without keeping partial R2 objects", async () => {
    const req = new Request("https://worker.test/api/uploads/test", {
      method: "PUT",
      headers: { "Content-Type": "image/jpeg" },
      body: streamFromChunks([new Uint8Array(1500), new Uint8Array(1500)]),
      duplex: "half",
    });
    const res = await streamBodyToR2WithLimit(bucket, "staging/u1/big.jpg", req, 1000, {});
    assert.equal(res.ok, false);
    assert.equal(res.status, 413);
    assert.equal(await bucket.head("staging/u1/big.jpg"), null);
  });

  it("blocks public /api/media/ access when DB says HIDDEN/REJECTED", async () => {
    await bucket.put("public/user-1/hidden.jpg", new Uint8Array([1, 2, 3]), {
      httpMetadata: { contentType: "image/jpeg" },
    });
    globalThis.fetch = async (url) => {
      if (url.includes("/rest/v1/community_wallpapers")) return jsonResp([]);
      return jsonResp([]);
    };

    const res = await worker.fetch(new Request("https://worker.test/api/media/public/user-1/hidden.jpg"), env);
    assert.equal(res.status, 404);
  });

  it("keeps staging object and rolls back public copy if APPROVE DB patch fails", async () => {
    const targetId = "22222222-2222-2222-2222-222222222222";
    await bucket.put("staging/u1/art.jpg", new Uint8Array([9, 8, 7]), {
      httpMetadata: { contentType: "image/jpeg" },
    });
    globalThis.fetch = async (url, init = {}) => {
      if (url.includes("/auth/v1/user")) return jsonResp({ id: "mod-1" });
      if (url.includes("/rest/v1/profiles")) return jsonResp([{ id: "mod-1", role: "moderator", account_state: "active" }]);
      if (url.includes("/rest/v1/community_wallpapers") && init.method === "PATCH") {
        return new Response("DB write error", { status: 500 });
      }
      if (url.includes("/rest/v1/community_wallpapers")) {
        return jsonResp([{
          id: targetId,
          object_key: "staging/u1/art.jpg",
          preview_key: "staging/u1/art.jpg",
          moderation_status: "PENDING_REVIEW",
          visibility: "public",
        }]);
      }
      return jsonResp([]);
    };

    const res = await worker.fetch(new Request("https://worker.test/api/moderation/actions", {
      method: "POST",
      headers: { Authorization: "Bearer mod-tok", "Content-Type": "application/json" },
      body: JSON.stringify({ target_id: targetId, action: "APPROVE", reason: "Good" }),
    }), env);
    assert.equal(res.status, 502);
    assert.notEqual(await bucket.head("staging/u1/art.jpg"), null);
    assert.equal(await bucket.head("public/u1/art.jpg"), null);
  });

  it("supports idempotent finalize recovery when wallpaper_rights fails transiently", async () => {
    const sessionId = "33333333-3333-3333-3333-333333333333";
    const wpId = "44444444-4444-4444-4444-444444444444";
    await bucket.put("staging/u1/vid.mp4", new Uint8Array([1, 2, 3, 4]), { httpMetadata: { contentType: "video/mp4" } });
    await bucket.put("staging/u1/vid_poster.jpg", new Uint8Array([5, 6]), { httpMetadata: { contentType: "image/jpeg" } });

    let wpCreated = null;
    let rightsAttempts = 0;
    let sessionStatus = "UPLOADED";

    globalThis.fetch = async (url, init = {}) => {
      if (url.includes("/auth/v1/user")) return jsonResp({ id: "u1" });
      if (url.includes("/rest/v1/profiles")) return jsonResp([{ id: "u1", role: "user", account_state: "active" }]);
      if (url.includes("/rest/v1/upload_sessions") && init.method === "PATCH") {
        sessionStatus = JSON.parse(init.body).status;
        return jsonResp({});
      }
      if (url.includes("/rest/v1/upload_sessions")) {
        return jsonResp([{
          id: sessionId,
          owner_id: "u1",
          object_key: "staging/u1/vid.mp4",
          poster_key: "staging/u1/vid_poster.jpg",
          poster_mime: "image/jpeg",
          poster_size_bytes: 2,
          expected_mime: "video/mp4",
          expected_size_bytes: 4,
          status: sessionStatus,
          expires_at: new Date(Date.now() + 60_000).toISOString(),
        }]);
      }
      if (url.includes("/rest/v1/community_wallpapers?session_id=")) {
        return jsonResp(wpCreated ? [wpCreated] : []);
      }
      if (url.includes("/rest/v1/community_wallpapers") && init.method === "POST") {
        const body = JSON.parse(init.body);
        assert.equal(body.preview_key, "staging/u1/vid_poster.jpg");
        wpCreated = { id: wpId, preview_key: body.preview_key, moderation_status: "PENDING_REVIEW" };
        return jsonResp([wpCreated], 201);
      }
      if (url.includes("/rest/v1/wallpaper_rights") && init.method === "POST") {
        rightsAttempts++;
        if (rightsAttempts === 1) return new Response("transient", { status: 500 });
        const body = JSON.parse(init.body);
        assert.equal(body.terms_version, TERMS_VERSION);
        assert.ok(body.terms_accepted_at);
        return jsonResp({}, 201);
      }
      return jsonResp({});
    };

    const reqInit = () => new Request(`https://worker.test/api/upload-sessions/${sessionId}/finalize`, {
      method: "POST",
      headers: { Authorization: "Bearer tok", "Content-Type": "application/json" },
      body: JSON.stringify({
        title: "Aurora Loop",
        rights_accepted: true,
        terms_accepted: true,
        terms_version: TERMS_VERSION,
      }),
    });

    const first = await worker.fetch(reqInit(), env);
    assert.equal(first.status, 502);
    assert.notEqual(sessionStatus, "FINALIZED");

    const retry = await worker.fetch(reqInit(), env);
    assert.equal(retry.status, 200);
    const body = await retry.json();
    assert.equal(body.id, wpId);
    assert.equal(body.recovered, true);
    assert.equal(sessionStatus, "FINALIZED");
    assert.equal(rightsAttempts, 2);
  });

  it("does not delete R2 object if DB DELETE fails", async () => {
    const wpId = "55555555-5555-5555-5555-555555555555";
    await bucket.put("public/u1/keep.jpg", new Uint8Array([7, 7, 7]));
    globalThis.fetch = async (url, init = {}) => {
      if (url.includes("/auth/v1/user")) return jsonResp({ id: "u1" });
      if (url.includes("/rest/v1/profiles")) return jsonResp([{ id: "u1", role: "user", account_state: "active" }]);
      if (url.includes("/rest/v1/community_wallpapers") && init.method === "DELETE") {
        return new Response("db err", { status: 500 });
      }
      if (url.includes("/rest/v1/community_wallpapers")) {
        return jsonResp([{ id: wpId, owner_id: "u1", object_key: "public/u1/keep.jpg", preview_key: "public/u1/keep.jpg" }]);
      }
      return jsonResp([]);
    };

    const res = await worker.fetch(new Request(`https://worker.test/api/community/wallpapers/${wpId}`, {
      method: "DELETE",
      headers: { Authorization: "Bearer tok" },
    }), env);
    assert.equal(res.status, 502);
    assert.notEqual(await bucket.head("public/u1/keep.jpg"), null);
  });

  it("refuses privileged operations when SUPABASE_SERVICE_ROLE_KEY is missing", async () => {
    const noServiceEnv = makeEnv(bucket, { SUPABASE_SERVICE_ROLE_KEY: "" });
    const req = new Request("https://worker.test/api/upload-sessions", {
      method: "POST",
      headers: { Authorization: "Bearer tok", "Content-Type": "application/json" },
      body: JSON.stringify({ mime_type: "image/jpeg", size_bytes: 1024, terms_accepted: true, terms_version: TERMS_VERSION }),
    });
    const res = await worker.fetch(req, noServiceEnv);
    assert.equal(res.status, 503);

    const blocksRes = await worker.fetch(new Request("https://worker.test/api/blocks", {
      headers: { Authorization: "Bearer tok" },
    }), noServiceEnv);
    assert.equal(blocksRes.status, 503);
  });

  it("rejects suspended, banned, or missing accounts across authenticated endpoints", async () => {
    let profileRows = [{ id: "u1", role: "user", account_state: "suspended" }];
    globalThis.fetch = async (url) => {
      if (url.includes("/auth/v1/user")) return jsonResp({ id: "u1" });
      if (url.includes("/rest/v1/profiles")) return jsonResp(profileRows);
      return jsonResp([]);
    };

    const suspendedRes = await worker.fetch(new Request("https://worker.test/api/blocks", {
      method: "POST",
      headers: { Authorization: "Bearer tok", "Content-Type": "application/json" },
      body: JSON.stringify({ blocked_id: "66666666-6666-6666-6666-666666666666" }),
    }), env);
    assert.equal(suspendedRes.status, 403);

    profileRows = [{ id: "u1", role: "moderator", account_state: "banned" }];
    const bannedModRes = await worker.fetch(new Request("https://worker.test/api/moderation/queue", {
      headers: { Authorization: "Bearer tok" },
    }), env);
    assert.equal(bannedModRes.status, 403);

    profileRows = [];
    const missingProfileRes = await worker.fetch(new Request("https://worker.test/api/me", {
      headers: { Authorization: "Bearer tok" },
    }), env);
    assert.equal(missingProfileRes.status, 403);
  });

  it("uses atomic kroma_reserve_upload_session RPC and maps quota/storage errors", async () => {
    let rpcPayload = { ok: true, status: 201 };
    globalThis.fetch = async (url) => {
      if (url.includes("/auth/v1/user")) return jsonResp({ id: "u1", email: "u@test.dev" });
      if (url.includes("/rest/v1/profiles")) return jsonResp([{ id: "u1", role: "user", account_state: "active" }]);
      if (url.includes("/rest/v1/rpc/kroma_reserve_upload_session")) return jsonResp(rpcPayload);
      return jsonResp([]);
    };

    const makeReq = () => new Request("https://worker.test/api/upload-sessions", {
      method: "POST",
      headers: { Authorization: "Bearer tok", "Content-Type": "application/json" },
      body: JSON.stringify({ mime_type: "image/jpeg", size_bytes: 2048, terms_accepted: true, terms_version: TERMS_VERSION }),
    });

    const okRes = await worker.fetch(makeReq(), env);
    assert.equal(okRes.status, 201);
    const okBody = await okRes.json();
    assert.match(okBody.sessionId, /^[0-9a-f-]{36}$/i);

    rpcPayload = { ok: false, status: 429, error: "Daily upload limit reached." };
    const quotaRes = await worker.fetch(makeReq(), env);
    assert.equal(quotaRes.status, 429);

    rpcPayload = { ok: false, status: 503, error: "Community storage safety threshold reached." };
    const storageRes = await worker.fetch(makeReq(), env);
    assert.equal(storageRes.status, 503);
  });

  it("paginates storage calculation across multiple Range pages on /api/status", async () => {
    const wpPage1 = Array.from({ length: 500 }, () => ({ size_bytes: 2_000_000 }));
    const wpPage2 = [{ size_bytes: 500_000 }];
    let wpCalls = 0;

    globalThis.fetch = async (url, init = {}) => {
      if (url.includes("/rest/v1/rpc/kroma_project_storage_bytes")) {
        return new Response("missing rpc", { status: 404 });
      }
      if (url.includes("/rest/v1/community_wallpapers")) {
        wpCalls++;
        const range = init.headers?.Range || "";
        if (range === "0-499") return jsonResp(wpPage1);
        if (range === "500-999") return jsonResp(wpPage2);
        return jsonResp([]);
      }
      if (url.includes("/rest/v1/upload_sessions")) {
        return jsonResp([{ expected_size_bytes: 250_000, poster_size_bytes: 50_000 }]);
      }
      return jsonResp([]);
    };

    const res = await worker.fetch(new Request("https://worker.test/api/status"), env);
    assert.equal(res.status, 200);
    const body = await res.json();
    assert.equal(wpCalls, 2);
    assert.equal(body.storageUsedBytes, 1_000_800_000);
    assert.equal(body.storageCheckFailed, false);
  });
});
