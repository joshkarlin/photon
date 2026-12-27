package app.photon.signal.calls

import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import app.photon.signal.Log
import java.time.Instant
import java.util.UUID
import org.signal.ringrtc.AudioConfig
import org.signal.ringrtc.CallId
import org.signal.ringrtc.CallManager
import org.signal.ringrtc.CallSummary
import org.signal.ringrtc.CameraControl
import org.signal.ringrtc.HttpHeader
import org.signal.ringrtc.NetworkRoute
import org.signal.ringrtc.Remote
import org.signal.ringrtc.VideoConfig
import org.webrtc.CapturerObserver
import org.webrtc.PeerConnection
import org.webrtc.VideoSink

/**
 * [CallEngine] on RingRTC. Making one loads RingRTC's native library (about
 * 37 MB) and starts its threads, so it's made at the first call. How it's
 * driven follows Signal-Android (AGPL-3.0, `service/webrtc/`); no code is
 * copied from there.
 */
internal class RingRtcEngine(
    context: Context,
    selfAci: String,
    private val listener: CallEngine.Listener,
) : CallEngine {

    private val manager: CallManager

    init {
        initialize(context.applicationContext)
        // The phone's own echo canceller and noise suppressor where it has them.
        val audio = AudioConfig().apply {
            useSoftwareAec = !AcousticEchoCanceler.isAvailable()
            useSoftwareNs = !NoiseSuppressor.isAvailable()
            useInputLowLatency = context.packageManager.hasSystemFeature(PackageManager.FEATURE_AUDIO_LOW_LATENCY)
        }
        // No EGL context: that's for hardware video, and calls here are voice only.
        manager = checkNotNull(CallManager.createCallManager(Reports(), null, audio)) { "RingRTC didn't start" }
        manager.setSelfUuid(UUID.fromString(selfAci))
    }

    override fun place(call: SignalCall, localDevice: Int) =
        manager.call(call, CallManager.CallMediaType.AUDIO_CALL, localDevice)

    override fun receivedOffer(call: SignalCall, offer: RemoteOffer, localDevice: Int, theirKey: ByteArray, ourKey: ByteArray) =
        manager.receivedOffer(
            CallId(offer.callId), call, offer.deviceId, offer.opaque, offer.ageSeconds,
            CallManager.CallMediaType.AUDIO_CALL, localDevice, theirKey, ourKey,
        )

    override fun received(call: SignalCall, deviceId: Int, message: RemoteCallMessage, theirKey: ByteArray, ourKey: ByteArray) {
        val id = CallId(message.callId)
        when (message) {
            is RemoteCallMessage.Answer -> manager.receivedAnswer(id, call, deviceId, message.opaque, theirKey, ourKey)
            is RemoteCallMessage.Ice -> manager.receivedIceCandidates(id, call, deviceId, message.candidates)
            is RemoteCallMessage.Hangup -> manager.receivedHangup(id, call, deviceId, message.type, message.deviceId)
            is RemoteCallMessage.Busy -> manager.receivedBusy(id, call, deviceId)
        }
    }

    override fun proceed(callId: Long, relays: List<CallRelay>) {
        val servers = relays.map { relay ->
            PeerConnection.IceServer.builder(relay.url)
                .setUsername(relay.username)
                .setPassword(relay.password)
                .apply { relay.hostname?.let { setHostname(it) } }
                .createIceServer()
        }
        // Software VP9 only, which RingRTC always has: the two ends still
        // agree on a video codec when no video is ever sent.
        val video = VideoConfig().apply {
            enableSoftwareVp9Encode = true
            enableSoftwareVp9Decode = true
        }
        manager.proceed(
            CallId(callId), NO_VIDEO, NO_VIDEO, NoCamera, servers,
            // Through Signal's relays only: a direct connection would show
            // the other person this phone's IP address, and before the
            // call is even answered. Signal goes direct for people the user
            // has accepted, which Photon doesn't know.
            /* hideIp = */ true,
            CallManager.DataMode.NORMAL,
            /* audioLevelsIntervalMs = */ null,
            video,
            /* dredDuration = */ null,
            /* enableAdaptation = */ false,
            /* enableCamera = */ false,
            /* statsIntervalSecs = */ null,
        )
    }

    override fun accept(callId: Long) = manager.acceptCall(CallId(callId))

    override fun messageSent(callId: Long, sent: Boolean) =
        if (sent) manager.messageSent(CallId(callId)) else manager.messageSendFailure(CallId(callId))

    override fun setMicOn(on: Boolean) = manager.setAudioEnable(on)
    override fun hangUp() = manager.hangup()
    override fun drop(callId: Long) = manager.drop(CallId(callId))
    override fun reset() = manager.reset()
    override fun close() = manager.close()

    /** RingRTC's reports, on its own threads, passed on for the voice-call ones. */
    private inner class Reports : CallManager.Observer {
        override fun onStartCall(remote: Remote?, callId: CallId, isOutgoing: Boolean, callMediaType: CallManager.CallMediaType) {
            (remote as? SignalCall)?.let { listener.onStart(it, callId.longValue()) }
        }

        override fun onCallEnded(remote: Remote?, reason: CallManager.CallEndReason, summary: CallSummary) {
            (remote as? SignalCall)?.let { listener.onEnded(it, reason) }
        }

        override fun onCallEvent(remote: Remote?, event: CallManager.CallEvent) {
            (remote as? SignalCall)?.let { listener.onEvent(it, event) }
        }

        override fun onSendOffer(
            callId: CallId, remote: Remote?, remoteDeviceId: Int, broadcast: Boolean, opaque: ByteArray,
            callMediaType: CallManager.CallMediaType,
        ) = send(callId, remote, remoteDeviceId, broadcast, LocalCallMessage.Offer(opaque))

        override fun onSendAnswer(callId: CallId, remote: Remote?, remoteDeviceId: Int, broadcast: Boolean, opaque: ByteArray) =
            send(callId, remote, remoteDeviceId, broadcast, LocalCallMessage.Answer(opaque))

        override fun onSendIceCandidates(
            callId: CallId, remote: Remote?, remoteDeviceId: Int, broadcast: Boolean, iceCandidates: List<ByteArray>,
        ) = send(callId, remote, remoteDeviceId, broadcast, LocalCallMessage.Ice(iceCandidates))

        override fun onSendHangup(
            callId: CallId, remote: Remote?, remoteDeviceId: Int, broadcast: Boolean,
            hangupType: CallManager.HangupType, deviceId: Int,
        ) = send(callId, remote, remoteDeviceId, broadcast, LocalCallMessage.Hangup(hangupType, deviceId))

        override fun onSendBusy(callId: CallId, remote: Remote?, remoteDeviceId: Int, broadcast: Boolean) =
            send(callId, remote, remoteDeviceId, broadcast, LocalCallMessage.Busy)

        private fun send(callId: CallId, remote: Remote?, device: Int, broadcast: Boolean, message: LocalCallMessage) {
            (remote as? SignalCall)?.let { listener.onSend(it, callId.longValue(), message, device.takeUnless { broadcast }) }
        }

        override fun onCallConcluded(remote: Remote?) = Unit
        override fun onNetworkRouteChanged(remote: Remote?, networkRoute: NetworkRoute) = Unit
        override fun onAudioLevels(remote: Remote?, capturedLevel: Int, receivedLevel: Int) = Unit
        override fun onLowBandwidthForVideo(remote: Remote?, recovered: Boolean) = Unit

        // Group calls and call links, which Photon never starts.
        override fun onSendCallMessage(recipientUuid: UUID, message: ByteArray, urgency: CallManager.CallMessageUrgency) = Unit
        override fun onSendCallMessageToGroup(
            groupId: ByteArray, message: ByteArray, urgency: CallManager.CallMessageUrgency, overrideRecipients: List<UUID>,
        ) = Unit
        override fun onSendCallMessageToAdhocGroup(
            message: ByteArray, urgency: CallManager.CallMessageUrgency, expiration: Instant,
            recipientsToEndorsements: Map<UUID, ByteArray>,
        ) = Unit
        override fun onSendHttpRequest(
            requestId: Long, url: String, method: CallManager.HttpMethod, headers: List<HttpHeader>?, body: ByteArray?,
        ) = Unit
        override fun onGroupCallRingUpdate(groupId: ByteArray, ringId: Long, sender: UUID, update: CallManager.RingUpdate) = Unit
    }

    /** Without a capturer RingRTC makes no video track, so no camera is ever opened. */
    private object NoCamera : CameraControl {
        override fun hasCapturer() = false
        override fun initCapturer(observer: CapturerObserver) = Unit
        override fun setEnabled(enable: Boolean) = Unit
        override fun flip() = Unit
        override fun setOrientation(orientation: Int?) = Unit
    }

    /** RingRTC's log lines, through Photon's, which cuts ids. RingRTC itself leaves out IP addresses in a release build. */
    private object Logs : org.signal.ringrtc.Log.Logger {
        override fun v(tag: String, message: String?, t: Throwable?) = Unit
        override fun d(tag: String, message: String?, t: Throwable?) = Unit
        override fun i(tag: String, message: String?, t: Throwable?) {
            // The relays' addresses, one line each.
            if (message?.startsWith("  server: ") != true) Log.i(TAG, "$tag: $message")
        }
        override fun w(tag: String, message: String?, t: Throwable?) {
            Log.w(TAG, "$tag: $message", t)
        }
        override fun e(tag: String, message: String?, t: Throwable?) {
            Log.e(TAG, "$tag: $message", t)
        }
    }

    private companion object {
        const val TAG = "RingRTC"
        val NO_VIDEO = VideoSink { }
        private var initialized = false

        /** Once per process. */
        @Synchronized
        fun initialize(context: Context) {
            if (initialized) return
            CallManager.initialize(context, Logs, emptyMap())
            initialized = true
        }
    }
}
