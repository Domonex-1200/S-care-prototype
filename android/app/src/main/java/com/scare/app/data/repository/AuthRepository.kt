package com.scare.app.data.repository

import com.scare.app.data.remote.*
import kotlinx.coroutines.CancellationException

enum class AuthProblem {
    RESEND_WAIT, CODE_LOCKED, VALIDATION, INVALID_CREDENTIALS, NOT_VERIFIED, INVALID_CODE, EXPIRED_CODE,
    ALREADY_EXISTS, USER_WITHDRAWN, UNAVAILABLE, SERVER_ERROR, INVALID_RESPONSE, NOT_CONFIGURED
}
sealed interface AuthResult<out T> {
    class Success<T>(val value: T) : AuthResult<T>
    data class Failure(val problem: AuthProblem, val retryAfterSeconds: Long? = null) : AuthResult<Nothing>
}

/** HTTP/code mapping only; server messages and credentials never become UI data. */
class AuthRepository(private val api: AuthApi?) {
    // Never exposed as UI state or persisted with credentials.
    private var verifiedEmail: String? = null
    private var ticket: String? = null

    suspend fun sendVerificationCode(email: String): AuthResult<Unit> =
        if (email.isBlank()) invalid() else request(204, { api!!.sendCode(EmailSendCodeRequest(email)) }) { Unit }
    suspend fun verifyCode(email: String, code: String): AuthResult<Unit> =
        if (email.isBlank() || !code.matches(Regex("[0-9]{6}"))) invalid()
        else request(200, { api!!.verifyCode(EmailVerifyCodeRequest(email, code)) }) {
            ticket = api!!.verificationTicket(it); verifiedEmail = email.trim().lowercase(); Unit
        }
    suspend fun signup(email: String, password: String): AuthResult<Unit> =
        if (email.isBlank() || password.isBlank()) invalid()
        else if (ticket == null || verifiedEmail != email.trim().lowercase()) AuthResult.Failure(AuthProblem.NOT_VERIFIED)
        else request(201, { api!!.signup(SignupRequest(email, password, ticket)) }) {
            ticket = null; verifiedEmail = null; Unit
        }
    suspend fun login(email: String, password: String): AuthResult<TokenResponse> =
        if (email.isBlank() || password.isBlank()) invalid()
        else request(200, { api!!.login(LoginRequest(email, password)) }) { api!!.tokens(it) }

    suspend fun logout(refreshToken: String): AuthResult<Unit> =
        if (refreshToken.isBlank() || refreshToken.length > 512) invalid()
        else request(204, { api!!.logout(LogoutRequest(refreshToken)) }) { Unit }

    private fun invalid() = AuthResult.Failure(AuthProblem.VALIDATION)
    private suspend fun <T> request(expected: Int, call: () -> ApiResponse, parse: (String) -> T): AuthResult<T> {
        if (api == null) return AuthResult.Failure(AuthProblem.NOT_CONFIGURED)
        return try {
            val response = recordIo(call)
            if (response.status == expected) {
                try { AuthResult.Success(parse(response.body)) }
                catch (_: IllegalArgumentException) { AuthResult.Failure(AuthProblem.INVALID_RESPONSE) }
                catch (_: IllegalStateException) { AuthResult.Failure(AuthProblem.INVALID_RESPONSE) }
                catch (_: com.google.gson.JsonParseException) { AuthResult.Failure(AuthProblem.INVALID_RESPONSE) }
            } else {
                val problem = when (response.status to api.errorCode(response.body)) {
                    429 to "EMAIL_RESEND_TOO_SOON" -> AuthProblem.RESEND_WAIT
                    429 to "EMAIL_VERIFICATION_LOCKED" -> AuthProblem.CODE_LOCKED
                    400 to "VALIDATION_ERROR" -> AuthProblem.VALIDATION
                    401 to "AUTH_INVALID_CREDENTIALS" -> AuthProblem.INVALID_CREDENTIALS
                    400 to "EMAIL_NOT_VERIFIED", 403 to "EMAIL_NOT_VERIFIED" -> AuthProblem.NOT_VERIFIED
                    400 to "EMAIL_INVALID_CODE" -> AuthProblem.INVALID_CODE
                    400 to "EMAIL_CODE_EXPIRED" -> AuthProblem.EXPIRED_CODE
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
