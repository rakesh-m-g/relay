package com.dote.relay.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dote.relay.data.Follows
import com.dote.relay.data.Likes
import com.dote.relay.data.Playlists
import com.dote.relay.profile.Profile
import kotlinx.coroutines.launch

/** The listener's profile: photo, name, a few counts, and the way into editing and settings. */
@Composable
fun ProfileScreen() {
    val nav = LocalNav.current
    val name = rememberDisplayName()
    val playlists by Playlists.all.collectAsState()
    val likes by Likes.ids.collectAsState()
    val follows by Follows.artists.collectAsState()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(
            Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xFF3A3A55), Panel))).statusBarsPadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            IconButton(onClick = nav.back) { Glyph(Icons.Back, "Back") }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Avatar(110) { nav.open(Screen.EditProfile) }
                Column {
                    Text(name ?: "You", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
                    Text(
                        "${playlists.size} playlists • ${likes.size} liked • ${follows.size} following",
                        color = Muted,
                        fontSize = 13.sp,
                    )
                }
            }
            OutlinedButton(onClick = { nav.open(Screen.EditProfile) }) { Text("Edit profile", color = Color.White) }
        }
        SettingsAction("Your listening stats", "Minutes listened, top songs and artists, by month or year") { nav.open(Screen.Stats) }
        SettingsAction("Settings and privacy", "Music sources, sound, downloads, sync, sign out") { nav.open(Screen.Settings) }
    }
}

/** Name and photo, with the limits explained up front so nothing is rejected by surprise. */
@Composable
fun EditProfileScreen() {
    val nav = LocalNav.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved by Profile.name.collectAsState()
    val photo by Profile.photo.collectAsState()
    var name by remember { mutableStateOf(saved.orEmpty()) }
    var problem by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        working = true
        problem = null
        scope.launch {
            problem = Profile.setPhoto(context, uri)
            working = false
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = nav.back) { Glyph(Icons.Back, "Cancel") }
            Text("Edit profile", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                problem = Profile.setName(name)
                if (problem == null) {
                    nav.back()
                    nav.notify("Profile saved")
                }
            }) { Text("Save", color = Accent, fontWeight = FontWeight.Bold) }
        }
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Avatar(150) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                if (working) CircularProgressIndicator(color = Color.White)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Text(if (photo == null) "Add photo" else "Change photo", color = Color.White)
                }
                if (photo != null) TextButton(onClick = Profile::removePhoto) { Text("Remove", color = Muted) }
            }
            Text(
                "JPG or PNG up to ${Profile.MAX_SOURCE_BYTES / (1024 * 1024)} MB. It's cropped to a square and saved at ${Profile.PHOTO_PX}×${Profile.PHOTO_PX}.",
                color = Muted,
                fontSize = 12.sp,
            )
        }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= Profile.MAX_NAME) name = it },
                label = { Text("Name") },
                placeholder = { Text("Uses your Telegram name when empty") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text("${name.length}/${Profile.MAX_NAME}", color = Muted, fontSize = 12.sp, modifier = Modifier.align(Alignment.End))
            Text("This changes how you appear in Relay only. Your Telegram account isn't changed.", color = Muted, fontSize = 12.sp)
            problem?.let {
                Text(it, color = Color(0xFFFF8A80), fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Raised).padding(10.dp).fillMaxWidth())
            }
        }
    }
}
