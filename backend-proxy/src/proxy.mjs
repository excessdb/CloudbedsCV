import { URL } from "node:url";

const ALLOWED_PMS_PATH_RE = /^\/api\/v1\.[23]\/[A-Za-z0-9_/-]+$/;
const ALLOWED_METHODS = new Set(["GET", "POST", "PUT"]);

/**
 * Extracts requested propertyID from query params, X-PROPERTY-ID header, or URL-encoded form body.
 */
export function extractRequestedPropertyId(reqUrl, headers, bodyText, contentType) {
  const fromQuery = reqUrl.searchParams.get("propertyID")?.trim();
  if (fromQuery) return fromQuery;

  const fromHeader = (headers["x-property-id"] ?? "").toString().trim();
  if (fromHeader) return fromHeader;

  if (
    bodyText &&
    typeof contentType === "string" &&
    contentType.toLowerCase().includes("application/x-www-form-urlencoded")
  ) {
    const form = new URLSearchParams(bodyText);
    const fromForm = form.get("propertyID")?.trim();
    if (fromForm) return fromForm;
  }
  return null;
}

/**
 * Evaluates staff role and property-level authorization from decoded Firebase Auth claims.
 *
 * Expected custom claims on Firebase Auth staff users:
 *   { role: "staff" | "admin", allowedPropertyIds: ["177810", ...] }
 * or legacy boolean { staff: true, propertyId: "177810" }.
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

  if (isAdmin && allowedSet.size === 0) {
    return { authorized: true };
  }

  if (allowedSet.size === 0) {
    return {
      authorized: false,
      reason: "Signed-in staff account has no authorized properties assigned."
    };
  }

  // MCP requests and getHotels without an explicit propertyID require staff membership + at least one allowed property
  if (!requestedPropertyId) {
    if (pathname === "/mcp" || pathname.endsWith("/getHotels") || pathname.endsWith("/getHotelDetails")) {
      return { authorized: true };
    }
    if (allowedSet.size === 1) {
      return { authorized: true };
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

  return { authorized: true };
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
    const reqUrl = new URL(req.url || "/", "http://localhost");
    const pathname = reqUrl.pathname;

    if (pathname === "/healthz" && req.method === "GET") {
      return sendJson(res, 200, { ok: true, service: "beddesk-cloudbeds-proxy" });
    }

    if (!ALLOWED_METHODS.has(req.method || "")) {
      return sendJson(res, 405, {
        success: false,
        error: "method_not_allowed",
        message: `HTTP method ${req.method} is not allowed.`
      });
    }

    const isMcp = pathname === "/mcp";
    const isPms = ALLOWED_PMS_PATH_RE.test(pathname);
    if (!isMcp && !isPms) {
      return sendJson(res, 404, {
        success: false,
        error: "not_found",
        message: `Unsupported proxy route: ${pathname}`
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
          message: err.message
        });
      }
    }

    const requestedPropertyId = extractRequestedPropertyId(
      reqUrl,
      req.headers,
      bodyText,
      req.headers["content-type"]
    );
    const authz = authorizeStaffClaims(decodedToken, requestedPropertyId, pathname);
    if (!authz.authorized) {
      return sendJson(res, 403, {
        success: false,
        error: "property_access_denied",
        message: authz.reason
      });
    }

    // 4. Verify server-side Cloudbeds credential is configured
    const serverKey = (cloudbedsApiKey ?? "").trim();
    if (!serverKey) {
      return sendJson(res, 503, {
        success: false,
        error: "proxy_not_configured",
        message: "Server-side CLOUDBEDS_API_KEY is not configured on the backend proxy."
      });
    }

    // 5. Build upstream request, stripping client Firebase tokens and injecting server-side key
    const upstreamUrl = isMcp
      ? cloudbedsMcpUrl
      : `${normalizedOrigin}${pathname}${reqUrl.search}`;

    const upstreamHeaders = new Headers();
    upstreamHeaders.set("Accept", req.headers["accept"]?.toString() || "application/json");
    upstreamHeaders.set("User-Agent", "BedDesk-Proxy/1.0");

    if (req.headers["content-type"]) {
      upstreamHeaders.set("Content-Type", req.headers["content-type"].toString());
    }
    if (requestedPropertyId) {
      upstreamHeaders.set("X-PROPERTY-ID", requestedPropertyId);
    }
    if (isMcp && req.headers["mcp-session-id"]) {
      upstreamHeaders.set("Mcp-Session-Id", req.headers["mcp-session-id"].toString());
    }

    // Inject Cloudbeds API key strictly server-side
    if (isMcp) {
      upstreamHeaders.set("X-API-KEY", serverKey);
      upstreamHeaders.set("Authorization", `Bearer ${serverKey}`);
    } else if (serverKey.toLowerCase().startsWith("cbat_")) {
      upstreamHeaders.set("Authorization", `Bearer ${serverKey}`);
    } else {
      upstreamHeaders.set("x-api-key", serverKey);
    }

    try {
      const upstreamRes = await fetchImpl(upstreamUrl, {
        method: req.method,
        headers: upstreamHeaders,
        body: req.method === "POST" || req.method === "PUT" ? bodyText : undefined
      });

      const responseHeaders = {
        "Content-Type": upstreamRes.headers.get("content-type") || "application/json; charset=utf-8"
      };
      const mcpSession = upstreamRes.headers.get("mcp-session-id");
      if (mcpSession) {
        responseHeaders["Mcp-Session-Id"] = mcpSession;
      }
      const retryAfter = upstreamRes.headers.get("retry-after");
      if (retryAfter) {
        responseHeaders["Retry-After"] = retryAfter;
      }

      const rawResponse = Buffer.from(await upstreamRes.arrayBuffer());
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
