package com.scare.app.data.repository

import com.scare.app.data.remote.*
import kotlinx.coroutines.CancellationException
import java.io.IOException

enum class PasswordChangeResult {
    CHANGED, CURRENT_MISMATCH, UNCHANGED, VALIDATION, UNAUTHENTICATED, FORBIDDEN,
    OUTCOME_UNKNOWN, NOT_CONFIGURED, AUTH_CONTEXT_CHANGED
}

/** No retry: the server may have committed a change even when its response was lost. */
class PasswordChangeRepository(private val api: UserApi?, private val tokens: AccessTokenProvider) {
    suspend fun change(current: String, replacement: String): PasswordChangeResult {
        val token = tokens.accessToken()?.takeIf { it.isNotBlank() } ?: return PasswordChangeResult.UNAUTHENTICATED
        val client = api ?: return PasswordChangeResult.NOT_CONFIGURED
        val result = try {
            recordIo {
                if (!tokens.isSameContext(token)) return@recordIo PasswordChangeResult.AUTH_CONTEXT_CHANGED
                val response = client.changePassword(token, PasswordChangeRequest(current, replacement))
                when (response.status) {
                    204 -> PasswordChangeResult.CHANGED
                    400 -> when (client.passwordErrorCode(response.body)) {
                        "PASSWORD_MISMATCH" -> PasswordChangeResult.CURRENT_MISMATCH
                        "PASSWORD_UNCHANGED" -> PasswordChangeResult.UNCHANGED
                        "VALIDATION_ERROR" -> PasswordChangeResult.VALIDATION
                        else -> PasswordChangeResult.OUTCOME_UNKNOWN
                    }
                    401 -> PasswordChangeResult.UNAUTHENTICATED
                    403 -> PasswordChangeResult.FORBIDDEN
                    else -> PasswordChangeResult.OUTCOME_UNKNOWN
                }
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: UnsupportedOperationException) { PasswordChangeResult.NOT_CONFIGURED }
        catch (_: IOException) { PasswordChangeResult.OUTCOME_UNKNOWN }
        catch (_: RuntimeException) { PasswordChangeResult.OUTCOME_UNKNOWN }
        return if (!tokens.isSameContext(token)) PasswordChangeResult.AUTH_CONTEXT_CHANGED else result
    }
}
