package app.photon.service

import android.content.Context
import android.os.SystemClock
import android.util.Log
import app.photon.data.model.BridgeEvent
import app.photon.data.model.string
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Where a WhatsApp call Photon is on stands. */
enum class CallPhase { CALLING, CONNECTING, ACTIVE, ENDED }

/**
 * The WhatsApp call Photon is on: answered here or placed from here.
 *
 * @param callId empty until the bridge has placed an outgoing call
 * @param activeSince [SystemClock.elapsedRealtime] when audio began
 * @param endReason why it ended, fit to show, once [phase] is ENDED
 */
data class VoiceCall(
    val callId: String,
    val conversationJid: String,
    val outgoing: Boolean,
    val phase: CallPhase,
    val muted: Boolean = false,
    val speaker: Boolean = false,
    val activeSince: Long? = null,
    val endReason: String? = null,
)

/**
 * Answers and places WhatsApp voice calls through the bridge (meowcaller)
 * and runs their audio ([CallAudio]). One call at a time. [call] is null
 * when there's none; an ended call stays for [ENDED_LINGER_MS] so the call
 * page can say how it ended.
 *
 * Starting audio needs RECORD_AUDIO: the call page asks before calling
 * [answer] or [place].
 */
class WhatsAppVoice internal constructor(
    private val context: Context,
    private val bridge: BridgeClient,
    private val scope: CoroutineScope,
    private val audioFactory: (onMic: (String) -> Unit) -> CallAudioPort,
) {
    constructor(context: Context, bridge: BridgeClient, scope: CoroutineScope) :
        this(context, bridge, scope, { onMic -> AndroidCallAudio(CallAudio(context, onMic)) })

    private val _call = MutableStateFlow<VoiceCall?>(null)
    val call: StateFlow<VoiceCall?> = _call

    // Calls ringing here that meowcaller can answer, by call id.
    private val _ringing = MutableStateFlow<Set<String>>(emptySet())
    val ringing: StateFlow<Set<String>> = _ringing

    @Volatile private var audio: CallAudioPort? = null
    private var clearJob: Job? = null

    private var started = false

    /** Follow the bridge's call events for the life of [scope]. Once only. */
    @Synchronized
    fun start() {
        if (started) return
        started = true
        val states = bridge.subscribeLossless(setOf("voice_state"))
        scope.launch { states.consumeEach { onState(it) } }
        // A bridge that stops mid-call takes the call with it.
        scope.launch {
            bridge.isConnected.collect { connected ->
                if (!connected && _call.value.let { it != null && it.phase != CallPhase.ENDED }) end("Call dropped")
            }
        }
        bridge.voiceAudio = { evt ->
            val current = _call.value
            if (current != null && evt.string("call_id") == current.callId) {
                evt.string("pcm")?.let { audio?.play(it) }
            }
        }
    }

    /** Answer a ringing call. False, with the call ended and a reason, if it can't be. */
    suspend fun answer(callId: String, conversationJid: String): Boolean {
        if (_call.value.let { it != null && it.phase != CallPhase.ENDED }) return false
        NotificationHelper.cancelIncomingCall(context, conversationJid)
        _ringing.value -= callId
        begin(VoiceCall(callId, conversationJid, outgoing = false, phase = CallPhase.CONNECTING))
            ?: return false
        return request { bridge.voiceRequest("voice_answer", callId) }
    }

    /** Decline a ringing call: WhatsApp stops ringing everywhere. */
    suspend fun decline(callId: String, conversationJid: String) {
        NotificationHelper.cancelIncomingCall(context, conversationJid)
        _ringing.value -= callId
        try {
            bridge.voiceRequest("voice_reject", callId).string("error")?.let { Log.w(TAG, "Decline failed: $it") }
        } catch (e: Exception) {
            Log.w(TAG, "Decline failed", e)
        }
    }

    /** Call a person ([jid], their phone JID). */
    suspend fun place(jid: String): Boolean {
        if (_call.value.let { it != null && it.phase != CallPhase.ENDED }) return false
        begin(VoiceCall("", jid, outgoing = true, phase = CallPhase.CALLING)) ?: return false
        return request {
            bridge.placeVoiceCall(jid).also { resp ->
                resp.string("call_id")?.takeIf { it.isNotEmpty() }?.let { id ->
                    _call.value = _call.value?.copy(callId = id)
                }
            }
        }
    }

    fun hangUp() {
        val current = _call.value ?: return
        if (current.phase == CallPhase.ENDED) return
        if (current.callId.isEmpty()) {
            end("Cancelled")
            return
        }
        scope.launch {
            try {
                bridge.voiceRequest("voice_hangup", current.callId)
            } catch (e: Exception) {
                Log.w(TAG, "Hang up failed", e)
            }
            // The bridge reports the end; if it can't, end here anyway.
            delay(HANGUP_GRACE_MS)
            if (_call.value?.callId == current.callId && _call.value?.phase != CallPhase.ENDED) end("Ended")
        }
    }

    fun setMuted(muted: Boolean) {
        audio?.muted = muted
        _call.value = _call.value?.copy(muted = muted)
    }

    fun setSpeaker(on: Boolean) {
        audio?.speaker = on
        _call.value = _call.value?.copy(speaker = on)
    }

    // Starts audio for a new call; null (and the call ended) if the mic won't open.
    private fun begin(call: VoiceCall): VoiceCall? {
        clearJob?.cancel()
        audio?.stop()
        _call.value = call
        val a = audioFactory { pcm -> _call.value?.callId?.takeIf { it.isNotEmpty() }?.let { bridge.sendVoiceMic(it, pcm) } }
        if (!a.start()) {
            end("Couldn't use the microphone")
            return null
        }
        audio = a
        return call
    }

    private suspend fun request(block: suspend () -> BridgeEvent): Boolean {
        val error = try {
            block().string("error")
        } catch (e: Exception) {
            e.message ?: "The call couldn't be connected"
        }
        if (error != null) {
            Log.w(TAG, "Call request failed: $error")
            end(error.replaceFirstChar { it.uppercase() })
            return false
        }
        return true
    }

    internal fun onState(evt: BridgeEvent) {
        val id = evt.string("call_id") ?: return
        when (evt.string("state")) {
            "ringing" -> _ringing.value += id
            "ended", "connecting", "active" -> _ringing.value -= id
        }
        var current = _call.value ?: return
        // An outgoing call's events can come before the bridge's reply names it.
        if (current.callId.isEmpty() && current.outgoing && evt.string("conversation_jid") == current.conversationJid) {
            current = current.copy(callId = id)
            _call.value = current
        }
        if (current.callId != id || current.phase == CallPhase.ENDED) return
        when (evt.string("state")) {
            "connecting" -> _call.value = current.copy(phase = CallPhase.CONNECTING)
            "active" -> _call.value = current.copy(
                phase = CallPhase.ACTIVE,
                activeSince = current.activeSince ?: SystemClock.elapsedRealtime(),
            )
            "ended" -> end(endReasonText(evt.string("reason")))
        }
    }

    private fun end(reason: String) {
        audio?.stop()
        audio = null
        val ended = _call.value?.copy(phase = CallPhase.ENDED, endReason = reason) ?: return
        _call.value = ended
        clearJob = scope.launch {
            delay(ENDED_LINGER_MS)
            if (_call.value === ended) _call.value = null
        }
    }

    companion object {
        private const val TAG = "PhotonService"
        const val ENDED_LINGER_MS = 2_000L
        private const val HANGUP_GRACE_MS = 3_000L

        /** meowcaller's end reasons, as the call page says them. */
        internal fun endReasonText(reason: String?): String {
            val r = reason?.lowercase().orEmpty()
            return when {
                r == "rejected" || r == "reject" -> "Declined"
                r == "busy" -> "Busy"
                r == "timeout" || r == "no_answer" -> "No answer"
                r == "accepted_elsewhere" -> "Answered on another device"
                r == "offer_failed" || r.startsWith("server:") -> "Call failed"
                else -> "Call ended"
            }
        }
    }
}

/** The audio a call uses; [CallAudio] on the phone, a fake in tests. */
interface CallAudioPort {
    var muted: Boolean
    var speaker: Boolean
    fun start(): Boolean
    fun play(pcmBase64: String)
    fun stop()
}

private class AndroidCallAudio(private val audio: CallAudio) : CallAudioPort {
    override var muted: Boolean
        get() = audio.muted
        set(value) { audio.muted = value }
    override var speaker: Boolean
        get() = audio.speaker
        set(value) { audio.speaker = value }
    override fun start() = audio.start()
    override fun play(pcmBase64: String) = audio.play(pcmBase64)
    override fun stop() = audio.stop()
}
