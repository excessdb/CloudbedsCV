package com.example.data.remote

import com.google.android.gms.tasks.Task
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class ProxyAuthTokens(
    val idToken: String,
    val appCheckToken: String
)

class ProxyAuthException(
    message: String,
    val reason: Reason,
    cause: Throwable? = null
) : IllegalStateException(message, cause) {
    enum class Reason {
        NOT_SIGNED_IN,
        TOKEN_FETCH_FAILED,
        APP_CHECK_FAILED,
        PROXY_NOT_CONFIGURED,
        PROPERTY_ACCESS_DENIED,
        PROXY_UNREACHABLE
    }
}

interface ProxyAuthProvider {
    fun isSignedIn(): Boolean
    fun currentUserEmail(): String?
    suspend fun getAuthTokens(forceRefresh: Boolean = false): ProxyAuthTokens
    suspend fun signInWithEmailAndPassword(email: String, password: String): Result<String> =
        Result.failure(UnsupportedOperationException("Staff sign-in is not supported by this auth provider."))
    fun signOut() {}
}

/**
 * Production [ProxyAuthProvider] backed by Firebase Auth and Firebase App Check.
 * Never stores or transmits any Cloudbeds API key or OAuth secret on the device.
 */
class FirebaseProxyAuthProvider(
    private val firebaseAuthProvider: () -> FirebaseAuth? = {
        runCatching { FirebaseAuth.getInstance() }.getOrNull()
    },
    private val appCheckProvider: () -> FirebaseAppCheck? = {
        runCatching { FirebaseAppCheck.getInstance() }.getOrNull()
    }
) : ProxyAuthProvider {

    override fun isSignedIn(): Boolean = firebaseAuthProvider()?.currentUser != null

    override fun currentUserEmail(): String? = firebaseAuthProvider()?.currentUser?.email

    override suspend fun signInWithEmailAndPassword(email: String, password: String): Result<String> {
        val trimmedEmail = email.trim()
        if (trimmedEmail.isBlank() || password.isEmpty()) {
            return Result.failure(
                IllegalArgumentException("Enter both your staff email and password to sign in.")
            )
        }
        val auth = firebaseAuthProvider()
            ?: return Result.failure(
                IllegalStateException("Firebase Auth is not initialized on this device.")
            )
        return runCatching {
            val result = auth.signInWithEmailAndPassword(trimmedEmail, password).awaitTask()
            val signedInEmail = result.user?.email?.takeIf { it.isNotBlank() } ?: trimmedEmail
            signedInEmail
        }.recoverCatching { err ->
            val cleanMessage = err.localizedMessage
                ?.takeIf { it.isNotBlank() && !it.contains(password) }
                ?: "Unable to sign in. Check your staff credentials and Firebase Auth configuration."
            throw IllegalStateException(cleanMessage)
        }
    }

    override fun signOut() {
        runCatching { firebaseAuthProvider()?.signOut() }
    }

    override suspend fun getAuthTokens(forceRefresh: Boolean): ProxyAuthTokens {
        val user = firebaseAuthProvider()?.currentUser
            ?: throw ProxyAuthException(
                message = "Staff sign-in required. Sign in with an authorized Firebase staff account to access Cloudbeds PMS.",
                reason = ProxyAuthException.Reason.NOT_SIGNED_IN
            )

        val idToken = runCatching {
            user.getIdToken(forceRefresh).awaitTask()?.token.orEmpty()
        }.getOrElse { err ->
            throw ProxyAuthException(
                message = "Failed to obtain Firebase Auth ID token: ${err.localizedMessage ?: "unknown error"}",
                reason = ProxyAuthException.Reason.TOKEN_FETCH_FAILED,
                cause = err
            )
        }
        if (idToken.isBlank()) {
            throw ProxyAuthException(
                message = "Firebase Auth returned an empty ID token. Please sign in again.",
                reason = ProxyAuthException.Reason.TOKEN_FETCH_FAILED
            )
        }

        val appCheck = appCheckProvider()
            ?: throw ProxyAuthException(
                message = "Firebase App Check is not initialized on this device.",
                reason = ProxyAuthException.Reason.APP_CHECK_FAILED
            )

        val appCheckToken = runCatching {
            appCheck.getAppCheckToken(forceRefresh).awaitTask()?.token.orEmpty()
        }.getOrElse { err ->
            throw ProxyAuthException(
                message = "Failed to obtain Firebase App Check token: ${err.localizedMessage ?: "unknown error"}",
                reason = ProxyAuthException.Reason.APP_CHECK_FAILED,
                cause = err
            )
        }
        if (appCheckToken.isBlank()) {
            throw ProxyAuthException(
                message = "Firebase App Check returned an empty token.",
                reason = ProxyAuthException.Reason.APP_CHECK_FAILED
            )
        }

        return ProxyAuthTokens(
            idToken = idToken,
            appCheckToken = appCheckToken
        )
    }
}

private suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { cont ->
    addOnSuccessListener { result ->
        if (cont.isActive) cont.resume(result)
    }
    addOnFailureListener { exception ->
        if (cont.isActive) cont.resumeWithException(exception)
    }
    addOnCanceledListener {
        if (cont.isActive) cont.cancel()
    }
}
