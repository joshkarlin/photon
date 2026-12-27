package app.photon.signal.calls

import org.signal.ringrtc.CallManager
import org.signal.ringrtc.Remote
import org.whispersystems.signalservice.api.messages.calls.SignalServiceCallMessage
import org.whispersystems.signalservice.internal.push.SyncMessage

/**
 * A call as RingRTC and [SignalVoice] both know it: RingRTC hands the same
 * object back with everything it reports. All but [aci] and [outgoing] are
 * [SignalVoice]'s own, touched only on its one thread.
 */
internal class SignalCall(
    val aci: String,
    val outgoing: Boolean,
    val startedAtMs: Long,
    /** Null until RingRTC names a call placed here. */
    var callId: Long? = null,
) : Remote {
    /** RingRTC is ready for an incoming call to be answered or declined. */
    var ringing = false
    var accepted = false
    var declined = false
    var connected = false

    // Whether it's the same person, which RingRTC asks when two calls cross.
    override fun recipientEquals(remote: Remote?): Boolean = remote is SignalCall && remote.aci == aci
}

/**
 * RingRTC, as little of it as a voice call needs. An interface so
 * [SignalVoice] is tested without its native library. Anything here can
 * throw; [SignalVoice] then ends the call.
 */
internal interface CallEngine {
    /** Reports arrive on RingRTC's threads and mustn't call back into the engine there. */
    interface Listener {
        /** RingRTC has taken the call on and waits for [proceed]. */
        fun onStart(call: SignalCall, callId: Long)
        fun onEvent(call: SignalCall, event: CallManager.CallEvent)
        fun onEnded(call: SignalCall, reason: CallManager.CallEndReason)

        /** Send [message], to [toDevice] or everyone's devices, then say how it went with [messageSent]. */
        fun onSend(call: SignalCall, callId: Long, message: LocalCallMessage, toDevice: Int?)
    }

    fun place(call: SignalCall, localDevice: Int)
    fun receivedOffer(call: SignalCall, offer: RemoteOffer, localDevice: Int, theirKey: ByteArray, ourKey: ByteArray)
    fun received(call: SignalCall, deviceId: Int, message: RemoteCallMessage, theirKey: ByteArray, ourKey: ByteArray)
    fun proceed(callId: Long, relays: List<CallRelay>)
    fun accept(callId: Long)
    fun messageSent(callId: Long, sent: Boolean)
    fun setMicOn(on: Boolean)
    fun hangUp()
    fun drop(callId: Long)

    /** Ends every call without reporting it, ready for the next. */
    fun reset()
    fun close()
}

/** What calls need of the Signal account and its connection. The first three block on the network. */
internal interface CallNetwork {
    fun send(aci: String, message: SignalServiceCallMessage): Boolean
    fun sync(event: SyncMessage.CallEvent): Boolean

    /** Signal's relays, or none when they can't be had. */
    fun relays(): List<CallRelay>
    val selfAci: String?
    val deviceId: Int

    /** [aci]'s identity key as last seen, without its type byte. */
    fun identityKey(aci: String): ByteArray?
    fun ownIdentityKey(): ByteArray
}

/** Where the receiver hands call messages. Neither call blocks. */
internal interface CallSink {
    /** Someone is calling. Returns whether the call can be answered here. */
    fun offer(offer: RemoteOffer): Boolean
    fun message(aci: String, deviceId: Int, message: RemoteCallMessage)
}
