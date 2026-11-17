package com.scare.app.data.repository

import com.scare.app.data.remote.*
import kotlinx.coroutines.CancellationException

sealed interface AiFeedbackResult<out T> {
    data class Content<T>(val value: T) : AiFeedbackResult<T>
    data class Failure(val status: Int = 0, val code: String? = null) : AiFeedbackResult<Nothing>
}
class AiFeedbackRepository(private val api: AiFeedbackApi?, private val tokens: AccessTokenProvider) {
    suspend fun consent(): AiFeedbackResult<AiFeedbackConsent> = call({ api!!.consent(it) }, api?.let { it::parseConsent })
    suspend fun consent(enabled: Boolean, policyVersion: String): AiFeedbackResult<AiFeedbackConsent> =
        call({ api!!.consent(it, enabled, policyVersion) }, api?.let { it::parseConsent })
    suspend fun evaluation(id: Long, generate: Boolean = false): AiFeedbackResult<AiFeedbackEvaluation> {
        require(id > 0)
        return call({ api!!.evaluation(it, id, generate) }, api?.let { client -> { body -> client.parseEvaluation(body, id) } })
    }
    private suspend fun <T> call(request: (String) -> ApiResponse, parse: ((String) -> T)?): AiFeedbackResult<T> {
        val token = tokens.accessToken()?.takeIf { it.isNotBlank() } ?: return AiFeedbackResult.Failure(401)
        val client = api ?: return AiFeedbackResult.Failure(code = "NOT_CONFIGURED")
        return try {
            val result = recordIo {
                if (!tokens.isSameContext(token)) return@recordIo AiFeedbackResult.Failure(401)
                val response = request(token)
                if (response.status in setOf(200, 202)) AiFeedbackResult.Content(checkNotNull(parse)(response.body))
                else AiFeedbackResult.Failure(response.status, client.error(response.body))
            }
            if (tokens.isSameContext(token)) result else AiFeedbackResult.Failure(401)
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: UnsupportedOperationException) { AiFeedbackResult.Failure(code = "NOT_CONFIGURED") }
        catch (_: java.io.IOException) { AiFeedbackResult.Failure(code = "NETWORK") }
        catch (_: RuntimeException) { AiFeedbackResult.Failure(code = "INVALID_RESPONSE") }
    }
}
