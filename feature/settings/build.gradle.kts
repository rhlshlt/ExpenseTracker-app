plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.rhlshlt.expensetracker.settings"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(projects.core.data)
    implementation(projects.core.ui)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.credentials)
    implementation(libs.credentials.play)
    // Scans the code of a new phone without the camera permission: Google's scanner asks for nothing.
    implementation(libs.code.scanner)
    implementation(libs.coroutines.play)
    implementation(libs.googleid)
    implementation(libs.koin.compose.viewmodel)
    implementation(libs.lifecycle.runtime.compose)
}
