package com.scare.app.data.repository

import com.scare.app.data.remote.*
import kotlinx.coroutines.CancellationException
import java.io.IOException

enum class AccountWithdrawalResult {
    WITHDRAWN, UNAUTHENTICATED, FORBIDDEN, ALREADY_WITHDRAWN,
    SERVER_UNCERTAIN, NETWORK_UNCERTAIN, UNEXPECTED_UNCERTAIN, NOT_CONFIGURED, AUTH_CONTEXT_CHANGED
}

/** A repeated DELETE may return USER_WITHDRAWN, not 204. Never retry or infer a prior success. */
class AccountWithdrawalRepository(private val api: UserApi?, private val tokens: AccessTokenProvider) {
    suspend fun withdraw(): AccountWithdrawalResult {
        val token = tokens.accessToken()?.takeIf { it.isNotBlank() } ?: return AccountWithdrawalResult.UNAUTHENTICATED
        val client = api ?: return AccountWithdrawalResult.NOT_CONFIGURED
        val result = try {
            recordIo {
                if (!tokens.isSameContext(token)) return@recordIo AccountWithdrawalResult.AUTH_CONTEXT_CHANGED
                val response = client.withdraw(token)
                when {
                    response.status == 204 -> AccountWithdrawalResult.WITHDRAWN
                    response.status == 401 -> AccountWithdrawalResult.UNAUTHENTICATED
                    response.status == 403 -> if (client.errorCode(response.body) == "USER_WITHDRAWN")
                        AccountWithdrawalResult.ALREADY_WITHDRAWN else AccountWithdrawalResult.FORBIDDEN
                    response.status in 500..599 -> AccountWithdrawalResult.SERVER_UNCERTAIN
                    else -> AccountWithdrawalResult.UNEXPECTED_UNCERTAIN
                }
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: UnsupportedOperationException) { AccountWithdrawalResult.NOT_CONFIGURED }
        catch (_: IOException) { AccountWithdrawalResult.NETWORK_UNCERTAIN }
        catch (_: RuntimeException) { AccountWithdrawalResult.UNEXPECTED_UNCERTAIN }
        return if (!tokens.isSameContext(token)) AccountWithdrawalResult.AUTH_CONTEXT_CHANGED else result
    }
}
