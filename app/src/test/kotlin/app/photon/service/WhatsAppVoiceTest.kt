package app.photon.service

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.photon.ui.call.formatCallLength
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.IOException
import java.nio.channels.Channels
import java.nio.channels.Pipe
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** WhatsAppVoice against a fake bridge on pipes and a fake mic and speaker. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], application = android.app.Application::class)
class WhatsAppVoiceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var client: BridgeClient
    private lateinit var bridgeOut: BufferedWriter
    private lateinit var bridgeIn: BufferedReader
    private lateinit var audio: FakeAudio
    private lateinit var voice: WhatsAppVoice

    private val alice = "447700900123@s.whatsapp.net"

    class FakeAudio(val onMic: (String) -> Unit, var opens: Boolean = true) : CallAudioPort {
        override var muted = false
        override var speaker = false
        var started = false
        var stopped = false
        val played = mutableListOf<String>()
        override fun start() = opens.also { started = it }
        override fun play(pcmBase64: String) { played += pcmBase64 }
        override fun stop() { stopped = true }
    }

    @Before
    fun setUp() {
        client = BridgeClient(GoBridge({ null }))
        val toClient = Pipe.open()
        val toBridge = Pipe.open()
        bridgeOut = Channels.newOutputStream(toClient.sink()).bufferedWriter()
        bridgeIn = Channels.newInputStream(toBridge.source()).bufferedReader()
        client.attach(Channels.newInputStream(toClient.source()), Channels.newOutputStream(toBridge.sink()))
        voice = WhatsAppVoice(context, client, scope) { onMic -> FakeAudio(onMic).also { audio = it } }
        voice.start()
    }

    @After
    fun tearDown() {
        scope.cancel()
        try { bridgeOut.close() } catch (_: IOException) {}
    }

    private fun bridgePrints(line: String) = synchronized(bridgeOut) {
        bridgeOut.write(line)
        bridgeOut.write("\n")
        bridgeOut.flush()
    }

    private suspend fun nextRequest(): JsonObject =
        Json.parseToJsonElement(withContext(Dispatchers.IO) { bridgeIn.readLine() }).jsonObject

    private fun JsonObject.str(key: String) = this[key]!!.jsonPrimitive.content

    private fun state(callId: String, state: String, reason: String = "") = bridgePrints(
        """{"type":"voice_state","payload":{"call_id":"$callId","conversation_jid":"$alice","state":"$state","reason":"$reason"}}""",
    )

    private fun rings(callId: String, answerable: Boolean = true) = bridgePrints(
        """{"type":"call_incoming","payload":{"call_id":"$callId","conversation_jid":"$alice","answerable":$answerable}}""",
    )

    private fun stops(callId: String, type: String) =
        bridgePrints("""{"type":"$type","payload":{"call_id":"$callId","conversation_jid":"$alice"}}""")

    private suspend fun awaitPhase(phase: CallPhase) = withTimeout(3_000) { voice.call.first { it?.phase == phase } }

    /** Answers CALL1 and replies to the answer request. */
    private fun answered(): Unit = runBlocking {
        val answering = async { voice.answer("CALL1", alice) }
        val req = nextRequest()
        assertEquals("voice_answer", req.str("type"))
        assertEquals("CALL1", req["payload"]!!.jsonObject.str("call_id"))
        bridgePrints("""{"id":"${req.str("id")}","type":"voice_answer_response","payload":{}}""")
        assertTrue(answering.await())
    }

    @Test
    fun answeringStartsAudioAndFollowsTheCallToItsEnd() = runBlocking {
        answered()
        assertTrue(audio.started)
        assertEquals(CallPhase.CONNECTING, voice.call.value?.phase)

        state("CALL1", "active")
        val active = awaitPhase(CallPhase.ACTIVE)
        assertTrue(active?.activeSince != null)

        // The far end's audio reaches the speaker; another call's doesn't.
        bridgePrints("""{"type":"voice_audio","payload":{"call_id":"CALL1","pcm":"AAAA"}}""")
        bridgePrints("""{"type":"voice_audio","payload":{"call_id":"OTHER","pcm":"BBBB"}}""")
        withTimeout(3_000) { while (audio.played.isEmpty()) kotlinx.coroutines.delay(10) }
        kotlinx.coroutines.delay(100)
        assertEquals(listOf("AAAA"), audio.played)

        state("CALL1", "ended", "rejected")
        val ended = awaitPhase(CallPhase.ENDED)
        assertEquals("Declined", ended?.endReason)
        // Stopped once the end tone has played (at once, with no tones).
        withTimeout(3_000) { while (!audio.stopped) kotlinx.coroutines.delay(10) }
        // It lingers, then goes.
        withTimeout(WhatsAppVoice.ENDED_LINGER_MS + 2_000) { voice.call.first { it == null } }
        Unit
    }

    @Test
    fun micAudioGoesOutUnderTheCallsId() = runBlocking {
        answered()
        audio.onMic("UE NN")
        val mic = nextRequest()
        assertEquals("voice_mic", mic.str("type"))
        assertEquals("CALL1", mic["payload"]!!.jsonObject.str("call_id"))
        assertEquals("UE NN", mic["payload"]!!.jsonObject.str("pcm"))
    }

    @Test
    fun aFailedAnswerEndsTheCallWithTheBridgesReason() = runBlocking {
        val answering = async { voice.answer("GONE", alice) }
        val req = nextRequest()
        bridgePrints("""{"id":"${req.str("id")}","type":"voice_answer_response","payload":{"error":"that call has ended"}}""")
        assertFalse(answering.await())
        assertEquals(CallPhase.ENDED, voice.call.value?.phase)
        assertEquals("That call has ended", voice.call.value?.endReason)
        assertTrue(audio.stopped)
    }

    @Test
    fun aMicThatWontOpenEndsTheCallBeforeAnswering() = runBlocking {
        voice = WhatsAppVoice(context, client, scope) { onMic -> FakeAudio(onMic, opens = false) }
        assertFalse(voice.answer("CALL1", alice))
        assertEquals("Couldn't use the microphone", voice.call.value?.endReason)
    }

    @Test
    fun anOutgoingCallTakesItsIdFromTheFirstEventOrTheReply() = runBlocking {
        val placing = async { voice.place(alice) }
        val req = nextRequest()
        assertEquals("voice_call", req.str("type"))
        assertEquals(alice, req["payload"]!!.jsonObject.str("jid"))
        // The bridge reports the call before answering the request.
        state("OUT1", "calling")
        withTimeout(3_000) { voice.call.first { it?.callId == "OUT1" } }
        bridgePrints("""{"id":"${req.str("id")}","type":"voice_call_response","payload":{"call_id":"OUT1"}}""")
        assertTrue(placing.await())
        state("OUT1", "active")
        awaitPhase(CallPhase.ACTIVE)
        Unit
    }

    @Test
    fun muteAndSpeakerReachTheAudio() = runBlocking {
        answered()
        voice.setMuted(true)
        voice.setSpeaker(true)
        assertTrue(audio.muted && audio.speaker)
        assertTrue(voice.call.value!!.muted && voice.call.value!!.speaker)
    }

    @Test
    fun onlyOneCallAtATime() = runBlocking {
        answered()
        assertFalse(voice.answer("CALL2", alice))
        assertFalse(voice.place(alice))
        assertEquals("CALL1", voice.call.value?.callId)
    }

    @Test
    fun endReasonsReadAsSentences() {
        assertEquals("Declined", WhatsAppVoice.endReasonText("rejected"))
        assertEquals("Call failed", WhatsAppVoice.endReasonText("server:500"))
        assertEquals("Call ended", WhatsAppVoice.endReasonText("hangup"))
        assertEquals("Call ended", WhatsAppVoice.endReasonText(null))
    }

    @Test
    fun callLengthsReadAsMinutesAndSeconds() {
        assertEquals("0:00", formatCallLength(0))
        assertEquals("1:05", formatCallLength(65_400))
        assertEquals("1:00:01", formatCallLength(3_601_000))
        assertNull(null)
    }

    @Test
    fun ringingCallsAreTrackedUntilTheyStop() = runBlocking {
        rings("R1")
        withTimeout(3_000) { voice.ringing.first { "R1" in it } }
        assertEquals(alice, voice.ringing.value["R1"])
        stops("R1", "call_missed")
        withTimeout(3_000) { voice.ringing.first { "R1" !in it } }
        Unit
    }

    /** meowcaller giving up on a call (a server error) doesn't stop the phone ringing, so it stays reachable. */
    @Test
    fun aCallTheLibraryDropsStillRings() = runBlocking {
        rings("R4")
        withTimeout(3_000) { voice.ringing.first { "R4" in it } }
        state("R4", "ended", "server:500")
        rings("VIDEO", answerable = false)
        rings("R5")
        withTimeout(3_000) { voice.ringing.first { "R5" in it } }
        assertEquals(setOf("R4", "R5"), voice.ringing.value.keys)
        // A bridge that stops takes its ringing calls with it.
        bridgeOut.close()
        withTimeout(3_000) { voice.ringing.first { it.isEmpty() } }
        Unit
    }

    @Test
    fun aBridgeThatStopsMidCallEndsIt() = runBlocking {
        answered()
        bridgeOut.close()
        val ended = awaitPhase(CallPhase.ENDED)
        assertEquals("Call dropped", ended?.endReason)
        withTimeout(3_000) { while (!audio.stopped) kotlinx.coroutines.delay(10) }
    }

    @Test
    fun aCallCancelledBeforeItHasAnIdIsHungUpWhenItGetsOne() = runBlocking {
        val placing = async { voice.place(alice) }
        val req = nextRequest()
        voice.hangUp()
        assertEquals("Cancelled", voice.call.value?.endReason)
        // WhatsApp placed it anyway: once it's named, it's hung up.
        bridgePrints("""{"id":"${req.str("id")}","type":"voice_call_response","payload":{"call_id":"OUT2"}}""")
        val hangup = nextRequest()
        assertEquals("voice_hangup", hangup.str("type"))
        assertEquals("OUT2", hangup["payload"]!!.jsonObject.str("call_id"))
        placing.await()
        assertEquals("Cancelled", voice.call.value?.endReason)
        Unit
    }

    @Test
    fun aCallCancelledBeforeItHasAnIdIsHungUpOnItsFirstEvent() = runBlocking {
        async { voice.place(alice) }
        nextRequest()
        voice.hangUp()
        state("OUT3", "calling")
        val hangup = nextRequest()
        assertEquals("voice_hangup", hangup.str("type"))
        assertEquals("OUT3", hangup["payload"]!!.jsonObject.str("call_id"))
    }

    @Test
    fun leavingThePageDoesntDropAnAnswer() = runBlocking {
        val page = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        page.launch { voice.answer("CALL1", alice) }
        val req = nextRequest()
        page.cancel() // Back
        bridgePrints("""{"id":"${req.str("id")}","type":"voice_answer_response","payload":{}}""")
        kotlinx.coroutines.delay(200)
        assertEquals(CallPhase.CONNECTING, voice.call.value?.phase)
        assertTrue(!audio.stopped)
    }

    @Test
    fun mediaStartingWhileItRingsKeepsItRinging() = runBlocking {
        rings("R2")
        withTimeout(3_000) { voice.ringing.first { "R2" in it } }
        state("R2", "connecting")
        state("R2", "active")
        kotlinx.coroutines.delay(200)
        assertTrue("R2" in voice.ringing.value)
        assertNull(voice.call.value)
    }

    @Test
    fun anEndedCallStaysEndedWhateverIsPressed() = runBlocking {
        answered()
        state("CALL1", "ended", "hangup")
        awaitPhase(CallPhase.ENDED)
        voice.setMuted(true)
        voice.setSpeaker(true)
        state("CALL1", "active")
        kotlinx.coroutines.delay(200)
        assertEquals(CallPhase.ENDED, voice.call.value?.phase)
        withTimeout(WhatsAppVoice.ENDED_LINGER_MS + 2_000) { voice.call.first { it == null } }
        Unit
    }

    @Test
    fun aCallAnsweredOnThePhoneStopsRingingHere() = runBlocking {
        rings("R3")
        withTimeout(3_000) { voice.ringing.first { "R3" in it } }
        stops("R3", "call_ended")
        withTimeout(3_000) { voice.ringing.first { "R3" !in it } }
        assertEquals("Answered on another device", WhatsAppVoice.endReasonText("accepted_elsewhere"))
    }

    class FakeTones : CallTonesPort {
        val events = mutableListOf<String>()
        var pendingEnd: (() -> Unit)? = null
        override fun startRingback() { events += "ringback" }
        override fun stopRingback() { if (events.lastOrNull() == "ringback") events += "stop ringback" }
        override fun playEnd(then: () -> Unit) { events += "end"; pendingEnd = then }
        override fun cancelEnd() { pendingEnd?.invoke(); pendingEnd = null }
    }

    /** The tones follow a phase change, a moment later. */
    private suspend fun awaitTones(tones: FakeTones, vararg expected: String) {
        withTimeoutOrNull(3_000) { while (tones.events != expected.toList()) delay(10) }
        assertEquals(expected.toList(), tones.events)
    }

    @Test
    fun anOutgoingCallRingsBackUntilAnsweredAndEndsWithATone() = runBlocking {
        val tones = FakeTones()
        voice = WhatsAppVoice(context, client, scope, tones) { onMic -> FakeAudio(onMic).also { audio = it } }
        voice.start()
        val placing = async { voice.place(alice) }
        val req = nextRequest()
        bridgePrints("""{"id":"${req.str("id")}","type":"voice_call_response","payload":{"call_id":"OUT2"}}""")
        assertTrue(placing.await())
        awaitTones(tones, "ringback")

        // The far end ringing is our call ringing, not a call to answer.
        state("OUT2", "ringing")
        withTimeout(3_000) { voice.call.first { it?.farEndRinging == true } }
        assertTrue(voice.ringing.value.isEmpty())

        state("OUT2", "active")
        awaitPhase(CallPhase.ACTIVE)
        awaitTones(tones, "ringback", "stop ringback")

        state("OUT2", "ended", "hangup")
        awaitPhase(CallPhase.ENDED)
        withTimeoutOrNull(3_000) { while (tones.pendingEnd == null) delay(10) }
        assertEquals("end", tones.events.last())
        // The audio route stays until the tone has played.
        assertFalse(audio.stopped)
        assertTrue(audio.muted)
        tones.pendingEnd!!.invoke()
        assertTrue(audio.stopped)
    }

    @Test
    fun aCallEndedBeforeItsAnsweredStopsTheRingback() = runBlocking {
        val tones = FakeTones()
        voice = WhatsAppVoice(context, client, scope, tones) { onMic -> FakeAudio(onMic).also { audio = it } }
        voice.start()
        val placing = async { voice.place(alice) }
        val req = nextRequest()
        bridgePrints("""{"id":"${req.str("id")}","type":"voice_call_response","payload":{"call_id":"OUT3"}}""")
        placing.await()
        state("OUT3", "ended", "timeout")
        awaitPhase(CallPhase.ENDED)
        // The tones follow the phase change, a moment later.
        val expected = listOf("ringback", "stop ringback", "end")
        withTimeoutOrNull(3_000) { while (tones.events != expected) delay(10) }
        assertEquals(expected, tones.events)
    }
}
