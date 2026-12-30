package com.example

import com.example.data.remote.CloudbedsApiClient
import com.example.data.remote.CloudbedsMcpClient
import com.example.data.remote.ProxyAuthException
import com.example.data.remote.ProxyAuthProvider
import com.example.data.remote.ProxyAuthTokens
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CloudbedsMcpClientTest {

    private class FakeAuthProvider : ProxyAuthProvider {
        var refreshCount = 0
        override fun isSignedIn(): Boolean = true
        override fun currentUserEmail(): String = "staff@harborinn.example"
        override suspend fun getAuthTokens(forceRefresh: Boolean): ProxyAuthTokens {
            if (forceRefresh) refreshCount++
            return ProxyAuthTokens(
                idToken = if (forceRefresh) "mcp_id_refreshed" else "mcp_id_initial",
                appCheckToken = if (forceRefresh) "mcp_appcheck_refreshed" else "mcp_appcheck_initial"
            )
        }
    }

    @Test
    fun `initializeAndListTools targets proxy MCP URL with Firebase auth headers and never emits X-API-KEY`() = runBlocking {
        val seenRequests = mutableListOf<Request>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                seenRequests += req
                assertEquals("https://proxy.beddesk.example/mcp", req.url.toString())
                assertNull("MCP client must never emit X-API-KEY", req.header("X-API-KEY"))
                assertNull("MCP client must never emit x-api-key", req.header("x-api-key"))
                assertEquals("Bearer mcp_id_initial", req.header("Authorization"))
                assertEquals("mcp_appcheck_initial", req.header(CloudbedsApiClient.HEADER_APP_CHECK))

                if (seenRequests.size == 1) {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Mcp-Session-Id", "session-xyz")
                        .body("""{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2024-11-05"}}""".toResponseBody("application/json".toMediaType()))
                        .build()
                } else {
                    assertEquals("session-xyz", req.header("Mcp-Session-Id"))
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("""{"jsonrpc":"2.0","id":2,"result":{"tools":[{"name":"search_docs","description":"Search docs"}]}}""".toResponseBody("application/json".toMediaType()))
                        .build()
                }
            })
            .build()

        val mcpClient = CloudbedsMcpClient(
            httpClient = client,
            mcpEndpoint = "https://proxy.beddesk.example/mcp",
            authProvider = FakeAuthProvider()
        )

        val result = mcpClient.initializeAndListTools()
        assertTrue("Expected MCP success, got ${result.exceptionOrNull()}", result.isSuccess)
        val tools = result.getOrThrow()
        assertEquals(1, tools.size)
        assertEquals("search_docs", tools.first().name)
    }

    @Test
    fun `callTool refreshes Firebase token and retries once on HTTP 401`() = runBlocking {
        val authProvider = FakeAuthProvider()
        var attempts = 0
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                attempts++
                assertNull(req.header("X-API-KEY"))
                assertNull(req.header("x-api-key"))
                if (req.header("Authorization") != "Bearer mcp_id_refreshed") {
                    return@Interceptor Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(401)
                        .message("Unauthorized")
                        .body("""{"error":"invalid_id_token"}""".toResponseBody("application/json".toMediaType()))
                        .build()
                }
                assertEquals("mcp_appcheck_refreshed", req.header(CloudbedsApiClient.HEADER_APP_CHECK))
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"jsonrpc":"2.0","id":1,"result":{"content":[{"type":"text","text":"MCP tool result"}]}}""".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val mcpClient = CloudbedsMcpClient(
            httpClient = client,
            mcpEndpoint = "https://proxy.beddesk.example/mcp",
            authProvider = authProvider
        )

        val result = mcpClient.callTool("search_docs", JSONObject().put("query", "rates"))
        assertTrue("Expected MCP retry success, got ${result.exceptionOrNull()}", result.isSuccess)
        assertEquals("MCP tool result", result.getOrThrow())
        assertEquals(1, authProvider.refreshCount)
        assertEquals(2, attempts)
    }

    @Test
    fun `blank MCP proxy endpoint fails with PROXY_NOT_CONFIGURED`() = runBlocking {
        val mcpClient = CloudbedsMcpClient(
            mcpEndpoint = "",
            authProvider = FakeAuthProvider()
        )
        val result = mcpClient.initializeAndListTools()
        assertTrue(result.isFailure)
        val err = result.exceptionOrNull()
        assertTrue(err is ProxyAuthException)
        assertEquals(ProxyAuthException.Reason.PROXY_NOT_CONFIGURED, (err as ProxyAuthException).reason)
    }

    @Test
    fun rejectsDirectDocsAndInsecureUrlsBeforeFetchingTokens() = runBlocking {
        for (url in listOf("https://developers.cloudbeds.com/mcp", "http://proxy.example.test/mcp")) {
            val client = CloudbedsMcpClient(
                httpClient = OkHttpClient.Builder().addInterceptor { error("Unexpected network request") }.build(),
                mcpEndpoint = url,
                authProvider = StaffProxyFixture(signedIn = false)
            )
            val error = client.initializeAndListTools().exceptionOrNull()
            assertEquals(ProxyAuthException.Reason.PROXY_NOT_CONFIGURED, (error as ProxyAuthException).reason)
        }
    }
}
