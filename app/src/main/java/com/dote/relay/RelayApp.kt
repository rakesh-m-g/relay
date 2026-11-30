package com.dote.relay

import android.app.Application
import android.os.Build
import com.dote.relay.data.AndroidStore
import com.dote.relay.data.Platform
import com.dote.relay.data.useJavaDefaults
import com.dote.relay.data.Follows
import com.dote.relay.data.History
import com.dote.relay.data.Likes
import com.dote.relay.data.Lyrics
import com.dote.relay.player.AudioOutput
import com.dote.relay.data.Playlists
import com.dote.relay.data.Recents
import com.dote.relay.data.Downloads
import com.dote.relay.data.Sources
import com.dote.relay.data.Sync
import com.dote.relay.player.AudioFx
import com.dote.relay.data.Telegram
import com.dote.relay.player.Playback
import com.dote.relay.player.PlaybackPrefs
import com.dote.relay.profile.Profile
import com.dote.relay.cinema.AppMode
import com.dote.relay.cinema.MovieSources
import com.dote.relay.cinema.Watching
import com.dote.relay.cinema.Meta
import com.dote.relay.cinema.StreamServer
import com.dote.relay.cinema.MovieDownloads

class RelayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Platform.store = { name -> AndroidStore(getSharedPreferences(name, MODE_PRIVATE)) }
        Platform.filesDir = filesDir.path
        Platform.cacheDir = cacheDir.path
        Platform.useJavaDefaults()
        Platform.appVersion = BuildConfig.VERSION_NAME
        Platform.deviceModel = Build.MODEL ?: "Android"
        Platform.systemVersion = Build.VERSION.RELEASE ?: ""
        Platform.kind = "Android music player"
        Platform.builtInKeys = BuildConfig.TG_API_ID to BuildConfig.TG_API_HASH
        Likes.init()
        History.init()
        com.dote.relay.player.ListeningSignals.init()
        Playlists.init()
        Follows.init()
        Recents.init()
        Sources.init()
        Sync.init()
        Downloads.init(this)
        AudioFx.init(this)
        Lyrics.init()
        com.dote.relay.ui.SongDetails.init(this)
        AudioOutput.init(this)
        Profile.init(this)
        PlaybackPrefs.init(this)
        AppMode.init(this)
        MovieSources.init(this)
        Watching.init(this)
        Meta.init(this)
        StreamServer.init(this)
        MovieDownloads.init(this)
        com.dote.relay.cinema.MovieLibrary.init(this)
        com.dote.relay.cinema.MovieSync.init(this)
        com.dote.relay.cinema.Warmup.init(this)
        com.dote.relay.cinema.HomeRows.start(this)
        com.dote.relay.tv.TvLink.init(this)
        Telegram.init()
        Playback.connect(this)
    }
}
