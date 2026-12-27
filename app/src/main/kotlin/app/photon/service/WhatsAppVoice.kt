package app.photon.service

import android.content.Context
import android.os.SystemClock
import android.util.Log
import app.photon.data.model.BridgeEvent
import app.photon.data.model.boolean
import app.photon.data.model.string
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where a call Photon is on stands. */
enum class CallPhase { CALLING, CONNECTING, ACTIVE, ENDED }

/**
 * The call Photon is on: answered here or placed from here.
 *
 * @param callId empty until an outgoing call has been placed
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
    val farEndRinging: Boolean = false,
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
    private val tones: CallTonesPort = SilentCallTones,
    private val audioFactory: (onMic: (String) -> Unit) -> CallAudioPort,
) : VoiceCalls {
    constructor(context: Context, bridge: BridgeClient, scope: CoroutineScope) :
        this(context, bridge, scope, CallTones(context, scope), { onMic -> AndroidCallAudio(CallAudio(context, onMic)) })

    private val _call = MutableStateFlow<VoiceCall?>(null)
    override val call: StateFlow<VoiceCall?> = _call

    // Calls ringing here that Photon can answer: call id to conversation. They
    // come from call_incoming, which also vibrates the phone and opens the
    // ringing page, so whatever rings can be reached from Photon's own pages.
    private val _ringing = MutableStateFlow<Map<String, String>>(emptyMap())
    override val ringing: StateFlow<Map<String, String>> = _ringing

    @Volatile private var audio: CallAudioPort? = null
    private var clearJob: Job? = null

    private var started = false

    /** Follow the bridge's call events for the life of [scope]. Once only. */
    @Synchronized
    fun start() {
        if (started) return
        started = true
        // One channel, so a call's end can't overtake its start.
        val events = bridge.subscribeLossless(setOf("voice_state", "call_incoming", "call_ended", "call_missed"))
        scope.launch { events.consumeEach { if (it.type == "voice_state") onState(it) else onRinging(it) } }
        // A bridge that stops mid-call takes the call with it.
        scope.launch {
            bridge.isConnected.collect { connected ->
                if (!connected) _ringing.value = emptyMap()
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

    // answer, decline and place outlive the page that asked (NonCancellable):
    // leaving the page mustn't drop a request WhatsApp is already acting on.

    /** Run [block] in the session's scope, not a page's, so leaving the page can't stop it. */
    override fun launch(block: suspend VoiceCalls.() -> Unit) {
        scope.launch { block() }
    }

    /** Answer a ringing call. False, with the call ended and a reason, if it can't be. */
    override suspend fun answer(callId: String, conversationJid: String): Boolean = withContext(NonCancellable) {
        answerNow(callId, conversationJid)
    }

    private suspend fun answerNow(callId: String, conversationJid: String): Boolean {
        if (_call.value.let { it != null && it.phase != CallPhase.ENDED }) return false
        NotificationHelper.cancelIncomingCall(context, conversationJid)
        stopRinging(callId)
        begin(VoiceCall(callId, conversationJid, outgoing = false, phase = CallPhase.CONNECTING))
            ?: return false
        return request { bridge.voiceRequest("voice_answer", callId) }
    }

    /** Decline a ringing call: WhatsApp stops ringing everywhere. */
    override suspend fun decline(callId: String, conversationJid: String): Unit = withContext(NonCancellable) {
        NotificationHelper.cancelIncomingCall(context, conversationJid)
        stopRinging(callId)
        try {
            bridge.voiceRequest("voice_reject", callId).string("error")?.let { Log.w(TAG, "Decline failed: $it") }
        } catch (e: Exception) {
            Log.w(TAG, "Decline failed", e)
        }
    }

    /** [callId] no longer rings here. A page that declines calls this before it closes, or the call would reopen it. */
    override fun stopRinging(callId: String) = _ringing.update { it - callId }

    /** Call a person ([jid], their phone JID). */
    override suspend fun place(jid: String): Boolean = withContext(NonCancellable) {
        if (_call.value.let { it != null && it.phase != CallPhase.ENDED }) return@withContext false
        val placing = begin(VoiceCall("", jid, outgoing = true, phase = CallPhase.CALLING)) ?: return@withContext false
        // Until it's answered: without it, calling sounds like nothing is happening.
        tones.startRingback()
        request {
            bridge.placeVoiceCall(jid).also { resp ->
                resp.string("call_id")?.takeIf { it.isNotEmpty() }?.let { id -> named(placing, id) }
            }
        }
    }

    // An outgoing call learns its id (from the reply or its first event).
    // Cancelled before then, it's hung up now: WhatsApp placed it anyway.
    private fun named(placing: VoiceCall, id: String) {
        var cancelled = false
        _call.update { c ->
            if (c == null || !c.outgoing || c.conversationJid != placing.conversationJid || c.callId.isNotEmpty()) return@update c
            if (c.phase == CallPhase.ENDED) cancelled = true
            c.copy(callId = id)
        }
        if (cancelled) {
            Log.i(TAG, "Hanging up call $id, cancelled while it was placed")
            scope.launch { hangUpRequest(id) }
        }
    }

    override fun hangUp() {
        val current = _call.value ?: return
        if (current.phase == CallPhase.ENDED) return
        if (current.callId.isEmpty()) {
            // Still being placed: [named] hangs it up once it has an id.
            end("Cancelled")
            return
        }
        scope.launch {
            hangUpRequest(current.callId)
            // The bridge reports the end; if it can't, end here anyway.
            delay(HANGUP_GRACE_MS)
            if (_call.value?.callId == current.callId && _call.value?.phase != CallPhase.ENDED) end("Ended")
        }
    }

    private suspend fun hangUpRequest(callId: String) {
        try {
            bridge.voiceRequest("voice_hangup", callId).string("error")?.let { Log.w(TAG, "Hang up failed: $it") }
        } catch (e: Exception) {
            Log.w(TAG, "Hang up failed", e)
        }
    }

    override fun setMuted(muted: Boolean) {
        audio?.muted = muted
        _call.update { c -> if (c == null || c.phase == CallPhase.ENDED) c else c.copy(muted = muted) }
    }

    override fun setSpeaker(on: Boolean) {
        audio?.speaker = on
        _call.update { c -> if (c == null || c.phase == CallPhase.ENDED) c else c.copy(speaker = on) }
    }

    // Starts audio for a new call; null (and the call ended) if the mic won't open.
    private fun begin(call: VoiceCall): VoiceCall? {
        clearJob?.cancel()
        // The last call's end tone holds its audio until it finishes.
        tones.cancelEnd()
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

    private fun onRinging(evt: BridgeEvent) {
        val id = evt.string("call_id") ?: return
        if (evt.type != "call_incoming") {
            stopRinging(id)
        } else if (evt.boolean("answerable") == true) {
            evt.string("conversation_jid")?.let { jid -> _ringing.update { it + (id to jid) } }
        }
    }

    internal fun onState(evt: BridgeEvent) {
        val id = evt.string("call_id") ?: return
        val state = evt.string("state")
        val current = _call.value
        // An outgoing call reports "ringing" too, once the far end rings.
        val ours = current != null && current.outgoing &&
            (current.callId == id || (current.callId.isEmpty() && evt.string("conversation_jid") == current.conversationJid))
        // Only that: a call ringing here is followed by its own events
        // ([onRinging]), as meowcaller drops one it can't take (a server
        // error) and may start one's media while it rings on.
        if (state == "ringing" && ours) {
            _call.update { c -> if (c != null && c.phase != CallPhase.ENDED) c.copy(farEndRinging = true) else c }
        }
        if (current == null) return
        // An outgoing call's events can come before the bridge's reply names it.
        if (current.callId.isEmpty() && current.outgoing && evt.string("conversation_jid") == current.conversationJid) {
            named(current, id)
        }
        _call.update { c ->
            if (c == null || c.callId != id || c.phase == CallPhase.ENDED) return@update c
            when (state) {
                "connecting" -> if (c.phase == CallPhase.ACTIVE) c else c.copy(phase = CallPhase.CONNECTING)
                "active" -> c.copy(phase = CallPhase.ACTIVE, activeSince = c.activeSince ?: SystemClock.elapsedRealtime())
                else -> c
            }
        }
        if (state == "active" && _call.value?.callId == id) tones.stopRingback()
        if (state == "ended" && _call.value?.callId == id) end(endReasonText(evt.string("reason")))
    }

    private fun end(reason: String) {
        tones.stopRingback()
        val a = audio
        audio = null
        var changed = false
        val ended = _call.updateAndGet { c ->
            if (c == null || c.phase == CallPhase.ENDED) c else c.copy(phase = CallPhase.ENDED, endReason = reason).also { changed = true }
        }
        if (!changed || ended == null) {
            a?.stop()
            return
        }
        // The end tone plays on the call's audio route, which it keeps until done.
        a?.muted = true
        tones.playEnd { a?.stop() }
        clearJob?.cancel()
        clearJob = scope.launch {
            delay(ENDED_LINGER_MS)
            _call.compareAndSet(ended, null)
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
