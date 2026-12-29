package com.example.data.chat

import com.example.domain.model.ChatMessage
import com.example.domain.model.StepStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Thread-safe chat history store.
 * Fixes PDF bugs:
 * - Mutates `_messages` (not read-only `messages` StateFlow!) using atomic `update`.
 * - Persists asynchronously on Dispatchers.IO with a Mutex and atomic temp-file swap.
 */
class ChatRepository(private val dir: File) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val file: File
        get() {
            if (!dir.exists()) dir.mkdirs()
            return File(dir, "current.json")
        }

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val persistMutex = Mutex()
    private val loadMutex = Mutex()
    @Volatile private var loaded = false

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    suspend fun load() = withContext(Dispatchers.IO) {
        loadMutex.withLock {
            if (loaded) return@withContext
            val target = file
            if (target.exists()) {
                runCatching {
                    _messages.value = json.decodeFromString<List<ChatMessage>>(target.readText())
                }
            }
            loaded = true
        }
    }

    fun append(message: ChatMessage) {
        _messages.update { it + message }
        schedulePersist()
    }

    fun update(id: String, transform: (ChatMessage) -> ChatMessage, persist: Boolean = true) {
        _messages.update { list ->
            list.map { if (it.id == id) transform(it) else it }
        }
        if (persist) schedulePersist()
    }

    fun appendContent(id: String, chunk: String) {
        _messages.update { list ->
            list.map { if (it.id == id) it.copy(content = it.content + chunk) else it }
        }
    }

    fun setError(id: String, error: String) {
        update(id, { it.copy(error = error) }, persist = true)
    }

    fun setStepStatus(messageId: String, stepId: String, status: StepStatus, output: String? = null) {
        update(
            id = messageId,
            transform = { msg ->
                msg.copy(steps = msg.steps.map {
                    if (it.id == stepId) it.copy(status = status, output = output ?: it.output) else it
                })
            },
            persist = true
        )
    }

    fun flushPersist() {
        schedulePersist()
    }

    fun history(): List<ChatMessage> = _messages.value

    fun clear() {
        _messages.value = emptyList()
        schedulePersist()
    }

    private fun schedulePersist() {
        val snapshot = _messages.value
        ioScope.launch {
            persistMutex.withLock {
                runCatching {
                    val target = file
                    val tmp = File(dir, "current.json.tmp")
                    tmp.writeText(json.encodeToString(snapshot))
                    if (!tmp.renameTo(target)) {
                        tmp.copyTo(target, overwrite = true)
                        tmp.delete()
                    }
                }
            }
        }
    }
}
