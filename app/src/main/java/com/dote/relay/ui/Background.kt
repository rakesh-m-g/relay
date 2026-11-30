package com.dote.relay.ui

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Android and phone makers stop apps in the background to save battery, which cuts music off when
 * the screen goes dark. These checks and shortcuts let the listener exempt Relay, the same advice
 * music apps give for playback that stops on its own.
 */
object Background {
    fun unrestricted(context: Context): Boolean =
        (context.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(context.packageName)

    /** Data Saver blocks Relay from streaming while it is in the background. */
    fun dataRestricted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 24) return false
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return cm.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
    }

    /** Xiaomi, Redmi and POCO phones add their own Autostart and battery saver on top of Android's. */
    val isXiaomi: Boolean
        get() = listOf(Build.MANUFACTURER, Build.BRAND).any { it.equals("xiaomi", true) || it.equals("redmi", true) || it.equals("poco", true) }

    private fun open(context: Context, vararg intents: Intent) {
        for (intent in intents) {
            if (runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
    }

    private fun appDetails(context: Context) =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    /** Asks Android to stop optimising Relay's battery use, falling back to the full list. */
    @SuppressLint("BatteryLife") // background music playback is an allowed reason for this request
    fun allowUnrestricted(context: Context) = open(
        context,
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")),
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        appDetails(context),
    )

    fun openAutostart(context: Context) = open(
        context,
        Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
        appDetails(context),
    )

    /** MIUI's per-app battery saver ("No restrictions") lives on the app's info page. */
    fun openAppBattery(context: Context) = open(
        context,
        Intent("miui.intent.action.HIDDEN_APPS_CONFIG_ACTIVITY").putExtra("package_name", context.packageName).putExtra("package_label", "Relay"),
        appDetails(context),
    )

    fun openDataSaver(context: Context) = open(
        context,
        Intent(Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS, Uri.parse("package:${context.packageName}")),
        appDetails(context),
    )

    private fun prefs(context: Context) = context.getSharedPreferences("relay.ui", Context.MODE_PRIVATE)
    fun promptDismissed(context: Context) = prefs(context).getBoolean("battery_prompt_dismissed", false)
    fun dismissPrompt(context: Context) = prefs(context).edit().putBoolean("battery_prompt_dismissed", true).apply()
}

/** A number that goes up each time the app comes back to the front, so checks re-run after a trip to Settings. */
@Composable
fun rememberResumeCount(): Int {
    val owner = LocalLifecycleOwner.current
    var count by remember { mutableIntStateOf(0) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) count++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return count
}

@Composable
private fun StatusRow(title: String, ok: Boolean, okText: String, badText: String, action: String, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp)
            Text(if (ok) okText else badText, color = if (ok) Accent else Color(0xFFFFB74D), fontSize = 13.sp)
        }
        if (!ok) TextButton(onClick = onAction) { Text(action, color = Accent) }
        else Glyph(Icons.Check, null, Accent, Modifier.size(22.dp))
    }
}

/** The Background playback part of Settings: each check shows its state and a way to fix it. */
@Composable
fun BackgroundPlaybackSettings() {
    val context = LocalContext.current
    val resumes = rememberResumeCount()
    val unrestricted = remember(resumes) { Background.unrestricted(context) }
    val dataRestricted = remember(resumes) { Background.dataRestricted(context) }
    Column {
        Text(
            "Stop music from cutting out when the screen is off or Relay is in the background.",
            color = Muted,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        StatusRow("Battery optimisation", unrestricted, "Unrestricted. Music keeps playing.", "Optimised. Android may stop music.", "Allow") { Background.allowUnrestricted(context) }
        StatusRow("Background data", !dataRestricted, "Allowed", "Data Saver blocks streaming in the background.", "Allow") { Background.openDataSaver(context) }
        if (Background.isXiaomi) {
            // MIUI hides these two from apps, so their state can't be read; they are offered as steps.
            SettingsLink("Autostart", "Turn on Autostart for Relay") { Background.openAutostart(context) }
            SettingsLink("Battery saver", "Choose \"No restrictions\" for Relay") { Background.openAppBattery(context) }
        }
    }
}

@Composable
private fun SettingsLink(title: String, body: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().pressable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp)
            Text(body, color = Muted, fontSize = 13.sp)
        }
        Text("Open", color = Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** A one-time card on Home while Relay is still battery-optimised. */
@Composable
fun BackgroundPlaybackPrompt() {
    val context = LocalContext.current
    val resumes = rememberResumeCount()
    var dismissed by remember { mutableStateOf(Background.promptDismissed(context)) }
    val needed = remember(resumes) { !Background.unrestricted(context) }
    AnimatedVisibility(visible = needed && !dismissed) {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().background(Raised, RoundedCornerShape(10.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Keep the music playing", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(
                "Your phone may pause Relay to save battery when the screen is off. Allow Relay to run in the background so songs don't stop.",
                color = Muted,
                fontSize = 13.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { Background.allowUnrestricted(context) }) { Text("Allow") }
                TextButton(onClick = { Background.dismissPrompt(context); dismissed = true }) { Text("Not now", color = Muted) }
            }
        }
    }
}
