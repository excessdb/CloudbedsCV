package com.example.data.remote

import com.example.data.model.McpToolInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class CloudbedsMcpClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
    private val mcpEndpoint: String = CloudbedsApiClient.resolveProxyMcpUrl(),
    private val authProvider: ProxyAuthProvider = FirebaseProxyAuthProvider()
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val requestCounter = AtomicInteger(1)
    private var sessionId: String? = null

    fun endpointUrl(): String = mcpEndpoint

    suspend fun initializeAndListTools(): Result<List<McpToolInfo>> = withContext(Dispatchers.IO) {
        runCatching {
            val initParams = JSONObject().apply {
                put("protocolVersion", "2024-11-05")
                put("capabilities", JSONObject())
                put("clientInfo", JSONObject().apply {
                    put("name", "BedDesk-Android")
                    put("version", "1.0.0")
                })
            }
            sendJsonRpc("initialize", initParams)

            val toolsResponse = sendJsonRpc("tools/list", JSONObject())
            val toolsArray = toolsResponse.optJSONObject("result")?.optJSONArray("tools")
                ?: JSONArray()
            buildList {
                for (i in 0 until toolsArray.length()) {
                    val item = toolsArray.optJSONObject(i) ?: continue
                    val name = item.optString("name")
                    if (name.isNotBlank()) {
                        add(
                            McpToolInfo(
                                name = name,
                                description = item.optString("description", "")
                            )
                        )
                    }
                }
            }
        }
    }

    suspend fun callTool(toolName: String, arguments: JSONObject): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val params = JSONObject().apply {
                    put("name", toolName)
                    put("arguments", arguments)
                }
                val response = sendJsonRpc("tools/call", params)
                val result = response.optJSONObject("result")
                val content = result?.optJSONArray("content")
                if (content != null && content.length() > 0) {
                    buildString {
                        for (i in 0 until content.length()) {
                            val block = content.optJSONObject(i)
                            val text = block?.optString("text").orEmpty()
                            if (text.isNotBlank()) {
                                if (isNotEmpty()) append('\n')
                                append(text)
                            }
                        }
                    }.ifBlank { response.toString(2) }
                } else {
                    response.toString(2)
                }
            }
        }

    private suspend fun sendJsonRpc(method: String, params: JSONObject): JSONObject {
        val targetUrl = mcpEndpoint.trim()
        if (targetUrl.isBlank()) {
            throw ProxyAuthException(
                message = "PMS_PROXY_BASE_URL is not configured for MCP requests.",
                reason = ProxyAuthException.Reason.PROXY_NOT_CONFIGURED
            )
        }

        val payload = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", requestCounter.getAndIncrement())
            put("method", method)
            put("params", params)
        }

        val initialTokens = authProvider.getAuthTokens(forceRefresh = false)
        val firstResponse = executeMcpCall(targetUrl, payload.toString(), initialTokens)
        if (firstResponse.code == 401) {
            val refreshedTokens = authProvider.getAuthTokens(forceRefresh = true)
            val retryResponse = executeMcpCall(targetUrl, payload.toString(), refreshedTokens)
            return handleMcpResponse(retryResponse)
        }
        return handleMcpResponse(firstResponse)
    }

    private data class RawMcpResponse(
        val code: Int,
        val isSuccessful: Boolean,
        val bodyText: String
    )

    private fun executeMcpCall(
        targetUrl: String,
        payloadJson: String,
        tokens: ProxyAuthTokens
    ): RawMcpResponse {
        val requestBuilder = Request.Builder()
            .url(targetUrl)
            .post(payloadJson.toRequestBody(jsonMediaType))
            .header("Accept", "application/json, text/event-stream")
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer ${tokens.idToken}")
            .header(CloudbedsApiClient.HEADER_APP_CHECK, tokens.appCheckToken)

        sessionId?.let { requestBuilder.header("Mcp-Session-Id", it) }

        try {
            httpClient.newCall(requestBuilder.build()).execute().use { response ->
                response.header("Mcp-Session-Id")?.let { sessionId = it }
                return RawMcpResponse(
                    code = response.code,
                    isSuccessful = response.isSuccessful,
                    bodyText = response.body?.string().orEmpty()
                )
            }
        } catch (err: IOException) {
            throw ProxyAuthException(
                message = "MCP proxy is unreachable (${err.localizedMessage ?: "network error"}).",
                reason = ProxyAuthException.Reason.PROXY_UNREACHABLE,
                cause = err
            )
        }
    }

    private fun handleMcpResponse(response: RawMcpResponse): JSONObject {
        if (!response.isSuccessful) {
            if (response.code == 403) {
                error("MCP access denied (HTTP 403): verify that your signed-in staff account is authorized.")
            }
            error("MCP HTTP ${response.code}: ${response.bodyText.take(240)}")
        }
        return parseMcpBody(response.bodyText)
    }

    private fun parseMcpBody(raw: String): JSONObject {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{")) {
            val json = JSONObject(trimmed)
            json.optJSONObject("error")?.let { err ->
                error("MCP error ${err.optInt("code")}: ${err.optString("message")}")
            }
            return json
        }
        // Handle SSE stream lines ("data: {...}")
        val dataLines = trimmed.lines()
            .filter { it.startsWith("data:") }
            .map { it.removePrefix("data:").trim() }
            .filter { it.startsWith("{") }
        val lastJson = dataLines.lastOrNull()
            ?: error("Unexpected MCP response format")
        val json = JSONObject(lastJson)
        json.optJSONObject("error")?.let { err ->
            error("MCP error ${err.optInt("code")}: ${err.optString("message")}")
        }
        return json
    }
}
