package com.example.network

import com.example.data.prefs.SettingsStore
import com.example.domain.model.McpServerConfig
import com.example.domain.model.ToolResult
import com.example.domain.model.ToolSpec
import com.example.network.dto.JsonRpcNotification
import com.example.network.dto.JsonRpcRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

data class DiscoveredMcpTool(
    val serverName: String,
    val remoteName: String,
    val spec: ToolSpec
)

/**
 * MCP client over HTTP/SSE supporting initialize -> notifications/initialized -> tools/list -> tools/call.
 * Fixes PDF bugs:
 * - Thread-safe session cache via ConcurrentHashMap.
 * - Sanitizes function names for OpenAI compatibility ([a-zA-Z0-9_-]).
 * - Extracts readable text from MCP content block arrays.
 */
@OptIn(ExperimentalSerializationApi::class)
class McpClient(private val settings: SettingsStore) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }
    private val ids = AtomicLong(0)
    private val sessions = ConcurrentHashMap<String, String>()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    suspend fun discoverAllTools(): Result<List<DiscoveredMcpTool>> = withContext(Dispatchers.IO) {
        val servers = settings.mcpServers.value.filter { it.enabled }
        if (servers.isEmpty()) return@withContext Result.success(emptyList())

        val all = mutableListOf<DiscoveredMcpTool>()
        val errors = mutableListOf<String>()
        for (server in servers) {
            listTools(server)
                .onSuccess { all.addAll(it) }
                .onFailure { errors.add("${server.name}: ${it.message}") }
        }
        if (all.isEmpty() && errors.isNotEmpty()) {
            Result.failure(IllegalStateException(errors.joinToString("\n")))
        } else {
            Result.success(all)
        }
    }

    suspend fun listTools(server: McpServerConfig): Result<List<DiscoveredMcpTool>> =
        withContext(Dispatchers.IO) {
            runCatching {
                rpc(
                    serverName = server.name,
                    url = server.url,
                    headers = server.headers,
                    method = "initialize",
                    params = buildJsonObject {
                        put("protocolVersion", "2025-06-18")
                        put("capabilities", buildJsonObject { })
                        put("clientInfo", buildJsonObject {
                            put("name", "aria")
                            put("version", "0.1.0")
                        })
                    }
                )
                sendNotification(server, "notifications/initialized")

                val result = rpc(
                    serverName = server.name,
                    url = server.url,
                    headers = server.headers,
                    method = "tools/list",
                    params = buildJsonObject { }
                )
                val safeServer = sanitizeIdentifier(server.name)
                result["tools"]?.jsonArray?.mapNotNull { el ->
                    val obj = el.jsonObject
                    val remoteName = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val safeTool = sanitizeIdentifier(remoteName)
                    val wireName = "mcp__${safeServer}__${safeTool}".take(64)
                    DiscoveredMcpTool(
                        serverName = server.name,
                        remoteName = remoteName,
                        spec = ToolSpec(
                            name = wireName,
                            description = obj["description"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            parameters = obj["inputSchema"]?.toString()
                                ?: """{"type":"object","properties":{}}"""
                        )
                    )
                }.orEmpty()
            }
        }

    suspend fun callTool(serverName: String, remoteName: String, args: JsonObject): ToolResult =
        withContext(Dispatchers.IO) {
            val server = settings.mcpServers.value.firstOrNull { it.name == serverName }
                ?: return@withContext ToolResult("خادم MCP غير موجود: $serverName", false)

            runCatching {
                val result = rpc(
                    serverName = server.name,
                    url = server.url,
                    headers = server.headers,
                    method = "tools/call",
                    params = buildJsonObject {
                        put("name", remoteName)
                        put("arguments", args)
                    }
                )
                val isError = result["isError"]?.jsonPrimitive?.contentOrNull == "true"
                val text = extractContentText(result)
                ToolResult(text, !isError)
            }.getOrElse {
                ToolResult("فشل استدعاء MCP: ${it.message}", false)
            }
        }

    private fun extractContentText(result: JsonObject): String {
        val content = result["content"] ?: return result.toString()
        val array = runCatching { content.jsonArray }.getOrNull() ?: return content.toString()
        val lines = array.mapNotNull { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull el.toString()
            obj["text"]?.jsonPrimitive?.contentOrNull ?: obj.toString()
        }
        return if (lines.isEmpty()) result.toString() else lines.joinToString("\n")
    }

    private fun sendNotification(server: McpServerConfig, method: String) {
        val httpUrl = server.url.toHttpUrlOrNull() ?: return
        val payload = json.encodeToString(
            JsonRpcNotification.serializer(),
            JsonRpcNotification(method = method)
        )
        val builder = Request.Builder()
            .url(httpUrl)
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Accept", "application/json, text/event-stream")
            .header("Content-Type", "application/json")
        server.headers.forEach { (k, v) -> builder.header(k, v) }
        sessions[server.name]?.let { builder.header("Mcp-Session-Id", it) }
        runCatching { client.newCall(builder.build()).execute().close() }
    }

    private suspend fun rpc(
        serverName: String,
        url: String,
        headers: Map<String, String>,
        method: String,
        params: JsonObject
    ): JsonObject {
        val httpUrl = url.toHttpUrlOrNull() ?: error("Invalid MCP URL: $url")
        val id = ids.incrementAndGet()
        val payload = json.encodeToString(
            JsonRpcRequest.serializer(),
            JsonRpcRequest(id = id, method = method, params = params)
        )
        val builder = Request.Builder()
            .url(httpUrl)
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Accept", "application/json, text/event-stream")
            .header("Content-Type", "application/json")
        headers.forEach { (k, v) -> builder.header(k, v) }
        sessions[serverName]?.let { builder.header("Mcp-Session-Id", it) }

        client.newCall(builder.build()).execute().use { response ->
            response.header("Mcp-Session-Id")?.let { sessions[serverName] = it }
            if (!response.isSuccessful) error("HTTP ${response.code}: ${response.message}")
            val body = response.body ?: error("empty body")
            val contentType = response.header("Content-Type").orEmpty()
            if (contentType.contains("text/event-stream")) {
                var found: JsonObject? = null
                var rpcError: String? = null
                SseReader(body.source()).forEachEvent { data ->
                    val obj = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull()
                        ?: return@forEachEvent true
                    if (obj["id"]?.jsonPrimitive?.contentOrNull == id.toString()) {
                        val resObj = obj["result"]?.let { runCatching { it.jsonObject }.getOrNull() }
                        if (resObj != null) {
                            found = resObj
                        } else {
                            rpcError = obj["error"]?.toString() ?: "rpc error"
                        }
                        return@forEachEvent false
                    }
                    true
                }
                rpcError?.let { error(it) }
                return found ?: error("no matching SSE response")
            }
            val obj = json.parseToJsonElement(body.string()).jsonObject
            obj["result"]?.let { return runCatching { it.jsonObject }.getOrElse { buildJsonObject { put("value", obj["result"]!!) } } }
            error(obj["error"]?.toString() ?: "rpc error")
        }
    }

    private fun sanitizeIdentifier(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9_-]"), "_").trim('_')
        return cleaned.ifEmpty { "item" }
    }
}
