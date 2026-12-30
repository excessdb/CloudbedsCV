import test from "node:test";
import assert from "node:assert/strict";
import http from "node:http";
import { createProxyHandler } from "../src/proxy.mjs";

function startServer(handler) {
  return new Promise((resolve) => {
    const server = http.createServer(handler);
    server.listen(0, "127.0.0.1", () => {
      const addr = server.address();
      resolve({
        server,
        baseUrl: `http://127.0.0.1:${addr.port}`
      });
    });
  });
}

test("rejects requests missing Firebase ID token with 401", async () => {
  const { server, baseUrl } = await startServer(
    createProxyHandler({
      cloudbedsApiKey: "cbat_server_only_secret",
      verifyIdToken: async () => ({ uid: "u1", role: "staff", allowedPropertyIds: ["101"] }),
      verifyAppCheckToken: async () => ({ appId: "app-1" })
    })
  );
  try {
    const res = await fetch(`${baseUrl}/api/v1.3/getDashboard?propertyID=101`, {
      headers: { "X-Firebase-AppCheck": "valid-app-check" }
    });
    assert.equal(res.status, 401);
    const body = await res.json();
    assert.equal(body.error, "missing_id_token");
  } finally {
    server.close();
  }
});

test("rejects requests with missing or invalid App Check token with 401", async () => {
  const { server, baseUrl } = await startServer(
    createProxyHandler({
      cloudbedsApiKey: "cbat_server_only_secret",
      verifyIdToken: async () => ({ uid: "u1", role: "staff", allowedPropertyIds: ["101"] }),
      verifyAppCheckToken: async (token) => {
        if (token !== "valid-app-check") throw new Error("bad app check");
        return { appId: "app-1" };
      }
    })
  );
  try {
    const res = await fetch(`${baseUrl}/api/v1.3/getDashboard?propertyID=101`, {
      headers: {
        Authorization: "Bearer valid-firebase-id-token",
        "X-Firebase-AppCheck": "forged-token"
      }
    });
    assert.equal(res.status, 401);
    const body = await res.json();
    assert.equal(body.error, "invalid_app_check_token");
  } finally {
    server.close();
  }
});

test("rejects non-staff users and unauthorized propertyIDs with 403", async () => {
  const { server, baseUrl } = await startServer(
    createProxyHandler({
      cloudbedsApiKey: "cbat_server_only_secret",
      verifyIdToken: async (token) => {
        if (token === "non-staff") return { uid: "u2", role: "guest" };
        return { uid: "u1", role: "staff", allowedPropertyIds: ["101"] };
      },
      verifyAppCheckToken: async () => ({ appId: "app-1" })
    })
  );
  try {
    const nonStaffRes = await fetch(`${baseUrl}/api/v1.3/getDashboard?propertyID=101`, {
      headers: {
        Authorization: "Bearer non-staff",
        "X-Firebase-AppCheck": "valid-app-check"
      }
    });
    assert.equal(nonStaffRes.status, 403);

    const wrongPropRes = await fetch(`${baseUrl}/api/v1.3/getDashboard?propertyID=999999`, {
      headers: {
        Authorization: "Bearer staff-token",
        "X-Firebase-AppCheck": "valid-app-check"
      }
    });
    assert.equal(wrongPropRes.status, 403);
    const body = await wrongPropRes.json();
    assert.equal(body.error, "property_access_denied");
  } finally {
    server.close();
  }
});

test("strips Firebase tokens and sends the server key only to the PMS, never to MCP", async () => {
  const capturedUpstream = [];
  const upstream = await startServer((req, res) => {
    const chunks = [];
    req.on("data", (c) => chunks.push(c));
    req.on("end", () => {
      capturedUpstream.push({
        method: req.method,
        url: req.url,
        headers: req.headers,
        body: Buffer.concat(chunks).toString("utf8")
      });
      if (req.url === "/mcp") {
        res.writeHead(200, {
          "Content-Type": "application/json",
          "Mcp-Session-Id": "sess-42"
        });
        res.end(JSON.stringify({ jsonrpc: "2.0", id: 1, result: { tools: [] } }));
      } else {
        res.writeHead(200, { "Content-Type": "application/json" });
        res.end(JSON.stringify({ success: true, data: { occupiedRooms: 10, totalRooms: 20 } }));
      }
    });
  });

  const proxy = await startServer(
    createProxyHandler({
      cloudbedsApiKey: "cbat_server_only_secret",
      cloudbedsApiOrigin: upstream.baseUrl,
      cloudbedsMcpUrl: `${upstream.baseUrl}/mcp`,
      verifyIdToken: async (token) => {
        assert.equal(token, "valid-firebase-id-token");
        return { uid: "staff-1", role: "staff", allowedPropertyIds: ["101"] };
      },
      verifyAppCheckToken: async (token) => {
        assert.equal(token, "valid-app-check");
        return { appId: "beddesk-android" };
      }
    })
  );

  try {
    // 1. PMS request
    const pmsRes = await fetch(`${proxy.baseUrl}/api/v1.3/getDashboard?propertyID=101`, {
      headers: {
        Authorization: "Bearer valid-firebase-id-token",
        "X-Firebase-AppCheck": "valid-app-check"
      }
    });
    assert.equal(pmsRes.status, 200);
    const pmsJson = await pmsRes.json();
    assert.equal(pmsJson.success, true);

    assert.equal(capturedUpstream.length, 1);
    assert.equal(capturedUpstream[0].url, "/api/v1.3/getDashboard?propertyID=101");
    assert.equal(capturedUpstream[0].headers["authorization"], "Bearer cbat_server_only_secret");
    assert.equal(capturedUpstream[0].headers["x-firebase-appcheck"], undefined);

    // 2. MCP request
    const mcpRes = await fetch(`${proxy.baseUrl}/mcp`, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Authorization: "Bearer valid-firebase-id-token",
        "X-Firebase-AppCheck": "valid-app-check",
        "Mcp-Session-Id": "sess-1"
      },
      body: JSON.stringify({ jsonrpc: "2.0", id: 1, method: "tools/list", params: {} })
    });
    assert.equal(mcpRes.status, 200);
    assert.equal(mcpRes.headers.get("mcp-session-id"), "sess-42");

    assert.equal(capturedUpstream.length, 2);
    assert.equal(capturedUpstream[1].url, "/mcp");
    assert.equal(capturedUpstream[1].headers["x-api-key"], undefined);
    assert.equal(capturedUpstream[1].headers["authorization"], undefined);
    assert.equal(capturedUpstream[1].headers["x-property-id"], undefined);
    assert.equal(capturedUpstream[1].headers["x-firebase-appcheck"], undefined);
    assert.equal(capturedUpstream[1].headers["mcp-session-id"], "sess-1");
  } finally {
    proxy.server.close();
    upstream.server.close();
  }
});

const staffHeaders = {
  Authorization: "Bearer test-id-token",
  "X-Firebase-AppCheck": "test-app-token"
};

async function fixture(t, properties = ["101"], role = "staff") {
  const calls = [];
  const proxy = await startServer(createProxyHandler({
    cloudbedsApiKey: "fixture-key",
    verifyIdToken: async () => ({ role, allowedPropertyIds: properties }),
    verifyAppCheckToken: async () => ({ appId: "fixture-app" }),
    fetchImpl: async (url, options) => {
      calls.push({ url, ...options });
      return Response.json({ success: true, count: 2, data: [{ propertyID: "101" }, { propertyID: "102" }] });
    }
  }));
  t.after(() => proxy.server.close());
  return {
    calls,
    request: (path, options) => fetch(proxy.baseUrl + path, { headers: staffHeaders, ...options })
  };
}

test("scopes hotel discovery and binds the assigned ID to both reads and writes", async t => {
  const { request, calls } = await fixture(t);
  const hotels = await request("/api/v1.3/getHotels");
  assert.deepEqual(await hotels.json(), { success: true, data: [{ propertyID: "101" }] });
  assert.equal(hotels.headers.get("cache-control"), "no-store");
  assert.equal((await request("/api/v1.3/getDashboard")).status, 200);
  assert.equal(calls[1].url, "https://api.cloudbeds.com/api/v1.3/getDashboard?propertyID=101");
  assert.equal(calls[1].headers.get("x-property-id"), "101");
  assert.equal(calls[1].headers.get("x-api-key"), "fixture-key");
  assert.equal(calls[1].redirect, "error");
  assert.equal((await request("/api/v1.3/putReservation", {
    method: "PUT",
    headers: { ...staffHeaders, "Content-Type": "application/x-www-form-urlencoded" },
    body: "reservationID=test&notes=example"
  })).status, 200);
  assert.equal(new URLSearchParams(calls[2].body).get("propertyID"), "101");
  assert.equal(calls[2].headers.get("x-property-id"), "101");
});

test("rejects conflicting, ambiguous or unscoped selectors before forwarding", async t => {
  const { request, calls } = await fixture(t, ["101", "103"]);
  assert.equal((await request("/api/v1.3/getHotelDetails")).status, 403);
  assert.equal((await request("/api/v1.3/getDashboard?propertyID=101&propertyID=102")).status, 400);
  assert.equal((await request("/api/v1.3/getDashboard?propertyID=101&propertyId=102")).status, 400);
  assert.equal((await request("/api/v1.3/getDashboard?propertyID=101", {
    headers: { ...staffHeaders, "X-Property-ID": "102" }
  })).status, 400);
  assert.equal((await request("/api/v1.3/postReservation?propertyID=101", {
    method: "POST",
    headers: { ...staffHeaders, "Content-Type": "application/x-www-form-urlencoded" },
    body: "propertyID=102"
  })).status, 400);
  assert.equal((await request("/api/v1.3/postReservation", {
    method: "POST",
    headers: { ...staffHeaders, "Content-Type": "application/json" },
    body: '{"propertyID":"101"}'
  })).status, 400);
  assert.equal((await request("/api/v1.3/postPayment?propertyID=101")).status, 404);
  assert.equal((await request("/api/v1.3/arbitraryEndpoint?propertyID=101")).status, 404);
  assert.equal(calls.length, 0);
});

test("an admin role alone does not grant access to every property", async t => {
  const { request, calls } = await fixture(t, [], "admin");
  assert.equal((await request("/api/v1.3/getHotels")).status, 403);
  assert.equal(calls.length, 0);
});

test("public docs requests are constrained to docs methods, without credentials or redirects", async t => {
  const { request, calls } = await fixture(t);
  const send = (method, params, headers = {}) => request("/mcp", {
    method: "POST",
    headers: { ...staffHeaders, "Content-Type": "application/json", ...headers },
    body: JSON.stringify({ jsonrpc: "2.0", id: 1, method, params })
  });
  assert.equal((await send("tools/call", { name: "post_payment", arguments: {} })).status, 400);
  assert.equal((await send("tools/call", { name: "search_docs", arguments: { propertyID: "101" } })).status, 400);
  assert.equal((await send("tools/list", {}, { "Mcp-Session-Id": "test-id-token" })).status, 400);
  assert.equal(calls.length, 0);
  assert.equal((await send("initialize", { extra: "private" })).status, 200);
  assert.equal((await send("tools/call", { name: "search_docs", arguments: { query: "rates" } })).status, 200);
  for (const call of calls) {
    assert.equal(call.url, "https://developers.cloudbeds.com/mcp");
    assert.equal(call.redirect, "error");
    assert.doesNotMatch(JSON.stringify([Object.fromEntries(call.headers), call.body]),
      /private|fixture-key|test-id-token|test-app-token/);
  }
});

test("does not follow a redirect or expose a reflected PMS credential", async t => {
  let docsCalls = 0;
  const docs = await startServer((_req, res) => {
    docsCalls++;
    res.end();
  });
  t.after(() => docs.server.close());
  const upstream = await startServer((req, res) => {
    if (req.url.startsWith("/api/v1.3/getRooms")) {
      res.writeHead(403);
      res.end(JSON.stringify({ error: req.headers["x-api-key"] }));
    } else {
      res.writeHead(307, { Location: docs.baseUrl + "/mcp" });
      res.end();
    }
  });
  t.after(() => upstream.server.close());
  const proxy = await startServer(createProxyHandler({
    cloudbedsApiKey: "fixture-key",
    cloudbedsApiOrigin: upstream.baseUrl,
    verifyIdToken: async () => ({ role: "staff", allowedPropertyIds: ["101"] }),
    verifyAppCheckToken: async () => ({ appId: "fixture-app" })
  }));
  t.after(() => proxy.server.close());
  for (const route of ["getDashboard", "getRooms"]) {
    const response = await fetch(proxy.baseUrl + "/api/v1.3/" + route, { headers: staffHeaders });
    assert.equal(response.status, 502);
    assert.doesNotMatch(await response.text(), /fixture-key/);
  }
  assert.equal(docsCalls, 0);
});
