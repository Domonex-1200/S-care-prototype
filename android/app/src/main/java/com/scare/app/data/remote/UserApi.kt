package com.scare.app.data.remote

import com.google.gson.JsonParser
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.time.Instant
import java.time.LocalDate

enum class ProfileRole { ROLE_USER, ROLE_ADMIN }
enum class ProfileGender { MALE, FEMALE, NONE }
enum class ProfileStatus { ACTIVE, WITHDRAWN }
enum class ProfileProvider { LOCAL, KAKAO, GOOGLE }

/** No generated toString: account/profile PII must not leak into diagnostic output. */
class UserProfileResponse(val id: Long, val email: String, val role: ProfileRole,
    val createdAt: Instant, val updatedAt: Instant, val nickname: String?, val gender: ProfileGender?,
    val height: Double?, val weight: Double?, val birthDate: LocalDate?,
    val status: ProfileStatus, val provider: ProfileProvider)

/** Null fields are omitted. No generated toString for editable profile data. */
class ProfileUpdateRequest(val nickname: String? = null, val gender: ProfileGender? = null,
    val height: Double? = null, val weight: Double? = null, val birthDate: String? = null) {
    init {
        require(nickname == null || nickname.length <= 255)
        require(height == null || height.isFinite() && height > 0)
        require(weight == null || weight.isFinite() && weight > 0)
        birthDate?.let { require(!LocalDate.parse(it).isAfter(LocalDate.now())) }
    }
    val hasChanges: Boolean get() = nickname != null || gender != null || height != null || weight != null || birthDate != null
}

class PasswordChangeRequest(val currentPassword: String, val newPassword: String)

fun interface UserApiTransport {
    fun getMe(token: String): ApiResponse
    fun linkGoogle(token: String, body: String): ApiResponse = throw UnsupportedOperationException()
    fun getAiConsent(token: String): ApiResponse = throw UnsupportedOperationException()
    fun putAiConsent(token: String, body: String): ApiResponse = throw UnsupportedOperationException()
    fun patchMe(token: String, body: String): ApiResponse =
        throw UnsupportedOperationException("Profile updates are not configured")
    fun changePassword(token: String, body: String): ApiResponse =
        throw UnsupportedOperationException("Password changes are not configured")
    fun withdraw(token: String): ApiResponse =
        throw UnsupportedOperationException("Account withdrawal is not configured")
    fun profilePhoto(method: String, token: String, body: String?): ApiResponse =
        throw UnsupportedOperationException("Profile photos are not configured")
    fun mealDiary(method: String, suffix: String, token: String, body: String?): ApiResponse =
        throw UnsupportedOperationException("Meal diary is not configured")
    fun bodyMeasurements(method: String, suffix: String, token: String, body: String?): ApiResponse =
        throw UnsupportedOperationException("Body measurements are not configured")
}

/** Dedicated transport for the signed-in user's resources. */
class UserHttpsTransport(baseUrl: String, private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 15_000,
    private val connectionFactory: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    allowLocalHttp: Boolean = false
) : UserApiTransport {
    private val base = backendUri(baseUrl, allowLocalHttp).also {
        require(connectTimeoutMs > 0 && readTimeoutMs > 0)
    }
    override fun getMe(token: String): ApiResponse = execute("GET", "/api/v1/users/me", token, null)
    override fun linkGoogle(token: String, body: String) = execute("POST", "/api/v1/users/me/google", token, body)
    override fun getAiConsent(token: String): ApiResponse = execute("GET", "/api/v1/users/me/ai-feedback-consent", token, null)
    override fun putAiConsent(token: String, body: String): ApiResponse = execute("PUT", "/api/v1/users/me/ai-feedback-consent", token, body)
    override fun patchMe(token: String, body: String): ApiResponse = execute("PATCH", "/api/v1/users/me", token, body)
    override fun changePassword(token: String, body: String): ApiResponse =
        execute("PATCH", "/api/v1/users/me/password", token, body)
    override fun withdraw(token: String): ApiResponse = execute("DELETE", "/api/v1/users/me", token, null)
    override fun profilePhoto(method: String, token: String, body: String?): ApiResponse =
        execute(method, "/api/v1/users/me/profile-photo", token, body)
    override fun mealDiary(method: String, suffix: String, token: String, body: String?): ApiResponse {
        require(suffix.isEmpty() && method in setOf("GET", "PUT") || suffix == "/import" && method == "POST")
        return execute(method, "/api/v1/users/me/meal-diary$suffix", token, body)
    }
    override fun bodyMeasurements(method: String, suffix: String, token: String, body: String?): ApiResponse {
        require(when (suffix) {
            "" -> method == "GET" || method == "POST"
            "/import" -> method == "POST"
            else -> bodyMeasurementDate.matches(suffix) && (method == "PUT" || method == "DELETE")
        })
        return execute(method, "/api/v1/users/me/body-measurements$suffix", token, body)
    }
    private fun execute(method: String, path: String, token: String, body: String?): ApiResponse {
        require(path == "/api/v1/users/me" && method in setOf("GET", "PATCH", "DELETE") ||
            path == "/api/v1/users/me/meal-diary" && method in setOf("GET", "PUT") ||
            path == "/api/v1/users/me/meal-diary/import" && method == "POST" ||
            path == "/api/v1/users/me/google" && method == "POST" ||
            path == "/api/v1/users/me/password" && method == "PATCH" ||
            path == "/api/v1/users/me/profile-photo" && method in setOf("GET", "PUT", "DELETE") ||
            path == "/api/v1/users/me/ai-feedback-consent" && method in setOf("GET", "PUT") ||
            path.startsWith("/api/v1/users/me/body-measurements"))
        require((method in setOf("PATCH", "PUT", "POST")) == (body != null))
        require(token.isNotBlank() && token.none { it == '\r' || it == '\n' })
        val connection = connectionFactory(base.resolve(path).toURL())
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.requestMethod = method
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Authorization", "Bearer " + token)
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
            return ApiResponse(status, text)
        } finally { connection.disconnect() }
    }

    private val bodyMeasurementDate = Regex("/[0-9]{4}-[0-9]{2}-[0-9]{2}")
}

class UserApi(private val transport: UserApiTransport) {
    private val gson = com.google.gson.Gson()
    fun linkGoogle(token: String, idToken: String): ApiResponse =
        transport.linkGoogle(token, gson.toJson(mapOf("idToken" to idToken)))
    fun patchMe(token: String, request: ProfileUpdateRequest): ApiResponse = transport.patchMe(token, gson.toJson(request))
    fun changePassword(token: String, request: PasswordChangeRequest): ApiResponse = transport.changePassword(token, gson.toJson(request))
    fun withdraw(token: String): ApiResponse = transport.withdraw(token)
    fun passwordErrorCode(body: String): String? = errorCode(body)
    fun errorCode(body: String): String? = runCatching {
        val reader = JsonReader(body.reader()).apply { strictness = Strictness.STRICT }
        val element = JsonParser.parseReader(reader)
        require(reader.peek() == JsonToken.END_DOCUMENT && element.isJsonObject)
        val code = element.asJsonObject.get("code")
        require(code != null && code.isJsonPrimitive && code.asJsonPrimitive.isString)
        code.asString
    }.getOrNull()
    fun getMe(token: String): ApiResponse = transport.getMe(token)
    fun profile(body: String): UserProfileResponse {
        val reader = JsonReader(body.reader()).apply { strictness = Strictness.STRICT }
        val element = JsonParser.parseReader(reader)
        require(reader.peek() == JsonToken.END_DOCUMENT && element.isJsonObject)
        val obj = element.asJsonObject
        fun string(key: String): String {
            val value = requireNotNull(obj.get(key))
            require(value.isJsonPrimitive && value.asJsonPrimitive.isString)
            return value.asString
        }
        fun nullableString(key: String): String? =
            if (!obj.has(key) || obj.get(key).isJsonNull) null else string(key)
        fun number(key: String): Double? {
            if (!obj.has(key) || obj.get(key).isJsonNull) return null
            val value = obj.get(key)
            require(value.isJsonPrimitive && value.asJsonPrimitive.isNumber)
            return value.asDouble.also { require(it.isFinite()) }
        }
        val idValue = requireNotNull(obj.get("id"))
        require(idValue.isJsonPrimitive && idValue.asJsonPrimitive.isNumber)
        val id = idValue.asBigDecimal.longValueExact().also { require(it > 0) }
        return UserProfileResponse(id, string("email").also { require(it.isNotBlank()) },
            ProfileRole.valueOf(string("role")), Instant.parse(string("createdAt")), Instant.parse(string("updatedAt")),
            nullableString("nickname"), nullableString("gender")?.let(ProfileGender::valueOf),
            number("height"), number("weight"), nullableString("birthDate")?.let(LocalDate::parse),
            ProfileStatus.valueOf(string("status")), ProfileProvider.valueOf(string("provider")))
    }
}
