package com.agmmtoo.sartenhto.ai

import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetSocketAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleTranslatorTest {
    private val wishes = TranslationWishes("Burmese", "Casual", "Keep names")
    private val sent = mutableListOf<Triple<String, Map<String, String>, JSONObject>>()

    /** What the model was given, wherever each provider puts it. */
    private fun input(provider: AiProvider, body: JSONObject) = JSONObject(
        when (provider) {
            AiProvider.OpenAi -> body.getString("input")
            AiProvider.Gemini -> body.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text")
            AiProvider.Claude -> body.getJSONArray("messages").getJSONObject(0).getString("content")
        },
    )

    /** A reply in small pieces, as each provider streams it. */
    private fun stream(provider: AiProvider, text: String, cutOff: Boolean = false): List<String> {
        val pieces = text.chunked(7).map(JSONObject::quote)
        return when (provider) {
            AiProvider.OpenAi -> listOf("""{"type":"response.created"}""") +
                pieces.map { """{"type":"response.output_text.delta","delta":$it}""" } +
                if (cutOff) """{"type":"response.incomplete","response":{"incomplete_details":{"reason":"max_output_tokens"}}}""" else """{"type":"response.completed"}"""
            AiProvider.Gemini -> listOf("""{"candidates":[{"content":{"parts":[{"text":"{hmm","thought":true}]}}]}""") +
                pieces.map { """{"candidates":[{"content":{"parts":[{"text":$it}]}}]}""" } +
                """{"candidates":[{"finishReason":"${if (cutOff) "MAX_TOKENS" else "STOP"}"}]}"""
            AiProvider.Claude -> listOf("""{"type":"content_block_delta","delta":{"type":"thinking_delta","thinking":"{"}}""", """{"type":"ping"}""") +
                pieces.map { """{"type":"content_block_delta","delta":{"type":"text_delta","text":$it}}""" } +
                """{"type":"message_delta","delta":{"stop_reason":"${if (cutOff) "max_tokens" else "end_turn"}"}}"""
        }
    }

    private fun lines(body: JSONObject, provider: AiProvider) = input(provider, body).getJSONArray("lines").objects()

    /** Translates "x" to "X", leaving out lines for which [skip] is true. */
    private fun translation(provider: AiProvider, body: JSONObject, skip: (String) -> Boolean = { false }) = JSONObject().put(
        "lines",
        JSONArray(
            lines(body, provider).filterNot { skip(it.getString("text")) }
                .map { JSONObject().put("id", it.getInt("id")).put("text", it.getString("text").uppercase()) },
        ),
    ).toString()

    private fun answer(provider: AiProvider, body: JSONObject, skip: (String) -> Boolean = { false }) =
        stream(provider, translation(provider, body, skip))

    private fun fail(status: Int, body: String): Nothing = throw HttpFailure(HttpReply(status, body))

    private fun fake(models: HttpReply = HttpReply(500, ""), reply: (Int, JSONObject) -> List<String>) = object : Transport {
        override suspend fun get(url: String, headers: Map<String, String>) = models
        override fun stream(url: String, headers: Map<String, String>, body: String) = flow {
            val json = JSONObject(body)
            sent += Triple(url, headers, json)
            reply(sent.size, json).forEach { if (it == "lost") throw IOException() else emit(it) }
        }
    }

    private fun translator(provider: AiProvider, maxCharacters: Int = 100_000, reply: (Int, JSONObject) -> List<String>) =
        SubtitleTranslator(provider, "secret-key", "some-model", fake(reply = reply), listOf(1, 1), maxCharacters)

    private fun SubtitleTranslator.all(count: Int, done: Map<Long, String> = emptyMap()): Map<Long, String> = runBlocking {
        val result = mutableMapOf<Long, String>()
        translate((1..count).map { SourceLine(100L + it, "line $it {\"\\") }, done, wishes) { result += it }
        result
    }

    private fun problem(block: () -> Unit): AiProblem = try {
        block()
        throw AssertionError("nothing went wrong")
    } catch (e: AiException) {
        e.problem
    }

    @Test
    fun everyProviderGetsAWholeFilmAtOnce() {
        for (provider in AiProvider.entries) {
            sent.clear()
            val result = translator(provider) { _, body -> answer(provider, body) }.all(2_000)
            assertEquals((1..2_000).associate { 100L + it to "LINE $it {\"\\" }, result)
            val (url, headers, body) = sent.single()
            assertTrue(url.startsWith("https://"))
            assertFalse("key outside the headers", "secret-key" in url || "secret-key" in body.toString())
            assertTrue(headers.values.any { "secret-key" in it })
            assertTrue("Casual" in body.toString() && "Keep names" in body.toString() && "Burmese" in body.toString())
            assertTrue("does not say where the text is from", "subtitles of an existing video" in body.toString())
        }
    }

    @Test
    fun continuesWhereACutOffReplyStopped() {
        for (provider in AiProvider.entries) {
            sent.clear()
            val result = translator(provider) { n, body ->
                if (n == 1) stream(provider, translation(provider, body).let { it.take(it.length / 2) }, cutOff = true) else answer(provider, body)
            }.all(100)
            assertEquals(100, result.size)
            assertEquals(2, sent.size)
            assertTrue(lines(sent[1].third, provider).size in 45..55)
            val before = input(provider, sent[1].third).getJSONArray("already_translated").objects()
            assertEquals(20, before.size)
        }
    }

    @Test
    fun keepsWhatArrivedWhenTheConnectionDrops() {
        val provider = AiProvider.Claude
        val half = { body: JSONObject -> stream(provider, translation(provider, body)).let { it.take(it.size / 2) } + "lost" }
        assertEquals(100, translator(provider) { n, body -> if (n == 1) half(body) else answer(provider, body) }.all(100).size)
        assertTrue(lines(sent[1].third, provider).size < 60)

        // Trying again later sends only the rest.
        sent.clear()
        val rest = translator(provider) { _, body -> answer(provider, body) }.all(10, done = (101L..107L).associateWith { "x" })
        assertEquals(setOf(108L, 109L, 110L), rest.keys)
        assertEquals(3, lines(sent.single().third, provider).size)
    }

    @Test
    fun splitsOnlyWhatIsTooLong() {
        val provider = AiProvider.OpenAi
        assertEquals(100, translator(provider, maxCharacters = 600) { _, body -> answer(provider, body) }.all(100).size)
        assertTrue("${sent.size} requests", sent.size in 2..4)
        for ((status, error) in listOf(
            400 to """{"error":{"code":"context_length_exceeded","message":"x"}}""",
            429 to """{"error":{"code":"rate_limit_exceeded","message":"Request too large for this model"}}""",
            400 to """{"error":{"message":"prompt is too long: 9 > 8"}}""",
            413 to "",
        )) {
            sent.clear()
            val result = translator(provider) { _, body -> if (lines(body, provider).size > 30) fail(status, error) else answer(provider, body) }.all(100)
            assertEquals(100, result.size)
        }
        // A model that thinks until it has no room left to answer.
        sent.clear()
        val result = translator(provider) { _, body ->
            if (lines(body, provider).size > 30) stream(provider, "", cutOff = true) else answer(provider, body)
        }.all(100)
        assertEquals(100, result.size)
    }

    @Test
    fun asksAgainForOnlyTheLinesTheModelSkipped() {
        val provider = AiProvider.OpenAi
        val result = translator(provider) { n, body -> answer(provider, body) { n == 1 && it.startsWith("line 2 ") } }.all(3)
        assertEquals(3, result.size)
        assertEquals(1, lines(sent[1].third, provider).size)
    }

    @Test
    fun givesUpIfALineNeverComes() {
        val provider = AiProvider.Gemini
        assertEquals(AiProblem.BadReply, problem { translator(provider) { _, body -> answer(provider, body) { it.startsWith("line 2 ") } }.all(3) })
        assertTrue("${sent.size} requests", sent.size <= 4)
    }

    @Test
    fun neverSendsMoreThanTwentyRequests() {
        val provider = AiProvider.OpenAi
        // One line each time.
        val problem = problem {
            translator(provider) { _, body ->
                val first = lines(body, provider).first().getString("text")
                answer(provider, body) { it != first }
            }.all(100)
        }
        assertEquals(AiProblem.BadReply, problem)
        assertEquals(20, sent.size)
    }

    @Test
    fun neverRepeatsWhatWasRefused() {
        val refusals = mapOf(
            AiProvider.OpenAi to """{"type":"response.refusal.delta","delta":"no"}""",
            AiProvider.Gemini to """{"promptFeedback":{"blockReason":"SAFETY"}}""",
            AiProvider.Claude to """{"type":"message_delta","delta":{"stop_reason":"refusal"}}""",
        )
        for ((provider, event) in refusals) {
            sent.clear()
            assertEquals(AiProblem.Refused, problem { translator(provider) { _, _ -> listOf(event) }.all(9) })
            assertEquals(1, sent.size)
        }
    }

    @Test
    fun waitsOutTemporaryProblemsOnly() {
        val provider = AiProvider.OpenAi
        for (reply in listOf<() -> List<String>>(
            { fail(503, "busy") },
            { fail(429, """{"error":{"code":"rate_limit_exceeded"}}""") },
            { listOf("""{"type":"error","code":"server_error","message":"x"}""") },
            { listOf("lost") },
        )) {
            sent.clear()
            assertEquals(1, translator(provider) { n, body -> if (n < 3) reply() else answer(provider, body) }.all(1).size)
        }
        for ((status, body, expected) in listOf(
            Triple(429, """{"error":{"code":"credit_balance_exhausted","message":"x"}}""", AiProblem.Limit),
            Triple(401, """{"error":{"code":"invalid_api_key","message":"x"}}""", AiProblem.BadKey),
            // As Gemini really answered to a made-up key.
            Triple(400, """{"error":{"code":400,"message":"API key not valid.","details":[{"reason":"API_KEY_INVALID"}]}}""", AiProblem.BadKey),
            Triple(400, """{"error":{"message":"User location is not supported for the API use."}}""", AiProblem.Region),
            Triple(403, """{"error":{"code":"unsupported_country_region_territory","message":"x"}}""", AiProblem.Region),
            Triple(404, """{"error":{"message":"no such model"}}""", AiProblem.NoSuchModel),
            Triple(400, "<html>", AiProblem.Other),
        )) {
            sent.clear()
            assertEquals(expected, problem { translator(provider) { _, _ -> fail(status, body) }.all(1) })
            assertEquals("retried $status", 1, sent.size)
        }
        assertEquals(AiProblem.Offline, problem { translator(provider) { _, _ -> listOf("lost") }.all(1) })
    }

    @Test
    fun refusesKeysAndModelsThatCouldChangeTheRequest() {
        fun ask(key: String, model: String) = problem {
            SubtitleTranslator(AiProvider.Gemini, key, model, fake { _, _ -> throw AssertionError("sent") }).all(1)
        }
        assertEquals(AiProblem.BadKey, ask("a\nX-Other: b", "m"))
        assertEquals(AiProblem.BadKey, ask("", "m"))
        assertEquals(AiProblem.NoSuchModel, ask("k", "../files?x="))
    }

    @Test
    fun listsModelsThatWriteText() {
        val replies = mapOf(
            AiProvider.OpenAi to """{"data":[{"id":"gpt-6-luna","created":1},{"id":"gpt-image-3","created":3},{"id":"gpt-6.3-astra","created":2}]}""",
            AiProvider.Gemini to """{"models":[{"name":"models/gemini-helium","supportedGenerationMethods":["generateContent"]},{"name":"models/gemini-embedding","supportedGenerationMethods":["embedContent"]}]}""",
            AiProvider.Claude to """{"data":[{"id":"claude-opus-5-6","capabilities":{"structured_outputs":{"supported":true}}},{"id":"old","capabilities":{"structured_outputs":{"supported":false}}}]}""",
        )
        val lists = replies.map { (provider, reply) ->
            runBlocking { SubtitleTranslator(provider, "k", "m", fake(HttpReply(200, reply)) { _, _ -> emptyList() }).models() }
        }
        assertEquals(listOf(listOf("gpt-6.3-astra", "gpt-6-luna"), listOf("gemini-helium"), listOf("claude-opus-5-6")), lists)
    }

    @Test
    fun realRequestsCarryUnicodeAndDoNotFollowRedirectsOrOutliveCancelling() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = java.util.concurrent.Executors.newCachedThreadPool()
        var leaked = false
        server.createContext("/echo") {
            val body = it.requestBody.readBytes()
            it.sendResponseHeaders(200, 0)
            it.responseBody.use { out -> repeat(2) { out.write("event: x\ndata: ".encodeToByteArray() + body + "\n\n".encodeToByteArray()) } }
        }
        server.createContext("/away") { it.responseHeaders.add("Location", "/leak"); it.sendResponseHeaders(302, -1); it.close() }
        server.createContext("/leak") { leaked = true; it.sendResponseHeaders(200, -1); it.close() }
        server.createContext("/slow") { Thread.sleep(8_000); it.close() }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            assertEquals(List(2) { "မင်္ဂလာပါ" }, HttpTransport.stream("$base/echo", mapOf("X" to "y"), "မင်္ဂလာပါ").toList())
            assertEquals(302, HttpTransport.get("$base/away", mapOf("X" to "y")).status)
            try {
                HttpTransport.stream("$base/away", mapOf("X" to "y"), "{}").toList()
                throw AssertionError("followed")
            } catch (e: HttpFailure) {
                assertEquals(302, e.reply.status)
            }
            assertFalse(leaked)
            val job = launch(Dispatchers.Default) { HttpTransport.stream("$base/slow", emptyMap(), "{}").toList() }
            delay(500)
            withTimeout(2_000) { job.cancelAndJoin() }
        } finally {
            server.stop(0)
        }
    }
}
