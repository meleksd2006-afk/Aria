package com.example.network

import com.example.data.prefs.SettingsStore
import com.example.network.dto.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalSerializationApi::class)
class OpenAiClient(private val settings: SettingsStore) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }
    private val client = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).writeTimeout(30, TimeUnit.SECONDS).retryOnConnectionFailure(true).build()

    private fun optimizePayload(rawJson: String, isGemini: Boolean): String = runCatching {
        val root = json.parseToJsonElement(rawJson).jsonObject.toMutableMap()
        val messages = root["messages"]?.jsonArray ?: return rawJson
        val trimmed = if (messages.size > 16) {
            val tail = messages.takeLast(14).toMutableList()
            while (tail.isNotEmpty() && tail.first().jsonObject["role"]?.jsonPrimitive?.contentOrNull != "user") tail.removeAt(0)
            listOf(messages.first()) + tail
        } else messages.toList()

        val processed = trimmed.map { elem ->
            val obj = elem.jsonObject.toMutableMap()
            if (obj["role"]?.jsonPrimitive?.contentOrNull == "tool") {
                val c = obj["content"]?.jsonPrimitive?.contentOrNull
                if (c != null && c.length > 3000) obj["content"] = JsonPrimitive(c.take(3000) + "\n...[تم الاختصار]")
            }
            if (isGemini) obj["tool_calls"]?.jsonArray?.let { tcs ->
                obj["tool_calls"] = JsonArray(tcs.map { tc ->
                    val tcObj = tc.jsonObject.toMutableMap()
                    if (!tcObj.containsKey("extra_content")) tcObj["extra_content"] = buildJsonObject {
                        put("google", buildJsonObject { put("thought_signature", JsonPrimitive("skip_thought_signature_validator")) })
                    }
                    JsonObject(tcObj)
                })
            }
            JsonObject(obj)
        }

        val finalMsgs = mutableListOf<JsonObject>()
        for (msg in processed) {
            val role = msg["role"]?.jsonPrimitive?.contentOrNull
            val prev = finalMsgs.lastOrNull()
            if (isGemini && role == "assistant" && prev?.get("role")?.jsonPrimitive?.contentOrNull == "assistant") {
                val merged = prev.toMutableMap()
                val c1 = prev["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val c2 = msg["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (c2.isNotEmpty()) merged["content"] = JsonPrimitive((c1 + "\n" + c2).trim())
                val t1 = prev["tool_calls"]?.jsonArray.orEmpty()
                val t2 = msg["tool_calls"]?.jsonArray.orEmpty()
                if (t1.isNotEmpty() || t2.isNotEmpty()) merged["tool_calls"] = JsonArray(t1 + t2)
                finalMsgs[finalMsgs.lastIndex] = JsonObject(merged)
            } else {
                finalMsgs.add(msg)
            }
        }

        root["messages"] = JsonArray(finalMsgs)
        JsonObject(root).toString()
    }.getOrDefault(rawJson)

    fun stream(request: ChatRequest): Flow<StreamEvent> = flow {
        val baseUrl = settings.baseUrl.value.trim().trimEnd('/')
        if (baseUrl.isBlank()) { emit(StreamEvent.Failure("رابط Base URL غير مضبوط")); return@flow }
        val httpUrl = "$baseUrl/chat/completions".toHttpUrlOrNull()
        if (httpUrl == null) { emit(StreamEvent.Failure("رابط غير صالح: $baseUrl")); return@flow }
        val key = settings.apiKey.value.trim()
        if (key.isEmpty() && httpUrl.host.endsWith("openai.com", true)) { emit(StreamEvent.Failure("مفتاح API غير مضبوط")); return@flow }

        val finalPayload = optimizePayload(json.encodeToString(ChatRequest.serializer(), request), httpUrl.host.contains("googleapis.com", true))
        var attempt = 0
        while (attempt <= 3) {
            val req = Request.Builder().url(httpUrl).post(finalPayload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Accept", "text/event-stream").header("Content-Type", "application/json")
                .apply { if (key.isNotEmpty()) header("Authorization", "Bearer $key") }.build()
            val call = client.newCall(req)
            val cancelHandle = currentCoroutineContext().job.invokeOnCompletion { call.cancel() }
            var retryDelayMs = 0L
            try {
                call.execute().use { res ->
                    if (!res.isSuccessful) {
                        val err = res.body?.string()?.take(2000).orEmpty()
                        if ((res.code == 429 || res.code == 503) && attempt < 3) {
                            val sec = Regex("retry in ([0-9.]+)s", RegexOption.IGNORE_CASE).find(err)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
                            retryDelayMs = if (sec != null) ((sec + 2.0) * 1000).toLong().coerceAtMost(65_000L) else if (res.code == 429) 20_000L else 4_000L
                            emit(StreamEvent.Text("\n⏳ الخادم مشغول (${res.code})، انتظار ${retryDelayMs / 1000} ثانية...\n"))
                        } else {
                            emit(StreamEvent.Failure("HTTP ${res.code}: ${err.ifBlank { res.message }}")); return@flow
                        }
                    } else {
                        val source = res.body?.source() ?: run { emit(StreamEvent.Failure("استجابة فارغة")); return@flow }
                        val ctx = currentCoroutineContext()
                        SseReader(source).forEachEvent { raw ->
                            if (!ctx.isActive) return@forEachEvent false
                            val chunk = runCatching { json.decodeFromString(StreamChunk.serializer(), raw) }.getOrNull() ?: return@forEachEvent true
                            chunk.error?.let { emit(StreamEvent.Failure(it.message)); return@forEachEvent false }
                            val delta = chunk.choices.firstOrNull()?.delta ?: return@forEachEvent true
                            delta.content?.takeIf { it.isNotEmpty() }?.let { emit(StreamEvent.Text(it)) }
                            delta.toolCalls?.forEach { tc ->
                                val id = tc.id.orEmpty(); val name = tc.function?.name.orEmpty()
                                if (id.isNotEmpty() || name.isNotEmpty()) emit(StreamEvent.ToolCallStart(tc.index, id, name))
                                tc.function?.arguments?.takeIf { it.isNotEmpty() }?.let { emit(StreamEvent.ToolCallArgs(tc.index, it)) }
                            }
                            true
                        }
                        emit(StreamEvent.Done); return@flow
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: IOException) {
                if (!currentCoroutineContext().isActive) throw CancellationException("Cancelled", e)
                emit(StreamEvent.Failure("خطأ اتصال بالشبكة: ${e.message ?: "تعذر الوصول للخادم"}")); return@flow
            } catch (e: Exception) { emit(StreamEvent.Failure("خطأ غير متوقع: ${e.message ?: e.javaClass.simpleName}")); return@flow }
            finally { cancelHandle.dispose() }
            attempt++; delay(retryDelayMs)
        }
    }.flowOn(Dispatchers.IO)
}
