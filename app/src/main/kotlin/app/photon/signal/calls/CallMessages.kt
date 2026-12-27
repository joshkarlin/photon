package app.photon.signal.calls

import okio.ByteString.Companion.toByteString
import org.signal.core.models.ServiceId
import org.signal.ringrtc.CallManager
import org.whispersystems.signalservice.api.messages.calls.AnswerMessage
import org.whispersystems.signalservice.api.messages.calls.BusyMessage
import org.whispersystems.signalservice.api.messages.calls.HangupMessage
import org.whispersystems.signalservice.api.messages.calls.IceUpdateMessage
import org.whispersystems.signalservice.api.messages.calls.OfferMessage
import org.whispersystems.signalservice.api.messages.calls.SignalServiceCallMessage
import org.whispersystems.signalservice.api.messages.calls.TurnServerInfo
import org.whispersystems.signalservice.internal.push.CallMessage
import org.whispersystems.signalservice.internal.push.SyncMessage

// What RingRTC and Signal's call messages say to each other. Pure, so it's
// tested without RingRTC's native library: only its enums are used here.

/** A voice call offered to Photon by [deviceId] of [aci]. */
internal class RemoteOffer(
    val aci: String,
    val deviceId: Int,
    val callId: Long,
    val opaque: ByteArray,
    /** How long the server held it. RingRTC refuses an offer over two minutes old. */
    val ageSeconds: Long,
)

/** Any other call message from the person called or calling. */
internal sealed interface RemoteCallMessage {
    val callId: Long

    class Answer(override val callId: Long, val opaque: ByteArray) : RemoteCallMessage
    class Ice(override val callId: Long, val candidates: List<ByteArray>) : RemoteCallMessage
    data class Hangup(override val callId: Long, val type: CallManager.HangupType, val deviceId: Int) : RemoteCallMessage
    data class Busy(override val callId: Long) : RemoteCallMessage
}

/** The offer in [call], or null when there's none Photon can take: a video call, or one with no payload. */
internal fun remoteOffer(call: CallMessage, aci: String, deviceId: Int, receivedMs: Long?, deliveredMs: Long): RemoteOffer? {
    val offer = call.offer ?: return null
    if (offer.type == CallMessage.Offer.Type.OFFER_VIDEO_CALL) return null
    val callId = offer.id ?: return null
    val opaque = offer.opaque?.toByteArray()?.takeIf { it.isNotEmpty() } ?: return null
    // The server leaves out the delivery time sometimes; then it's taken as fresh.
    val heldMs = if (receivedMs == null || deliveredMs <= 0) 0 else (deliveredMs - receivedMs).coerceAtLeast(0)
    return RemoteOffer(aci, deviceId, callId, opaque, heldMs / 1000)
}

/** The answer, ICE candidates, hangup or busy in [call], if any. */
internal fun remoteCallMessage(call: CallMessage): RemoteCallMessage? {
    call.answer?.let { answer ->
        return RemoteCallMessage.Answer(answer.id ?: return null, answer.opaque?.toByteArray() ?: return null)
    }
    call.iceUpdate.firstOrNull()?.let { first ->
        val callId = first.id ?: return null
        val candidates = call.iceUpdate.filter { it.id == callId }.mapNotNull { it.opaque?.toByteArray() }
        return if (candidates.isEmpty()) null else RemoteCallMessage.Ice(callId, candidates)
    }
    call.hangup?.let { hangup ->
        val type = when (hangup.type) {
            null, CallMessage.Hangup.Type.HANGUP_NORMAL -> CallManager.HangupType.NORMAL
            CallMessage.Hangup.Type.HANGUP_ACCEPTED -> CallManager.HangupType.ACCEPTED
            CallMessage.Hangup.Type.HANGUP_DECLINED -> CallManager.HangupType.DECLINED
            CallMessage.Hangup.Type.HANGUP_BUSY -> CallManager.HangupType.BUSY
            CallMessage.Hangup.Type.HANGUP_NEED_PERMISSION -> CallManager.HangupType.NEED_PERMISSION
        }
        return RemoteCallMessage.Hangup(hangup.id ?: return null, type, hangup.deviceId ?: 0)
    }
    return call.busy?.id?.let { RemoteCallMessage.Busy(it) }
}

/** A call message RingRTC wants sent. */
internal sealed interface LocalCallMessage {
    class Offer(val opaque: ByteArray) : LocalCallMessage
    class Answer(val opaque: ByteArray) : LocalCallMessage
    class Ice(val candidates: List<ByteArray>) : LocalCallMessage
    data class Hangup(val type: CallManager.HangupType, val deviceId: Int) : LocalCallMessage
    data object Busy : LocalCallMessage
}

/** [message] as Signal sends it: to one device, or to all of them when [toDevice] is null. */
internal fun callMessage(callId: Long, message: LocalCallMessage, toDevice: Int?): SignalServiceCallMessage = when (message) {
    is LocalCallMessage.Offer ->
        SignalServiceCallMessage.forOffer(OfferMessage(callId, OfferMessage.Type.AUDIO_CALL, message.opaque), toDevice)
    is LocalCallMessage.Answer -> SignalServiceCallMessage.forAnswer(AnswerMessage(callId, message.opaque), toDevice)
    is LocalCallMessage.Ice ->
        SignalServiceCallMessage.forIceUpdates(message.candidates.map { IceUpdateMessage(callId, it) }, toDevice)
    is LocalCallMessage.Hangup -> SignalServiceCallMessage.forHangup(
        HangupMessage(callId, HangupMessage.Type.valueOf(message.type.name), message.deviceId), toDevice,
    )
    LocalCallMessage.Busy -> SignalServiceCallMessage.forBusy(BusyMessage(callId), toDevice)
}

/** Tells the user's other devices how a call Photon took part in went, for their call logs. */
internal fun callEvent(aci: String, callId: Long, startedAtMs: Long, outgoing: Boolean, accepted: Boolean): SyncMessage.CallEvent? {
    val peer = ServiceId.ACI.parseOrNull(aci) ?: return null
    return SyncMessage.CallEvent(
        conversationId = peer.toByteArray().toByteString(),
        callId = callId,
        timestamp = startedAtMs,
        type = SyncMessage.CallEvent.Type.AUDIO_CALL,
        direction = if (outgoing) SyncMessage.CallEvent.Direction.OUTGOING else SyncMessage.CallEvent.Direction.INCOMING,
        event = if (accepted) SyncMessage.CallEvent.Event.ACCEPTED else SyncMessage.CallEvent.Event.NOT_ACCEPTED,
    )
}

/** One of Signal's relays. [hostname] is set where [url] holds a bare IP address. */
internal data class CallRelay(val url: String, val username: String, val password: String, val hostname: String?)

/** Signal's answer to "which relays may I use", one entry per address. */
internal fun relaysFrom(servers: List<TurnServerInfo>): List<CallRelay> = servers.flatMap { s ->
    val username = s.username.orEmpty()
    val password = s.password.orEmpty()
    s.urlsWithIps.orEmpty().map { CallRelay(it, username, password, s.hostname) } +
        s.urls.orEmpty().map { CallRelay(it, username, password, null) }
}

/** Why a call ended, as the call page says it. */
internal fun callEndText(reason: CallManager.CallEndReason, outgoing: Boolean, connected: Boolean): String = when (reason) {
    // A far end that hangs up on a call it never took has declined it.
    CallManager.CallEndReason.REMOTE_HANGUP -> if (outgoing && !connected) "Declined" else "Call ended"
    CallManager.CallEndReason.LOCAL_HANGUP,
    CallManager.CallEndReason.APP_DROPPED_CALL,
    CallManager.CallEndReason.REMOTE_GLARE,
    CallManager.CallEndReason.REMOTE_RECALL,
    -> "Call ended"
    CallManager.CallEndReason.REMOTE_HANGUP_NEED_PERMISSION -> "They haven't allowed calls from you"
    CallManager.CallEndReason.REMOTE_HANGUP_ACCEPTED -> "Answered on another device"
    CallManager.CallEndReason.REMOTE_HANGUP_DECLINED -> "Declined on another device"
    CallManager.CallEndReason.REMOTE_HANGUP_BUSY, CallManager.CallEndReason.REMOTE_BUSY -> "Busy"
    CallManager.CallEndReason.TIMEOUT -> "No answer"
    else -> "Call failed"
}
