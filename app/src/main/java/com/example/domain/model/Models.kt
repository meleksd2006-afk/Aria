package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class Role { SYSTEM, USER, ASSISTANT, TOOL }

@Serializable
enum class Risk { READ_ONLY, MUTATING, DESTRUCTIVE }

@Serializable
enum class StepStatus { QUEUED, RUNNING, AWAITING_APPROVAL, OK, FAILED, REJECTED }

@Serializable
data class ExecutionStep(
    val id: String,
    val title: String,
    val detail: String? = null,
    val risk: Risk = Risk.READ_ONLY,
    val status: StepStatus = StepStatus.QUEUED,
    val output: String? = null
)

@Serializable
data class ToolCallRef(
    val id: String,
    val name: String,
    val arguments: String
)

@Serializable
data class ChatMessage(
    val id: String,
    val role: Role,
    val content: String = "",
    val toolCalls: List<ToolCallRef> = emptyList(),
    val toolCallId: String? = null,
    val steps: List<ExecutionStep> = emptyList(),
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
data class ToolSpec(
    val name: String,
    val description: String,
    val parameters: String // JSON Schema as raw string
)

data class ToolResult(
    val content: String,
    val ok: Boolean
)

data class ApprovalSpec(
    val title: String,
    val detail: String,
    val risk: Risk,
    val preview: String? = null
)

@Serializable
enum class MemoryFile(val fileName: String) {
    USER("USER.md"),
    AGENT("AGENT.md")
}

data class MemorySnapshot(val user: String, val agent: String)

@Serializable
data class McpServerConfig(
    val name: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val enabled: Boolean = true
)
