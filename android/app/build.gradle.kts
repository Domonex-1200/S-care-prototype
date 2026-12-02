plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// No default host. Supply -PSCARE_BACKEND_BASE_URL=https://your-server or the equivalent environment variable.
val backendBaseUrl = providers.gradleProperty("SCARE_BACKEND_BASE_URL")
    .orElse(providers.environmentVariable("SCARE_BACKEND_BASE_URL")).getOrElse("")
val backendBaseUrlLiteral = backendBaseUrl.replace("\\", "\\\\").replace("\"", "\\\"")
    .replace("\r", "\\r").replace("\n", "\\n")

val googleClientId = providers.gradleProperty("SCARE_GOOGLE_CLIENT_ID")
    .orElse(providers.environmentVariable("SCARE_GOOGLE_CLIENT_ID")).getOrElse("").trim()
require(googleClientId.isEmpty() || googleClientId.matches(Regex("[A-Za-z0-9-]+\\.apps\\.googleusercontent\\.com")))

android {
    namespace = "com.scare.app"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.scare.app"
        minSdk = 24
        targetSdk = 37
        versionCode = 32
        versionName = "3.8.19"
        buildConfigField("String", "SCARE_BACKEND_BASE_URL", "\"$backendBaseUrlLiteral\"")

        buildConfigField("String", "SCARE_GOOGLE_CLIENT_ID", "\"$googleClientId\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true

        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.credentials:credentials:1.5.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.5.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    implementation(libs.gson)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mediapipe.tasks.vision)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
}
