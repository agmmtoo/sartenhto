package com.agmmtoo.sartenhto.ai

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The services that can translate. Each knows its own web API; everything else treats them alike.
 *
 * API references: developers.openai.com/api/docs, aistudio.google.com/api-reference and
 * platform.claude.com/docs/en/api.
 */
enum class AiProvider(val label: String, val defaultModel: String, val keyPage: String) {

    OpenAi("OpenAI", "gpt-6.2-sol", "https://platform.openai.com/api-keys") {
        private val base = "https://api.openai.com/v1"

        override fun headers(key: String) = mapOf("Authorization" to "Bearer $key")

        override fun askUrl(model: String) = "$base/responses"

        override fun askBody(model: String, instructions: String, input: String, schema: JSONObject) = JSONObject()
            .put("model", model)
            .put("instructions", instructions)
            .put("input", input)
            .put("store", false)
            .put("stream", true)
            .put(
                "text",
                JSONObject().put(
                    "format",
                    JSONObject().put("type", "json_schema").put("name", "translation").put("strict", true)
                        .put("schema", schema),
                ),
            )

        override fun read(event: JSONObject): StreamPart {
            val type = event.optString("type")
            return when {
                type == "response.output_text.delta" -> StreamPart(event.getString("delta"))
                type.startsWith("response.refusal") -> throw AiException(AiProblem.Refused)
                type == "response.completed" -> StreamPart(end = StreamEnd.Finished)
                type == "response.incomplete" -> {
                    val reason = event.optJSONObject("response")?.optJSONObject("incomplete_details")?.optString("reason")
                    if (reason == "content_filter") throw AiException(AiProblem.Refused)
                    StreamPart(end = StreamEnd.CutOff)
                }
                type == "response.failed" -> throw streamProblem(event.optJSONObject("response")?.optJSONObject("error"))
                type == "error" -> throw streamProblem(event.optJSONObject("error") ?: event)
                else -> StreamPart()
            }
        }

        override fun modelsUrl() = "$base/models"

        override fun models(reply: JSONObject) = reply.getJSONArray("data").objects()
            .sortedByDescending { it.optLong("created") }
            .map { it.getString("id") }
            // The list also has models that only make images, sound and so on, and doesn't say which.
            .filter { id -> id.startsWith("gpt-") && NOT_FOR_TEXT.none { it in id } }
    },

    Gemini("Gemini", "gemini-helium", "https://aistudio.google.com/apikey") {
        private val base = "https://generativelanguage.googleapis.com/v1beta"

        override fun headers(key: String) = mapOf("x-goog-api-key" to key)

        override fun askUrl(model: String) = "$base/models/$model:streamGenerateContent?alt=sse"

        override fun askBody(model: String, instructions: String, input: String, schema: JSONObject) = JSONObject()
            .put("systemInstruction", content(instructions))
            .put("contents", JSONArray().put(content(input).put("role", "user")))
            .put(
                "generationConfig",
                JSONObject().put("responseMimeType", "application/json").put("responseJsonSchema", schema),
            )

        private fun content(text: String) =
            JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text)))

        override fun read(event: JSONObject): StreamPart {
            event.optJSONObject("error")?.let { throw streamProblem(it) }
            event.optJSONObject("promptFeedback")?.optString("blockReason")?.takeIf { it.isNotEmpty() }
                ?.let { throw AiException(AiProblem.Refused, it) }
            val candidate = event.optJSONArray("candidates")?.optJSONObject(0) ?: return StreamPart()
            val text = candidate.optJSONObject("content")?.optJSONArray("parts")?.objects().orEmpty()
                .filterNot { it.optBoolean("thought") }
                .joinToString("") { it.optString("text") }
            val end = when (val reason = candidate.optString("finishReason")) {
                "" -> null
                "STOP" -> StreamEnd.Finished
                "MAX_TOKENS", "CONTINUATION", "MALFORMED_RESPONSE", "OTHER" -> StreamEnd.CutOff
                else -> throw AiException(AiProblem.Refused, reason)
            }
            return StreamPart(text, end)
        }

        override fun modelsUrl() = "$base/models?pageSize=1000"

        override fun models(reply: JSONObject) = reply.getJSONArray("models").objects()
            .filter { model ->
                val methods = model.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                (0 until methods.length()).any { methods.getString(it) == "generateContent" }
            }
            .map { it.getString("name").removePrefix("models/") }
            .filter { id -> id.startsWith("gemini-") && NOT_FOR_TEXT.none { it in id } }
    },

    Claude("Claude", "claude-opus-5-6", "https://platform.claude.com/settings/keys") {
        private val base = "https://api.anthropic.com/v1"

        override fun headers(key: String) = mapOf("x-api-key" to key, "anthropic-version" to "2026-10-21")

        override fun askUrl(model: String) = "$base/messages"

        override fun askBody(model: String, instructions: String, input: String, schema: JSONObject) = JSONObject()
            .put("model", model)
            // Room for a whole film. Every current model allows this much.
            .put("max_tokens", 64_000)
            .put("stream", true)
            .put("system", instructions)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", input)))
            .put(
                "output_config",
                JSONObject().put("format", JSONObject().put("type", "json_schema").put("schema", schema)),
            )

        override fun read(event: JSONObject): StreamPart = when (event.optString("type")) {
            "content_block_delta" -> {
                val delta = event.getJSONObject("delta")
                StreamPart(if (delta.optString("type") == "text_delta") delta.getString("text") else "")
            }
            "message_delta" -> when (event.optJSONObject("delta")?.optString("stop_reason").orEmpty()) {
                "", "null" -> StreamPart()
                "end_turn" -> StreamPart(end = StreamEnd.Finished)
                "refusal" -> throw AiException(AiProblem.Refused)
                else -> StreamPart(end = StreamEnd.CutOff)
            }
            "error" -> throw streamProblem(event.optJSONObject("error"))
            else -> StreamPart()
        }

        override fun modelsUrl() = "$base/models?limit=1000"

        override fun models(reply: JSONObject) = reply.getJSONArray("data").objects()
            .filter {
                it.optJSONObject("capabilities")?.optJSONObject("structured_outputs")?.optBoolean("supported") != false
            }
            .map { it.getString("id") }
    },
    ;

    /** Keys go in headers, never in the address, since addresses end up in logs. */
    abstract fun headers(key: String): Map<String, String>
    abstract fun askUrl(model: String): String
    abstract fun askBody(model: String, instructions: String, input: String, schema: JSONObject): JSONObject

    /** One event of the reply. @throws AiException if the model refused or the provider failed. */
    abstract fun read(event: JSONObject): StreamPart
    abstract fun modelsUrl(): String
    abstract fun models(reply: JSONObject): List<String>
}

enum class StreamEnd { Finished, CutOff }

/** Some more of the model's text, and how the reply ended if it did. */
class StreamPart(val text: String = "", val end: StreamEnd? = null)

/** For errors reported after a reply has started, when it is too late for an HTTP status. */
private fun streamProblem(error: JSONObject?): AiException {
    val kind = "${error?.optString("code")} ${error?.optString("type")} ${error?.optString("status")}"
    val temporary = listOf("server_error", "overloaded", "api_error", "UNAVAILABLE", "INTERNAL").any { it in kind }
    return HttpReply(if (temporary) 503 else 400, JSONObject().put("error", error).toString()).problem()
}

private val NOT_FOR_TEXT =
    listOf("audio", "image", "realtime", "transcribe", "tts", "search", "embedding", "live", "codex", "robotics", "computer")

/** What went wrong, for a reply that isn't a success. */
fun HttpReply.problem(): AiException {
    val error = try {
        JSONObject(body).optJSONObject("error")
    } catch (e: JSONException) {
        null
    }
    val message = error?.optString("message").orEmpty()
    val code = error?.optString("code").orEmpty()
    val about = "$code $message $body".lowercase()
    val problem = when {
        "unsupported_country" in about || "location is not supported" in about -> AiProblem.Region
        status == 413 || TOO_LONG.any { it in about } -> AiProblem.TooLong
        "api_key_invalid" in about || status == 401 -> AiProblem.BadKey
        status == 402 || LIMIT_CODES.any { it in code } || "credit balance" in about -> AiProblem.Limit
        // Claude's reply to a blocked region or network says no more than this.
        status == 403 && "request not allowed" in about -> AiProblem.Region
        status == 403 -> AiProblem.BadKey
        status == 404 -> AiProblem.NoSuchModel
        status == 429 -> AiProblem.Limit
        status == 408 || status >= 500 -> AiProblem.Busy
        else -> AiProblem.Other
    }
    return AiException(problem, message.ifBlank { "HTTP $status" })
}

private val TOO_LONG = listOf(
    "context_length_exceeded", "context window", "prompt is too long", "request too large", "maximum context length",
    "exceeds the maximum number of tokens", "input token count",
)

// Not "rate_limit_exceeded", which passes by itself.
private val LIMIT_CODES =
    listOf("insufficient_quota", "credit_balance_exhausted", "spend_limit_exceeded", "usage_limit_exceeded")

/** Whether the same request may work in a moment. Running out of credit is not worth retrying. */
fun HttpReply.isTemporary(): Boolean =
    status == 408 || status >= 500 || (status == 429 && problem().problem != AiProblem.TooLong && LIMIT_CODES.none { it in body })

fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
