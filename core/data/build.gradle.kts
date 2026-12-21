plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

android {
    namespace = "io.github.rhlshlt.expensetracker.data"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

room {
    // The generated schema files are committed: upgrade tests compare against them.
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    api(projects.core.domain)
    api(libs.coroutines.android)
    implementation(libs.core.ktx)
    implementation(libs.coroutines.play)
    implementation(libs.koin.android)
    implementation(libs.ktor.okhttp)
    implementation(libs.play.auth)
    implementation(libs.room.ktx)
    implementation(libs.room.runtime)
    implementation(libs.sqlcipher)
    implementation(libs.serialization.json)
    implementation(libs.sqlite)
    implementation(libs.supabase.auth)
    implementation(libs.supabase.postgrest)
    implementation(libs.supabase.functions)
    implementation(libs.tink)
    ksp(libs.room.compiler)

    testImplementation(libs.androidx.junit)
    testImplementation(libs.androidx.runner)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.runner)
    androidTestImplementation(libs.tink)
}
