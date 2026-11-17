package com.scare.app.presentation.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.remote.*
import com.scare.app.data.repository.*
import com.scare.app.presentation.navigation.ExerciseNavigationViewModel
import com.scare.app.presentation.records.CompletedRecordPersistence

/** Activity ViewModelStore retains this graph across recreation, including candidate uncertainty history. */
class AppIntegrationViewModel(
    baseUrl: String,
    authTransport: AuthApiTransport? = null,
    recordTransport: ApiTransport? = null,
    userTransport: UserApiTransport? = null,
    allowLocalHttp: Boolean = false,
    pendingDirectory: java.io.File? = null
) : ViewModel() {
    val session = InMemoryAuthSession()
    val configurationAvailable: Boolean
    val authRepository: AuthRepository
    val recordRepository: ExerciseRecordRepository?
    val aiFeedbackRepository: AiFeedbackRepository
    val persistence: CompletedRecordPersistence?
    val routineRepository = RoutineRepository(runCatching { RoutineApi(baseUrl, allowLocalHttp = allowLocalHttp).apply { authenticate = session::authenticatedRequest } }.getOrNull(), session)
    val userProfileRepository: UserProfileRepository
    val passwordChangeRepository: PasswordChangeRepository
    val accountWithdrawalRepository: AccountWithdrawalRepository
    init {
        // Empty/invalid configuration never silently falls back to a different server or HTTP.
        val configured = runCatching { AuthHttpsTransport(baseUrl, allowLocalHttp) to
            ApiClient(baseUrl, allowLocalHttp = allowLocalHttp) }.getOrNull()
        configurationAvailable = configured != null
        val authApi = (authTransport ?: configured?.first)?.let(::AuthApi)
        authRepository = AuthRepository(authApi)
        authApi?.let(session::configureRefresh)
        val authenticatedRecords = (recordTransport ?: configured?.second)?.let { raw ->
            ApiTransport { method, path, token, candidate, body ->
                session.authenticatedRequest(token) { raw.execute(method, path, it, candidate, body) }
            }
        }
        recordRepository = authenticatedRecords?.let {
            ExerciseRecordRepository(ExerciseRecordApi(it), session, pendingDirectory?.let(::PendingRecordStore))
        }
        persistence = recordRepository?.let(::CompletedRecordPersistence)
        val authenticatedUsers = (userTransport ?: configured?.let { UserHttpsTransport(baseUrl, allowLocalHttp = allowLocalHttp) })?.let { raw ->
            object : UserApiTransport {
                override fun getAiConsent(token: String) = session.authenticatedRequest(token, raw::getAiConsent)
                override fun putAiConsent(token: String, body: String) = session.authenticatedRequest(token) { raw.putAiConsent(it, body) }
                override fun getMe(token: String) = session.authenticatedRequest(token, raw::getMe)
                override fun patchMe(token: String, body: String) = session.authenticatedRequest(token) { raw.patchMe(it, body) }
                override fun changePassword(token: String, body: String) = session.authenticatedRequest(token) { raw.changePassword(it, body) }
                override fun withdraw(token: String) = session.authenticatedRequest(token, raw::withdraw)
            }
        }
        val userApi = authenticatedUsers?.let(::UserApi)
        aiFeedbackRepository = AiFeedbackRepository(if (authenticatedUsers != null && authenticatedRecords != null)
            AiFeedbackApi(authenticatedUsers, authenticatedRecords) else null, session)
        userProfileRepository = UserProfileRepository(userApi, session)
        passwordChangeRepository = PasswordChangeRepository(userApi, session)
        accountWithdrawalRepository = AccountWithdrawalRepository(userApi, session)
    }
    fun logoutFactory(canLogout: () -> Boolean, onLoggedOut: (Boolean) -> Unit): ViewModelProvider.Factory =
        factory { LogoutViewModel(authRepository, session, canLogout, onLoggedOut) }
    fun passwordChangeFactory(canChange: () -> Boolean, onChanged: () -> Unit): ViewModelProvider.Factory =
        factory { PasswordChangeViewModel(passwordChangeRepository, session, canChange, onChanged) }
    fun accountWithdrawalFactory(canWithdraw: () -> Boolean, onSessionEnded: (Boolean) -> Unit): ViewModelProvider.Factory =
        factory { AccountWithdrawalViewModel(accountWithdrawalRepository, session, canWithdraw, onSessionEnded) }
    val authFactory: ViewModelProvider.Factory = factory { AuthViewModel(authRepository, session) }
    val myProfileFactory: ViewModelProvider.Factory = factory {
        com.scare.app.presentation.my.MyProfileViewModel(userProfileRepository, session.authContextRevision)
    }
    val aiFeedbackFactory: ViewModelProvider.Factory = factory { com.scare.app.presentation.records.AiFeedbackViewModel(aiFeedbackRepository) }
    val recordsFactory: ViewModelProvider.Factory = factory { com.scare.app.presentation.records.RecordsViewModel(recordRepository) }
    val exerciseFactory: ViewModelProvider.Factory = factory { ExerciseNavigationViewModel(persistence) }

    companion object {
        fun factory(baseUrl: String, pendingDirectory: java.io.File? = null): ViewModelProvider.Factory = factory {
            AppIntegrationViewModel(baseUrl, allowLocalHttp = com.scare.app.BuildConfig.DEBUG, pendingDirectory = pendingDirectory)
        }
        private fun <T : ViewModel> factory(create: () -> T): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                override fun <V : ViewModel> create(modelClass: Class<V>): V {
                    val value = create()
                    require(modelClass.isInstance(value))
                    @Suppress("UNCHECKED_CAST") return value as V
                }
            }
    }
}
