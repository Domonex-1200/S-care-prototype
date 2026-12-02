package com.scare.app.data.repository

import com.scare.app.data.remote.*
import kotlinx.coroutines.CancellationException

enum class AuthProblem {
    GOOGLE_LINK_REQUIRED, GOOGLE_EMAIL_UNSUPPORTED,
    RESEND_WAIT, CODE_LOCKED, INVALID_EMAIL, VALIDATION, SIGNUP_PASSWORD, INVALID_CREDENTIALS, NOT_VERIFIED, CODE_REQUIRED,
    INVALID_CODE, EXPIRED_CODE, PASSWORD_UNCHANGED,
    ALREADY_EXISTS, USER_WITHDRAWN, UNAVAILABLE, SERVER_ERROR, INVALID_RESPONSE, NOT_CONFIGURED
}
sealed interface AuthResult<out T> {
    class Success<T>(val value: T) : AuthResult<T>
    data class Failure(val problem: AuthProblem, val retryAfterSeconds: Long? = null) : AuthResult<Nothing>
}

data class VerificationTiming(val lifetimeSeconds: Long = 300, val cooldownSeconds: Long = 30)

/** HTTP/code mapping only; server messages and credentials never become UI data. */
class AuthRepository(private val api: AuthApi?) {
    // Never exposed as UI state or persisted with credentials.
    private var verifiedEmail: String? = null
    private var ticket: String? = null

    suspend fun sendVerificationCode(email: String): AuthResult<VerificationTiming> =
        if (email.isBlank()) invalid() else request(204, { api!!.sendCode(EmailSendCodeRequest(email.trim())) },
            responseParser = { response ->
                ticket = null; verifiedEmail = null
                verificationTiming(response)
            }) { VerificationTiming() }

    suspend fun sendRecoveryCode(email: String) =
        request(204, { api!!.sendRecoveryCode(email.trim()) },
            responseParser = ::verificationTiming) { VerificationTiming() }

    suspend fun verifyRecoveryCode(email: String, code: String) =
        request(204, { api!!.verifyRecoveryCode(email.trim(), code) }) { Unit }

    suspend fun resetPassword(email: String, code: String, password: String) =
        request(204, { api!!.resetPassword(email.trim(), code, password) }) { Unit }
    suspend fun verifyCode(email: String, code: String): AuthResult<Unit> =
        if (email.isBlank() || !code.matches(Regex("[0-9]{6}"))) invalid()
        else request(200, { api!!.verifyCode(EmailVerifyCodeRequest(email.trim(), code)) }) {
            ticket = api!!.verificationTicket(it); verifiedEmail = email.trim().lowercase(); Unit
        }
    suspend fun signup(email: String, password: String): AuthResult<Unit> =
        if (email.isBlank() || password.isBlank()) invalid()
        else if (ticket == null || verifiedEmail != email.trim().lowercase()) AuthResult.Failure(AuthProblem.NOT_VERIFIED)
        else request(201, { api!!.signup(SignupRequest(email.trim(), password, ticket)) }) {
            ticket = null; verifiedEmail = null; Unit
        }
    suspend fun googleLogin(idToken: String): AuthResult<TokenResponse> =
        if (idToken.isBlank() || idToken.length > 8192) invalid()
        else request(200, { api!!.googleLogin(idToken) }) { api!!.tokens(it) }

    suspend fun login(email: String, password: String, rememberSession: Boolean = false): AuthResult<TokenResponse> =
        if (email.isBlank() || password.isBlank()) invalid()
        else request(200, { api!!.login(LoginRequest(email, password, true.takeIf { rememberSession })) }) { api!!.tokens(it) }

    suspend fun reissue(refreshToken: String): AuthResult<TokenResponse> =
        if (refreshToken.isBlank() || refreshToken.length > 512) invalid()
        else request(200, { api!!.reissue(LogoutRequest(refreshToken)) }) { api!!.tokens(it) }

    suspend fun logout(refreshToken: String): AuthResult<Unit> =
        if (refreshToken.isBlank() || refreshToken.length > 512) invalid()
        else request(204, { api!!.logout(LogoutRequest(refreshToken)) }) { Unit }

    private fun invalid() = AuthResult.Failure(AuthProblem.VALIDATION)
    private fun verificationTiming(response: ApiResponse) = VerificationTiming(
        response.codeLifetimeSeconds?.takeIf { it in 1..86400 } ?: 300,
        response.resendCooldownSeconds?.takeIf { it in 1..86400 } ?: 60)
    private suspend fun <T> request(expected: Int, call: () -> ApiResponse,
        responseParser: ((ApiResponse) -> T)? = null, parse: (String) -> T): AuthResult<T> {
        if (api == null) return AuthResult.Failure(AuthProblem.NOT_CONFIGURED)
        return try {
            val response = recordIo(call)
            if (response.status == expected) {
                try { AuthResult.Success(responseParser?.invoke(response) ?: parse(response.body)) }
                catch (_: IllegalArgumentException) { AuthResult.Failure(AuthProblem.INVALID_RESPONSE) }
                catch (_: IllegalStateException) { AuthResult.Failure(AuthProblem.INVALID_RESPONSE) }
                catch (_: com.google.gson.JsonParseException) { AuthResult.Failure(AuthProblem.INVALID_RESPONSE) }
            } else {
                val problem = when (response.status to api.errorCode(response.body)) {
                    429 to "EMAIL_RESEND_TOO_SOON" -> AuthProblem.RESEND_WAIT
                    429 to "EMAIL_VERIFICATION_LOCKED" -> AuthProblem.CODE_LOCKED
                    400 to "VALIDATION_ERROR" -> AuthProblem.VALIDATION
                    401 to "AUTH_INVALID_CREDENTIALS" -> AuthProblem.INVALID_CREDENTIALS
                    401 to "AUTH_INVALID_TOKEN", 401 to "AUTH_TOKEN_EXPIRED" -> AuthProblem.INVALID_CREDENTIALS
                    400 to "EMAIL_NOT_VERIFIED", 403 to "EMAIL_NOT_VERIFIED" -> AuthProblem.NOT_VERIFIED
                    400 to "EMAIL_INVALID_CODE" -> AuthProblem.INVALID_CODE
                    400 to "EMAIL_CODE_EXPIRED" -> AuthProblem.EXPIRED_CODE
                    400 to "PASSWORD_UNCHANGED" -> AuthProblem.PASSWORD_UNCHANGED
                    409 to "GOOGLE_LINK_REQUIRED" -> AuthProblem.GOOGLE_LINK_REQUIRED
                    400 to "GOOGLE_EMAIL_UNSUPPORTED" -> AuthProblem.GOOGLE_EMAIL_UNSUPPORTED
                    503 to "GOOGLE_LOGIN_UNAVAILABLE" -> AuthProblem.NOT_CONFIGURED
                    409 to "USER_ALREADY_EXISTS" -> AuthProblem.ALREADY_EXISTS
                    403 to "USER_WITHDRAWN" -> AuthProblem.USER_WITHDRAWN
                    else -> if (response.status >= 500) AuthProblem.SERVER_ERROR else AuthProblem.INVALID_RESPONSE
                }
                AuthResult.Failure(problem, response.retryAfterSeconds?.coerceAtLeast(1))
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: java.io.IOException) { AuthResult.Failure(AuthProblem.UNAVAILABLE) }
    }
}
