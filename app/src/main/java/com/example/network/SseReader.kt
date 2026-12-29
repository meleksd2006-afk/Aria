package com.example.network

import okio.BufferedSource

/**
 * Lightweight SSE reader operating directly on an OkHttp BufferedSource.
 * Fixed PDF compile error by marking `forEachEvent` and `onEvent` suspend so callers can emit
 * to coroutine Flows and check cancellation directly inside the callback.
 */
class SseReader(private val source: BufferedSource) {
    suspend fun forEachEvent(onEvent: suspend (String) -> Boolean) {
        val dataBuffer = StringBuilder()

        suspend fun flush(): Boolean {
            if (dataBuffer.isEmpty()) return true
            val payload = dataBuffer.toString().trim()
            dataBuffer.clear()
            if (payload.isEmpty()) return true
            if (payload == "[DONE]") return false
            return onEvent(payload)
        }

        while (!source.exhausted()) {
            val line = source.readUtf8Line() ?: break
            when {
                line.isEmpty() -> {
                    if (!flush()) return
                }
                line.startsWith(":") -> continue
                line.startsWith("data:") -> {
                    val value = line.removePrefix("data:").let {
                        if (it.startsWith(" ")) it.substring(1) else it
                    }
                    if (value.trim() == "[DONE]") {
                        if (dataBuffer.isNotEmpty() && !flush()) return
                        return
                    }
                    if (dataBuffer.isNotEmpty()) dataBuffer.append('\n')
                    dataBuffer.append(value)
                }
            }
        }
        flush()
    }
}
