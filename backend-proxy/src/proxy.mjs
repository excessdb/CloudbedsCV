import { URL } from "node:url";

// Only relay routes and fields used by the Android client. In particular, a
// valid staff login must not provide general access to the upstream API.
const PMS_ROUTES = {
  GET: new Set([
    "getHotels", "getHotelDetails", "getDashboard", "getRooms", "getReservations",
    "getReservation", "getSources", "getAvailableRoomTypes", "getRoomTypes",
    "getRatePlans", "getTransactions"
  ]),
  POST: new Set(["postPayment", "postReservation", "postRate"]),
  PUT: new Set(["putReservation"])
};
const PMS_FIELDS = new Set([
  "propertyID", "date", "checkInFrom", "checkInTo", "checkOutFrom", "checkOutTo",
  "status", "reservationID", "pageNumber", "pageSize", "includeGuestsDetails",
  "firstName", "lastName", "guestName", "startDate", "endDate", "detailedRates",
  "sourceID", "guestFirstName", "guestLastName", "guestEmail", "guestPhone",
  "adults", "children", "rooms[0][roomTypeID]", "rooms[0][quantity]",
  "rooms[0][startDate]", "rooms[0][endDate]", "rooms[0][adults]",
  "rooms[0][children]", "rooms[0][roomRateID]", "notes", "type", "amount",
  "description", "isDeposit", "rateID", "rate", "minLos", "maxLos", "stopSell"
]);

function parsePmsRequest(reqUrl, headers, bodyText, isWrite) {
  if (isWrite && (reqUrl.search || mediaType(headers) !== "application/x-www-form-urlencoded")) {
    throw new Error("Expected a form without query parameters");
  }
  const fields = isWrite ? new URLSearchParams(bodyText) : reqUrl.searchParams;
  const seen = new Set();
  for (const key of fields.keys()) {
    if (!PMS_FIELDS.has(key) || seen.has(key)) throw new Error("Invalid PMS parameter");
    seen.add(key);
  }
  const headerId = headers["x-property-id"];
  const fieldId = fields.get("propertyID");
  const ids = [headerId, fieldId].filter(id => id != null);
  if (ids.some(id => !/^[0-9]+$/.test(id)) || new Set(ids).size > 1) {
    throw new Error("Invalid property selector");
  }
  return { fields, propertyId: ids[0] };
}

function mediaType(headers) {
  return (headers["content-type"] || "").split(";")[0].trim().toLowerCase();
}

// Rebuild public documentation requests. Never relay opaque client payloads,
// property selectors, account details or Firebase headers to the docs server.
function docsPayload(bodyText) {
  const { jsonrpc, id, method, params } = JSON.parse(bodyText);
  if (jsonrpc !== "2.0" || !Number.isSafeInteger(id)) throw new Error("Invalid RPC");
  const rpc = { jsonrpc, id, method, params: {} };
  if (method === "initialize") {
    rpc.params = {
      protocolVersion: "2024-11-05",
      capabilities: {},
      clientInfo: { name: "BedDesk-Android", version: "1.0.0" }
    };
  } else if (method === "tools/call") {
    const { name, arguments: args } = params;
    if (!["search_docs", "get_docs", "list_endpoints", "get_endpoint"].includes(name) ||
        !args || typeof args !== "object" || Array.isArray(args)) {
      throw new Error("Unsupported tool");
    }
    for (const [key, value] of Object.entries(args)) {
      if (!["query", "endpoint", "path"].includes(key) ||
          typeof value !== "string" || !/^[a-zA-Z0-9._ /-]{1,160}$/.test(value)) {
        throw new Error("Invalid documentation topic");
      }
    }
    rpc.params = { name, arguments: args };
  } else if (method !== "tools/list") {
    throw new Error("Unsupported method");
  }
  return JSON.stringify(rpc);
}

/**
 * Evaluates staff role and property-level authorization from decoded Firebase Auth claims.
 *
 * Expected custom claims on Firebase Auth staff users:
 *   { role: "staff" | "admin", allowedPropertyIds: ["101", ...] }
 * or legacy boolean { staff: true, propertyId: "101" }.
 */
export function authorizeStaffClaims(decodedToken, requestedPropertyId, pathname) {
  const role = typeof decodedToken?.role === "string" ? decodedToken.role.toLowerCase() : "";
  const isAdmin = role === "admin" || decodedToken?.admin === true;
  const isStaff = isAdmin || role === "staff" || decodedToken?.staff === true;

  if (!isStaff) {
    return {
      authorized: false,
      reason: "Signed-in account does not have a BedDesk staff role."
    };
  }

  const allowedSet = new Set();
  if (Array.isArray(decodedToken?.allowedPropertyIds)) {
    for (const id of decodedToken.allowedPropertyIds) {
      const cleaned = String(id ?? "").trim();
      if (cleaned) allowedSet.add(cleaned);
    }
  }
  if (typeof decodedToken?.propertyId === "string" && decodedToken.propertyId.trim()) {
    allowedSet.add(decodedToken.propertyId.trim());
  }

  for (const id of allowedSet) {
    if (!/^[0-9]+$/.test(id)) return { authorized: false, reason: "Invalid property assignment." };
  }

  if (allowedSet.size === 0) {
    return {
      authorized: false,
      reason: "Signed-in staff account has no authorized properties assigned."
    };
  }

  // Only discovery can proceed without selecting one property.
  if (!requestedPropertyId) {
    if (pathname === "/mcp" || pathname.endsWith("/getHotels")) {
      return { authorized: true, allowedSet };
    }
    if (allowedSet.size === 1) {
      return { authorized: true, allowedSet, propertyId: [...allowedSet][0] };
    }
    return {
      authorized: false,
      reason: "A propertyID must be specified for multi-property staff accounts."
    };
  }

  if (!allowedSet.has(requestedPropertyId)) {
    return {
      authorized: false,
      reason: `Staff account is not authorized to access propertyID ${requestedPropertyId}.`
    };
  }

  return { authorized: true, allowedSet, propertyId: requestedPropertyId };
}

function sendJson(res, statusCode, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(statusCode, {
    "Content-Type": "application/json; charset=utf-8",
    "Content-Length": Buffer.byteLength(body)
  });
  res.end(body);
}

async function readRequestBody(req, maxBytes = 2 * 1024 * 1024) {
  const chunks = [];
  let total = 0;
  for await (const chunk of req) {
    total += chunk.length;
    if (total > maxBytes) {
      throw new Error("Request body exceeds maximum allowed size.");
    }
    chunks.push(chunk);
  }
  return Buffer.concat(chunks).toString("utf8");
}

/**
 * Creates an HTTP request handler for the authenticated Cloudbeds PMS & MCP proxy.
 */
export function createProxyHandler({
  cloudbedsApiKey,
  cloudbedsApiOrigin = "https://api.cloudbeds.com",
  cloudbedsMcpUrl = "https://developers.cloudbeds.com/mcp",
  verifyIdToken,
  verifyAppCheckToken,
  fetchImpl = globalThis.fetch
}) {
  if (typeof verifyIdToken !== "function") {
    throw new Error("verifyIdToken function is required");
  }
  if (typeof verifyAppCheckToken !== "function") {
    throw new Error("verifyAppCheckToken function is required");
  }

  const normalizedOrigin = cloudbedsApiOrigin.replace(/\/+$/, "");

  return async function handleRequest(req, res) {
    res.setHeader("Cache-Control", "no-store");
    let reqUrl;
    try {
      reqUrl = new URL(req.url || "/", "http://localhost");
    } catch {
      return sendJson(res, 400, { success: false, error: "invalid_url" });
    }
    const pathname = reqUrl.pathname;

    if (pathname === "/healthz" && req.method === "GET") {
      return sendJson(res, 200, { ok: true, service: "beddesk-cloudbeds-proxy" });
    }

    if (!Object.hasOwn(PMS_ROUTES, req.method)) {
      return sendJson(res, 405, {
        success: false,
        error: "method_not_allowed",
        message: `HTTP method ${req.method} is not allowed.`
      });
    }

    const isMcp = pathname === "/mcp";
    const endpoint = /^\/api\/v1\.[23]\/([a-zA-Z]+)$/.exec(pathname)?.[1];
    if (isMcp ? req.method !== "POST" : !PMS_ROUTES[req.method].has(endpoint)) {
      return sendJson(res, 404, {
        success: false,
        error: "not_found",
        message: "Unsupported proxy route."
      });
    }

    // 1. Verify Firebase Auth ID token
    const authHeader = (req.headers["authorization"] ?? "").toString().trim();
    if (!authHeader.toLowerCase().startsWith("bearer ")) {
      return sendJson(res, 401, {
        success: false,
        error: "missing_id_token",
        message: "Missing Authorization Bearer Firebase ID token."
      });
    }
    const idToken = authHeader.slice(7).trim();
    if (!idToken) {
      return sendJson(res, 401, {
        success: false,
        error: "missing_id_token",
        message: "Empty Firebase ID token."
      });
    }

    let decodedToken;
    try {
      decodedToken = await verifyIdToken(idToken);
    } catch (err) {
      return sendJson(res, 401, {
        success: false,
        error: "invalid_id_token",
        message: "Invalid or expired Firebase ID token."
      });
    }

    // 2. Verify Firebase App Check token
    const appCheckToken = (req.headers["x-firebase-appcheck"] ?? "").toString().trim();
    if (!appCheckToken) {
      return sendJson(res, 401, {
        success: false,
        error: "missing_app_check_token",
        message: "Missing X-Firebase-AppCheck token."
      });
    }

    try {
      await verifyAppCheckToken(appCheckToken);
    } catch (err) {
      return sendJson(res, 401, {
        success: false,
        error: "invalid_app_check_token",
        message: "Invalid or expired Firebase App Check token."
      });
    }

    // 3. Read body (for POST/PUT) and enforce staff + property authorization
    let bodyText = "";
    if (req.method === "POST" || req.method === "PUT") {
      try {
        bodyText = await readRequestBody(req);
      } catch (err) {
        return sendJson(res, 413, {
          success: false,
          error: "payload_too_large",
          message: "Could not read request body."
        });
      }
    }

    const isWrite = req.method !== "GET";
    let fields, requestedPropertyId;
    try {
      if (isMcp) {
        if (mediaType(req.headers) !== "application/json" || reqUrl.search || req.headers["x-property-id"]) {
          throw new Error("Invalid MCP request");
        }
        bodyText = docsPayload(bodyText);
      } else {
        ({ fields, propertyId: requestedPropertyId } = parsePmsRequest(reqUrl, req.headers, bodyText, isWrite));
      }
    } catch {
      return sendJson(res, 400, { success: false, error: "invalid_request" });
    }
    const authz = authorizeStaffClaims(decodedToken, requestedPropertyId, pathname);
    if (!authz.authorized) {
      return sendJson(res, 403, {
        success: false,
        error: "property_access_denied",
        message: authz.reason
      });
    }

    const serverKey = (cloudbedsApiKey ?? "").trim();
    const upstreamHeaders = new Headers({ "User-Agent": "BedDesk-Proxy/1.0" });
    let upstreamUrl;

    if (isMcp) {
      upstreamUrl = cloudbedsMcpUrl;
      const session = req.headers["mcp-session-id"];
      if ([idToken, appCheckToken, serverKey].some(value =>
        value && (bodyText.includes(value) || session?.includes(value)))) {
        return sendJson(res, 400, { success: false, error: "invalid_request" });
      }
      upstreamHeaders.set("Accept", "application/json, text/event-stream");
      upstreamHeaders.set("Content-Type", "application/json");
      if (session) upstreamHeaders.set("Mcp-Session-Id", session);
    } else {
      if (!serverKey) {
        return sendJson(res, 503, {
          success: false, error: "proxy_not_configured", message: "PMS credentials are not configured."
        });
      }
      if (authz.propertyId) {
        // Bind a single-property default in the upstream request, not only in authorization.
        fields.set("propertyID", authz.propertyId);
        upstreamHeaders.set("X-PROPERTY-ID", authz.propertyId);
      }
      upstreamUrl = normalizedOrigin + pathname;
      if (isWrite) {
        upstreamHeaders.set("Content-Type", "application/x-www-form-urlencoded");
        bodyText = fields.toString();
      } else if (fields.size) {
        upstreamUrl += "?" + fields.toString();
      }
      upstreamHeaders.set("Accept", "application/json");
      if (serverKey.toLowerCase().startsWith("cbat_")) {
        upstreamHeaders.set("Authorization", `Bearer ${serverKey}`);
      } else {
        upstreamHeaders.set("x-api-key", serverKey);
      }
    }

    try {
      const upstreamRes = await fetchImpl(upstreamUrl, {
        method: req.method,
        redirect: "error",
        headers: upstreamHeaders,
        body: isWrite ? bodyText : undefined
      });

      const responseHeaders = {
        "Content-Type": upstreamRes.headers.get("content-type") || "application/json; charset=utf-8"
      };
      const mcpSession = upstreamRes.headers.get("mcp-session-id");
      if (isMcp && mcpSession) {
        responseHeaders["Mcp-Session-Id"] = mcpSession;
      }
      const retryAfter = upstreamRes.headers.get("retry-after");
      if (retryAfter) {
        responseHeaders["Retry-After"] = retryAfter;
      }

      const rawResponse = Buffer.from(await upstreamRes.arrayBuffer());
      if (!isMcp && [serverKey, idToken, appCheckToken].some(token => rawResponse.includes(token))) {
        return sendJson(res, 502, { success: false, error: "invalid_upstream_response" });
      }
      if (endpoint === "getHotels") {
        if (!upstreamRes.ok) {
          return sendJson(res, upstreamRes.status, { success: false, error: "discovery_failed" });
        }
        // A server credential can see more properties than the signed-in user.
        // Do not echo unfiltered counts or other account metadata.
        const payload = JSON.parse(rawResponse.toString("utf8"));
        if (payload.success === false) {
          return sendJson(res, 502, { success: false, error: "discovery_failed" });
        }
        const rows = Array.isArray(payload.data) ? payload.data : [payload.data];
        const data = rows.filter(row => {
          const id = String(row?.propertyID ?? "");
          return authz.allowedSet.has(id) && (!authz.propertyId || authz.propertyId === id);
        });
        return sendJson(res, 200, { success: true, data });
      }
      responseHeaders["Content-Length"] = rawResponse.length;
      res.writeHead(upstreamRes.status, responseHeaders);
      res.end(rawResponse);
    } catch (err) {
      return sendJson(res, 502, {
        success: false,
        error: "upstream_unreachable",
        message: "Failed to reach upstream Cloudbeds service."
      });
    }
  };
}
