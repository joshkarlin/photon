package app.photon.signal.calls

import app.photon.service.CallPhase
import app.photon.service.CallRoutePort
import app.photon.service.CallTonesPort
import app.photon.service.isSignalPerson
import app.photon.signal.CallSignal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.signal.ringrtc.CallManager.CallEndReason
import org.signal.ringrtc.CallManager.CallEvent
import org.signal.ringrtc.CallManager.HangupType
import org.whispersystems.signalservice.api.messages.calls.SignalServiceCallMessage
import org.whispersystems.signalservice.internal.push.SyncMessage
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** SignalVoice against a fake RingRTC and account. Everything runs in place, in order. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], application = android.app.Application::class)
class SignalVoiceTest {
    private val me = "00000000-0000-4000-8000-00000000000a"
    private val alice = "00000000-0000-4000-8000-0000000a11ce"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    private class FakeEngine : CallEngine {
        val did = mutableListOf<String>()
        lateinit var call: SignalCall
        var failOn: String? = null
        private fun log(what: String) {
            did += what
            if (what.substringBefore(' ') == failOn) error("told to fail")
        }

        override fun place(call: SignalCall, localDevice: Int) { this.call = call; log("place from=$localDevice") }
        override fun receivedOffer(call: SignalCall, offer: RemoteOffer, localDevice: Int, theirKey: ByteArray, ourKey: ByteArray) {
            this.call = call
            log("offer to=$localDevice keys=${theirKey.size}/${ourKey.size}")
        }
        override fun received(call: SignalCall, deviceId: Int, message: RemoteCallMessage, theirKey: ByteArray, ourKey: ByteArray) =
            log("received ${message.javaClass.simpleName} from=$deviceId")
        override fun proceed(callId: Long, relays: List<CallRelay>) = log("proceed relays=${relays.size}")
        override fun accept(callId: Long) = log("accept")
        override fun messageSent(callId: Long, sent: Boolean) = log("sent $sent")
        override fun setMicOn(on: Boolean) = log("mic $on")
        override fun hangUp() = log("hangUp")
        override fun drop(callId: Long) = log("drop")
        override fun reset() = log("reset")
        override fun close() = log("close")
    }

    private inner class FakeNetwork : CallNetwork {
        val sent = mutableListOf<SignalServiceCallMessage>()
        val events = mutableListOf<SyncMessage.CallEvent.Event?>()
        var relays = listOf(CallRelay("turn:192.0.2.1", "u", "p", null))
        var delivers = true
        override fun send(aci: String, message: SignalServiceCallMessage): Boolean { sent += message; return delivers }
        override fun sync(event: SyncMessage.CallEvent): Boolean = events.add(event.event)
        override fun relays() = relays
        override val selfAci = me
        override val deviceId = 3
        override fun identityKey(aci: String): ByteArray? = ByteArray(32)
        override fun ownIdentityKey() = ByteArray(32)
    }

    private class FakeRoute : CallRoutePort {
        override var speaker = false
        var on = false
        override fun start() { on = true }
        override fun stop() { on = false }
    }

    private class FakeTones : CallTonesPort {
        var ringback = false
        var ends = 0
        override fun startRingback() { ringback = true }
        override fun stopRingback() { ringback = false }
        override fun playEnd(then: () -> Unit) { ends++; then() }
        override fun cancelEnd() = Unit
    }

    private val engine = FakeEngine()
    private val network = FakeNetwork()
    private val tones = FakeTones()
    private val route = FakeRoute()
    private val rows = mutableListOf<CallSignal>()
    private var onWhatsApp = false
    private var enginesMade = 0

    private val voice = SignalVoice(
        scope, network,
        record = { _, _, signal, _ -> rows += signal },
        otherCall = { onWhatsApp },
        tones = tones,
        routeFactory = { route },
        serial = Dispatchers.Unconfined,
        io = Dispatchers.Unconfined,
        clock = { 5_000 },
    ) {
        enginesMade++
        engine
    }

    @After
    fun tearDown() = scope.cancel()

    private fun offer(callId: Long = 42) = voice.offer(RemoteOffer(alice, 1, callId, byteArrayOf(1), 0))
    private fun event(event: CallEvent) = voice.onEvent(engine.call, event)
    private fun ended(reason: CallEndReason) = voice.onEnded(engine.call, reason)
    private fun phase() = voice.call.value?.phase

    /** Alice calls, and RingRTC gets as far as ringing. */
    private fun ringing() {
        assertTrue(offer())
        voice.onStart(engine.call, 42)
        event(CallEvent.LOCAL_RINGING)
    }

    /** Photon calls Alice, and RingRTC names the call. */
    private fun placed() {
        assertTrue(runBlocking { voice.place(alice) })
        voice.onStart(engine.call, 42)
    }

    @Test
    fun anIncomingCallIsAnsweredAndConnects() = runBlocking {
        ringing()
        assertEquals(mapOf("42" to alice), voice.ringing.value)
        assertEquals(listOf("offer to=3 keys=32/32", "proceed relays=1"), engine.did)
        assertFalse(route.on)

        assertTrue(voice.answer("42", alice))
        assertEquals(CallPhase.CONNECTING, phase())
        assertTrue(voice.ringing.value.isEmpty())
        assertTrue(route.on)
        assertEquals("accept", engine.did.last())
        assertEquals(listOf(CallSignal.ANSWERED_HERE), rows)

        event(CallEvent.LOCAL_CONNECTED)
        event(CallEvent.REMOTE_CONNECTED)
        assertEquals(CallPhase.ACTIVE, phase())
        assertEquals(1, engine.did.count { it == "mic true" })
        assertEquals(listOf<SyncMessage.CallEvent.Event?>(SyncMessage.CallEvent.Event.ACCEPTED), network.events)

        voice.setMuted(true)
        assertEquals("mic false", engine.did.last())
        voice.setSpeaker(true)
        assertTrue(route.speaker)

        ended(CallEndReason.REMOTE_HANGUP)
        assertEquals("Call ended", voice.call.value?.endReason)
        assertFalse(route.on)
        assertEquals(1, tones.ends)
        withTimeout(SignalVoice.ENDED_LINGER_MS + 2_000) { voice.call.first { it == null } }
        assertEquals(listOf(CallSignal.ANSWERED_HERE), rows)
    }

    /** RingRTC can't accept before it rings, but the page can be answered as soon as the offer comes. */
    @Test
    fun answeringBeforeRingRtcRingsWaitsForIt() = runBlocking {
        offer()
        voice.answer("42", alice)
        voice.onStart(engine.call, 42)
        assertFalse("accept" in engine.did)
        event(CallEvent.LOCAL_RINGING)
        assertEquals("accept", engine.did.last())
        assertTrue(voice.ringing.value.isEmpty())
    }

    @Test
    fun decliningHangsUpAndTellsTheOtherDevices() = runBlocking {
        ringing()
        voice.decline("42", alice)
        assertEquals("hangUp", engine.did.last())
        assertEquals(listOf(CallSignal.DECLINED_HERE), rows)
        assertEquals(listOf<SyncMessage.CallEvent.Event?>(SyncMessage.CallEvent.Event.NOT_ACCEPTED), network.events)
        assertNull(voice.call.value)
        assertTrue(voice.ringing.value.isEmpty())
    }

    @Test
    fun decliningBeforeRingRtcRingsWaitsForIt() = runBlocking {
        offer()
        voice.decline("42", alice)
        voice.onStart(engine.call, 42)
        assertFalse("hangUp" in engine.did)
        event(CallEvent.LOCAL_RINGING)
        assertEquals("hangUp", engine.did.last())
        assertTrue(voice.ringing.value.isEmpty())
    }

    @Test
    fun aCallTakenOnAnotherDeviceStopsRinging() = runBlocking {
        ringing()
        voice.message(alice, 1, RemoteCallMessage.Hangup(42, HangupType.ACCEPTED, 1))
        assertEquals("received Hangup from=1", engine.did.last())
        ended(CallEndReason.REMOTE_HANGUP_ACCEPTED)
        assertTrue(voice.ringing.value.isEmpty())
        // The hangup message settles the row by itself.
        assertTrue(rows.isEmpty())
        // Too late to answer: the page says so.
        assertFalse(voice.answer("42", alice))
        assertEquals("Call ended", voice.call.value?.endReason)
    }

    @Test
    fun aCallNobodyAnswersIsMissed() {
        ringing()
        ended(CallEndReason.TIMEOUT)
        assertEquals(listOf(CallSignal.ENDED_UNANSWERED), rows)
        assertTrue(voice.ringing.value.isEmpty())
    }

    @Test
    fun aPlacedCallRingsThenConnects() {
        placed()
        assertEquals(listOf("place from=3", "proceed relays=1"), engine.did)
        assertEquals("42", voice.call.value?.callId)
        assertEquals(CallPhase.CALLING, phase())
        assertTrue(tones.ringback)

        voice.onSend(engine.call, 42, LocalCallMessage.Offer(byteArrayOf(1)), toDevice = null)
        assertTrue(network.sent.single().offerMessage.isPresent)
        assertEquals("sent true", engine.did.last())

        event(CallEvent.REMOTE_RINGING)
        assertTrue(voice.call.value!!.farEndRinging)
        assertTrue(tones.ringback)

        event(CallEvent.REMOTE_CONNECTED)
        assertEquals(CallPhase.ACTIVE, phase())
        assertFalse(tones.ringback)
        assertEquals(listOf(CallSignal.PLACED_ANSWERED), rows)

        voice.hangUp()
        assertEquals("hangUp", engine.did.last())
        assertEquals(CallPhase.ENDED, phase())
        assertEquals(listOf(CallSignal.PLACED_ANSWERED), rows)
        // RingRTC's own report of it changes nothing.
        ended(CallEndReason.LOCAL_HANGUP)
        assertEquals(1, tones.ends)
    }

    @Test
    fun aPlacedCallNobodyAnswersIsRecordedOnce() {
        placed()
        ended(CallEndReason.TIMEOUT)
        assertEquals("No answer", voice.call.value?.endReason)
        assertEquals(listOf(CallSignal.PLACED_UNANSWERED), rows)
        assertEquals(listOf<SyncMessage.CallEvent.Event?>(SyncMessage.CallEvent.Event.NOT_ACCEPTED), network.events)
        assertFalse(tones.ringback)
    }

    /** Mute chosen while it still rings holds once the call connects. */
    @Test
    fun muteBeforeConnectingHolds() {
        placed()
        voice.setMuted(true)
        assertFalse(engine.did.any { it.startsWith("mic") })
        event(CallEvent.REMOTE_CONNECTED)
        assertEquals("mic false", engine.did.last())
    }

    @Test
    fun aCallCancelledBeforeRingRtcNamesItIsDropped() {
        runBlocking { voice.place(alice) }
        voice.hangUp()
        assertEquals("hangUp", engine.did.last())
        voice.onStart(engine.call, 42)
        assertEquals("drop", engine.did.last())
    }

    @Test
    fun noRelaysEndsTheCall() {
        network.relays = emptyList()
        placed()
        assertFalse(engine.did.any { it.startsWith("proceed") })
        assertEquals("reset", engine.did.last())
        assertEquals("Call failed", voice.call.value?.endReason)
    }

    @Test
    fun ringRtcHearsOfAMessageThatDidntGo() {
        placed()
        network.delivers = false
        voice.onSend(engine.call, 42, LocalCallMessage.Offer(byteArrayOf(1)), toDevice = null)
        assertEquals("sent false", engine.did.last())
    }

    @Test
    fun aRingRtcThatFailsEndsOnlyTheCall() {
        engine.failOn = "place"
        assertFalse(runBlocking { voice.place(alice) })
        assertEquals("Call failed", voice.call.value?.endReason)
        assertFalse(route.on)
        // And the next one can still be tried.
        engine.failOn = null
        assertTrue(runBlocking { voice.place(alice) })
    }

    /** RingRTC answers "busy" for a second call; it's missed here, never ringing over the first. */
    @Test
    fun aSecondCallIsBusy() {
        placed()
        event(CallEvent.REMOTE_CONNECTED)
        val first = engine.call
        assertFalse(offer(callId = 43))
        voice.onEvent(engine.call, CallEvent.RECEIVED_OFFER_WHILE_ACTIVE)
        assertEquals(listOf(CallSignal.PLACED_ANSWERED, CallSignal.ENDED_UNANSWERED), rows)
        assertEquals(CallPhase.ACTIVE, phase())
        assertTrue(voice.ringing.value.isEmpty())
        voice.onEnded(first, CallEndReason.REMOTE_HANGUP)
        assertEquals(CallPhase.ENDED, phase())
    }

    @Test
    fun aCallDuringAWhatsAppCallIsLeftToThePhone() {
        onWhatsApp = true
        assertFalse(offer())
        assertEquals(0, enginesMade)
        assertFalse(runBlocking { voice.place(alice) })
        assertEquals("Already on a call", voice.call.value?.endReason)
    }

    @Test
    fun onlyPeopleCanBeCalled() {
        assertFalse(runBlocking { voice.place(me) })
        assertFalse(runBlocking { voice.place("PNI:$alice") })
        assertEquals(0, enginesMade)
        assertTrue(isSignalPerson(alice))
        assertFalse(isSignalPerson("447700900123@s.whatsapp.net"))
        assertFalse(isSignalPerson("A".repeat(43) + "="))
    }

    @Test
    fun messagesOfOtherCallsAreIgnored() {
        ringing()
        val before = engine.did.toList()
        voice.message(alice, 1, RemoteCallMessage.Busy(99))
        voice.message(me, 1, RemoteCallMessage.Busy(42))
        assertEquals(before, engine.did)
    }

    @Test
    fun stoppingEndsTheCallAndClosesRingRtc() {
        placed()
        voice.stop()
        assertEquals("close", engine.did.last())
        assertEquals("Call dropped", voice.call.value?.endReason)
        assertFalse(route.on)
    }
}
