plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "ru.er_log.dictate"
    compileSdk = 35
    // Compress the four CPU variants in the universal APK. Android extracts
    // only the native libraries for the device's ABI during installation.
    packaging.jniLibs.useLegacyPackaging = true
    // JNA ships legacy ABIs with no matching Vosk library in the universal split.
    packaging.jniLibs.excludes += setOf("lib/armeabi/**", "lib/mips/**", "lib/mips64/**")

    val supportedAbis = listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
    val splitApks = providers.gradleProperty("splitApks").orNull.toBoolean()
    splits.abi {
        isEnable = splitApks
        reset()
        include(*supportedAbis.toTypedArray())
        isUniversalApk = true
    }

    defaultConfig {
        applicationId = "ru.er_log.dictate"
        minSdk = 26
        if (!splitApks) ndk.abiFilters += supportedAbis
        targetSdk = 35
        versionCode = providers.gradleProperty("dictateVersionCode").orNull?.toInt() ?: 4
        versionName = "1.3"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.compose)

    val composeBom = platform(libs.compose.bom)
    implementation(composeBom)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material.icons.core)

    implementation(libs.material)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.service)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.koin.android)
    implementation(libs.koin.androidx.compose)

    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.work.runtime)
    implementation(libs.vosk) { artifact { type = "aar" }; isTransitive = false }
    implementation(libs.jna) { artifact { type = "aar" }; isTransitive = false }

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.mockk)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.kotlinx.datetime)

    implementation(libs.datastore.preferences)

    implementation(libs.navigation.compose)
}
