package com.dote.relay.tv

import android.media.MediaRoute2Info
import android.media.MediaRoute2ProviderService
import android.media.RouteDiscoveryPreference
import android.media.RoutingSessionInfo
import android.os.Bundle
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Tells Android about the linked Relay TV as a place the sound goes, the way Spotify Connect and
 * Cast devices appear. While the phone has "moved" to that output, Android sends the phone's
 * volume buttons to Relay even when Relay is in the background or the screen is locked, and they
 * turn the TV up and down. Android 11 and later.
 */
@RequiresApi(30)
class TvRouteService : MediaRoute2ProviderService() {
    companion object {
        const val FEATURE = "com.dote.relay.feature.TV"
        const val ROUTE = "relay-tv"
        private const val SESSION = "relay-tv-session"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var session: String? = null
    private var client = ""

    override fun onCreate() {
        super.onCreate()
        scope.launch { TvLink.remote.collect { publish(it) } }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun publish(tv: TvLink.TvState?) {
        if (tv == null || tv.maxVolume <= 0) {
            session?.let { notifySessionReleased(it) }
            session = null
            notifyRoutes(emptyList())
            return
        }
        val route = MediaRoute2Info.Builder(ROUTE, tv.tvName)
            .setDescription("Relay TV")
            .addFeature(FEATURE)
            .addFeature(MediaRoute2Info.FEATURE_REMOTE_AUDIO_PLAYBACK)
            .apply { if (android.os.Build.VERSION.SDK_INT >= 34) setType(MediaRoute2Info.TYPE_REMOTE_TV) }
            .setConnectionState(MediaRoute2Info.CONNECTION_STATE_CONNECTED)
            .setVolumeHandling(MediaRoute2Info.PLAYBACK_VOLUME_VARIABLE)
            .setVolumeMax(tv.maxVolume)
            .setVolume(tv.volume)
            .build()
        notifyRoutes(listOf(route))
        session?.let { notifySessionUpdated(sessionInfo(it, tv)) }
    }

    private fun sessionInfo(id: String, tv: TvLink.TvState?) = RoutingSessionInfo.Builder(id, client)
        .addSelectedRoute(ROUTE)
        .setName(tv?.tvName ?: "Relay TV")
        .setVolumeHandling(MediaRoute2Info.PLAYBACK_VOLUME_VARIABLE)
        .setVolumeMax(tv?.maxVolume?.takeIf { it > 0 } ?: 100)
        .setVolume(tv?.volume ?: 0)
        .build()

    override fun onCreateSession(requestId: Long, packageName: String, routeId: String, sessionHints: Bundle?) {
        if (routeId != ROUTE) { notifyRequestFailed(requestId, REASON_ROUTE_NOT_AVAILABLE); return }
        client = packageName
        session = SESSION
        notifySessionCreated(requestId, sessionInfo(SESSION, TvLink.remote.value))
    }

    override fun onReleaseSession(requestId: Long, sessionId: String) {
        session = null
        notifySessionReleased(sessionId)
    }

    override fun onSetRouteVolume(requestId: Long, routeId: String, volume: Int) = TvLink.setVolume(volume)
    override fun onSetSessionVolume(requestId: Long, sessionId: String, volume: Int) = TvLink.setVolume(volume)
    override fun onSelectRoute(requestId: Long, sessionId: String, routeId: String) {}
    override fun onDeselectRoute(requestId: Long, sessionId: String, routeId: String) {}
    override fun onTransferToRoute(requestId: Long, sessionId: String, routeId: String) {}
    override fun onDiscoveryPreferenceChanged(preference: RouteDiscoveryPreference) {}
}
