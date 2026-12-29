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
       allowedPropertyIds: ["177810"]
     });
     ```
   - Requests targeting any `propertyID` outside `allowedPropertyIds` are rejected with HTTP `403`.
4. **Server-Side Secret Injection**:
   - `CLOUDBEDS_API_KEY` is read strictly from server-side environment / secret storage (e.g., Google Secret Manager on Cloud Run).
   - Client Firebase tokens are stripped before forwarding to `https://api.cloudbeds.com/api/v1.3` (or `/api/v1.2`) and `https://developers.cloudbeds.com/mcp`.

## Credential Rotation
After deploying this proxy and pointing Android clients to `PMS_PROXY_BASE_URL`, revoke and rotate any Cloudbeds API key that was previously compiled into client builds via **Cloudbeds → Account → Apps & Marketplace → API Credentials**, then store the new key exclusively in your server-side secret manager.

## Running Tests
```bash
npm test
```
