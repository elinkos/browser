package com.example.services.ai

import com.example.common.AiProviderConfig
import com.example.common.LocalSecretCipher
import com.example.data.repository.isKeyOptional
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

@Serializable
data class AiChatMessage(
    val role: String, // "system" | "user" | "assistant"
    val content: String
)

@Serializable
data class SpeedReadResult(
    val summary: String = "",
    val keyPoints: List<String> = emptyList(),
    val followUps: List<String> = emptyList()
)

sealed class AiStreamEvent {
    data class Delta(val text: String) : AiStreamEvent()
    data object Done : AiStreamEvent()
    data class Error(val message: String) : AiStreamEvent()
}

class AiChatClient {

    private val json = Json { ignoreUnknownKeys = true }
    private val httpClient = com.example.common.SharedHttpClient.base.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    fun streamChat(
        provider: AiProviderConfig,
        messages: List<AiChatMessage>
    ): Flow<AiStreamEvent> = callbackFlow {
        val apiKey = LocalSecretCipher.decrypt(provider.encryptedApiKey)
        if (!provider.isKeyOptional() && apiKey.isBlank()) {
            trySend(AiStreamEvent.Error("请先在 AI 设置中填写 API Key"))
            close()
            return@callbackFlow
        }

        val trimmedHistory = messages.takeLast(12).map {
            it.copy(content = it.content.take(6000))
        }

        val payload = buildChatPayload(provider.model, trimmedHistory, stream = true)
        val url = normalizeChatCompletionsUrl(provider.baseUrl)
        val reqBuilder = Request.Builder()
            .url(url)
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Accept", "text/event-stream")
        if (apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer $apiKey")
        }

        val call = httpClient.newCall(reqBuilder.build())
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!call.isCanceled()) {
                    trySend(AiStreamEvent.Error(e.message ?: "网络请求失败"))
                }
                close()
            }

            override fun onResponse(call: Call, response: Response) {
                response.use { resp ->
                    if (!resp.isSuccessful) {
                        val errBody = runCatching { resp.body?.string().orEmpty().take(240) }.getOrDefault("")
                        trySend(AiStreamEvent.Error("HTTP ${resp.code}: $errBody"))
                        close()
                        return
                    }
                    val stream = resp.body?.byteStream()
                    if (stream == null) {
                        trySend(AiStreamEvent.Error("空响应"))
                        close()
                        return
                    }
                    val reader = BufferedReader(InputStreamReader(stream, Charsets.UTF_8))
                    try {
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            val trimmed = line?.trim().orEmpty()
                            if (!trimmed.startsWith("data:")) continue
                            val data = trimmed.removePrefix("data:").trim()
                            if (data == "[DONE]") {
                                trySend(AiStreamEvent.Done)
                                break
                            }
                            val delta = extractDelta(data)
                            if (!delta.isNullOrEmpty()) {
                                trySend(AiStreamEvent.Delta(delta))
                            }
                        }
                        trySend(AiStreamEvent.Done)
                    } catch (ex: Exception) {
                        if (!call.isCanceled()) {
                            trySend(AiStreamEvent.Error(ex.message ?: "流读取中断"))
                        }
                    } finally {
                        close()
                    }
                }
            }
        })

        awaitClose { call.cancel() }
    }

    suspend fun completeOnce(
        provider: AiProviderConfig,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        val apiKey = LocalSecretCipher.decrypt(provider.encryptedApiKey)
        if (!provider.isKeyOptional() && apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Missing API Key"))
        }
        val messages = listOf(
            AiChatMessage("system", systemPrompt),
            AiChatMessage("user", userPrompt.take(12_000))
        )
        val payload = buildChatPayload(provider.model, messages, stream = false, temperature = temperature)
        val reqBuilder = Request.Builder()
            .url(normalizeChatCompletionsUrl(provider.baseUrl))
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
        if (apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer $apiKey")
        }
        runCatching {
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    error("HTTP ${resp.code}: ${resp.body?.string()?.take(200).orEmpty()}")
                }
                val raw = resp.body?.string().orEmpty()
                val obj = json.parseToJsonElement(raw).jsonObject
                val choices = obj["choices"]?.jsonArray ?: error("Missing choices")
                val msg = choices.firstOrNull()?.jsonObject?.get("message")?.jsonObject
                msg?.get("content")?.jsonPrimitive?.content.orEmpty()
            }
        }
    }

    suspend fun testConnection(provider: AiProviderConfig): Result<String> = withContext(Dispatchers.IO) {
        completeOnce(provider, "You are CSCI Browser assistant.", "Reply with OK only.")
    }

    fun parseSpeedReadJson(raw: String): SpeedReadResult {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        return runCatching {
            json.decodeFromString<SpeedReadResult>(cleaned)
        }.getOrElse {
            SpeedReadResult(
                summary = raw.trim().take(600),
                keyPoints = emptyList(),
                followUps = listOf("这篇文章的核心结论是什么？", "有哪些值得注意的细节？")
            )
        }
    }

    private fun normalizeChatCompletionsUrl(baseUrl: String): String {
        val clean = baseUrl.trim().trimEnd('/')
        return if (clean.endsWith("/chat/completions", ignoreCase = true)) {
            clean
        } else {
            "$clean/chat/completions"
        }
    }

    private fun buildChatPayload(
        model: String,
        messages: List<AiChatMessage>,
        stream: Boolean,
        temperature: Double? = null
    ): String {
        @Serializable
        data class Req(
            val model: String,
            val messages: List<AiChatMessage>,
            val stream: Boolean,
            val temperature: Double? = null
        )
        return json.encodeToString(Req(model, messages, stream, temperature))
    }

    private fun extractDelta(jsonText: String): String? {
        return runCatching {
            val obj = json.parseToJsonElement(jsonText) as? JsonObject ?: return null
            val choices = obj["choices"] as? JsonArray ?: return null
            val first = choices.firstOrNull() as? JsonObject ?: return null
            val delta = first["delta"] as? JsonObject ?: return null
            delta["content"]?.jsonPrimitive?.content
        }.getOrNull()
    }

    companion object {
        const val SYSTEM_PROMPT =
            "你是 CSCI Browser（思页浏览器）的内置 AI 阅读与浏览助手。请回答准确、简洁、结构清晰，优先使用用户提问的语言。"

        const val SPEED_READ_PROMPT =
            """请分析用户提供的网页正文，严格输出 JSON 对象（不要使用 markdown 代码块包裹之外的多余说明），格式如下：
{"summary":"2-3句精炼总结","keyPoints":["要点1","要点2","要点3"],"followUps":["建议追问1","建议追问2"]}"""
    }
}
