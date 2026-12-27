package app.photon.signal.calls

import android.os.SystemClock
import app.photon.service.CallPhase
import app.photon.service.CallRoutePort
import app.photon.service.CallTonesPort
import app.photon.service.VoiceCall
import app.photon.service.VoiceCalls
import app.photon.service.isLive
import app.photon.service.isSignalPerson
import app.photon.signal.CallSignal
import app.photon.signal.Log
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.signal.ringrtc.CallManager
import org.signal.ringrtc.CallManager.CallEvent

/**
 * One-to-one Signal voice calls, through RingRTC ([CallEngine]), as this
 * linked device. RingRTC has the media, the mic and the speaker; this
 * carries its messages, follows its state, and tells the call page
 * ([call], [ringing]), the chat's call row ([record]) and the user's other
 * devices. One call at a time.
 *
 * All of its state is touched on [serial], where RingRTC's reports are also
 * brought, in order. Nothing slow runs there: sends and the relay lookup
 * are on [io].
 *
 * @param record writes what happened to the call's row in the chat
 * @param otherCall whether Photon is on a call on another platform
 */
internal class SignalVoice(
    private val scope: CoroutineScope,
    private val network: CallNetwork,
    private val record: (aci: String, callId: Long, signal: CallSignal, startedAtMs: Long) -> Unit,
    private val otherCall: () -> Boolean,
    private val tones: CallTonesPort,
    private val routeFactory: () -> CallRoutePort,
    private val serial: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
    private val engineFactory: (CallEngine.Listener) -> CallEngine,
) : VoiceCalls, CallSink, CallEngine.Listener {

    private val _call = MutableStateFlow<VoiceCall?>(null)
    override val call: StateFlow<VoiceCall?> = _call
    private val _ringing = MutableStateFlow<Map<String, String>>(emptyMap())
    override val ringing: StateFlow<Map<String, String>> = _ringing

    // Only on [serial].
    private var engine: CallEngine? = null
    private val calls = mutableListOf<SignalCall>()
    private var shown: SignalCall? = null // the one in [_call], while it's live
    private var route: CallRoutePort? = null
    private var clearJob: Job? = null

    private fun post(block: suspend () -> Unit) {
        scope.launch(serial) { block() }
    }

    override fun launch(block: suspend VoiceCalls.() -> Unit) {
        scope.launch { block() }
    }

    // ---- From the receiver

    override fun offer(offer: RemoteOffer): Boolean {
        // The mic is in use, and WhatsApp's call isn't RingRTC's to know of:
        // it rings on the user's phone alone.
        if (otherCall()) return false
        // On a Signal call, RingRTC still gets the offer, to answer "busy".
        val answerable = _call.value?.isLive != true && _ringing.value.isEmpty()
        if (answerable) _ringing.update { it + (offer.callId.toString() to offer.aci) }
        post {
            val call = SignalCall(offer.aci, outgoing = false, clock(), offer.callId)
            calls += call
            attempt(call, "take an incoming call") { engine ->
                val key = checkNotNull(network.identityKey(offer.aci)) { "no identity key" }
                engine.receivedOffer(call, offer, network.deviceId, key, network.ownIdentityKey())
            }
        }
        return answerable
    }

    override fun message(aci: String, deviceId: Int, message: RemoteCallMessage) = post {
        // Every device of the user's hears of every call; most aren't Photon's.
        val call = calls.firstOrNull { it.callId == message.callId && it.aci == aci } ?: return@post
        attempt(call, "take a call message") { engine ->
            val key = checkNotNull(network.identityKey(aci)) { "no identity key" }
            engine.received(call, deviceId, message, key, network.ownIdentityKey())
        }
    }

    // ---- From the call page

    override suspend fun answer(callId: String, conversationJid: String): Boolean = withContext(NonCancellable + serial) {
        if (_call.value?.isLive == true) return@withContext false
        stopRinging(callId)
        val call = calls.firstOrNull { it.callId.toString() == callId }
        if (call == null || call.declined || call.accepted) {
            refuse(VoiceCall(callId, conversationJid, outgoing = false, phase = CallPhase.CONNECTING), "Call ended")
            return@withContext false
        }
        call.accepted = true
        record(call.aci, call.callId!!, CallSignal.ANSWERED_HERE, call.startedAtMs)
        show(call, VoiceCall(callId, conversationJid, outgoing = false, phase = CallPhase.CONNECTING))
        // Before RingRTC rings it can't be accepted; [onEvent] does it then.
        if (call.ringing) attempt(call, "answer") { it.accept(call.callId!!) }
        true
    }

    override suspend fun decline(callId: String, conversationJid: String): Unit = withContext(NonCancellable + serial) {
        stopRinging(callId)
        val call = calls.firstOrNull { it.callId.toString() == callId && !it.accepted && !it.declined } ?: return@withContext
        call.declined = true
        record(call.aci, call.callId!!, CallSignal.DECLINED_HERE, call.startedAtMs)
        sync(call, accepted = false)
        // RingRTC hangs up on the caller, who tells the user's other devices.
        if (call.ringing) hangUp(call)
    }

    override fun stopRinging(callId: String) = _ringing.update { it - callId }

    override suspend fun place(jid: String): Boolean = withContext(NonCancellable + serial) {
        if (_call.value?.isLive == true) return@withContext false
        val placing = VoiceCall("", jid, outgoing = true, phase = CallPhase.CALLING)
        val problem = when {
            jid == network.selfAci -> "You can't call yourself"
            !isSignalPerson(jid) -> "This chat can't be called"
            calls.isNotEmpty() || otherCall() -> "Already on a call"
            else -> null
        }
        if (problem != null) {
            refuse(placing, problem)
            return@withContext false
        }
        val call = SignalCall(jid, outgoing = true, clock())
        calls += call
        show(call, placing)
        tones.startRingback()
        attempt(call, "place a call") { it.place(call, network.deviceId) }
        call in calls
    }

    override fun hangUp() = post {
        val call = shown ?: return@post
        if (!call.outgoing && !call.ringing) {
            // Answered, then ended, before RingRTC could do either.
            call.declined = true
            finish(call, "Call ended")
        } else {
            hangUp(call)
        }
    }

    private fun hangUp(call: SignalCall) {
        attempt(call, "hang up") { it.hangUp() }
        over(call, "Call ended")
    }

    override fun setMuted(muted: Boolean) = post {
        val call = shown ?: return@post
        _call.update { it?.copy(muted = muted) }
        // Until it connects there's nothing to mute; [connected] reads the state.
        if (call.connected) attempt(call, "mute") { it.setMicOn(!muted) }
    }

    override fun setSpeaker(on: Boolean) = post {
        if (shown == null) return@post
        route?.speaker = on
        _call.update { it?.copy(speaker = on) }
    }

    /** End any call and let go of RingRTC: Signal is stopping, or the account is being unlinked. */
    fun stop() {
        // Not in [scope], which is cancelled next when the service stops.
        CoroutineScope(serial).launch {
            _ringing.value = emptyMap()
            calls.clear()
            shown?.let { finish(it, "Call dropped") }
            val old = engine ?: return@launch
            engine = null
            try {
                old.close()
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't close RingRTC", e)
            }
        }
    }

    // ---- From RingRTC

    override fun onStart(call: SignalCall, callId: Long) = post {
        if (call !in calls) {
            // Cancelled while RingRTC was starting it.
            quietly { it.drop(callId) }
            return@post
        }
        call.callId = callId
        if (shown === call) _call.update { it?.copy(callId = callId.toString()) }
        scope.launch(io) {
            val relays = network.relays()
            post {
                if (call !in calls) return@post
                attempt(call, "connect") { engine ->
                    check(relays.isNotEmpty()) { "no relays" }
                    engine.proceed(callId, relays)
                }
            }
        }
    }

    override fun onEvent(call: SignalCall, event: CallEvent) = post {
        if (call !in calls) return@post
        Log.i(TAG, "Call ${name(call)}: $event")
        when (event) {
            CallEvent.LOCAL_RINGING -> {
                call.ringing = true
                when {
                    call.declined -> hangUp(call)
                    call.accepted -> attempt(call, "answer") { it.accept(call.callId!!) }
                    else -> _ringing.update { it + (call.callId.toString() to call.aci) }
                }
            }
            CallEvent.REMOTE_RINGING -> if (shown === call) _call.update { it?.copy(farEndRinging = true) }
            CallEvent.LOCAL_CONNECTED, CallEvent.REMOTE_CONNECTED -> connected(call)
            // RingRTC won't take this offer: Photon is on a call, or the two crossed.
            CallEvent.RECEIVED_OFFER_WHILE_ACTIVE,
            CallEvent.RECEIVED_OFFER_WITH_GLARE,
            CallEvent.GLARE_HANDLING_FAILURE,
            CallEvent.RECEIVED_OFFER_EXPIRED,
            -> {
                record(call.aci, call.callId!!, CallSignal.ENDED_UNANSWERED, call.startedAtMs)
                over(call, "Call ended")
            }
            else -> Unit
        }
    }

    private fun connected(call: SignalCall) {
        if (call.connected || shown !== call) return
        call.connected = true
        tones.stopRingback()
        _call.update { it?.copy(phase = CallPhase.ACTIVE, activeSince = SystemClock.elapsedRealtime()) }
        attempt(call, "turn the microphone on") { it.setMicOn(_call.value?.muted != true) }
        if (call.outgoing) record(call.aci, call.callId!!, CallSignal.PLACED_ANSWERED, call.startedAtMs)
        sync(call, accepted = true)
    }

    override fun onEnded(call: SignalCall, reason: CallManager.CallEndReason) = post {
        if (call !in calls) return@post
        Log.i(TAG, "Call ${name(call)} ended: $reason")
        // The caller's hangup reaches the row by itself (CallHandler); a
        // call that only stopped ringing has nothing else to say so.
        if (reason == CallManager.CallEndReason.TIMEOUT && !call.outgoing && !call.accepted) {
            record(call.aci, call.callId!!, CallSignal.ENDED_UNANSWERED, call.startedAtMs)
        }
        over(call, callEndText(reason, call.outgoing, call.connected))
    }

    override fun onSend(call: SignalCall, callId: Long, message: LocalCallMessage, toDevice: Int?) {
        scope.launch(io) {
            val sent = network.send(call.aci, callMessage(callId, message, toDevice))
            // RingRTC holds its next message until it hears of this one.
            post { quietly { it.messageSent(callId, sent) } }
        }
    }

    // ---- State

    /** The call is over: forget it, and say so wherever it was shown. */
    private fun over(call: SignalCall, reason: String) {
        if (!calls.remove(call)) return
        call.callId?.let { id ->
            stopRinging(id.toString())
            if (call.outgoing && !call.connected) {
                record(call.aci, id, CallSignal.PLACED_UNANSWERED, call.startedAtMs)
                sync(call, accepted = false)
            }
        }
        if (shown === call) finish(call, reason)
    }

    private fun show(call: SignalCall, state: VoiceCall) {
        clearJob?.cancel()
        // The last call's end tone holds its audio until it finishes.
        tones.cancelEnd()
        route?.stop()
        route = routeFactory().also { it.start() }
        shown = call
        _call.value = state
    }

    private fun finish(call: SignalCall, reason: String) {
        if (shown !== call) return
        shown = null
        tones.stopRingback()
        val last = route
        route = null
        // The end tone plays on the call's audio route, which it keeps until done.
        tones.playEnd { last?.stop() }
        end(_call.value ?: return, reason)
    }

    /** A call that never began: the page says why, then closes. */
    private fun refuse(state: VoiceCall, reason: String) = end(state, reason)

    private fun end(state: VoiceCall, reason: String) {
        val ended = state.copy(phase = CallPhase.ENDED, endReason = reason)
        _call.value = ended
        clearJob?.cancel()
        clearJob = scope.launch {
            delay(ENDED_LINGER_MS)
            _call.compareAndSet(ended, null)
        }
    }

    private fun sync(call: SignalCall, accepted: Boolean) {
        val event = callEvent(call.aci, call.callId ?: return, call.startedAtMs, call.outgoing, accepted) ?: return
        scope.launch(io) { network.sync(event) }
    }

    /**
     * Do [block] for [call], or end the call. Throwable, as a RingRTC that
     * can't load its native library throws an Error, which mustn't take
     * messaging down with it.
     */
    private fun attempt(call: SignalCall, what: String, block: (CallEngine) -> Unit) {
        try {
            block(engine ?: engineFactory(this).also { engine = it })
        } catch (e: Throwable) {
            Log.e(TAG, "Couldn't $what (${name(call)})", e)
            quietly { it.reset() }
            over(call, "Call failed")
        }
    }

    /** For RingRTC's bookkeeping, where a failure changes nothing for the user. */
    private fun quietly(block: (CallEngine) -> Unit) {
        try {
            engine?.let(block)
        } catch (e: Exception) {
            Log.w(TAG, "RingRTC refused: ${e.message}")
        }
    }

    private fun name(call: SignalCall) = call.callId?.let { "…" + it.toString().takeLast(4) } ?: "being placed"

    companion object {
        const val TAG = "SignalVoice"
        const val ENDED_LINGER_MS = 2_000L
    }
}
