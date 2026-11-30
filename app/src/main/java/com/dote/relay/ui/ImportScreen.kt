package com.dote.relay.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dote.relay.data.ImportResult
import com.dote.relay.data.Importer
import com.dote.relay.data.PlaylistCsv
import com.dote.relay.data.Playlists
import com.dote.relay.data.Share
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val EXPORTIFY = "https://exportify.net"

private fun displayName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()

/**
 * Brings in a playlist exported from Spotify as a CSV file. Only the song list moves: each track is
 * matched to a song already in the listener's music sources, and the rest are listed as not found.
 */
@Composable
fun ImportScreen() {
    val nav = LocalNav.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Importer.state.collectAsState()
    var problem by remember { mutableStateOf<String?>(null) }
    var showMissing by remember { mutableStateOf(true) }

    fun load(uri: Uri) {
        problem = null
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                        ?: error("Couldn't open that file.")
                    PlaylistCsv.parse(text, displayName(context, uri))
                }
            }.onSuccess(Importer::start).onFailure { problem = it.message ?: "That file couldn't be read." }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) load(uri) }
    // A file shared from another app, such as a playlist a friend sent on Telegram.
    val incoming by Share.incoming.collectAsState()
    LaunchedEffect(incoming) { Share.take()?.let(::load) }
    fun pick() = picker.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/vnd.ms-excel", "application/octet-stream"))

    val s = state
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding().imePadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = nav.back) { Glyph(Icons.Back, "Back") }
                Title("Import a playlist")
            }
        }
        if (s == null) {
            item { ImportHelp(onPick = ::pick, onOpenExportify = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(EXPORTIFY)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) }
            problem?.let { item { Text(it, color = MaterialError, fontSize = 14.sp, modifier = Modifier.padding(16.dp)) } }
            return@LazyColumn
        }

        item {
            Column(Modifier.padding(horizontal = 16.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = s.name,
                    onValueChange = Importer::rename,
                    label = { Text("Playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                val done = s.results.size
                Text(
                    if (s.finished) "Found ${s.matched} of ${s.total} songs in your music sources"
                    else "Matching… $done of ${s.total}  •  ${s.matched} found",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                LinearProgressIndicator(
                    progress = { if (s.total > 0) done.toFloat() / s.total else 0f },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                    color = Accent,
                    trackColor = Hover,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        enabled = s.finished && s.matched > 0,
                        onClick = {
                            val songs = s.results.mapNotNull { it.song }
                            val created = Playlists.create(s.name, songs)
                            Importer.clear()
                            nav.back()
                            nav.open(Screen.Playlist(created.id))
                            nav.notify("Imported ${songs.size} songs into ${created.name}")
                        },
                    ) { Text(if (s.finished) "Create playlist" else "Matching…") }
                    OutlinedButton(onClick = { Importer.clear() }) { Text("Start over", color = Color.White) }
                }
            }
        }

        val matched = s.results.filter { it.song != null }
        val missing = s.results.filter { it.song == null }
        if (matched.isNotEmpty()) {
            item { SectionTitle("Matched") }
            // No keys: a playlist can hold the same track twice.
            items(matched) { r -> MatchRow(r) }
        }
        if (missing.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { SectionTitle("Not in your chats (${missing.size})") }
                    androidx.compose.material3.TextButton(onClick = { showMissing = !showMissing }) { Text(if (showMissing) "Hide" else "Show", color = Muted) }
                }
            }
            if (showMissing) {
                item {
                    Text(
                        "Add these songs to one of your music sources, such as Saved Messages, then import again to pick them up.",
                        color = Muted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                items(missing) { r ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Text(r.track.title, color = Color.White.copy(alpha = 0.75f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(r.track.artistLine, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private val MaterialError = Color(0xFFFF8A80)

/** Matched track: the Spotify title on top, the song it matched below, and ✕ to reject a wrong match. */
@Composable
private fun MatchRow(r: ImportResult) {
    val song = r.song ?: return
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SongCover(song, Modifier.size(48.dp).clip(RoundedCornerShape(4.dp)))
        Column(Modifier.weight(1f)) {
            Text(r.track.title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("→ ${song.title} • ${song.artist}", color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { Importer.unmatch(r.track) }) { Glyph(Icons.Remove, "Wrong match, leave this song out", Muted, Modifier.size(22.dp)) }
    }
}

@Composable
private fun ImportHelp(onPick: () -> Unit, onOpenExportify: () -> Unit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            "Bring a Spotify playlist into Relay. Relay finds each song in your music sources and builds the playlist from what it finds. Songs aren't downloaded from Spotify.",
            color = Muted,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        )
        Step(1, "Open Exportify in your browser and sign in with Spotify.")
        Step(2, "Tap Export next to the playlist. A .csv file is saved to your phone.")
        Step(3, "Come back here and choose that file.")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onPick) { Text("Choose CSV file") }
            OutlinedButton(onClick = onOpenExportify) { Text("Open Exportify", color = Color.White) }
        }
        Text("Files from TuneMyMusic and Soundiiz work too, and so do playlists other Relay users share with you.", color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun Step(n: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(Hover), contentAlignment = Alignment.Center) {
            Text(n.toString(), color = Color.White, fontWeight = FontWeight.Bold)
        }
        Text(text, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
    }
}
