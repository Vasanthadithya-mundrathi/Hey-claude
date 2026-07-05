package com.heyclaude.agent.claude

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

class ClaudeApiException(message: String) : Exception(message)

/** The parsed result of one agent turn plus the assistant content to append to history. */
data class TurnResult(
    val step: ClaudeStep,
    val toolUseId: String,
    val assistantContent: JsonArray
)

/** Thin wrapper over the Anthropic Messages API for the agent loop. */
class ClaudeAgentClient(
    private val client: OkHttpClient = defaultClient(),
    private val baseUrl: String = "https://api.anthropic.com/v1/messages"
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMedia = "application/json".toMediaType()

    suspend fun requestTurn(
        apiKey: String,
        model: String,
        system: String,
        messages: JsonArray
    ): TurnResult = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("model", model)
            put("max_tokens", 1024)
            put("system", system)
            put("tools", ClaudeToolSchema.tools)
            putJsonObject("tool_choice") {
                put("type", "any")
                // Exactly one tool call per turn, so every tool_use gets its tool_result.
                put("disable_parallel_tool_use", true)
            }
            put("messages", messages)
        }.toString()

        val request = Request.Builder()
            .url(baseUrl)
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .header("content-type", "application/json")
            .post(body.toRequestBody(jsonMedia))
            .build()

        client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw ClaudeApiException(extractError(text, response.code))
            }
            parseTurn(text)
        }
    }

    private fun parseTurn(text: String): TurnResult {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }
            .getOrElse { throw ClaudeApiException("Could not parse Claude response") }
        val content = root["content"]?.jsonArray
            ?: throw ClaudeApiException("Claude response had no content")
        val toolBlock = content.firstOrNull { it.jsonObject["type"]?.jsonPrimitive?.content == "tool_use" }
            ?.jsonObject
            ?: throw ClaudeApiException("Claude did not return an action this turn")
        val name = toolBlock["name"]?.jsonPrimitive?.content
            ?: throw ClaudeApiException("Tool call missing name")
        val id = toolBlock["id"]?.jsonPrimitive?.content
            ?: throw ClaudeApiException("Tool call missing id")
        val input = toolBlock["input"]?.jsonObject ?: buildJsonObject { }
        val step = try {
            ClaudeToolSchema.parse(name, input)
        } catch (e: IllegalArgumentException) {
            throw ClaudeApiException(e.message ?: "Malformed tool call")
        }
        return TurnResult(step, id, content)
    }

    private fun extractError(text: String, code: Int): String {
        val message = runCatching {
            json.parseToJsonElement(text).jsonObject["error"]?.jsonObject
                ?.get("message")?.jsonPrimitive?.content
        }.getOrNull()
        return message?.let { "Claude API error ($code): $it" } ?: "Claude API error ($code)"
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}
