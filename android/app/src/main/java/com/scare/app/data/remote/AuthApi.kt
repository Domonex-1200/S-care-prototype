package com.scare.app.data.remote

import com.google.gson.Gson
import com.google.gson.JsonParser
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

data class EmailSendCodeRequest(val email: String)
data class EmailVerifyCodeRequest(val email: String, val verificationCode: String)
// Credentials deliberately have no generated toString().
class SignupRequest(val email: String, val password: String, val verificationTicket: String? = null)
class LoginRequest(val email: String, val password: String, val rememberSession: Boolean? = null)
class LogoutRequest(val refreshToken: String)
class TokenResponse(val accessToken: String, val refreshToken: String, val tokenType: String)

fun interface AuthApiTransport {
    fun post(path: String, body: String): ApiResponse
}

/** Public Auth only. Does not relax the authenticated Record client's guards. */
class AuthHttpsTransport(baseUrl: String, allowLocalHttp: Boolean = false) : AuthApiTransport {
    private val base = backendUri(baseUrl, allowLocalHttp)
    override fun post(path: String, body: String): ApiResponse {
        require(path in setOf("/api/v1/auth/email/send-code", "/api/v1/auth/email/verify-code",
            "/api/v1/auth/password-recovery/send-code", "/api/v1/auth/password-recovery/verify-code",
            "/api/v1/auth/password-recovery/reset", "/api/v1/auth/signup", "/api/v1/auth/login", "/api/v1/auth/google", "/api/v1/auth/logout", "/api/v1/auth/reissue"))
        val connection = base.resolve(path).toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.requestMethod = "POST"
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            connection.doOutput = true
            val bytes = body.toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.use {
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = it.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > 2 * 1024 * 1024) throw IOException("Response exceeds limit")
                    output.write(buffer, 0, count)
                }
                output.toString("UTF-8")
            }.orEmpty()
            return ApiResponse(status, response, connection.getHeaderField("Retry-After")?.toLongOrNull(),
                connection.getHeaderField("X-Code-Lifetime-Seconds")?.toLongOrNull(),
                connection.getHeaderField("X-Resend-Cooldown-Seconds")?.toLongOrNull())
        } finally { connection.disconnect() }
    }
}

class AuthApi(private val transport: AuthApiTransport) {
    private val gson = Gson()
    fun sendCode(request: EmailSendCodeRequest) = transport.post("/api/v1/auth/email/send-code", gson.toJson(request))
    fun sendRecoveryCode(email: String) = transport.post("/api/v1/auth/password-recovery/send-code", gson.toJson(EmailSendCodeRequest(email)))
    fun verifyRecoveryCode(email: String, code: String) =
        transport.post("/api/v1/auth/password-recovery/verify-code", gson.toJson(mapOf("email" to email, "code" to code)))
    fun resetPassword(email: String, code: String, password: String) =
        transport.post("/api/v1/auth/password-recovery/reset", gson.toJson(mapOf(
            "email" to email, "code" to code, "newPassword" to password)))
    fun verifyCode(request: EmailVerifyCodeRequest) = transport.post("/api/v1/auth/email/verify-code", gson.toJson(request))
    fun signup(request: SignupRequest) = transport.post("/api/v1/auth/signup", gson.toJson(request))
    fun login(request: LoginRequest) = transport.post("/api/v1/auth/login", gson.toJson(request))
    fun googleLogin(idToken: String) = transport.post("/api/v1/auth/google", gson.toJson(mapOf("idToken" to idToken)))
    fun logout(request: LogoutRequest) = transport.post("/api/v1/auth/logout", gson.toJson(request))
    fun reissue(request: LogoutRequest) = transport.post("/api/v1/auth/reissue", gson.toJson(request))
    fun verificationTicket(body: String): String {
        val value = requireNotNull(JsonParser.parseString(body).asJsonObject.get("verificationTicket"))
        require(value.isJsonPrimitive && value.asJsonPrimitive.isString)
        return value.asString.also { require(it.matches(Regex("[A-Za-z0-9_-]{43}"))) }
    }
    fun tokens(body: String): TokenResponse {
        val objectValue = JsonParser.parseString(body).asJsonObject
        fun string(name: String): String {
            val value = objectValue.get(name)
            require(value != null && value.isJsonPrimitive && value.asJsonPrimitive.isString)
            return value.asString
        }
        return TokenResponse(string("accessToken"), string("refreshToken"), string("tokenType")).also {
            require(it.accessToken.isNotBlank() && it.refreshToken.isNotBlank() && it.tokenType == "Bearer")
            require(it.accessToken.none { ch -> ch == '\r' || ch == '\n' })
        }
    }
    fun errorCode(body: String): String? = runCatching {
        val value = JsonParser.parseString(body).asJsonObject.get("code")
        if (value.isJsonPrimitive && value.asJsonPrimitive.isString) value.asString else null
    }.getOrNull()
}
