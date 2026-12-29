package com.example.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

@Serializable
data class WireMessage(
    val role: String,
    val content: String? = null,
    @SerialName("tool_calls") val toolCalls: List<WireToolCall>? = null,
    @SerialName("tool_call_id") val toolCallId: String? = null,
    val name: String? = null
)

@Serializable
data class WireToolCall(
    val id: String,
    val type: String = "function",
    val function: WireFunction
)

@Serializable
data class WireFunction(val name: String, val arguments: String)

@Serializable
data class WireTool(val type: String = "function", val function: WireFunctionDef)

@Serializable
data class WireFunctionDef(
    val name: String,
    val description: String,
    val parameters: JsonObject
)

@Serializable
data class ChatRequest(
    val model: String,
    val messages: List<WireMessage>,
    val stream: Boolean = true,
    val tools: List<WireTool>? = null,
    @SerialName("tool_choice") val toolChoice: String? = null,
    val temperature: Double? = null,
    @SerialName("max_tokens") val maxTokens: Int? = null
)

@Serializable
data class StreamChunk(
    val choices: List<StreamChoice> = emptyList(),
    val error: ApiError? = null
)

@Serializable
data class ApiError(val message: String = "unknown", val type: String? = null)

@Serializable
data class StreamChoice(
    val delta: Delta = Delta(),
    @SerialName("finish_reason") val finishReason: String? = null
)

@Serializable
data class Delta(
    val content: String? = null,
    @SerialName("tool_calls") val toolCalls: List<ToolCallDelta>? = null
)

@Serializable
data class ToolCallDelta(
    val index: Int = 0,
    val id: String? = null,
    val function: FunctionDelta? = null
)

@Serializable
data class FunctionDelta(val name: String? = null, val arguments: String? = null)

@Serializable
data class JsonRpcRequest(
    val jsonrpc: String = "2.0",
    val id: Long,
    val method: String,
    val params: JsonElement? = null
)

@Serializable
data class JsonRpcNotification(
    val jsonrpc: String = "2.0",
    val method: String,
    val params: JsonElement? = null
)
