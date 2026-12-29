package com.example.data.remote

import com.example.BuildConfig
import com.example.data.model.McpToolInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class CloudbedsMcpClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    private val mcpEndpoint = "https://developers.cloudbeds.com/mcp"
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val requestCounter = AtomicInteger(1)
    private var sessionId: String? = null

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

    companion object {
        val READ_ONLY_TOOL_ALLOWLIST: Set<String> = setOf(
            "search_docs",
            "get_docs",
            "list_endpoints",
            "get_endpoint",
            "get_dashboard",
            "get_hotel_details",
            "get_property_details",
            "get_reservations",
            "get_reservation",
            "get_rate_plans",
            "get_room_types",
            "get_rooms"
        )

        fun isReadOnlyToolAllowed(toolName: String): Boolean {
            val normalized = toolName.trim().lowercase()
            return normalized.isNotBlank() && normalized in READ_ONLY_TOOL_ALLOWLIST
        }
    }

    suspend fun callTool(
        toolName: String,
        arguments: JSONObject,
        confirmedByManager: Boolean = false
    ): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val normalizedName = toolName.trim()
                if (normalizedName.isBlank()) {
                    error("MCP tool name cannot be blank.")
                }
                if (!confirmedByManager && !isReadOnlyToolAllowed(normalizedName)) {
                    throw SecurityException(
                        "MCP tool '$normalizedName' is not in the read-only allowlist and requires explicit manager confirmation."
                    )
                }
                val params = JSONObject().apply {
                    put("name", normalizedName)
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

    private fun sendJsonRpc(method: String, params: JSONObject): JSONObject {
        val payload = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", requestCounter.getAndIncrement())
            put("method", method)
            put("params", params)
        }

        val requestBuilder = Request.Builder()
            .url(mcpEndpoint)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .header("Accept", "application/json, text/event-stream")
            .header("Content-Type", "application/json")

        val apiKey = CloudbedsApiClient.resolveDefaultCloudbedsApiKey()
        if (apiKey.isNotBlank()) {
            requestBuilder.header("X-API-KEY", apiKey)
            requestBuilder.header("Authorization", "Bearer $apiKey")
        }
        sessionId?.let { requestBuilder.header("Mcp-Session-Id", it) }

        httpClient.newCall(requestBuilder.build()).execute().use { response ->
            response.header("Mcp-Session-Id")?.let { sessionId = it }
            val bodyText = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                error("MCP HTTP ${response.code}: ${bodyText.take(240)}")
            }
            return parseMcpBody(bodyText)
        }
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
