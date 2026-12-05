package app.photon.service

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.PowerManager
import android.util.Log
import java.util.Base64
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * A call's audio on the phone: the mic, captured for voice (the platform's
 * echo cancelling and noise suppression), handed to [onMicFrame] in 60 ms
 * frames, and the far end's frames ([play]) on the earpiece or speaker.
 * Everything is 16 kHz mono 16-bit PCM, meowcaller's format.
 *
 * Start it only with RECORD_AUDIO granted. [stop] puts the audio mode,
 * focus and routing back.
 */
class CallAudio(
    context: Context,
    private val onMicFrame: (pcmBase64: String) -> Unit,
) {
    private val audioManager = context.getSystemService(AudioManager::class.java)

    // Turns the screen off against the cheek on the earpiece, so it can't
    // press anything; released on the speaker.
    private val proximity = context.getSystemService(PowerManager::class.java)
        .takeIf { it.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK) }
        ?.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "photon:call")
        ?.apply { setReferenceCounted(false) }
    private var record: AudioRecord? = null
    private var track: AudioTrack? = null
    private var effects = emptyList<android.media.audiofx.AudioEffect>()
    private var focus: AudioFocusRequest? = null
    private val playback = ArrayBlockingQueue<ByteArray>(PLAYBACK_QUEUE_FRAMES)

    @Volatile private var running = false

    /** While muted the mic is still read, so unmuting is instant, but nothing is sent. */
    @Volatile var muted = false

    var speaker = false
        set(value) {
            field = value
            if (running) route()
        }

    @SuppressLint("MissingPermission") // callers check RECORD_AUDIO
    fun start(): Boolean {
        if (running) return true
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
            .setAudioAttributes(attributes)
            .build()
            .also { audioManager.requestAudioFocus(it) }
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION

        val minIn = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minIn, FRAME_BYTES * 4),
            )
        } catch (e: RuntimeException) {
            Log.e(TAG, "Couldn't open the mic", e)
            null
        }
        if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "The mic didn't initialise at $SAMPLE_RATE Hz")
            rec?.release()
            restoreAudio()
            return false
        }
        effects = listOfNotNull(
            if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(rec.audioSessionId) else null,
            if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(rec.audioSessionId) else null,
        ).onEach { it.enabled = true }
        Log.i(TAG, "Call audio: echo canceller ${AcousticEchoCanceler.isAvailable()}, noise suppressor ${NoiseSuppressor.isAvailable()}")

        val minOut = AudioTrack.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val out = try {
            AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(minOut, FRAME_BYTES * 4))
            .build()
        } catch (e: RuntimeException) {
            Log.e(TAG, "Couldn't open the speaker", e)
            null
        }
        if (out == null || out.state != AudioTrack.STATE_INITIALIZED) {
            out?.release()
            effects.forEach { it.release() }
            effects = emptyList()
            rec.release()
            restoreAudio()
            return false
        }

        record = rec
        track = out
        running = true
        route()
        rec.startRecording()
        out.play()
        thread(name = "call-mic") { captureLoop(rec) }
        thread(name = "call-speaker") { playbackLoop(out) }
        return true
    }

    /** Queue one frame of the far end's audio (base64 s16le); the oldest goes if it backs up. */
    fun play(pcmBase64: String) {
        if (!running) return
        val frame = try {
            Base64.getDecoder().decode(pcmBase64)
        } catch (_: IllegalArgumentException) {
            return
        }
        while (!playback.offer(frame)) playback.poll()
    }

    fun stop() {
        if (!running) return
        running = false
        record?.let {
            try {
                it.stop()
            } catch (_: IllegalStateException) {
            }
            it.release()
        }
        track?.let {
            try {
                it.stop()
            } catch (_: IllegalStateException) {
            }
            it.release()
        }
        effects.forEach { it.release() }
        effects = emptyList()
        record = null
        track = null
        playback.clear()
        restoreAudio()
    }

    private fun captureLoop(rec: AudioRecord) {
        val buf = ByteArray(FRAME_BYTES)
        val encoder = Base64.getEncoder()
        while (running) {
            var read = 0
            while (read < FRAME_BYTES && running) {
                val n = rec.read(buf, read, FRAME_BYTES - read)
                if (n <= 0) {
                    if (running) Log.w(TAG, "Mic read failed: $n")
                    return
                }
                read += n
            }
            if (running && !muted) onMicFrame(encoder.encodeToString(buf))
        }
    }

    private fun playbackLoop(out: AudioTrack) {
        while (running) {
            val frame = playback.poll(200, TimeUnit.MILLISECONDS) ?: continue
            if (out.write(frame, 0, frame.size) < 0) return
        }
    }

    private fun route() {
        if (speaker || !running) proximity?.release() else proximity?.acquire(MAX_CALL_MS)
        if (speaker) {
            audioManager.availableCommunicationDevices
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                ?.let { audioManager.setCommunicationDevice(it) }
        } else {
            audioManager.clearCommunicationDevice()
        }
    }

    private fun restoreAudio() {
        proximity?.release()
        audioManager.clearCommunicationDevice()
        audioManager.mode = AudioManager.MODE_NORMAL
        focus?.let { audioManager.abandonAudioFocusRequest(it) }
        focus = null
    }

    companion object {
        private const val TAG = "PhotonService"
        const val SAMPLE_RATE = 16_000

        // A wake lock's backstop timeout; calls end long before.
        private const val MAX_CALL_MS = 4 * 60 * 60 * 1000L

        /** 60 ms of 16 kHz mono 16-bit audio. */
        const val FRAME_BYTES = 960 * 2

        // Far-end audio waiting to play, at most (480 ms): beyond it, delay
        // would only grow, so the oldest goes.
        private const val PLAYBACK_QUEUE_FRAMES = 8
    }
}
