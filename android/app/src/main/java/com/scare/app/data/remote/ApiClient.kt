package com.scare.app.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

fun interface AccessTokenProvider {
    fun accessToken(): String?
    /** Stable across a same-account token rotation; never an authorization assertion. */
    fun accountScope(): String? = accessToken()?.let(::accountScope)
    fun accountScope(token: String): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(token.toByteArray()).joinToString("") { "%02x".format(it) }
    fun isSameContext(token: String): Boolean = accessToken() == token
}

/** Injectable transport for contract tests. Implementations must never log headers/body. */
fun interface ApiTransport {
    fun execute(method: String, path: String, token: String, candidateId: String?, body: String?): ApiResponse
}
data class ApiResponse(val status: Int, val body: String, val retryAfterSeconds: Long? = null,
    val codeLifetimeSeconds: Long? = null, val resendCooldownSeconds: Long? = null)

/** HTTPS only, no redirects, application retries, URL credentials, or production default address. */
class ApiClient(baseUrl: String, private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 15_000,
    private val connectionFactory: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    allowLocalHttp: Boolean = false
) : ApiTransport {
    private val base = backendUri(baseUrl, allowLocalHttp).also {
        require(connectTimeoutMs > 0 && readTimeoutMs > 0)
    }
    override fun execute(method: String, path: String, token: String, candidateId: String?, body: String?): ApiResponse {
        require(path.startsWith("/api/v1/exercise-records") && !path.contains(".."))
        require(token.isNotBlank() && token.none { it == '\r' || it == '\n' })
        val connection = connectionFactory(base.resolve(path).toURL())
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.requestMethod = method
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $token")
            candidateId?.let { connection.setRequestProperty("X-Candidate-Id", it) }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                val bytes = body.toByteArray(Charsets.UTF_8)
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.use {
                val bytes = it.readBytesLimited()
                String(bytes, Charsets.UTF_8)
            }.orEmpty()
            return ApiResponse(status, text)
        } finally { connection.disconnect() }
    }
    private fun java.io.InputStream.readBytesLimited(): ByteArray {
        val buffer = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        while (true) {
            val count = read(chunk)
            if (count < 0) break
            if (buffer.size() + count > 2 * 1024 * 1024) throw IOException("Response exceeds limit")
            buffer.write(chunk, 0, count)
        }
        return buffer.toByteArray()
    }
}

internal suspend fun <T> recordIo(block: () -> T): T = withContext(Dispatchers.IO) { block() }
