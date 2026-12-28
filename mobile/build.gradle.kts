plugins {
    kotlin("multiplatform") version "2.3.20"
    id("org.jetbrains.compose") version "1.10.3"
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.20"
}

kotlin {
    jvmToolchain(17)
    jvm()
    if (System.getProperty("os.name").startsWith("Mac")) {
        listOf(iosArm64(), iosSimulatorArm64(), iosX64()).forEach { target ->
            target.compilations.getByName("main").cinterops.create("sherpa") {
                includeDirs("../ios/Vendor/sherpa-onnx.xcframework/Headers")
            }
            target.binaries.framework {
                baseName = "DictateKit"
                isStatic = true
            }
        }
    }
    sourceSets {
        commonMain {
            kotlin.srcDir("src/clientMain/kotlin")
            dependencies {
                implementation(compose.foundation)
                implementation(compose.ui)
                implementation("org.jetbrains.compose.material3:material3:1.9.0")
                implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
                implementation("org.jetbrains.androidx.navigation:navigation-compose:2.9.2")
                implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.9.6")
                implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
            }
        }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}
