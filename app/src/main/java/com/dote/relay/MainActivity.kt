package com.dote.relay

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.IntentCompat
import com.dote.relay.data.Share
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import android.content.pm.PackageManager
import com.dote.relay.tv.TvRoot
import com.dote.relay.ui.RelayRoot

class MainActivity : ComponentActivity() {
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // On a TV the same app shows its remote-friendly layout (com.dote.relay.tv).
        val tv = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        enableEdgeToEdge()
        // The playback controls appear in a notification, which needs this on Android 13 and later.
        // TVs show no media notification, so they aren't asked.
        if (Build.VERSION.SDK_INT >= 33 && !tv) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        // Not again when Android rebuilds the screen, or a shortcut would run twice.
        if (savedInstanceState == null) receive(intent)
        setContent { if (tv) TvRoot() else RelayRoot() }
    }

    /** While Relay on the TV has the music, the phone's volume buttons turn the TV up and down. */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val up = event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP
        val down = event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN
        if ((up || down) && com.dote.relay.tv.TvLink.remote.value != null) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN) com.dote.relay.tv.TvLink.volume(up)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    /**
     * App icon shortcuts and voice requests go to [com.dote.relay.ui.AppActions]; a playlist file
     * opened or shared from another app goes to the importer.
     */
    private fun receive(intent: Intent?) {
        if (com.dote.relay.ui.AppActions.receive(intent)) return
        val uri = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            else -> null
        }
        Share.receive(uri)
    }
}
