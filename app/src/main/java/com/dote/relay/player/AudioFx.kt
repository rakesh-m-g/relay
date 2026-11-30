package com.dote.relay.player

import android.content.Context
import android.content.SharedPreferences
import android.media.audiofx.BassBoost
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class FxSettings(
    val eqOn: Boolean = false,
    /** A preset index from the phone's equalizer, or -1 for the listener's own band levels. */
    val preset: Int = -1,
    /** Band levels in millibels, one per band. */
    val bands: List<Int> = emptyList(),
    val bass: Int = 0,
    val leveling: Boolean = false,
    val fadeSeconds: Int = 0,
    val trimSilence: Boolean = false,
)

data class EqBand(val centerHz: Int, val minMb: Int, val maxMb: Int)

/**
 * Sound settings applied to the player's audio session: an equalizer, bass boost, volume levelling
 * (a gentle compressor so loud and quiet files meet in the middle), fades between songs and
 * trimming silence. Effects that a phone does not support are left out rather than failing.
 */
object AudioFx {
    private lateinit var prefs: SharedPreferences
    private val _settings = MutableStateFlow(FxSettings())
    val settings: StateFlow<FxSettings> = _settings.asStateFlow()

    private val _bands = MutableStateFlow<List<EqBand>>(emptyList())
    /** The phone equalizer's bands, known once playback has started once. */
    val bands: StateFlow<List<EqBand>> = _bands.asStateFlow()

    private val _presets = MutableStateFlow<List<String>>(emptyList())
    val presets: StateFlow<List<String>> = _presets.asStateFlow()

    private val _levelingSupported = MutableStateFlow(Build.VERSION.SDK_INT >= 28)
    val levelingSupported: StateFlow<Boolean> = _levelingSupported.asStateFlow()

    private var eq: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var dynamics: DynamicsProcessing? = null
    private var session = 0

    /** Set by the player service to switch ExoPlayer's silence skipping. */
    var onTrimSilence: ((Boolean) -> Unit)? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences("relay.sound", Context.MODE_PRIVATE)
        _settings.value = FxSettings(
            eqOn = prefs.getBoolean("eq", false),
            preset = prefs.getInt("preset", -1),
            bands = prefs.getString("bands", "").orEmpty().split(',').mapNotNull { it.toIntOrNull() },
            bass = prefs.getInt("bass", 0),
            leveling = prefs.getBoolean("leveling", false),
            fadeSeconds = prefs.getInt("fade", 0),
            trimSilence = prefs.getBoolean("trim", false),
        )
    }

    fun attach(audioSessionId: Int) {
        if (audioSessionId == 0 || audioSessionId == session) return
        release()
        session = audioSessionId
        eq = runCatching { Equalizer(0, audioSessionId) }.getOrNull()?.also { e ->
            val (min, max) = e.bandLevelRange.let { it[0].toInt() to it[1].toInt() }
            _bands.value = (0 until e.numberOfBands).map { b -> EqBand(e.getCenterFreq(b.toShort()) / 1000, min, max) }
            _presets.value = (0 until e.numberOfPresets).map { p -> e.getPresetName(p.toShort()) }
        }
        bassBoost = runCatching { BassBoost(0, audioSessionId) }.getOrNull()?.takeIf { it.strengthSupported }
        if (Build.VERSION.SDK_INT >= 28) {
            dynamics = runCatching { leveler(audioSessionId) }.getOrNull()
            _levelingSupported.value = dynamics != null
        }
        apply()
    }

    fun release() {
        listOf(eq, bassBoost, dynamics).forEach { runCatching { it?.release() } }
        eq = null
        bassBoost = null
        dynamics = null
        session = 0
    }

    /**
     * A one-band compressor that pulls loud passages down, makeup gain to lift the quiet ones, and
     * a limiter so the lift never clips.
     */
    private fun leveler(sessionId: Int): DynamicsProcessing {
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2,
            false, 0, true, 1, false, 0, true,
        ).build()
        return DynamicsProcessing(0, sessionId, config).apply {
            setMbcBandAllChannelsTo(0, DynamicsProcessing.MbcBand(true, 20000f, 15f, 400f, 3f, -26f, 6f, -90f, 1f, 0f, 7f))
            setLimiterAllChannelsTo(DynamicsProcessing.Limiter(true, true, 0, 1f, 60f, 10f, -1.5f, 0f))
        }
    }

    private fun apply() {
        val s = _settings.value
        eq?.let { e ->
            runCatching {
                e.enabled = s.eqOn
                if (s.preset >= 0 && s.preset < e.numberOfPresets) e.usePreset(s.preset.toShort())
                else s.bands.forEachIndexed { i, level -> if (i < e.numberOfBands) e.setBandLevel(i.toShort(), level.toShort()) }
            }
        }
        bassBoost?.let { b ->
            runCatching {
                b.enabled = s.eqOn && s.bass > 0
                if (s.bass > 0) b.setStrength(s.bass.toShort())
            }
        }
        runCatching { dynamics?.enabled = s.leveling }
        onTrimSilence?.invoke(s.trimSilence)
    }

    /** Band levels currently in effect, read from the phone when a preset is active. */
    fun currentLevels(): List<Int> {
        val e = eq ?: return _settings.value.bands
        return runCatching { (0 until e.numberOfBands).map { e.getBandLevel(it.toShort()).toInt() } }.getOrDefault(_settings.value.bands)
    }

    private fun change(block: (FxSettings) -> FxSettings) {
        _settings.update(block)
        val s = _settings.value
        prefs.edit()
            .putBoolean("eq", s.eqOn)
            .putInt("preset", s.preset)
            .putString("bands", s.bands.joinToString(","))
            .putInt("bass", s.bass)
            .putBoolean("leveling", s.leveling)
            .putInt("fade", s.fadeSeconds)
            .putBoolean("trim", s.trimSilence)
            .apply()
        apply()
    }

    fun setEq(on: Boolean) = change { it.copy(eqOn = on) }

    fun usePreset(index: Int) = change { it.copy(preset = index) }.also {
        // Remember the preset's levels so the sliders start from where the sound is.
        _settings.update { s -> s.copy(bands = currentLevels()) }
    }

    fun setBand(band: Int, levelMb: Int) = change { s ->
        val levels = (if (s.bands.size == _bands.value.size) s.bands else currentLevels()).toMutableList()
        while (levels.size <= band) levels.add(0)
        levels[band] = levelMb
        s.copy(preset = -1, bands = levels)
    }

    fun resetBands() = change { it.copy(preset = -1, bands = List(_bands.value.size) { 0 }, bass = 0) }

    fun setBass(strength: Int) = change { it.copy(bass = strength.coerceIn(0, 1000)) }

    fun setLeveling(on: Boolean) = change { it.copy(leveling = on) }

    fun setFade(seconds: Int) = change { it.copy(fadeSeconds = seconds.coerceIn(0, 12)) }

    fun setTrimSilence(on: Boolean) = change { it.copy(trimSilence = on) }
}
