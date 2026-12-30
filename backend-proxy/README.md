# BedDesk Authenticated Cloudbeds Proxy

Server-side proxy that keeps `CLOUDBEDS_API_KEY` (and any Cloudbeds OAuth credentials) out of the Android APK and enforces per-user Firebase Authentication, Firebase App Check, and property-level staff authorization.

## Security Model
1. **Firebase Auth ID Token (`Authorization: Bearer <id-token>`)**: Verified with `admin.auth().verifyIdToken(token, true)` on every request.
2. **Firebase App Check Token (`X-Firebase-AppCheck: <token>`)**: Verified with `admin.appCheck().verifyToken(token)` on every request.
3. **Property-Level Staff RBAC**:
   - Assign custom claims to authorized staff users in Firebase Auth:
     ```js
     await admin.auth().setCustomUserClaims(uid, {
       role: "staff", // or "admin"
       allowedPropertyIds: ["101"]
     });
     ```
   - Both staff and admin accounts require an assigned property. Discovery returns only assigned properties. With a single assignment, the proxy can fill a missing property ID. Multi-property accounts must specify one for other PMS requests.
   - Unknown routes, unsupported fields, duplicate parameters and conflicting property selectors fail closed. PMS writes use URL-encoded form bodies. Keep the explicit confirmation step in the app before sending a write.
4. **Server-Side Secret Injection**:
   - `CLOUDBEDS_API_KEY` is read strictly from server-side environment / secret storage (e.g., Google Secret Manager on Cloud Run).
   - Only `https://api.cloudbeds.com` receives the server credential. The server pins both upstream destinations, strips Firebase headers and rejects redirects. The proxy marks responses as non-cacheable.
   - The public documentation MCP service gets no API key, Firebase tokens or property headers. The proxy accepts initialization, tool listing and the documentation tools `search_docs`, `get_docs`, `list_endpoints` and `get_endpoint`. Send only public API topics to these tools. Keep all reservation details, guest data and credentials out of documentation queries.
   - Restrict the server credential to the properties and operations needed by this deployment. Do not log request bodies, query strings or authentication headers. Configure infrastructure logging accordingly.

## Deploying to Cloud Run
1. Store your rotated Cloudbeds API key in Google Secret Manager (e.g. `cloudbeds-api-key`).
2. Deploy `backend-proxy/` from the repository root:
   ```bash
   gcloud run deploy beddesk-pms-proxy \
     --source backend-proxy \
     --region us-central1 \
     --allow-unauthenticated \
     --set-secrets CLOUDBEDS_API_KEY=cloudbeds-api-key:latest
   ```
   *(Cloud Run's `--allow-unauthenticated` permits mobile clients to reach the proxy; every request is still authenticated by Firebase Auth ID token, Firebase App Check token, and staff custom claims inside `src/proxy.mjs`.)*
3. Copy the deployed service URL into your Android `.env` file:
   ```env
   PMS_PROXY_BASE_URL=https://beddesk-pms-proxy-<hash>.a.run.app
   ```
4. Enable Email/Password authentication in Firebase Auth and provision staff users with custom claims (`role: "staff"`, `allowedPropertyIds: ["<propertyId>"]`), then sign in from **Connection Status** in the BedDesk app.

## Credential Rotation
After deploying this proxy and pointing Android clients to `PMS_PROXY_BASE_URL`, revoke and rotate any Cloudbeds API key that was previously compiled into client builds via **Cloudbeds → Account → Apps & Marketplace → API Credentials**, then store the new key exclusively in your server-side secret manager.

## Running Tests
```bash
npm test
```
