package com.example.network

import com.example.data.prefs.SettingsStore
import com.example.network.dto.ChatRequest
import com.example.network.dto.StreamChunk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
import java.io.IOException
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalSerializationApi::class)
class OpenAiClient(private val settings: SettingsStore) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private fun optimizePayload(rawJson: String, isGemini: Boolean): String {
        return runCatching {
            val root = json.parseToJsonElement(rawJson).jsonObject.toMutableMap()
            val messages = root["messages"]?.jsonArray ?: return rawJson

            // 1. تقليص عدد الرسائل المحفوظة في الذاكرة لتجنب تجاوز حد التوكنات (أول رسالة نظام + آخر 12 رسالة)
            val trimmedList = if (messages.size > 14) {
                listOf(messages.first()) + messages.takeLast(12)
            } else {
                messages.toList()
            }

            val updatedMessages = trimmedList.map { msgElem ->
                val msgObj = msgElem.jsonObject.toMutableMap()
                val role = msgObj["role"]?.jsonPrimitive?.contentOrNull

                // 2. قص مخرجات الأوامر الطويلة جداً (مثل getprop) إلى 3000 حرف كحد أقصى
                if (role == "tool") {
                    val content = msgObj["content"]?.jsonPrimitive?.contentOrNull
                    if (content != null && content.length > 3000) {
                        msgObj["content"] = JsonPrimitive(
                            content.take(3000) + "\n... [تم اختصار باقي المخرجات لتوفير الحصة]"
                        )
                    }
                }

                // 3. إضافة توقيع Gemini المطلوب لاستدعاء الأدوات
                if (isGemini) {
                    val toolCalls = msgObj["tool_calls"]?.jsonArray
                    if (toolCalls != null) {
                        val updatedToolCalls = toolCalls.map { tcElem ->
                            val tcObj = tcElem.jsonObject.toMutableMap()
                            if (!tcObj.containsKey("extra_content")) {
                                tcObj["extra_content"] = buildJsonObject {
                                    put("google", buildJsonObject {
                                        put("thought_signature", JsonPrimitive("skip_thought_signature_validator"))
                                    })
                                }
                            }
                            JsonObject(tcObj)
                        }
                        msgObj["tool_calls"] = JsonArray(updatedToolCalls)
                    }
                }
                JsonObject(msgObj)
            }

            root["messages"] = JsonArray(updatedMessages)
            JsonObject(root).toString()
        }.getOrDefault(rawJson)
    }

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

        val isGemini = httpUrl.host.contains("googleapis.com", ignoreCase = true)
        val rawPayload = json.encodeToString(ChatRequest.serializer(), request)
        val finalPayload = optimizePayload(rawPayload, isGemini)

        val maxRetries = 3
        var attempt = 0

        while (attempt <= maxRetries) {
            val payload = finalPayload.toRequestBody("application/json; charset=utf-8".toMediaType())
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

            var shouldRetry = false
            var retryDelayMs = 5000L

            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) {
                        val err = response.body?.string()?.take(2000).orEmpty()
                        // إعادة المحاولة تلقائياً عند ضغط السيرفر (503) أو تجاوز حد الدقيقة (429)
                        if ((response.code == 429 || response.code == 503) && attempt < maxRetries) {
                            shouldRetry = true
                            val retryMatch = Regex("retry in ([0-9.]+)s", RegexOption.IGNORE_CASE).find(err)
                            val parsedSec = retryMatch?.groupValues?.getOrNull(1)?.toDoubleOrNull()
                            retryDelayMs = if (parsedSec != null) {
                                ((parsedSec + 2.0) * 1000).toLong().coerceAtMost(65_000L)
                            } else if (response.code == 429) {
                                20_000L
                            } else {
                                4_000L
                            }
                            emit(StreamEvent.Text("\n⏳ الخادم مشغول (${response.code})، جاري الانتظار ${retryDelayMs / 1000} ثانية وإعادة المحاولة تلقائياً...\n"))
                        } else {
                            emit(StreamEvent.Failure("HTTP ${response.code}: ${err.ifBlank { response.message }}"))
                            return@flow
                        }
                    } else {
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
                        return@flow
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                if (!currentCoroutineContext().isActive) {
                    throw CancellationException("Stream cancelled", e)
                }
                emit(StreamEvent.Failure("خطأ اتصال بالشبكة: ${e.message ?: "تعذر الوصول للخادم"}"))
                return@flow
            } catch (e: Exception) {
                emit(StreamEvent.Failure("خطأ غير متوقع: ${e.message ?: e.javaClass.simpleName}"))
                return@flow
            } finally {
                cancelHandle.dispose()
