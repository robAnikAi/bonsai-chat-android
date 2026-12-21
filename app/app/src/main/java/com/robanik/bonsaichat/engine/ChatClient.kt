package com.robanik.bonsaichat.engine

import com.robanik.bonsaichat.data.SamplingConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** Клиент OpenAI-совместимого API llama-server. */
class ChatClient(private val baseUrl: String) {

    data class Timings(
        val predictedPerSecond: Double = 0.0,
        val promptPerSecond: Double = 0.0,
        val predictedN: Int = 0,
        val promptN: Int = 0,
    )

    data class Delta(
        val content: String = "",
        val reasoning: String = "",
        val done: Boolean = false,
        val timings: Timings? = null,
    )

    data class ChatMessage(val role: String, val content: String)

    private val json = Json { ignoreUnknownKeys = true }

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // стриминг может идти долго
        .retryOnConnectionFailure(false)
        .build()

    fun streamChat(
        history: List<ChatMessage>,
        sampling: SamplingConfig,
        onStarted: () -> Unit = {},
    ): Flow<Delta> = flow {
        val payload = buildRequest(history, sampling, stream = true, maxTokens = sampling.maxTokens)
        val req = Request.Builder()
            .url("$baseUrl/v1/chat/completions")
            .post(json.encodeToString(JsonObject.serializer(), payload).toRequestBody(JSON))
            .build()
        val call = http.newCall(req)
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val body = resp.body?.string()?.take(600) ?: ""
                    throw IllegalStateException("HTTP ${resp.code}: $body")
                }
                onStarted()
                val source = resp.body?.source() ?: throw IllegalStateException("Пустой ответ сервера")
                var finished = false
                while (!finished) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty()) continue
                    if (data == "[DONE]") {
                        emit(Delta(done = true))
                        break
                    }
                    val obj = runCatching { json.parseToJsonElement(data) as? JsonObject }.getOrNull() ?: continue
                    val timings = obj["timings"]?.let { t -> parseTimings(t as? JsonObject) }
                    val err = obj["error"]
                    if (err != null && err !is JsonNull) {
                        throw IllegalStateException(err.toString().take(400))
                    }
                    var content = ""
                    var reasoning = ""
                    val choices = obj["choices"] as? JsonArray
                    val first = choices?.firstOrNull() as? JsonObject
                    val delta = first?.get("delta") as? JsonObject
                    if (delta != null) {
                        content = str(delta, "content")
                        reasoning = str(delta, "reasoning_content")
                        if (reasoning.isEmpty()) reasoning = str(delta, "reasoning")
                    }
                    val finish = str(first, "finish_reason")
                    if (content.isNotEmpty() || reasoning.isNotEmpty() || timings != null) {
                        emit(Delta(content = content, reasoning = reasoning, done = false, timings = timings))
                    }
                    if (finish != null && finish != "null" && finish.isNotEmpty()) {
                        finished = true
                    }
                }
            }
        } finally {
            call.cancel()
        }
    }.flowOn(Dispatchers.IO)

    /** Короткий замер скорости: фиксированный запрос, без thinking. */
    suspend fun benchmark(): Result<Timings> = kotlinx.coroutines.withContext(Dispatchers.IO) {
        try {
            val history = listOf(ChatMessage("user", "Count from 1 to 20, separated by commas."))
            val sampling = SamplingConfig(
                temperature = 0f, topP = 0.9f, topK = 20, minP = 0f, presencePenalty = 0f,
                thinking = false, reasoningEffort = "medium", maxTokens = 32,
            )
            val payload = buildRequest(history, sampling, stream = false, maxTokens = 32)
            val req = Request.Builder()
                .url("$baseUrl/v1/chat/completions")
                .post(json.encodeToString(JsonObject.serializer(), payload).toRequestBody(JSON))
                .build()
            val result = http.newCall(req).execute().use { resp ->
                val body = resp.body?.string() ?: ""
                if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}: ${body.take(300)}")
                val obj = json.parseToJsonElement(body) as? JsonObject
                    ?: throw IllegalStateException("Некорректный JSON")
                parseTimings(obj["timings"] as? JsonObject)
                    ?: throw IllegalStateException("Сервер не вернул timings")
            }
            Result.success(result)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun buildRequest(
        history: List<ChatMessage>,
        sampling: SamplingConfig,
        stream: Boolean,
        maxTokens: Int,
    ): JsonObject {
        val messages = buildJsonArray {
            if (sampling.systemPrompt.isNotBlank()) {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", sampling.systemPrompt)
                })
            }
            history.forEach { m ->
                add(buildJsonObject {
                    put("role", m.role)
                    put("content", m.content)
                })
            }
        }
        return buildJsonObject {
            put("model", "bonsai")
            put("messages", messages)
            put("stream", stream)
            put("temperature", sampling.temperature.toDouble())
            put("top_p", sampling.topP.toDouble())
            put("top_k", sampling.topK)
            put("min_p", sampling.minP.toDouble())
            put("presence_penalty", sampling.presencePenalty.toDouble())
            put("repeat_penalty", 1.0)
            put("max_tokens", maxTokens)
            put("cache_prompt", true)
            put("chat_template_kwargs", buildJsonObject {
                put("enable_thinking", sampling.thinking)
                if (sampling.thinking) put("reasoning_effort", sampling.reasoningEffort)
            })
        }
    }

    private fun parseTimings(t: JsonObject?): Timings? {
        if (t == null) return null
        val tg = t["predicted_per_second"]?.let { (it as? JsonPrimitive)?.doubleOrNull } ?: 0.0
        val pp = t["prompt_per_second"]?.let { (it as? JsonPrimitive)?.doubleOrNull } ?: 0.0
        val pn = t["predicted_n"]?.let { (it as? JsonPrimitive)?.intOrNull } ?: 0
        val prn = t["prompt_n"]?.let { (it as? JsonPrimitive)?.intOrNull } ?: 0
        if (tg == 0.0 && pp == 0.0) return null
        return Timings(predictedPerSecond = tg, promptPerSecond = pp, predictedN = pn, promptN = prn)
    }

    private fun str(o: JsonObject?, key: String): String {
        val v = o?.get(key) as? JsonPrimitive ?: return ""
        return v.contentOrNull ?: ""
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
    }
}
