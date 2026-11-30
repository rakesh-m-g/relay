import java.util.Properties
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
}

val appVersion = "0.1.0"

// Relay's Telegram API keys, built into release builds so people only scan a QR code to sign in.
// Read from local.properties, or from TG_API_ID / TG_API_HASH environment variables (CI secrets).
// Without them the app asks for keys on first launch.
val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}
fun key(name: String): String? = localProps.getProperty(name)?.trim()?.takeIf { it.isNotEmpty() } ?: System.getenv(name)?.trim()?.takeIf { it.isNotEmpty() }

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    // Library, sync, lyrics, playlists and sign in, shared with the Android app.
    sourceSets["main"].kotlin.srcDir("../shared/src/main/kotlin")
    // The Java pieces of it (accents, web requests), shared with the Android app; iOS has its own.
    sourceSets["main"].kotlin.srcDir("../shared/src/jvmMain/kotlin")
    // The phone's tests of that shared code run here too, against the desktop's org.json.
    // Only the data folder: the phone's other tests (cinema, player) cover Android-only code.
    sourceSets["test"].kotlin.srcDir("../app/src/test/java/com/dote/relay/data")
}

tasks.test {
    useJUnit()
    // The smoke test talks to TDLib and FFmpeg natives; run it with -Prelay.smoke=true.
    systemProperty("relay.smoke", (project.findProperty("relay.smoke") ?: "false").toString())
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

val generateBuildInfo = tasks.register("generateBuildInfo") {
    val out = layout.buildDirectory.dir("generated/buildinfo")
    val id = key("TG_API_ID")?.toIntOrNull() ?: 0
    val hash = key("TG_API_HASH")?.filter { it.isLetterOrDigit() } ?: ""
    inputs.property("values", listOf(appVersion, id, hash))
    outputs.dir(out)
    doLast {
        val file = out.get().file("com/dote/relay/desktop/BuildInfo.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            """
            package com.dote.relay.desktop

            internal object BuildInfo {
                const val VERSION = "$appVersion"
                const val TG_API_ID = $id
                const val TG_API_HASH = "$hash"
            }
            """.trimIndent(),
        )
    }
}
kotlin.sourceSets["main"].kotlin.srcDir(generateBuildInfo)

// FFmpeg decodes the audio. Only the Windows x64 native build is bundled.
val ffmpegPlatform = "windows-x86_64"

// tdl-coroutines-jvm carries TDLib for Linux, macOS and Windows on two CPUs (about 400 MB unpacked).
// The app uses a copy that keeps only the Windows x64 DLLs.
val tdl = configurations.create("tdl") { isTransitive = false }
val slimTdl = tasks.register<Jar>("slimTdl") {
    archiveFileName.set("tdl-coroutines-jvm-15.0.0-windows-x64.jar")
    destinationDirectory.set(layout.buildDirectory.dir("tdl"))
    from({ zipTree(tdl.singleFile) }) {
        exclude("linux/**", "macos/**", "windows/arm64/**")
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")

    tdl("dev.g000sha256:tdl-coroutines-jvm:15.0.0")
    implementation(files(slimTdl))
    // What tdl-coroutines-jvm itself depends on, since the slim copy is a plain file.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
    implementation("org.jetbrains.kotlinx:atomicfu:0.33.0")
    // Files for the shared code, which also runs on iPhone.
    implementation("org.jetbrains.kotlinx:kotlinx-io-core:0.9.1")
    implementation("org.json:json:20260814")
    implementation("com.google.zxing:core:3.5.4")

    implementation("org.bytedeco:javacv:1.5.14") { isTransitive = false }
    implementation("org.bytedeco:javacpp:1.5.14")
    implementation("org.bytedeco:javacpp:1.5.14:$ffmpegPlatform")
    implementation("org.bytedeco:ffmpeg:8.1.2-1.5.14")
    implementation("org.bytedeco:ffmpeg:8.1.2-1.5.14:$ffmpegPlatform")

    testImplementation("junit:junit:4.13.2")
}

compose.desktop {
    application {
        mainClass = "com.dote.relay.desktop.MainKt"
        jvmArgs += listOf("-Xmx1g", "-Dfile.encoding=UTF-8")

        nativeDistributions {
            targetFormats(TargetFormat.Exe, TargetFormat.Msi)
            packageName = "Relay"
            packageVersion = appVersion
            description = "Music from your Telegram chats"
            vendor = "Relay"
            modules("java.naming", "java.net.http", "jdk.httpserver", "jdk.unsupported", "java.management")
            windows {
                menuGroup = "Relay"
                shortcut = true
                dirChooser = true
                perUserInstall = true
                upgradeUuid = "6f1c6b0e-3d0a-4c55-9a5c-2a8f8a8f5d10"
                iconFile.set(project.file("icon/relay.ico"))
            }
        }
    }
}
