package com.dote.relay.player

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class OutputKind { Phone, Bluetooth, Wired, Usb, Other }

data class OutputDevice(val name: String, val kind: OutputKind, val id: Int = -1)

/**
 * Which device the sound comes out of, and the listener's choice of it. Android sends media to the
 * newest headset or Bluetooth device; picking another output (say, the phone's speaker while
 * earbuds are still connected) asks the players to send their sound there instead.
 */
object AudioOutput {
    private val PHONE = OutputDevice("This phone", OutputKind.Phone)

    private val _current = MutableStateFlow(PHONE)
    val current: StateFlow<OutputDevice> = _current.asStateFlow()

    private val _available = MutableStateFlow<List<OutputDevice>>(listOf(PHONE))
    /** Every output that could play, current one first. */
    val available: StateFlow<List<OutputDevice>> = _available.asStateFlow()

    private lateinit var audio: AudioManager
    private var chosenId: Int? = null
    private val infos = HashMap<Int, AudioDeviceInfo>()

    /** Players listen here and route to the chosen device (null means Android's own choice). */
    private val listeners = LinkedHashSet<(AudioDeviceInfo?) -> Unit>()

    fun init(context: Context) {
        audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refresh()
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = refresh()
        }, Handler(Looper.getMainLooper()))
        refresh()
    }

    private fun kindOf(type: Int): OutputKind? = when {
        type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> OutputKind.Bluetooth
        Build.VERSION.SDK_INT >= 31 && (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER) -> OutputKind.Bluetooth
        type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || type == AudioDeviceInfo.TYPE_WIRED_HEADSET -> OutputKind.Wired
        Build.VERSION.SDK_INT >= 26 && type == AudioDeviceInfo.TYPE_USB_HEADSET -> OutputKind.Usb
        type == AudioDeviceInfo.TYPE_USB_DEVICE -> OutputKind.Usb
        type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> OutputKind.Phone
        else -> null
    }

    private fun rank(kind: OutputKind) = when (kind) {
        OutputKind.Bluetooth -> 0
        OutputKind.Wired -> 1
        OutputKind.Usb -> 2
        OutputKind.Other -> 3
        OutputKind.Phone -> 4
    }

    fun refresh() {
        infos.clear()
        val devices = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).mapNotNull { info ->
            val kind = kindOf(info.type) ?: return@mapNotNull null
            val name = when (kind) {
                OutputKind.Phone -> PHONE.name
                OutputKind.Wired -> "Headphones"
                else -> info.productName?.toString()?.takeIf { it.isNotBlank() } ?: if (kind == OutputKind.Usb) "USB audio" else "Bluetooth device"
            }
            infos[info.id] = info
            OutputDevice(name, kind, info.id)
        }.distinctBy { it.name to it.kind }.sortedBy { rank(it.kind) }
        val list = devices.ifEmpty { listOf(PHONE) }
        // A chosen device that went away (earbuds back in the case) hands back to Android's choice.
        if (chosenId != null && list.none { it.id == chosenId }) {
            chosenId = null
            notifyPlayers()
        }
        val current = list.firstOrNull { it.id == chosenId } ?: list.first()
        _current.value = current
        _available.value = listOf(current) + list.filter { it != current }
    }

    /** Sends the sound to [device]. Choosing the device Android would pick anyway clears the choice. */
    fun choose(device: OutputDevice) {
        val natural = _available.value.minByOrNull { rank(it.kind) }
        chosenId = if (device.id == natural?.id) null else device.id.takeIf { it >= 0 }
        notifyPlayers()
        refresh()
    }

    /** The device players should prefer right now, or null for Android's own routing. */
    fun preferred(): AudioDeviceInfo? = chosenId?.let(infos::get)

    fun listen(block: (AudioDeviceInfo?) -> Unit): () -> Unit {
        listeners += block
        block(preferred())
        return { listeners -= block }
    }

    private fun notifyPlayers() {
        val p = preferred()
        listeners.toList().forEach { it(p) }
    }
}
