package com.dote.relay.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dote.relay.ui.Accent
import com.dote.relay.ui.Glyph
import com.dote.relay.ui.Icons
import com.dote.relay.ui.Muted
import com.dote.relay.ui.Raised

/**
 * On the phone, in place of the mini player while Relay on the TV has the music: what the TV is
 * playing, play/pause and skip, the TV's volume, a keyboard for searching on the TV, and a way to
 * bring the music back to this phone at the same second.
 */
@Composable
fun TvRemoteCard(tv: TvLink.TvState) {
    var typing by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(Raised).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Glyph(Icons.Cast, null, Accent, Modifier.size(16.dp))
            Text("Playing on ${tv.tvName}", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text("Move back here", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { TvLink.moveBack() }.padding(horizontal = 8.dp, vertical = 4.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(tv.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(tv.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            RemoteButton(Icons.Previous, "Previous") { TvLink.control("prev") }
            RemoteButton(if (tv.playing) Icons.Pause else Icons.Play, if (tv.playing) "Pause" else "Play", big = true) { TvLink.control("toggle") }
            RemoteButton(Icons.Next, "Next") { TvLink.control("next") }
        }
        // How far the TV is through the song.
        Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.2f))) {
            Box(Modifier.fillMaxWidth(if (tv.length > 0) (tv.position.toFloat() / tv.length).coerceIn(0f, 1f) else 0f).height(3.dp).background(Color.White))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(if (typing) "Close keyboard" else "Search on TV") { typing = !typing }
        }
        if (typing) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.08f)).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                    cursorBrush = SolidColor(Accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { if (text.isNotBlank()) { TvLink.type(text.trim()); text = "" } }),
                    modifier = Modifier.weight(1f),
                    decorationBox = { field -> if (text.isEmpty()) Text("Type, then search on the TV", color = Muted, fontSize = 15.sp); field() },
                )
                Text("Send", color = Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable(enabled = text.isNotBlank()) { TvLink.type(text.trim()); text = "" }.padding(start = 10.dp))
            }
        }
    }
}

@Composable
private fun RemoteButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, big: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(if (big) 44.dp else 38.dp).clip(CircleShape).background(if (big) Color.White else Color.Transparent).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Glyph(icon, description, if (big) Color.Black else Color.White, Modifier.size(if (big) 22.dp else 20.dp)) }
}

@Composable
private fun Pill(label: String, onClick: () -> Unit) {
    Text(
        label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.1f)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
    )
}
