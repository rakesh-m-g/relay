package com.dote.relay.desktop

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.dote.relay.data.Auth
import com.dote.relay.data.Follows
import com.dote.relay.data.History
import com.dote.relay.data.Likes
import com.dote.relay.data.Lyrics
import com.dote.relay.data.Platform
import com.dote.relay.data.useJavaDefaults
import com.dote.relay.data.Playlists
import com.dote.relay.data.Recents
import com.dote.relay.data.Sources
import com.dote.relay.data.Store
import com.dote.relay.data.Sync
import com.dote.relay.data.Telegram
import com.dote.relay.player.Playback
import com.dote.relay.ui.DesktopApp
import com.dote.relay.ui.Navigator
import com.dote.relay.ui.Page
import com.dote.relay.ui.RelayTheme
import com.dote.relay.ui.SidePanel
import com.dote.relay.ui.SignIn
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import javax.swing.JOptionPane
import kotlin.system.exitProcess

/** Held for the life of the process, so a second copy cannot open the same TDLib database. */
private var instanceLock: FileLock? = null

private fun setUpPlatform() {
    // Settings and TDLib's database roam with the Windows account; streamed songs stay on this PC.
    val roaming = File(System.getenv("APPDATA") ?: (System.getProperty("user.home") + "/.relay"), "Relay")
    val local = File(System.getenv("LOCALAPPDATA") ?: roaming.path, "Relay")
    roaming.mkdirs()
    val stores = HashMap<String, Store>()
    Platform.store = { name -> synchronized(stores) { stores.getOrPut(name) { FileStore(File(roaming, "prefs/$name.json")) } } }
    Platform.filesDir = roaming.path
    Platform.cacheDir = File(local, "cache").apply { mkdirs() }.path
    Platform.useJavaDefaults()
    Platform.appVersion = BuildInfo.VERSION
    Platform.deviceModel = "Windows PC"
    Platform.systemVersion = System.getProperty("os.name").orEmpty() + " " + System.getProperty("os.version").orEmpty()
    Platform.kind = "Windows music player"
    Platform.builtInKeys = BuildInfo.TG_API_ID to BuildInfo.TG_API_HASH

    instanceLock = runCatching { RandomAccessFile(File(roaming, "relay.lock"), "rw").channel.tryLock() }.getOrNull()
    if (instanceLock == null) {
        JOptionPane.showMessageDialog(null, "Relay is already open.", "Relay", JOptionPane.INFORMATION_MESSAGE)
        exitProcess(0)
    }
}

fun main() {
    setUpPlatform()
    Likes.init()
    History.init()
    Playlists.init()
    Follows.init()
    Recents.init()
    Sources.init()
    Sync.init()
    Lyrics.init()
    Playback.init()
    Telegram.init()

    application {
        val state = rememberWindowState(size = DpSize(1280.dp, 820.dp), position = WindowPosition.PlatformDefault)
        val nav = remember { Navigator() }
        var side by remember { mutableStateOf(SidePanel.None) }
        Window(
            onCloseRequest = ::exitApplication,
            state = state,
            title = "Relay",
            icon = painterResource("relay.png"),
            onKeyEvent = { e ->
                // Shortcuts only reach here when no text field took the key.
                if (e.type != KeyEventType.KeyDown) return@Window false
                when {
                    e.key == Key.Spacebar -> { Playback.toggle(); true }
                    e.isCtrlPressed && e.key == Key.DirectionRight -> { Playback.next(); true }
                    e.isCtrlPressed && e.key == Key.DirectionLeft -> { Playback.previous(); true }
                    e.isCtrlPressed && e.key == Key.F -> { nav.root(Page.Search); true }
                    e.isAltPressed && e.key == Key.DirectionLeft -> { nav.back(); true }
                    else -> false
                }
            },
        ) {
            window.minimumSize = java.awt.Dimension(960, 600)
            RelayTheme {
                val auth by Telegram.auth.collectAsState()
                if (auth == Auth.Ready) DesktopApp(nav, side) { side = it } else SignIn(auth)
            }
        }
    }
}
