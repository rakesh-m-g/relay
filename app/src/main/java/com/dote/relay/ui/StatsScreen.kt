package com.dote.relay.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dote.relay.data.Library
import com.dote.relay.data.Music
import com.dote.relay.data.Song
import com.dote.relay.player.ListeningStats
import com.dote.relay.player.PlaySource
import com.dote.relay.player.Playback
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Period(val label: String) { Month("This month"), LastMonth("Last month"), Year("This year"), All("All time") }

/** The start and end of [period] in epoch milliseconds. */
private fun range(period: Period): Pair<Long, Long> {
    val c = Calendar.getInstance()
    c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
    return when (period) {
        Period.Month -> { c.set(Calendar.DAY_OF_MONTH, 1); c.timeInMillis to Long.MAX_VALUE }
        Period.LastMonth -> {
            c.set(Calendar.DAY_OF_MONTH, 1)
            val end = c.timeInMillis
            c.add(Calendar.MONTH, -1)
            c.timeInMillis to end
        }
        Period.Year -> { c.set(Calendar.DAY_OF_YEAR, 1); c.timeInMillis to Long.MAX_VALUE }
        Period.All -> 0L to Long.MAX_VALUE
    }
}

private fun minutes(ms: Long) = ms / 60_000

private fun hours(ms: Long): String {
    val m = minutes(ms)
    return if (m < 60) "$m min" else "${m / 60} h ${m % 60} min"
}

/**
 * Your listening, Wrapped-style: minutes listened, top songs and artists, and when you listen,
 * for this month, last month, this year or all time. Counted on this phone from the day this
 * feature arrived.
 */
@Composable
fun StatsScreen() {
    val nav = LocalNav.current
    val context = LocalContext.current
    var period by remember { mutableIntStateOf(0) }
    val entries by produceState<List<ListeningStats.Entry>?>(null) {
        ListeningStats.flush(context)
        value = withContext(Dispatchers.IO) { ListeningStats.load(context) }
    }
    val chosen = Period.entries[period]
    val summary = remember(entries, period) {
        entries?.let { val (from, to) = range(chosen); ListeningStats.summarize(it, from, to) }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xFF5B2A86), Panel))).statusBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IconButton(onClick = nav.back) { Glyph(Icons.Back, "Back") }
            Text("Your listening", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
            val since = entries?.let(ListeningStats::since)
            Text(
                if (since != null) "Counted on this phone since ${SimpleDateFormat("d MMMM yyyy", Locale.getDefault()).format(Date(since))}"
                else "Relay counts what you listen to from now on. Play some music and come back.",
                color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp,
            )
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Period.entries.forEachIndexed { i, p ->
                    val on = i == period
                    Text(
                        p.label,
                        color = if (on) Color.Black else Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Accent else Color.White.copy(alpha = 0.12f))
                            .clickable { period = i }.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }
        val s = summary ?: return@Column
        if (s.totalMs < 60_000) {
            Text("Nothing listened to in ${chosen.label.lowercase()} yet.", color = Muted, fontSize = 15.sp, modifier = Modifier.padding(16.dp))
            return@Column
        }
        // The headline numbers.
        Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Raised).padding(16.dp)) {
            Text("%,d".format(minutes(s.totalMs)), color = Accent, fontSize = 44.sp, fontWeight = FontWeight.Black)
            Text("minutes listened", color = Color.White, fontSize = 15.sp)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Figure("${s.plays}", "plays")
                Figure("${s.songs}", "songs")
                Figure("${s.artists}", "artists")
            }
        }

        if (s.topSongs.isNotEmpty()) {
            SettingsHeading("Top songs")
            // Found again by message, since the library may not have loaded them yet.
            val found by produceState(emptyList<Song>(), s) {
                value = runCatching { Library.songsByKeys(s.topSongs.map { it.id.substringBeforeLast(':') }) }.getOrDefault(emptyList())
            }
            val byKey = found.associateBy { com.dote.relay.data.History.key(it) }
            val songs = s.topSongs.mapNotNull { byKey[it.id.substringBeforeLast(':')] }
            s.topSongs.forEachIndexed { i, top ->
                val song = byKey[top.id.substringBeforeLast(':')]
                Ranked(i + 1, top.title, "${top.artist} • ${top.plays} ${if (top.plays == 1) "play" else "plays"}", song) {
                    if (song != null) Playback.play(songs, song, PlaySource("Playlist", "Your top songs"))
                }
            }
            if (songs.isNotEmpty()) {
                Button(
                    onClick = { Playback.play(songs, songs.first(), PlaySource("Playlist", "Your top songs")) },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Color.Black),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                ) { Text("Play your top songs", fontWeight = FontWeight.Bold) }
            }
        }

        if (s.topArtists.isNotEmpty()) {
            SettingsHeading("Top artists")
            s.topArtists.forEachIndexed { i, a ->
                val cover = remember(a.name) { Library.all.value.firstOrNull { song -> Music.artistNames(song).any { it.equals(a.name, true) } } }
                Ranked(i + 1, a.name, "${hours(a.ms)} • ${a.plays} ${if (a.plays == 1) "play" else "plays"}", cover, round = true) {
                    nav.open(Screen.Artist(Music.artistKey(a.name), a.name))
                }
            }
        }

        SettingsHeading("When you listen")
        Bars(listOf("Morning", "Afternoon", "Evening", "Night").zip(s.timeOfDay))
        val busiest = s.timeOfDay.withIndex().maxByOrNull { it.value }?.index
        if (busiest != null) {
            Text(
                "You're a${listOf(" morning", "n afternoon", "n evening", " night-time")[busiest]} listener.",
                color = Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }

        SettingsHeading("By day")
        Bars(listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun").zip(s.weekdays))

        if ((chosen == Period.Year || chosen == Period.All) && s.months.size > 1) {
            SettingsHeading("By month")
            val names = DateFormatSymbols.getInstance().shortMonths
            Bars(s.months.map { (year, month, ms) -> "${names[month]} ${year % 100}" to ms })
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Figure(value: String, label: String) {
    Column {
        Text(value, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun Ranked(rank: Int, title: String, subtitle: String, cover: Song?, round: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("$rank", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
        val shape = if (round) CircleShape else RoundedCornerShape(4.dp)
        if (cover != null) SongCover(cover, Modifier.size(48.dp).clip(shape))
        else Box(Modifier.size(48.dp).clip(shape).background(Raised), contentAlignment = Alignment.Center) { Glyph(Icons.Note, null, Muted, Modifier.size(22.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Labelled bars, longest for the most listening, with the minutes beside each. */
@Composable
private fun Bars(rows: List<Pair<String, Long>>) {
    val most = rows.maxOfOrNull { it.second }?.takeIf { it > 0 } ?: 1L
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        rows.forEach { (label, ms) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(label, color = Color.White, fontSize = 13.sp, modifier = Modifier.width(78.dp))
                Box(Modifier.weight(1f).height(14.dp)) {
                    val fraction = (ms.toFloat() / most).coerceIn(0f, 1f)
                    if (fraction > 0f) Box(Modifier.fillMaxWidth(fraction.coerceAtLeast(0.02f)).fillMaxHeight().clip(RoundedCornerShape(7.dp)).background(Accent))
                }
                Text("${minutes(ms)} min", color = Muted, fontSize = 12.sp, modifier = Modifier.width(64.dp))
            }
        }
    }
}
