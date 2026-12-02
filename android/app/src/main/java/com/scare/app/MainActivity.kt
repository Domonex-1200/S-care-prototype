package com.scare.app

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import com.scare.app.presentation.navigation.ExerciseNavigationViewModel
import com.scare.app.ui.ScareApp
import com.scare.app.ui.auth.AuthRoot
import com.scare.app.ui.my.AccountProfilePhoto
import com.scare.app.presentation.auth.AppIntegrationViewModel
import com.scare.app.presentation.auth.AuthViewModel
import com.scare.app.presentation.navigation.AppNavigationViewModel
import com.scare.app.ui.theme.ScareTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val origin = BuildConfig.SCARE_BACKEND_BASE_URL
        val originKey = java.security.MessageDigest.getInstance("SHA-256").digest(origin.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val workoutSettings = com.scare.app.data.settings.AndroidWorkoutPreferences.get(this)
        val integration = ViewModelProvider(this, AppIntegrationViewModel.factory(origin,
            java.io.File(noBackupFilesDir, "pending-records/$originKey"),
            com.scare.app.data.auth.AndroidSavedLoginStore(noBackupFilesDir, originKey),
            workoutPreferences = { workoutSettings.state.value }))[AppIntegrationViewModel::class.java]
        val auth = ViewModelProvider(this, integration.authFactory)[AuthViewModel::class.java]
        val navigation = ViewModelProvider(this, integration.exerciseFactory)[ExerciseNavigationViewModel::class.java]
        val aiFeedback = ViewModelProvider(this, integration.aiFeedbackFactory)[com.scare.app.presentation.records.AiFeedbackViewModel::class.java]
        val records = ViewModelProvider(this, integration.recordsFactory)[com.scare.app.presentation.records.RecordsViewModel::class.java]
        val myProfile = ViewModelProvider(this, integration.myProfileFactory)[com.scare.app.presentation.my.MyProfileViewModel::class.java]
        val appNavigation = ViewModelProvider(this)[AppNavigationViewModel::class.java]
        val clearAccountData = {
            aiFeedback.leave()
            records.clearForAuthChange()
            myProfile.leave()
            appNavigation.resetAfterLogout(navigation)
        }
        val logout = ViewModelProvider(this, integration.logoutFactory(
            canLogout = { appNavigation.canLogout(navigation) && myProfile.state.value.edit?.saving != true },
            onLoggedOut = { localOnly ->
                clearAccountData()
                auth.resetAfterLogout(localOnly)
            }
        ))[com.scare.app.presentation.auth.LogoutViewModel::class.java]
        val passwordChange = ViewModelProvider(this, integration.passwordChangeFactory(
            canChange = { appNavigation.canLogout(navigation) && myProfile.state.value.edit?.saving != true &&
                logout.state.value.stage == com.scare.app.presentation.auth.LogoutStage.NONE },
            onChanged = {
                clearAccountData()
                auth.passwordChanged()
            }
        ))[com.scare.app.presentation.auth.PasswordChangeViewModel::class.java]
        val withdrawal = ViewModelProvider(this, integration.accountWithdrawalFactory(
            canWithdraw = { appNavigation.canLogout(navigation) && myProfile.state.value.edit?.saving != true &&
                logout.state.value.stage == com.scare.app.presentation.auth.LogoutStage.NONE && !passwordChange.state.value.open },
            onSessionEnded = { serverConfirmed ->
                clearAccountData()
                auth.accountWithdrawalEnded(serverConfirmed)
            }
        ))[com.scare.app.presentation.auth.AccountWithdrawalViewModel::class.java]
        setContent {
            androidx.compose.runtime.LaunchedEffect(auth) { auth.restoreLogin() }
            val revision by integration.session.authContextRevision.collectAsState()
            val authenticated by integration.session.isAuthenticated.collectAsState()
            val profilePhotoAccount = androidx.compose.runtime.remember(revision, authenticated) {
                if (authenticated) integration.session.accountScope() else null
            }
            androidx.compose.runtime.LaunchedEffect(revision, authenticated) {
                navigation.accountChanged(integration.session.accountScope())
                if (authenticated) integration.recordRepository?.pendingRecord()?.let(navigation::restorePending)
                else if (revision > 0) {
                    clearAccountData()
                    auth.showSignedOutOptions()
                }
            }
            ScareTheme {
                AuthRoot(auth, Modifier.fillMaxSize()) {
                    AccountProfilePhoto(
                        repository = integration.profilePhotoRepository,
                        accountScope = profilePhotoAccount,
                    ) {
                        ScareApp(appNavigation, navigation, Modifier.fillMaxSize(), recordsViewModel = records, myProfileViewModel = myProfile, onLogout = { if (!passwordChange.state.value.open && !withdrawal.state.value.open) logout.requestLogout() }, onChangePassword = { if (!withdrawal.state.value.open) passwordChange.open() }, onWithdraw = withdrawal::open, aiFeedback = aiFeedback)
                    }
                    com.scare.app.ui.auth.LogoutDialogs(logout)
                    com.scare.app.ui.auth.PasswordChangeRoute(passwordChange)
                    com.scare.app.ui.auth.AccountWithdrawalRoute(withdrawal)
                }
            }
        }
    }
}
