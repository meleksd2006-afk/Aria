package com.example.ui.chat

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.di.AppGraph
import com.example.domain.agent.AgentEvent
import com.example.domain.agent.AgentRunner
import com.example.domain.model.ChatMessage
import com.example.domain.model.Role
import com.example.domain.policy.Decision
import com.example.root.RootStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

class ChatViewModel(app: Application) : AndroidViewModel(app) {

    private val graph = AppGraph.get()
    private var job: Job? = null

    val messages: StateFlow<List<ChatMessage>> = graph.chat.messages
    val pending = graph.gate.pending
    val rootStatus: StateFlow<RootStatus> = graph.root.status
    val accessibilityConnected: StateFlow<Boolean> = graph.screen.isConnected
    val mcpEnabled: StateFlow<Boolean> = graph.settings.mcpEnabled
    val mcpToolCount: StateFlow<Int> = graph.mcpToolCount

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    init {
        viewModelScope.launch { graph.chat.load() }
        viewModelScope.launch { graph.root.probe() }
        if (graph.settings.mcpEnabled.value && graph.settings.mcpServers.value.isNotEmpty()) {
            viewModelScope.launch { graph.syncMcpTools() }
        }
    }

    fun send(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _running.value) return

        _error.value = null
        graph.chat.append(
            ChatMessage(id = UUID.randomUUID().toString(), role = Role.USER, content = trimmed)
        )

        _running.value = true
        val runner = AgentRunner(
            api = graph.api,
            tools = graph.tools,
            gate = graph.gate,
            memory = graph.memory,
            chat = graph.chat,
            settings = graph.settings
        )

        job = viewModelScope.launch {
            try {
                runner.run().collect { event ->
                    when (event) {
                        is AgentEvent.Failed -> _error.value = event.reason
                        else -> Unit // AgentRunner keeps ChatRepository as the single source of truth
                    }
                }
            } catch (_: CancellationException) {
                // User stopped execution cleanly.
            } catch (e: Throwable) {
                _error.value = e.message ?: e.javaClass.simpleName
            } finally {
                graph.chat.flushPersist()
                _running.value = false
            }
        }
    }

    fun stop() {
        graph.gate.cancelPending()
        job?.cancel()
        job = null
        _running.value = false
    }

    fun clearError() {
        _error.value = null
    }

    fun approve() = graph.gate.resolve(Decision.Approve)
    fun approveAlways() = graph.gate.resolve(Decision.ApproveAlways)
    fun reject() = graph.gate.resolve(Decision.Reject)

    fun clear() {
        stop()
        _error.value = null
        graph.chat.clear()
    }

    fun recheckRoot() {
        viewModelScope.launch { graph.root.probe() }
    }
}
