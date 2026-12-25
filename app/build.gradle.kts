plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
}

// Every build on GitHub gets a higher number, so phones accept it as an update. The public
// repository started counting again from 1 on 22 December 2026; the private one had reached less
// than 1000, so this keeps every new build above every older one. Doubled, because the Play Store
// version takes the number after it.
val buildNumber = (providers.environmentVariable("GITHUB_RUN_NUMBER").orNull?.toInt()?.plus(1000) ?: 1) * 2

android {
    namespace = "io.github.rhlshlt.expensetracker"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "io.github.rhlshlt.expensetracker"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = buildNumber
        // Set from the version tag when a release is built.
        versionName = providers.environmentVariable("VERSION_NAME").orNull ?: "0.9.0"
    }

    signingConfigs {
        getByName("debug") {
            // The test app's key, written by GitHub from the DEBUG_KEYSTORE secret. Without it, for
            // example on a fresh PC, Android's own debug key is used.
            file("debug.keystore").takeIf { it.exists() }?.let { storeFile = it }
        }
        // The key and its password exist only in GitHub's secrets and in the owner's own copy.
        providers.environmentVariable("RELEASE_KEY_FILE").orNull?.let { keyFile ->
            create("release") {
                storeFile = file(keyFile)
                storeType = "PKCS12"
                storePassword = providers.environmentVariable("RELEASE_KEY_PASSWORD").orNull
                keyAlias = "evenup"
                keyPassword = storePassword
            }
        }
    }

    buildTypes {
        debug {
            // Test builds install next to the real app and never touch its data.
            applicationIdSuffix = ".dev"
        }
        release {
            // Without the key, for example on a PC, the app is built but not signed.
            signingConfig = signingConfigs.findByName("release")
        }
        // The same app with the same key, for the Play Store: it can notice bank messages, and leaves
        // updates to the Play Store.
        create("play") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
        }
    }

    sourceSets {
        // Noticing bank messages is only in these two.
        getByName("debug").manifest.srcFile("src/messages/AndroidManifest.xml")
        getByName("play").manifest.srcFile("src/messages/AndroidManifest.xml")
    }

    bundle {
        // Both languages stay in the app, so that switching works without a download.
        language { enableSplit = false }
    }

    androidResources {
        // Lets the user choose the app's language in Android settings.
        generateLocaleConfig = true
        localeFilters += listOf("en", "hi")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        checkDependencies = true
        // New library versions are chosen deliberately, not because a build suddenly complains.
        disable += listOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
        warningsAsErrors = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

androidComponents {
    // One higher than the website version of the same release. With the same number, the Play Store
    // would not replace the website version on a phone.
    onVariants(selector().withBuildType("play")) { variant ->
        variant.outputs.forEach { it.versionCode.set(buildNumber + 1) }
    }
}

dependencies {
    implementation(projects.core.data)
    implementation(projects.core.ui)
    implementation(projects.feature.groups)
    implementation(projects.feature.personal)
    implementation(projects.feature.settings)
    implementation(libs.activity.compose)
    implementation(libs.biometric)
    implementation(libs.core.ktx)
    implementation(libs.coroutines.play)
    implementation(libs.firebase.messaging)
    implementation(libs.fragment.ktx)
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)
    implementation(libs.koin.android)
    implementation(libs.koin.compose.viewmodel)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.navigation3)
    implementation(libs.navigation3.runtime)
    implementation(libs.navigation3.ui)
    implementation(libs.serialization.core)
    implementation(libs.splashscreen)
    implementation(libs.work.runtime)

    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.androidx.junit)
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
}
