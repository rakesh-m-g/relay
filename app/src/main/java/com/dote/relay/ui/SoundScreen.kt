package com.dote.relay.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dote.relay.player.AudioFx
import kotlin.math.roundToInt

private fun hz(h: Int) = if (h >= 1000) "${(h / 100) / 10.0}k".replace(".0k", "k") else "$h"

/** Sound settings: equalizer, bass, volume levelling, fades and silence trimming. */
@Composable
fun SoundScreen() {
    val nav = LocalNav.current
    val s by AudioFx.settings.collectAsState()
    val bands by AudioFx.bands.collectAsState()
    val presets by AudioFx.presets.collectAsState()
    val leveling by AudioFx.levelingSupported.collectAsState()
    val sliders = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Accent, inactiveTrackColor = Hover)

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = nav.back) { Glyph(Icons.Back, "Back") }
                Title("Sound quality")
            }
        }
        item { SettingsHeading("Between songs") }
        item {
            SwitchRow("Volume levelling", if (leveling) "Evens out loud and quiet songs from different channels" else "Not supported on this phone", s.leveling && leveling) {
                if (leveling) AudioFx.setLeveling(!s.leveling)
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("Fade between songs", color = Color.White, fontSize = 15.sp)
                Text(
                    if (s.fadeSeconds == 0) "Off. Songs play back to back without gaps." else "${s.fadeSeconds} s fade out and in",
                    color = Muted,
                    fontSize = 13.sp,
                )
                Slider(value = s.fadeSeconds.toFloat(), onValueChange = { AudioFx.setFade(it.roundToInt()) }, valueRange = 0f..12f, steps = 11, colors = sliders)
            }
        }
        item { SwitchRow("Trim silence", "Skips long silent stretches at the start and end of songs", s.trimSilence) { AudioFx.setTrimSilence(!s.trimSilence) } }

        item { SettingsHeading("Equalizer") }
        item { SwitchRow("Equalizer", "Shape the sound for your headphones", s.eqOn) { AudioFx.setEq(!s.eqOn) } }
        if (bands.isEmpty()) {
            item { Text("Play a song once to load your phone's equalizer.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp)) }
        }
        if (s.eqOn && presets.isNotEmpty()) {
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(presets) { i, name -> Chip(name, s.preset == i) { AudioFx.usePreset(i) } }
                }
            }
        }
        if (s.eqOn && bands.isNotEmpty()) {
            itemsIndexed(bands) { i, band ->
                val level = s.bands.getOrNull(i) ?: 0
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${hz(band.centerHz)} Hz", color = Color.White, fontSize = 13.sp, modifier = Modifier.width(64.dp))
                    Slider(
                        value = level.toFloat(),
                        onValueChange = { AudioFx.setBand(i, it.roundToInt()) },
                        valueRange = band.minMb.toFloat()..band.maxMb.toFloat(),
                        colors = sliders,
                        modifier = Modifier.weight(1f),
                    )
                    Text("%+d dB".format(level / 100), color = Muted, fontSize = 12.sp, modifier = Modifier.width(52.dp))
                }
            }
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text("Bass boost", color = Color.White, fontSize = 15.sp)
                    Slider(value = s.bass.toFloat(), onValueChange = { AudioFx.setBass(it.roundToInt()) }, valueRange = 0f..1000f, colors = sliders)
                    TextButton(onClick = AudioFx::resetBands) { Text("Reset to flat", color = Accent) }
                }
            }
        }

        item { SettingsHeading("Tips for better sound") }
        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Tip("Relay picks the best copy when a song is posted more than once, and marks lossless (FLAC) and high-bitrate songs.")
                Tip("In Music sources, keep channels that post FLAC or 320 kbps files and untick low-quality ones.")
                Tip("With Bluetooth earbuds, check Developer options › Bluetooth audio codec and pick AAC, aptX or LDAC if offered.")
                Tip("If your phone has Dolby or Mi Sound turned on, try it on and off with Relay's equalizer and keep whichever sounds better. Using both can muddy the sound.")
            }
        }
    }
}

@Composable
private fun Tip(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("•", color = Accent, fontSize = 14.sp)
        Text(text, color = Muted, fontSize = 13.sp, lineHeight = 18.sp)
    }
}
