package com.agmmtoo.sartenhto.ai

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HttpReply(val status: Int, val body: String, val retryAfterSeconds: Long? = null)

/** The server answered, but not with success. */
class HttpFailure(val reply: HttpReply) : Exception("HTTP ${reply.status}")

/** Sends HTTP requests. Both functions throw [IOException] if there is no reply. Tests replace this. */
interface Transport {
    suspend fun get(url: String, headers: Map<String, String>): HttpReply

    /** Posts JSON and emits each server-sent event's data as it arrives. @throws HttpFailure */
    fun stream(url: String, headers: Map<String, String>, body: String): Flow<String>
}

object HttpTransport : Transport {
    override suspend fun get(url: String, headers: Map<String, String>): HttpReply = withContext(Dispatchers.IO) {
        request(url, headers, null) { it.reply() }
    }

    override fun stream(url: String, headers: Map<String, String>, body: String): Flow<String> = channelFlow {
        request(url, headers, body) { connection ->
            if (connection.responseCode !in 200..299) throw HttpFailure(connection.reply())
            connection.inputStream.bufferedReader().useLines { lines ->
                // None of the providers splits an event's data over several lines.
                for (line in lines) {
                    if (line.startsWith("data:")) send(line.removePrefix("data:").trim())
                }
            }
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun <T> request(
        url: String,
        headers: Map<String, String>,
        body: String?,
        read: suspend (HttpURLConnection) -> T,
    ): T = coroutineScope {
        val connection = URL(url).openConnection() as HttpURLConnection
        // Blocking reads ignore cancellation, but closing the connection ends them.
        val closer = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                connection.disconnect()
            }
        }
        try {
            connection.connectTimeout = 20_000
            // Between two pieces of the reply. Models can think for minutes before the first.
            connection.readTimeout = 300_000
            // The key must not follow a redirect to another server.
            connection.instanceFollowRedirects = false
            headers.forEach(connection::setRequestProperty)
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.encodeToByteArray()) }
            }
            read(connection)
        } catch (e: IOException) {
            ensureActive()
            throw e
        } finally {
            closer.cancel()
        }
    }

    private fun HttpURLConnection.reply(): HttpReply {
        val stream: InputStream? = if (responseCode < 400) inputStream else errorStream
        val text = stream?.use { it.readBytes().decodeToString() }.orEmpty()
        return HttpReply(responseCode, text, getHeaderField("Retry-After")?.toLongOrNull())
    }
}
