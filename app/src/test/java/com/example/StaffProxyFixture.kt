package com.example

import com.example.data.remote.ProxyAuthProvider
import com.example.data.remote.ProxyAuthTokens

/** Used only with an intercepted HTTP client. */
internal class StaffProxyFixture(
    @Volatile var signedIn: Boolean = true,
    @Volatile var token: String = "synthetic-staff-token"
) : ProxyAuthProvider {
    override fun isSignedIn() = signedIn
    override fun currentUserEmail() = if (signedIn) "desk@example.test" else null
    override suspend fun getAuthTokens(forceRefresh: Boolean): ProxyAuthTokens {
        check(signedIn)
        return ProxyAuthTokens(token, "synthetic-app-check")
    }
    override suspend fun signInWithEmailAndPassword(email: String, password: String): Result<String> {
        if (email != "desk@example.test" || password != "synthetic-password") {
            return Result.failure(IllegalArgumentException("Invalid credentials"))
        }
        signedIn = true
        return Result.success(email)
    }
    override fun signOut() { signedIn = false }
}
