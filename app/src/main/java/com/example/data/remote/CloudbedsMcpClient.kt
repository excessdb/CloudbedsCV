package com.example.data.remote

import com.example.data.model.McpToolInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class CloudbedsMcpClient(
    private val httpClient: OkHttpClient = CloudbedsApiClient.sharedHttpClient.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    internal fun httpClientForTesting(): OkHttpClient = httpClient

    private val mcpEndpoint = "https://developers.cloudbeds.com/mcp"
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val requestCounter = AtomicInteger(1)

    @Volatile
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
        }.onFailure { if (it is CancellationException) throw it }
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
            }.onFailure { if (it is CancellationException) throw it }
        }

    private suspend fun sendJsonRpc(method: String, params: JSONObject): JSONObject {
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

        val call = httpClient.newCall(requestBuilder.build())
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation {
                call.cancel()
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(e)
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    if (!continuation.isActive) {
                        response.close()
                        return
                    }
                    try {
                        val parsed = response.use { res ->
                            res.header("Mcp-Session-Id")?.let { sessionId = it }
                            val bodyText = res.body?.string().orEmpty()
                            if (!res.isSuccessful) {
                                error("MCP HTTP ${res.code}: ${bodyText.take(240)}")
                            }
                            parseMcpBody(bodyText)
                        }
                        if (continuation.isActive) {
                            continuation.resume(parsed)
                        }
                    } catch (t: Throwable) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(t)
                        }
                    }
                }
            })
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
