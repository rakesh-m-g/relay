package com.dote.relay.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dote.relay.data.ChatSource
import com.dote.relay.data.Library
import com.dote.relay.data.Lyrics
import com.dote.relay.data.Platform
import com.dote.relay.data.Sources
import com.dote.relay.data.Sync
import com.dote.relay.data.Telegram
import com.dote.relay.player.Playback
import java.awt.Desktop
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

@Composable
private fun Setting(title: String, detail: String, control: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp)
            Text(detail, color = Muted, fontSize = 13.sp)
        }
        control()
    }
}

@Composable
private fun Toggle(on: Boolean, onChange: (Boolean) -> Unit) =
    Switch(on, onChange, colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = Color.Black))

@Composable
fun SettingsPage() {
    val scope = rememberCoroutineScope()
    val name by Library.me.collectAsState()
    val syncOn by Sync.enabled.collectAsState()
    val lastSync by Sync.lastSync.collectAsState()
    val syncStatus by Sync.status.collectAsState()
    val lyricsOn by Lyrics.enabled.collectAsState()
    val folders by Telegram.folders.collectAsState()
    val chosenFolders by Sources.folders.collectAsState()
    val chosenChats by Sources.chats.collectAsState()
    var cache by remember { mutableStateOf<Long?>(null) }
    var chats by remember { mutableStateOf<List<ChatSource>>(emptyList()) }
    var sourcesChanged by remember { mutableStateOf(false) }
    var signingOut by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        cache = runCatching { Library.cacheBytes() }.getOrNull()
        chats = runCatching { Library.chats(200) }.getOrDefault(emptyList())
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp).widthIn(max = 760.dp)) {
        Text("Settings", fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)

        SectionTitle("Account")
        Setting("Telegram", name?.let { "Signed in as $it" } ?: "Signed in") {
            OutlinedButton(onClick = { signingOut = true }) { Text("Log out") }
        }

        SectionTitle("Sync with your phone")
        Setting(
            "Sync library",
            "Likes, playlists, followed artists and play counts are kept in a relay-sync.json file in your Saved Messages, shared with Relay on your phone.",
        ) { Toggle(syncOn, Sync::setEnabled) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                syncStatus ?: if (lastSync > 0) "Last synced ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(lastSync))}" else "Not synced yet",
                color = Muted, fontSize = 13.sp,
            )
            TextButton(onClick = { scope.launch { Sync.syncNow() } }, enabled = syncOn) { Text("Sync now", color = Accent) }
        }

        SectionTitle("Playback")
        Setting("Lyrics", "Look up lyrics on LRCLIB. Only the song's title, artist and length are sent.") { Toggle(lyricsOn) { Lyrics.toggle() } }

        SectionTitle("Music sources")
        Text(
            if (chosenFolders.isEmpty() && chosenChats.isEmpty()) "Relay reads audio from every chat. Pick folders or chats to read only those."
            else "Relay reads audio only from the folders and chats ticked below.",
            color = Muted, fontSize = 13.sp,
        )
        if (chosenFolders.isNotEmpty() || chosenChats.isNotEmpty()) {
            TextButton(onClick = { Sources.useEverything(); sourcesChanged = true }) { Text("Use every chat", color = Accent) }
        }
        folders.forEach { f ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(f.id in chosenFolders, { Sources.toggleFolder(f.id); sourcesChanged = true })
                Text("Folder: ${f.name}", color = Color.White, fontSize = 14.sp)
            }
        }
        chats.forEach { c ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(c.id in chosenChats, { Sources.toggleChat(c.id); sourcesChanged = true })
                Text(c.title, color = Color.White, fontSize = 14.sp)
            }
        }
        if (sourcesChanged) {
            Button(onClick = { sourcesChanged = false; Library.reloadInBackground() }) { Text("Reload library") }
        }

        SectionTitle("Storage")
        Setting("Streamed songs", cache?.let { "%.1f MB kept so songs replay without downloading".format(it / 1_048_576.0) } ?: "Counting…") {
            OutlinedButton(onClick = { scope.launch { runCatching { Library.clearCache() }; cache = runCatching { Library.cacheBytes() }.getOrNull() } }) { Text("Clear") }
        }
        Setting("Data folder", java.io.File(Platform.filesDir).absolutePath) {
            OutlinedButton(onClick = { runCatching { Desktop.getDesktop().open(java.io.File(Platform.filesDir)) } }) { Text("Open") }
        }

        SectionTitle("About")
        Text("Relay ${Platform.appVersion} for Windows · ${playsSummary()}", color = Muted, fontSize = 13.sp)
    }

    if (signingOut) {
        AlertDialog(
            onDismissRequest = { signingOut = false },
            title = { Text("Log out of Telegram?") },
            text = { Text("Relay on this PC stops playing until you sign in again. Your library stays in Saved Messages.") },
            confirmButton = { Button(onClick = { signingOut = false; Playback.stopForSignOut(); Telegram.logOut() }) { Text("Log out") } },
            dismissButton = { TextButton(onClick = { signingOut = false }) { Text("Cancel") } },
        )
    }
}
