package com.scare.app.data.repository

import com.scare.app.data.remote.*
import kotlinx.coroutines.CancellationException

sealed interface UserProfileReadResult {
    class Content(val profile: UserProfileResponse) : UserProfileReadResult
    data object Unauthenticated : UserProfileReadResult
    data object AuthContextChanged : UserProfileReadResult
    data class Rejected(val status: Int) : UserProfileReadResult
    data object NetworkUnavailable : UserProfileReadResult
    data object InvalidResponse : UserProfileReadResult
    data object NotConfigured : UserProfileReadResult
}

/** Reuses the app's provider, without retaining profile data or logging response bodies. */
class UserProfileRepository(private val api: UserApi?, private val tokens: AccessTokenProvider) {
    suspend fun linkGoogle(idToken: String): UserProfileReadResult =
        execute { client, token -> client.linkGoogle(token, idToken) }

    suspend fun getMyProfile(): UserProfileReadResult = execute { client, token -> client.getMe(token) }
    suspend fun updateMyProfile(request: ProfileUpdateRequest): UserProfileReadResult =
        execute { client, token -> client.patchMe(token, request) }

    private suspend fun execute(call: (UserApi, String) -> ApiResponse): UserProfileReadResult {
        val token = tokens.accessToken()?.takeIf { it.isNotBlank() }
            ?: return UserProfileReadResult.Unauthenticated
        val client = api ?: return UserProfileReadResult.NotConfigured
        val result = try {
            recordIo {
                if (!tokens.isSameContext(token)) return@recordIo UserProfileReadResult.AuthContextChanged
                val response = call(client, token)
                when (response.status) {
                    200 -> try { UserProfileReadResult.Content(client.profile(response.body)) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: RuntimeException) { UserProfileReadResult.InvalidResponse }
                        catch (_: java.io.IOException) { UserProfileReadResult.InvalidResponse }
                    401 -> UserProfileReadResult.Unauthenticated
                    else -> UserProfileReadResult.Rejected(response.status)
                }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: java.io.IOException) { UserProfileReadResult.NetworkUnavailable }
        catch (_: RuntimeException) { UserProfileReadResult.InvalidResponse }
        return if (!tokens.isSameContext(token)) UserProfileReadResult.AuthContextChanged else result
    }
}
