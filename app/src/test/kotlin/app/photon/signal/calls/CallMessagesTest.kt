package app.photon.signal.calls

import okio.ByteString.Companion.toByteString
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.signal.ringrtc.CallManager.CallEndReason
import org.signal.ringrtc.CallManager.HangupType
import org.whispersystems.signalservice.api.messages.calls.HangupMessage
import org.whispersystems.signalservice.api.messages.calls.OfferMessage
import org.whispersystems.signalservice.api.messages.calls.TurnServerInfo
import org.whispersystems.signalservice.internal.push.CallMessage
import org.whispersystems.signalservice.internal.push.SyncMessage
import org.whispersystems.signalservice.internal.util.JsonUtil
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Between Signal's call messages and RingRTC's. Never loads RingRTC's native library. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], application = android.app.Application::class)
class CallMessagesTest {
    private val alice = "00000000-0000-4000-8000-0000000a11ce"
    private val payload = byteArrayOf(1, 2, 3)

    private fun offer(type: CallMessage.Offer.Type? = CallMessage.Offer.Type.OFFER_AUDIO_CALL, opaque: ByteArray? = payload) =
        CallMessage(offer = CallMessage.Offer(id = 42, type = type, opaque = opaque?.toByteString()))

    @Test
    fun aVoiceOfferKeepsItsPayloadAndHowLongItWasHeld() {
        val offer = remoteOffer(offer(), alice, deviceId = 2, receivedMs = 10_000, deliveredMs = 17_500)!!
        assertEquals(42, offer.callId)
        assertEquals(2, offer.deviceId)
        assertContentEquals(payload, offer.opaque)
        assertEquals(7, offer.ageSeconds)
        // No delivery time, or clocks that disagree: fresh.
        assertEquals(0, remoteOffer(offer(), alice, 2, 10_000, 0)!!.ageSeconds)
        assertEquals(0, remoteOffer(offer(), alice, 2, 10_000, 9_000)!!.ageSeconds)
    }

    @Test
    fun aVideoOfferOrOneWithNoPayloadCantBeTaken() {
        assertNull(remoteOffer(offer(CallMessage.Offer.Type.OFFER_VIDEO_CALL), alice, 1, 0, 0))
        assertNull(remoteOffer(offer(opaque = null), alice, 1, 0, 0))
        assertNull(remoteOffer(CallMessage(busy = CallMessage.Busy(id = 42)), alice, 1, 0, 0))
    }

    @Test
    fun theRestOfACallsMessagesAreRead() {
        val answer = assertIs<RemoteCallMessage.Answer>(
            remoteCallMessage(CallMessage(answer = CallMessage.Answer(id = 42, opaque = payload.toByteString()))),
        )
        assertContentEquals(payload, answer.opaque)

        val ice = assertIs<RemoteCallMessage.Ice>(
            remoteCallMessage(
                CallMessage(
                    iceUpdate = listOf(
                        CallMessage.IceUpdate(id = 42, opaque = payload.toByteString()),
                        CallMessage.IceUpdate(id = 42, opaque = byteArrayOf(9).toByteString()),
                    ),
                ),
            ),
        )
        assertEquals(42, ice.callId)
        assertEquals(2, ice.candidates.size)

        assertEquals(RemoteCallMessage.Busy(42), remoteCallMessage(CallMessage(busy = CallMessage.Busy(id = 42))))
        assertNull(remoteCallMessage(offer()))
        assertNull(remoteCallMessage(CallMessage()))
    }

    @Test
    fun everyHangupTypeMapsByName() {
        for (type in CallMessage.Hangup.Type.entries) {
            val read = remoteCallMessage(CallMessage(hangup = CallMessage.Hangup(id = 42, type = type, deviceId = 3)))
            assertEquals(RemoteCallMessage.Hangup(42, HangupType.valueOf(type.name.removePrefix("HANGUP_")), 3), read)
        }
        // An old client's hangup says neither.
        assertEquals(
            RemoteCallMessage.Hangup(42, HangupType.NORMAL, 0),
            remoteCallMessage(CallMessage(hangup = CallMessage.Hangup(id = 42))),
        )
        for (type in HangupType.entries) {
            val sent = callMessage(42, LocalCallMessage.Hangup(type, 3), toDevice = null).hangupMessage.get()
            assertEquals(HangupMessage.Type.valueOf(type.name), sent.type)
            assertEquals(3, sent.deviceId)
        }
    }

    @Test
    fun messagesGoToOneDeviceOrAll() {
        val offer = callMessage(42, LocalCallMessage.Offer(payload), toDevice = null)
        assertEquals(OfferMessage.Type.AUDIO_CALL, offer.offerMessage.get().type)
        assertEquals(42, offer.offerMessage.get().id)
        assertContentEquals(payload, offer.offerMessage.get().opaque)
        assertTrue(offer.destinationDeviceId.isEmpty)

        val answer = callMessage(42, LocalCallMessage.Answer(payload), toDevice = 2)
        assertContentEquals(payload, answer.answerMessage.get().opaque)
        assertEquals(2, answer.destinationDeviceId.get())

        val ice = callMessage(42, LocalCallMessage.Ice(listOf(payload, payload)), toDevice = 2)
        assertEquals(listOf(42L, 42L), ice.iceUpdateMessages.get().map { it.id })
        assertEquals(42, callMessage(42, LocalCallMessage.Busy, toDevice = 2).busyMessage.get().id)
    }

    @Test
    fun theOtherDevicesHearHowACallWent() {
        val event = callEvent(alice, 42, startedAtMs = 5_000, outgoing = false, accepted = true)!!
        assertEquals(16, event.conversationId!!.size)
        assertEquals(42, event.callId)
        assertEquals(5_000, event.timestamp)
        assertEquals(SyncMessage.CallEvent.Type.AUDIO_CALL, event.type)
        assertEquals(SyncMessage.CallEvent.Direction.INCOMING, event.direction)
        assertEquals(SyncMessage.CallEvent.Event.ACCEPTED, event.event)
        val missed = callEvent(alice, 42, 5_000, outgoing = true, accepted = false)!!
        assertEquals(SyncMessage.CallEvent.Direction.OUTGOING, missed.direction)
        assertEquals(SyncMessage.CallEvent.Event.NOT_ACCEPTED, missed.event)
        assertNull(callEvent("not-an-account", 42, 5_000, outgoing = true, accepted = false))
    }

    @Test
    fun relaysByAddressCarryTheirHostname() {
        val server = JsonUtil.fromJson(
            """{"username":"u","password":"p","hostname":"relay.example","urls":["turn:relay.example"],"urlsWithIps":["turn:192.0.2.1"]}""",
            TurnServerInfo::class.java,
        )
        assertEquals(
            listOf(
                CallRelay("turn:192.0.2.1", "u", "p", "relay.example"),
                CallRelay("turn:relay.example", "u", "p", null),
            ),
            relaysFrom(listOf(server)),
        )
        assertEquals(emptyList(), relaysFrom(listOf(JsonUtil.fromJson("{}", TurnServerInfo::class.java))))
    }

    @Test
    fun endReasonsReadPlainly() {
        assertEquals("Declined", callEndText(CallEndReason.REMOTE_HANGUP, outgoing = true, connected = false))
        assertEquals("Call ended", callEndText(CallEndReason.REMOTE_HANGUP, outgoing = true, connected = true))
        assertEquals("Call ended", callEndText(CallEndReason.REMOTE_HANGUP, outgoing = false, connected = false))
        assertEquals("Answered on another device", callEndText(CallEndReason.REMOTE_HANGUP_ACCEPTED, false, false))
        assertEquals("No answer", callEndText(CallEndReason.TIMEOUT, outgoing = true, connected = false))
        assertEquals("Busy", callEndText(CallEndReason.REMOTE_BUSY, outgoing = true, connected = false))
        assertEquals("Call failed", callEndText(CallEndReason.CONNECTION_FAILURE, outgoing = true, connected = false))
    }
}
