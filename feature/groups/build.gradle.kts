plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.rhlshlt.expensetracker.groups"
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
    // Group expenses use the same form parts and categories as personal entries.
    implementation(projects.feature.personal)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    // Scans an invitation without the camera permission: Google's scanner asks for nothing.
    implementation(libs.code.scanner)
    implementation(libs.coroutines.play)
    implementation(libs.zxing)
    implementation(libs.koin.compose.viewmodel)
    implementation(libs.lifecycle.runtime.compose)
}
