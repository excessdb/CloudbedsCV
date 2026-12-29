import http from "node:http";
import admin from "firebase-admin";
import { createProxyHandler } from "./proxy.mjs";

if (admin.apps.length === 0) {
  admin.initializeApp();
}

const port = Number(process.env.PORT || 8080);
const cloudbedsApiKey = process.env.CLOUDBEDS_API_KEY || "";
const cloudbedsApiOrigin = process.env.CLOUDBEDS_API_ORIGIN || "https://api.cloudbeds.com";
const cloudbedsMcpUrl = process.env.CLOUDBEDS_MCP_URL || "https://developers.cloudbeds.com/mcp";

const handler = createProxyHandler({
  cloudbedsApiKey,
  cloudbedsApiOrigin,
  cloudbedsMcpUrl,
  verifyIdToken: (token) => admin.auth().verifyIdToken(token, true),
  verifyAppCheckToken: (token) => admin.appCheck().verifyToken(token)
});

const server = http.createServer(handler);
server.listen(port, () => {
  console.log(`BedDesk Cloudbeds proxy listening on port ${port}`);
});
