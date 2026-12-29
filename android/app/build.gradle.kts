import java.net.URI
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val licenseDir = layout.buildDirectory.dir("generated/licenseAssets")
val licenseAssets by tasks.registering(Sync::class) {
    from(rootProject.file("../LICENSE"), rootProject.file("../THIRD-PARTY-NOTICES.txt"), rootProject.file("../LICENSE-APACHE-2.0.txt"))
    into(licenseDir)
}

tasks.named("preBuild") { dependsOn(licenseAssets) }

val tinyLibs = layout.buildDirectory.dir("generated/tinyasr")
val buildTinyAsr by tasks.registering(Exec::class) {
    val source = rootProject.file("../native")
    inputs.files(fileTree(source) { include("*.rs", "*.py", "*.h", "*.c") })
    outputs.dir(tinyLibs)
    val sdk = androidComponents.sdkComponents.sdkDirectory
    doFirst {
        val ndk = System.getenv("ANDROID_NDK_HOME")?.let(::file)
            ?: sdk.get().asFile.resolve("ndk").listFiles()?.filter { it.isDirectory }?.maxByOrNull { it.name }
            ?: error("Install Android NDK r28+ to build TinyASR")
        commandLine(if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3",
            source.resolve("build.py"), "android", "--ndk", ndk, "--output", tinyLibs.get().asFile)
    }
}

tasks.named("preBuild") { dependsOn(buildTinyAsr) }

android {
    sourceSets.getByName("main").assets.srcDir(licenseDir)
    sourceSets.getByName("main").jniLibs.srcDir(tinyLibs)

    namespace = "ru.er_log.dictate"
    compileSdk = libs.versions.compileSdk.get().toInt()
    // Compress the four CPU variants in the universal APK. Android extracts
    // only the native libraries for the device's ABI during installation.
    packaging.jniLibs.useLegacyPackaging = true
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
        minSdk = libs.versions.minSdk.get().toInt()
        if (!splitApks) ndk.abiFilters += supportedAbis
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = providers.gradleProperty("dictateVersionCode").orNull?.toInt() ?: 5
        versionName = "1.4"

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
}

kotlin { jvmToolchain(17) }

// Upstream publishes its Android AAR as a GitHub release, outside Maven Central.
val sherpaVersion = "1.12.39"
val sherpaFile = "sherpa-onnx-static-link-onnxruntime-$sherpaVersion.aar"
val sherpaAar = layout.buildDirectory.file("native/$sherpaFile")
val prepareSherpa by tasks.registering {
    val digest = "fc2264f9c1bd287ab3a645a8f4941581ba55b110db082f65ba1fe0b6028dc471"
    inputs.property("sha256", digest)
    outputs.file(sherpaAar)
    doLast {
        fun valid(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)
            .joinToString("") { "%02x".format(it) } == digest
        val archive = sherpaAar.get().asFile
        if (archive.isFile && valid(archive.readBytes())) return@doLast
        val url = URI("https://github.com/k2-fsa/sherpa-onnx/releases/download/v$sherpaVersion/$sherpaFile")
        val bytes = url.toURL().openConnection().apply {
            connectTimeout = 30_000
            readTimeout = 90_000
        }.getInputStream().use { it.readBytes() }
        check(valid(bytes))
        archive.writeBytes(bytes)
    }
}

dependencies {
    implementation(project(":mobile"))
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
    implementation(files(sherpaAar).builtBy(prepareSherpa))
    implementation("org.apache.commons:commons-compress:1.28.0")

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.mockk)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.datastore.preferences)

    implementation(libs.navigation.compose)
}
