package com.example.domain.agent

import com.example.data.chat.ChatRepository
import com.example.data.memory.MemoryStore
import com.example.data.prefs.SettingsStore
import com.example.domain.model.ChatMessage
import com.example.domain.model.ExecutionStep
import com.example.domain.model.Risk
import com.example.domain.model.Role
import com.example.domain.model.StepStatus
import com.example.domain.model.ToolCallRef
import com.example.domain.model.ToolResult
import com.example.domain.policy.ApprovalGate
import com.example.domain.policy.Decision
import com.example.domain.tool.ToolRegistry
import com.example.network.OpenAiClient
import com.example.network.StreamEvent
import com.example.network.dto.ChatRequest
import com.example.network.dto.WireFunction
import com.example.network.dto.WireFunctionDef
import com.example.network.dto.WireMessage
import com.example.network.dto.WireTool
import com.example.network.dto.WireToolCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.util.UUID

sealed interface AgentEvent {
    data class AssistantStart(val messageId: String) : AgentEvent
    data class Text(val messageId: String, val chunk: String) : AgentEvent
    data class StepQueued(val messageId: String, val step: ExecutionStep) : AgentEvent
    data class StepState(
        val messageId: String,
        val stepId: String,
        val status: StepStatus,
        val output: String?
    ) : AgentEvent
    data class Finished(val messageId: String) : AgentEvent
    data class Failed(val messageId: String, val reason: String) : AgentEvent
}

/**
 * Multi-step agent loop orchestrating LLM streaming, tool approvals, execution, and persistence.
 * Fixes PDF bugs:
 * - Correct `kotlinx.coroutines.flow.channelFlow` import.
 * - Appends the assistant ChatMessage to ChatRepository BEFORE streaming updates.
 * - Updates `lastId` every iteration so max-iterations error targets the real message.
 * - Only overwrites accumulated ToolCall id/name when non-blank.
 * - Surfaces malformed JSON tool arguments instead of silently invoking with `{}`.
 * - Marks pending/running steps cancelled cleanly on stop/CancellationException.
 */
class AgentRunner(
    private val api: OpenAiClient,
    private val tools: ToolRegistry,
    private val gate: ApprovalGate,
    private val memory: MemoryStore,
    private val chat: ChatRepository,
    private val settings: SettingsStore
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun run(): Flow<AgentEvent> = channelFlow {
        val maxIterations = settings.maxIterations.value.coerceIn(1, 30)
        var iterations = 0
        var lastAssistantId = ""

        while (iterations < maxIterations) {
            iterations++
            val assistantId = UUID.randomUUID().toString()
            lastAssistantId = assistantId

            chat.append(ChatMessage(id = assistantId, role = Role.ASSISTANT, content = ""))
            send(AgentEvent.AssistantStart(assistantId))

            val toolAccumulator = mutableMapOf<Int, MutableToolCall>()
            val textBuffer = StringBuilder()
            var failed: String? = null
            val request = buildRequest()

            api.stream(request).collect { event ->
                when (event) {
                    is StreamEvent.Text -> {
                        textBuffer.append(event.chunk)
                        chat.appendContent(assistantId, event.chunk)
                        send(AgentEvent.Text(assistantId, event.chunk))
                    }
                    is StreamEvent.ToolCallStart -> {
                        toolAccumulator.getOrPut(event.index) { MutableToolCall() }.apply {
                            if (event.id.isNotBlank()) id = event.id
                            if (event.name.isNotBlank()) name = event.name
                        }
                    }
                    is StreamEvent.ToolCallArgs -> {
                        toolAccumulator.getOrPut(event.index) { MutableToolCall() }
                            .args.append(event.chunk)
                    }
                    is StreamEvent.Failure -> failed = event.message
                    StreamEvent.Done -> Unit
                }
            }

            failed?.let { reason ->
                chat.setError(assistantId, reason)
                send(AgentEvent.Failed(assistantId, reason))
                return@channelFlow
            }

            val calls = toolAccumulator.toSortedMap().values
                .filter { it.id.isNotBlank() && it.name.isNotBlank() }
                .map { ToolCallRef(it.id, it.name, it.args.toString()) }

            val finalText = textBuffer.toString()
            chat.update(assistantId, { it.copy(content = finalText, toolCalls = calls) })

            if (calls.isEmpty()) {
                send(AgentEvent.Finished(assistantId))
                return@channelFlow
            }

            val includeRemote = settings.mcpEnabled.value
            for (call in calls) {
                val stepId = UUID.randomUUID().toString()
                val tool = tools.get(call.name, includeRemote = includeRemote)

                val parsedArgsResult = if (call.arguments.isBlank()) {
                    Result.success(JsonObject(emptyMap()))
                } else {
                    runCatching { json.parseToJsonElement(call.arguments).jsonObject }
                }

                val argsObj = parsedArgsResult.getOrNull()
                val approvalSpec = if (argsObj != null) tool?.approval(argsObj) else null

                val step = ExecutionStep(
                    id = stepId,
                    title = call.name,
                    detail = approvalSpec?.detail ?: call.arguments.ifBlank { "{}" },
                    risk = approvalSpec?.risk ?: Risk.READ_ONLY,
                    status = if (approvalSpec != null) StepStatus.AWAITING_APPROVAL else StepStatus.RUNNING
                )

                chat.update(assistantId, { it.copy(steps = it.steps + step) })
                send(AgentEvent.StepQueued(assistantId, step))

                if (tool == null) {
                    val msg = "أداة غير معروفة: ${call.name}"
                    chat.setStepStatus(assistantId, stepId, StepStatus.FAILED, msg)
                    send(AgentEvent.StepState(assistantId, stepId, StepStatus.FAILED, msg))
                    appendToolResult(call.id, msg)
                    continue
                }

                if (argsObj == null) {
                    val msg = "وسائط JSON غير صالحة للأداة ${call.name}: ${parsedArgsResult.exceptionOrNull()?.message}"
                    chat.setStepStatus(assistantId, stepId, StepStatus.FAILED, msg)
                    send(AgentEvent.StepState(assistantId, stepId, StepStatus.FAILED, msg))
                    appendToolResult(call.id, msg)
                    continue
                }

                if (approvalSpec != null) {
                    val decision = try {
                        gate.request(call.name, approvalSpec)
                    } catch (e: CancellationException) {
                        chat.setStepStatus(assistantId, stepId, StepStatus.REJECTED, "أُلغي بواسطة المستخدم")
                        throw e
                    }
                    if (decision == Decision.Reject) {
                        val msg = "رفض المستخدم التنفيذ"
                        chat.setStepStatus(assistantId, stepId, StepStatus.REJECTED, msg)
                        send(AgentEvent.StepState(assistantId, stepId, StepStatus.REJECTED, msg))
                        appendToolResult(call.id, msg)
                        continue
                    }
                    chat.setStepStatus(assistantId, stepId, StepStatus.RUNNING)
                    send(AgentEvent.StepState(assistantId, stepId, StepStatus.RUNNING, null))
                }

                val result = try {
                    tool.run(argsObj)
                } catch (e: CancellationException) {
                    chat.setStepStatus(assistantId, stepId, StepStatus.FAILED, "أُلغي التنفيذ")
                    throw e
                } catch (e: Throwable) {
                    ToolResult("خطأ: ${e.message ?: e.javaClass.simpleName}", false)
                }

                val status = if (result.ok) StepStatus.OK else StepStatus.FAILED
                val clipped = result.content.take(6000)
                chat.setStepStatus(assistantId, stepId, status, clipped)
                send(AgentEvent.StepState(assistantId, stepId, status, clipped))
                appendToolResult(call.id, clipped)
            }
        }

        val limitMsg = "تجاوزت الحد الأقصى من الدورات ($maxIterations)"
        if (lastAssistantId.isNotEmpty()) {
            chat.setError(lastAssistantId, limitMsg)
        }
        send(AgentEvent.Failed(lastAssistantId, limitMsg))
    }

    private fun appendToolResult(callId: String, content: String) {
        chat.append(
            ChatMessage(
                id = UUID.randomUUID().toString(),
                role = Role.TOOL,
                content = content,
                toolCallId = callId
            )
        )
    }

    private suspend fun buildRequest(): ChatRequest {
        val snapshot = memory.snapshot()
        val wire = mutableListOf<WireMessage>()
        wire += WireMessage(role = "system", content = SystemPrompt.build(snapshot))

        for (m in chat.history()) {
            when (m.role) {
                Role.USER -> wire += WireMessage(role = "user", content = m.content)
                Role.ASSISTANT -> {
                    val hasCalls = m.toolCalls.isNotEmpty()
                    if (m.content.isNotBlank() || hasCalls) {
                        wire += WireMessage(
                            role = "assistant",
                            content = m.content.ifBlank { null },
                            toolCalls = m.toolCalls.takeIf { it.isNotEmpty() }?.map {
                                WireToolCall(it.id, function = WireFunction(it.name, it.arguments))
                            }
                        )
                    }
                }
                Role.TOOL -> wire += WireMessage(
                    role = "tool",
                    content = m.content,
                    toolCallId = m.toolCallId
                )
                Role.SYSTEM -> Unit
            }
        }

        val includeRemote = settings.mcpEnabled.value
        val specs = tools.specs(includeRemote = includeRemote).mapNotNull { spec ->
            val schema = runCatching { json.parseToJsonElement(spec.parameters).jsonObject }
                .getOrNull() ?: return@mapNotNull null
            WireTool(
                function = WireFunctionDef(
                    name = spec.name,
                    description = spec.description,
                    parameters = schema
                )
            )
        }

        return ChatRequest(
            model = settings.model.value.trim().ifBlank { "gpt-4o-mini" },
            messages = wire,
            tools = specs.takeIf { it.isNotEmpty() },
            toolChoice = if (specs.isNotEmpty()) "auto" else null,
            temperature = 0.2
        )
    }

    private class MutableToolCall {
        var id: String = ""
        var name: String = ""
        val args = StringBuilder()
    }
}
