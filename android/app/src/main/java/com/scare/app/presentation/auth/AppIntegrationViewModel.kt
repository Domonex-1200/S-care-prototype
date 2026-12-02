package com.scare.app.presentation.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.scare.app.data.auth.InMemoryAuthSession
import com.scare.app.data.auth.SavedLoginStore
import com.scare.app.data.profile.ProfilePhotoRepository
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
    pendingDirectory: java.io.File? = null,
    savedLoginStore: SavedLoginStore? = null,
    private val workoutPreferences: (() -> com.scare.app.data.settings.WorkoutPreferences)? = null
) : ViewModel() {
    val session = InMemoryAuthSession(savedLoginStore)
    val configurationAvailable: Boolean
    val authRepository: AuthRepository
    val recordRepository: ExerciseRecordRepository?
    val aiFeedbackRepository: AiFeedbackRepository
    val persistence: CompletedRecordPersistence?
    val userProfileRepository: UserProfileRepository
    internal val profilePhotoRepository: ProfilePhotoRepository?
    val passwordChangeRepository: PasswordChangeRepository
    val accountWithdrawalRepository: AccountWithdrawalRepository
    private val bodyMeasurementRepository: BodyMeasurementRepository?
    private val mealDiaryRepository: MealDiaryRepository?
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
            ExerciseRecordRepository(ExerciseRecordApi(it, includePoseTrend = recordTransport == null), session, pendingDirectory?.let(::PendingRecordStore))
        }
        persistence = recordRepository?.let(::CompletedRecordPersistence)
        val authenticatedUsers = (userTransport ?: configured?.let { UserHttpsTransport(baseUrl, allowLocalHttp = allowLocalHttp) })?.let { raw ->
            object : UserApiTransport {
                override fun mealDiary(method: String, suffix: String, token: String, body: String?) =
                    session.authenticatedRequest(token) { raw.mealDiary(method, suffix, it, body) }
                override fun bodyMeasurements(method: String, suffix: String, token: String, body: String?) =
                    session.authenticatedRequest(token) { raw.bodyMeasurements(method, suffix, it, body) }
                override fun linkGoogle(token: String, body: String) = session.authenticatedRequest(token) { raw.linkGoogle(it, body) }
                override fun getAiConsent(token: String) = session.authenticatedRequest(token, raw::getAiConsent)
                override fun putAiConsent(token: String, body: String) = session.authenticatedRequest(token) { raw.putAiConsent(it, body) }
                override fun getMe(token: String) = session.authenticatedRequest(token, raw::getMe)
                override fun patchMe(token: String, body: String) = session.authenticatedRequest(token) { raw.patchMe(it, body) }
                override fun changePassword(token: String, body: String) = session.authenticatedRequest(token) { raw.changePassword(it, body) }
                override fun withdraw(token: String) = session.authenticatedRequest(token, raw::withdraw)
                override fun profilePhoto(method: String, token: String, body: String?) =
                    session.authenticatedRequest(token) { raw.profilePhoto(method, it, body) }
            }
        }
        val userApi = authenticatedUsers?.let(::UserApi)
        aiFeedbackRepository = AiFeedbackRepository(if (authenticatedUsers != null && authenticatedRecords != null)
            AiFeedbackApi(authenticatedUsers, authenticatedRecords, includeAnalysis = recordTransport == null) else null, session)
        userProfileRepository = UserProfileRepository(userApi, session)
        profilePhotoRepository = authenticatedUsers?.let { ProfilePhotoRepository(it, session) }
        passwordChangeRepository = PasswordChangeRepository(userApi, session)
        accountWithdrawalRepository = AccountWithdrawalRepository(userApi, session)
        bodyMeasurementRepository = authenticatedUsers?.let { BodyMeasurementRepository(it, session) }
        mealDiaryRepository = authenticatedUsers?.let { MealDiaryRepository(it, session) }
    }
    fun logoutFactory(canLogout: () -> Boolean, onLoggedOut: (Boolean) -> Unit): ViewModelProvider.Factory =
        factory { LogoutViewModel(authRepository, session, canLogout, onLoggedOut) }
    fun passwordChangeFactory(canChange: () -> Boolean, onChanged: () -> Unit): ViewModelProvider.Factory =
        factory { PasswordChangeViewModel(passwordChangeRepository, session, canChange, onChanged) }
    fun accountWithdrawalFactory(canWithdraw: () -> Boolean, onSessionEnded: (Boolean) -> Unit): ViewModelProvider.Factory =
        factory { AccountWithdrawalViewModel(accountWithdrawalRepository, session, canWithdraw, onSessionEnded) }
    val authFactory: ViewModelProvider.Factory = factory { AuthViewModel(authRepository, session, elapsedMs = android.os.SystemClock::elapsedRealtime) }
    val myProfileFactory: ViewModelProvider.Factory = factory {
        com.scare.app.presentation.my.MyProfileViewModel(userProfileRepository, session.authContextRevision,
            bodyMeasurements = bodyMeasurementRepository, mealDiary = mealDiaryRepository)
    }
    val aiFeedbackFactory: ViewModelProvider.Factory = factory { com.scare.app.presentation.records.AiFeedbackViewModel(aiFeedbackRepository) }
    val recordsFactory: ViewModelProvider.Factory = factory { com.scare.app.presentation.records.RecordsViewModel(recordRepository) }
    val exerciseFactory: ViewModelProvider.Factory = factory {
        ExerciseNavigationViewModel(persistence, readPreferences = workoutPreferences)
    }

    companion object {
        fun factory(baseUrl: String, pendingDirectory: java.io.File? = null,
            savedLoginStore: SavedLoginStore? = null,
            workoutPreferences: (() -> com.scare.app.data.settings.WorkoutPreferences)? = null): ViewModelProvider.Factory = factory {
            AppIntegrationViewModel(baseUrl, allowLocalHttp = com.scare.app.BuildConfig.DEBUG,
                pendingDirectory = pendingDirectory, savedLoginStore = savedLoginStore, workoutPreferences = workoutPreferences)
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
