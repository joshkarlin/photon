package app.photon.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.PowerManager

/** Where a call's sound goes; [CallRoute] on the phone, a fake in tests. */
interface CallRoutePort {
    var speaker: Boolean
    fun start()
    fun stop()
}

/**
 * The phone set up for a call: the audio mode and focus, the earpiece or
 * speaker, and the screen off against the cheek. It neither records nor
 * plays, as RingRTC does both for a Signal call; WhatsApp's [CallAudio] has
 * the same steps around its own mic and speaker.
 */
class CallRoute(context: Context) : CallRoutePort {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val proximity = context.getSystemService(PowerManager::class.java)
        .takeIf { it.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK) }
        ?.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "photon:signal-call")
        ?.apply { setReferenceCounted(false) }
    private var focus: AudioFocusRequest? = null

    override var speaker = false
        @Synchronized set(value) {
            field = value
            if (focus != null) route()
        }

    @Synchronized
    override fun start() {
        if (focus != null) return
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .build()
            .also { audioManager.requestAudioFocus(it) }
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        route()
    }

    @Synchronized
    override fun stop() {
        val held = focus ?: return
        focus = null
        proximity?.release()
        audioManager.clearCommunicationDevice()
        audioManager.mode = AudioManager.MODE_NORMAL
        audioManager.abandonAudioFocusRequest(held)
    }

    private fun route() {
        if (speaker) {
            proximity?.release()
            audioManager.availableCommunicationDevices
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                ?.let { audioManager.setCommunicationDevice(it) }
        } else {
            proximity?.acquire(MAX_CALL_MS)
            audioManager.clearCommunicationDevice()
        }
    }

    private companion object {
        // A wake lock's backstop timeout; calls end long before.
        const val MAX_CALL_MS = 4 * 60 * 60 * 1000L
    }
}
