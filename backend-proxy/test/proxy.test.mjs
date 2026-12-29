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
      verifyIdToken: async () => ({ uid: "u1", role: "staff", allowedPropertyIds: ["177810"] }),
      verifyAppCheckToken: async () => ({ appId: "app-1" })
    })
  );
  try {
    const res = await fetch(`${baseUrl}/api/v1.3/getDashboard?propertyID=177810`, {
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
      verifyIdToken: async () => ({ uid: "u1", role: "staff", allowedPropertyIds: ["177810"] }),
      verifyAppCheckToken: async (token) => {
        if (token !== "valid-app-check") throw new Error("bad app check");
        return { appId: "app-1" };
      }
    })
  );
  try {
    const res = await fetch(`${baseUrl}/api/v1.3/getDashboard?propertyID=177810`, {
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
        return { uid: "u1", role: "staff", allowedPropertyIds: ["177810"] };
      },
      verifyAppCheckToken: async () => ({ appId: "app-1" })
    })
  );
  try {
    const nonStaffRes = await fetch(`${baseUrl}/api/v1.3/getDashboard?propertyID=177810`, {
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

test("forwards authorized PMS and MCP requests with server-side Cloudbeds key and strips Firebase tokens", async () => {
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
        return { uid: "staff-1", role: "staff", allowedPropertyIds: ["177810"] };
      },
      verifyAppCheckToken: async (token) => {
        assert.equal(token, "valid-app-check");
        return { appId: "beddesk-android" };
      }
    })
  );

  try {
    // 1. PMS request
    const pmsRes = await fetch(`${proxy.baseUrl}/api/v1.3/getDashboard?propertyID=177810`, {
      headers: {
        Authorization: "Bearer valid-firebase-id-token",
        "X-Firebase-AppCheck": "valid-app-check"
      }
    });
    assert.equal(pmsRes.status, 200);
    const pmsJson = await pmsRes.json();
    assert.equal(pmsJson.success, true);

    assert.equal(capturedUpstream.length, 1);
    assert.equal(capturedUpstream[0].url, "/api/v1.3/getDashboard?propertyID=177810");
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
    assert.equal(capturedUpstream[1].headers["x-api-key"], "cbat_server_only_secret");
    assert.equal(capturedUpstream[1].headers["authorization"], "Bearer cbat_server_only_secret");
    assert.equal(capturedUpstream[1].headers["x-firebase-appcheck"], undefined);
    assert.equal(capturedUpstream[1].headers["mcp-session-id"], "sess-1");
  } finally {
    proxy.server.close();
    upstream.server.close();
  }
});
