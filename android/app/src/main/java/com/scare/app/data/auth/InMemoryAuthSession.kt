package com.scare.app.data.auth

import com.scare.app.data.remote.AccessTokenProvider
import com.scare.app.data.remote.TokenResponse
import com.scare.app.data.remote.AuthApi
import com.scare.app.data.remote.LogoutRequest
import com.scare.app.data.remote.ApiResponse
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Credential-bearing snapshot deliberately has no generated toString(). */
class LogoutContext internal constructor(val revision: Long, internal val refreshToken: String)

/** Tokens remain in memory. Same-account refresh preserves account ownership and UI revision. */
class InMemoryAuthSession(private val savedLoginStore: SavedLoginStore? = null) : AccessTokenProvider {
    @Volatile private var tokens: TokenResponse? = null
    private var refreshApi: AuthApi? = null
    private val refreshLock = Any()
    private val rotatedAccess = linkedSetOf<String>()
    private var savedLogin = SavedLogin()
    private val contextRevision = MutableStateFlow(0L)
    /** Read-only change signal; never exposes access or refresh token values. */
    val authContextRevision = contextRevision.asStateFlow()
    private val authenticated = MutableStateFlow(false)
    val isAuthenticated = authenticated.asStateFlow()
    @Synchronized
    fun activate(response: TokenResponse, preferences: SavedLogin = SavedLogin()) {
        require(response.accessToken.isNotBlank() && response.refreshToken.isNotBlank() && response.tokenType == "Bearer")
        require(response.accessToken.none { it == '\r' || it == '\n' })
        rotatedAccess.clear()
        savedLogin = if (savedLoginStore?.save(preferences) == true) preferences else SavedLogin()
        tokens = response
        authenticated.value = true
        contextRevision.value = contextRevision.value + 1
    }
    @Synchronized
    fun logoutContext(): LogoutContext? = tokens?.let { LogoutContext(contextRevision.value, it.refreshToken) }

    @Synchronized
    fun isCurrent(context: LogoutContext): Boolean =
        tokens != null && contextRevision.value == context.revision && tokens?.refreshToken == context.refreshToken

    @Synchronized
    fun isAccountContextCurrent(context: LogoutContext): Boolean =
        tokens != null && contextRevision.value == context.revision

    /** Password change/withdrawal revoke the entire account's refresh tokens, including rotations. */
    @Synchronized
    fun clearAccountIfCurrent(context: LogoutContext): Boolean {
        if (!isAccountContextCurrent(context)) return false
        tokens = null
        clearSavedSession()
        rotatedAccess.clear()
        contextRevision.value = contextRevision.value + 1
        authenticated.value = false
        return true
    }

    /** Compare-and-clear prevents an old logout response from clearing a later login. */
    @Synchronized
    fun clearIfCurrent(context: LogoutContext): Boolean {
        if (!isCurrent(context)) return false
        tokens = null
        rotatedAccess.clear()
        clearSavedSession()
        contextRevision.value = contextRevision.value + 1
        authenticated.value = false
        return true
    }
    override fun accessToken(): String? = tokens?.accessToken

    @Synchronized fun readSavedLogin(): SavedLogin = savedLoginStore?.read() ?: SavedLogin()

    @Synchronized
    fun clearSavedSession(forgetEmail: Boolean = false) {
        val saved = savedLoginStore?.read()
        savedLogin = SavedLogin(if (forgetEmail) null else saved?.email)
        savedLoginStore?.save(savedLogin)
    }

    fun configureRefresh(api: AuthApi) { refreshApi = api }

    override fun accountScope(): String? = tokens?.accessToken?.let { scope(it) }
    override fun accountScope(token: String): String = scope(token)
    @Synchronized
    override fun isSameContext(token: String): Boolean = tokens != null &&
        (tokens?.accessToken == token || token in rotatedAccess)

    /** Decode identity solely for local partitioning. The server still validates every JWT. */
    private fun scope(token: String): String = runCatching {
        val payload = String(java.util.Base64.getUrlDecoder().decode(token.split('.')[1]), Charsets.UTF_8)
        val claims = com.google.gson.JsonParser.parseString(payload).asJsonObject
        val id = claims.get("userId").asLong.also { require(it > 0) }
        val email = claims.get("email").asString.also { require(it.isNotBlank()) }
        "$id:$email"
    }.getOrDefault(token).let { identity ->
        java.security.MessageDigest.getInstance("SHA-256").digest(identity.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    /** Called on the IO dispatcher. Only a definite expired-token rejection is replayed once. */
    fun authenticatedRequest(token: String, call: (String) -> ApiResponse): ApiResponse {
        val context = synchronized(this) {
            if (tokens == null || token != tokens?.accessToken && token !in rotatedAccess)
                return ApiResponse(401, "{\"code\":\"AUTH_REQUIRED\"}")
            logoutContext()!!
        }
        val response = call(token)
        if (response.status != 401 || runCatching {
            com.google.gson.JsonParser.parseString(response.body).asJsonObject.get("code").asString
        }.getOrNull() != "AUTH_TOKEN_EXPIRED") return response
        val fresh = synchronized(refreshLock) {
            synchronized(this) currentToken@ {
                if (contextRevision.value != context.revision || tokens == null) return response
                if (tokens!!.accessToken != token) return@currentToken tokens!!.accessToken
                null
            } ?: run {
                val api = refreshApi ?: return response
                val reply = api.reissue(LogoutRequest(context.refreshToken))
                if (reply.status != 200) {
                    if (reply.status in setOf(400, 401, 403)) clearIfCurrent(context)
                    return response
                }
                val next = api.tokens(reply.body)
                synchronized(this) {
                    if (!isCurrent(context)) return response
                    if (scope(next.accessToken) != scope(token)) return response
                    rotatedAccess += token
                    while (rotatedAccess.size > 4) rotatedAccess.remove(rotatedAccess.first())
                    tokens = next
                    if (savedLogin.refreshToken != null) {
                        val updated = SavedLogin(savedLogin.email, next.refreshToken)
                        savedLogin = if (savedLoginStore?.save(updated) == true) updated else SavedLogin()
                    }
                    next.accessToken
                }
            }
        }
        // No replay after logout or a new login raced with rotation.
        if (authContextRevision.value != context.revision) return response
        return call(fresh)
    }
}
