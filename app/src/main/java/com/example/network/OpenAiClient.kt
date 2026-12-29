package com.example.network

import com.example.data.prefs.SettingsStore
import com.example.network.dto.ChatRequest
import com.example.network.dto.StreamChunk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Streaming OpenAI-compatible chat completions client.
 * Fixes PDF bugs:
 * - Removes duplicate `flow` import.
 * - Cancels the active OkHttp Call immediately when the collecting coroutine is cancelled.
 * - Validates Base URL before building the request.
 * - Allows blank API key for local LAN endpoints (Ollama, llama.cpp, LM Studio).
 * - Uses `explicitNulls = false` so servers don't choke on null optional fields.
 */
@OptIn(ExperimentalSerializationApi::class)
class OpenAiClient(private val settings: SettingsStore) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // long-lived SSE
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    fun stream(request: ChatRequest): Flow<StreamEvent> = flow {
        val baseUrl = settings.baseUrl.value.trim().trimEnd('/')
        if (baseUrl.isBlank()) {
            emit(StreamEvent.Failure("رابط Base URL غير مضبوط — افتح الإعدادات"))
            return@flow
        }
        val endpoint = "$baseUrl/chat/completions"
        val httpUrl = endpoint.toHttpUrlOrNull()
        if (httpUrl == null) {
            emit(StreamEvent.Failure("رابط غير صالح: $baseUrl"))
            return@flow
        }

        val key = settings.apiKey.value.trim()
        val isOpenAiCloud = httpUrl.host.endsWith("openai.com", ignoreCase = true)
        if (key.isEmpty() && isOpenAiCloud) {
            emit(StreamEvent.Failure("مفتاح API غير مضبوط — افتح الإعدادات لإدخاله"))
            return@flow
        }

        val payload = json.encodeToString(ChatRequest.serializer(), request)
            .toRequestBody("application/json; charset=utf-8".toMediaType())

        val reqBuilder = Request.Builder()
            .url(httpUrl)
            .post(payload)
            .header("Accept", "text/event-stream")
            .header("Content-Type", "application/json")
        if (key.isNotEmpty()) {
            reqBuilder.header("Authorization", "Bearer $key")
        }

        val call = client.newCall(reqBuilder.build())
        val cancelHandle = currentCoroutineContext().job.invokeOnCompletion {
            call.cancel()
        }

        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val err = response.body?.string()?.take(2000).orEmpty()
                    emit(StreamEvent.Failure("HTTP ${response.code}: ${err.ifBlank { response.message }}"))
                    return@flow
                }
                val source = response.body?.source()
                if (source == null) {
                    emit(StreamEvent.Failure("استجابة فارغة من الخادم"))
                    return@flow
                }
                val ctx = currentCoroutineContext()
                SseReader(source).forEachEvent { raw ->
                    if (!ctx.isActive) return@forEachEvent false
                    val chunk = runCatching {
                        json.decodeFromString(StreamChunk.serializer(), raw)
                    }.getOrNull() ?: return@forEachEvent true

                    chunk.error?.let {
                        emit(StreamEvent.Failure(it.message))
                        return@forEachEvent false
                    }
                    val delta = chunk.choices.firstOrNull()?.delta ?: return@forEachEvent true
                    delta.content?.takeIf { it.isNotEmpty() }?.let {
                        emit(StreamEvent.Text(it))
                    }
                    delta.toolCalls?.forEach { tc ->
                        val id = tc.id.orEmpty()
                        val name = tc.function?.name.orEmpty()
                        if (id.isNotEmpty() || name.isNotEmpty()) {
                            emit(StreamEvent.ToolCallStart(tc.index, id, name))
                        }
                        tc.function?.arguments?.takeIf { it.isNotEmpty() }?.let {
                            emit(StreamEvent.ToolCallArgs(tc.index, it))
                        }
                    }
                    true
                }
                emit(StreamEvent.Done)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            if (!currentCoroutineContext().isActive) {
                throw CancellationException("Stream cancelled", e)
            }
            emit(StreamEvent.Failure("خطأ اتصال بالشبكة: ${e.message ?: "تعذر الوصول للخادم"}"))
        } catch (e: Exception) {
            emit(StreamEvent.Failure("خطأ غير متوقع: ${e.message ?: e.javaClass.simpleName}"))
        } finally {
            cancelHandle.dispose()
        }
    }.flowOn(Dispatchers.IO)
}
