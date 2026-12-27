package app.photon.service

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.photon.chat.ChatBackend
import app.photon.data.model.Platform

/**
 * The running platform sessions, for the UI. [PhotonService] publishes them
 * once it has built them and clears them when it stops. They're Compose
 * state: the activity composes before the service has started, and a screen
 * that read null then recomposes onto the session when it appears.
 */
object Sessions {
    var whatsapp: WhatsAppSession? by mutableStateOf(null)
        private set
    var signal: SignalSession? by mutableStateOf(null)
        private set
    var sms: SmsSession? by mutableStateOf(null)
        private set

    /** The running chat backend for [platform]. */
    fun backend(platform: Platform): ChatBackend? = when (platform) {
        Platform.WHATSAPP -> whatsapp?.backend
        Platform.SIGNAL -> signal?.backend
        Platform.SMS -> sms?.backend
    }

    /** The voice calls of the platform [jid]'s chat is on. */
    fun voice(jid: String): VoiceCalls? = if (isSignalPerson(jid)) signal?.voice else whatsapp?.voice

    /** Every platform's voice calls. */
    val voices: List<VoiceCalls> get() = listOfNotNull(whatsapp?.voice, signal?.voice)

    /** The call under way, on any platform: Photon has one microphone, so one call. */
    fun liveCall(): VoiceCall? = voices.firstNotNullOfOrNull { voice -> voice.call.value?.takeIf { it.isLive } }

    /** Who a call with [jid] is with, for the call page, banner and notification. */
    fun callerName(jid: String): String? = if (isSignalPerson(jid)) {
        signal?.repository?.personName(jid)
    } else {
        whatsapp?.repository?.let { it.names.title(jid, isGroup = false, storedName = it.storedConversation(jid)?.name) }
    }

    internal fun publish(whatsapp: WhatsAppSession, signal: SignalSession, sms: SmsSession) {
        this.whatsapp = whatsapp
        this.signal = signal
        this.sms = sms
    }

    internal fun clear() {
        whatsapp = null
        signal = null
        sms = null
    }
}
