import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Relay's Telegram API keys, built into release builds so people only scan a QR code or enter their
// number to sign in. Read from local.properties, or from TG_API_ID / TG_API_HASH environment
// variables (CI secrets). Without them the app asks for keys on first launch.
val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
fun key(name: String): String? = localProps.getProperty(name)?.trim()?.takeIf { it.isNotEmpty() } ?: System.getenv(name)?.trim()?.takeIf { it.isNotEmpty() }

android {
    namespace = "com.dote.relay"
    compileSdk = 37 // tdl-coroutines 15 requires 37

    defaultConfig {
        applicationId = "com.dote.relay"
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("int", "TG_API_ID", (key("TG_API_ID")?.toIntOrNull() ?: 0).toString())
        buildConfigField("String", "TG_API_HASH", "\"${key("TG_API_HASH")?.filter { it.isLetterOrDigit() } ?: ""}\"")
        // Optional keys for movie details (TMDB) and outside ratings (OMDb). Without them the app asks in settings.
        buildConfigField("String", "TMDB_API_KEY", "\"${key("TMDB_API_KEY")?.filter { it.isLetterOrDigit() } ?: ""}\"")
        buildConfigField("String", "OMDB_API_KEY", "\"${key("OMDB_API_KEY")?.filter { it.isLetterOrDigit() } ?: ""}\"")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // A real release key, from keystore.properties (git-ignored) or RELAY_KEYSTORE_* environment
    // variables. See docs/BUILDING.md. Without one, release builds use the local debug key.
    val keystoreProps = Properties().apply {
        val file = rootProject.file("keystore.properties")
        if (file.exists()) file.inputStream().use { load(it) }
    }
    fun signing(name: String, env: String): String? =
        keystoreProps.getProperty(name)?.trim()?.takeIf { it.isNotEmpty() } ?: System.getenv(env)?.trim()?.takeIf { it.isNotEmpty() }
    val releaseStore = signing("storeFile", "RELAY_KEYSTORE_FILE")?.let { rootProject.file(it) }?.takeIf { it.exists() }
    signingConfigs {
        if (releaseStore != null) create("release") {
            storeFile = releaseStore
            storePassword = signing("storePassword", "RELAY_KEYSTORE_PASSWORD")
            keyAlias = signing("keyAlias", "RELAY_KEY_ALIAS")
            keyPassword = signing("keyPassword", "RELAY_KEY_PASSWORD")
        }
    }

    buildTypes {
        // The build to use day to day. R8 compiles and shrinks the code, which makes Compose
        // several times faster than the debug build and keeps scrolling smooth.
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // The release key when one is set up; otherwise the local debug key, so a release build
            // still installs over a debug build without losing data.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Library, sync, lyrics, playlists and sign in, shared with the desktop app.
    sourceSets["main"].kotlin.srcDir("../shared/src/main/kotlin")
    // The Java pieces of it (accents, web requests), shared with the desktop app; iOS has its own.
    sourceSets["main"].kotlin.srcDir("../shared/src/jvmMain/kotlin")

    packaging {
        jniLibs { useLegacyPackaging = true }
        resources.excludes += setOf("META-INF/*.version", "DebugProbesKt.bin")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("dev.g000sha256:tdl-coroutines:15.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // Used by the shared code so it also runs on iPhone: JSON, files and locks.
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-io-core:0.9.1")
    implementation("org.jetbrains.kotlinx:atomicfu:0.33.0")

    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    // The on-screen video controls for Movies mode: seek bar, subtitles, audio tracks.
    implementation("androidx.media3:media3-ui:1.11.1")

    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")

    implementation("com.google.zxing:core:3.5.4")

    testImplementation("junit:junit:4.13.2")
}
