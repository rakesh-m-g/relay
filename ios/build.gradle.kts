// Relay for iPhone. The shared code (library, sign in, sync, lyrics, playlists) is the same folder
// the Android and Windows apps compile; this module builds it for iOS together with the iPhone's
// own pieces in src/iosMain, into the RelayKit framework that the Xcode app in iosApp/ loads.
//
// iOS can only be compiled on a Mac. On Windows the iOS targets are skipped; the JVM target is
// there so the shared code can still be checked to compile without Java-only parts.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
}

kotlin {
    jvm()
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "RelayKit"
            isStatic = true
        }
    }

    sourceSets {
        commonMain {
            kotlin.srcDir("../shared/src/main/kotlin")
            dependencies {
                api("dev.g000sha256:tdl-coroutines:15.0.0")
                api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
                implementation("org.jetbrains.kotlinx:kotlinx-io-core:0.9.1")
                implementation("org.jetbrains.kotlinx:atomicfu:0.33.0")
            }
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmMain {
            kotlin.srcDir("../shared/src/jvmMain/kotlin")
        }
    }
}
