package app.photon.dictation

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import androidx.core.content.ContextCompat
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/**
 * On-device dictation: the microphone, split into phrases at each pause by
 * the Silero detector, each phrase written down by Parakeet as soon as it
 * ends. Nothing leaves the phone.
 *
 * The model loads on the first [start] (about 2 s on the LP3; the microphone
 * records meanwhile, so nothing said is lost) and is let go [IDLE_RELEASE_MS]
 * after the last session ends. One session runs at a time.
 */
object Dictation {
    private const val TAG = "Dictation"
    const val SAMPLE_RATE = 16_000
    private const val WINDOW = 512
    private const val IDLE_RELEASE_MS = 60_000L

    /** Every native call runs here, one at a time. */
    private val engine = Executors.newSingleThreadExecutor { Thread(it, "dictation") }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + engine)
    private var recognizer: OfflineRecognizer? = null
    private var releaseJob: Job? = null
    private var current: Session? = null

    /**
     * Loads the model ahead of use, when a microphone for it comes on screen,
     * so the first phrase needn't wait for it. Let go again
     * [IDLE_RELEASE_MS] later if nothing uses it.
     */
    fun prepare(context: Context) {
        if (!DictationModel.isInstalled(context)) return
        val dir = DictationModel.dir(context)
        scope.launch {
            runCatching { load(dir) }.onFailure { Log.w(TAG, "Couldn't load ${DictationModel.NAME}", it) }
            if (current == null) scheduleRelease()
        }
    }

    /**
     * Starts listening. [onReady] runs once the model is loaded and phrases
     * can be written down (at once if it was already); [onPhrase] gets each
     * phrase as it's written down and [onEnd] runs once the last one is in
     * (or with a reason, if it failed), all on the main thread. Returns null
     * without the microphone permission or the model.
     */
    fun start(
        context: Context,
        onReady: () -> Unit,
        onPhrase: (String) -> Unit,
        onEnd: (failure: String?) -> Unit,
    ): Session? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return null
        if (!DictationModel.isInstalled(context)) return null
        current?.stop()
        val session = Session(DictationModel.dir(context), onReady, onPhrase, onEnd)
        if (!session.open()) return null
        current = session
        return session
    }

    /** Lets the model go now (when it's deleted). */
    fun release() {
        current?.stop()
        scope.launch { unload() }
    }

    private fun load(dir: File): OfflineRecognizer = recognizer ?: run {
        val started = System.currentTimeMillis()
        OfflineRecognizer(
            config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = OfflineModelConfig(
                    transducer = OfflineTransducerModelConfig(
                        encoder = File(dir, DictationModel.ENCODER).path,
                        decoder = File(dir, DictationModel.DECODER).path,
                        joiner = File(dir, DictationModel.JOINER).path,
                    ),
                    tokens = File(dir, DictationModel.TOKENS).path,
                    modelType = "nemo_transducer",
                    // The LP3's two fast cores: faster than one, and the six
                    // slow ones only add heat (measured on the device).
                    numThreads = 2,
                ),
            ),
        ).also {
            recognizer = it
            Log.i(TAG, "Loaded ${DictationModel.NAME} in ${System.currentTimeMillis() - started} ms")
        }
    }

    private fun unload() {
        recognizer?.release()
        if (recognizer != null) Log.i(TAG, "Released ${DictationModel.NAME}")
        recognizer = null
    }

    private fun scheduleRelease() {
        releaseJob?.cancel()
        releaseJob = scope.launch {
            delay(IDLE_RELEASE_MS)
            if (current == null) unload()
        }
    }

    /** One stretch of listening. [stop] ends it; what was said so far still arrives. */
    class Session internal constructor(
        private val dir: File,
        private val onReady: () -> Unit,
        private val onPhrase: (String) -> Unit,
        private val onEnd: (String?) -> Unit,
    ) {
        private val audio = Channel<FloatArray>(Channel.UNLIMITED)
        @Volatile private var heard = 0L
        private val levels = Levels()
        private var phrases = 0
        private var dropped = 0
        private var record: AudioRecord? = null
        private var reader: Job? = null

        @SuppressLint("MissingPermission") // Checked in start().
        internal fun open(): Boolean {
            val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = try {
                AudioRecord(
                    // The voice-note source: VOICE_RECOGNITION skips the gain
                    // control on the LP3, and the detector missed quiet speech.
                    MediaRecorder.AudioSource.MIC,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(min, WINDOW * 2 * 8),
                )
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't open the microphone", e)
                return false
            }
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                rec.release()
                return false
            }
            record = rec
            rec.startRecording()
            releaseJob?.cancel()
            reader = CoroutineScope(Dispatchers.IO).launch {
                val shorts = ShortArray(WINDOW)
                while (isActive) {
                    val n = rec.read(shorts, 0, WINDOW)
                    if (n <= 0) {
                        if (isActive) Log.w(TAG, "Microphone read returned $n")
                        break
                    }
                    heard += n
                    val samples = FloatArray(n) { shorts[it] / 32768f }
                    levels.add(samples)
                    audio.trySend(samples)
                }
            }
            Log.i(TAG, "Listening (model ${if (recognizer == null) "loading" else "ready"})")
            scope.launch { transcribe() }
            return true
        }

        /** Stops the microphone. Phrases still being written down arrive, then onEnd. */
        fun stop() {
            val rec = record ?: return
            record = null
            reader?.cancel()
            runCatching { rec.stop() }
            rec.release()
            audio.close()
        }

        private suspend fun transcribe() {
            var vad: Vad? = null
            var failure: String? = null
            try {
                val model = load(dir)
                withContext(Dispatchers.Main) { onReady() }
                Log.i(TAG, "Writing down from ${heard * 1000 / SAMPLE_RATE} ms of audio heard so far")
                vad = Vad(
                    config = VadModelConfig(
                        sileroVadModelConfig = SileroVadModelConfig(
                            model = File(dir, DictationModel.VAD).path,
                            threshold = 0.5f,
                            // A breath between clauses isn't a phrase's end.
                            minSilenceDuration = 0.4f,
                            minSpeechDuration = 0.25f,
                            windowSize = WINDOW,
                            // Long enough for a sentence; Parakeet writes 20 s
                            // in about a second on the LP3.
                            maxSpeechDuration = 20f,
                        ),
                        sampleRate = SAMPLE_RATE,
                        numThreads = 1,
                    ),
                )
                var fed = 0L
                var speaking = false
                for (samples in audio) {
                    vad.acceptWaveform(samples)
                    fed += samples.size
                    val now = vad.isSpeechDetected()
                    if (now != speaking) {
                        speaking = now
                        Log.d(TAG, "Speech ${if (now) "started" else "ended"} at ${fed * 1000 / SAMPLE_RATE} ms")
                    }
                    drain(vad, model)
                }
                vad.flush()
                drain(vad, model)
            } catch (e: Exception) {
                Log.w(TAG, "Dictation failed", e)
                failure = "dictation isn't working"
                stop()
            } finally {
                vad?.release()
                Log.i(TAG, "Stopped after ${heard * 1000 / SAMPLE_RATE} ms: $phrases phrase(s), $dropped empty")
                Log.d(TAG, "Loudness by second (dBFS, peak/rms): ${levels.summary()}")
                current = current.takeUnless { it === this }
                scheduleRelease()
                withContext(Dispatchers.Main) { onEnd(failure) }
            }
        }

        private suspend fun drain(vad: Vad, model: OfflineRecognizer) {
            while (!vad.empty()) {
                val segment = vad.front()
                vad.pop()
                val stream = model.createStream()
                val started = System.currentTimeMillis()
                val text = try {
                    stream.acceptWaveform(segment.samples, SAMPLE_RATE)
                    model.decode(stream)
                    model.getResult(stream).text.trim()
                } finally {
                    stream.release()
                }
                // Lengths only: what was said is never logged.
                Log.d(TAG, "Phrase of ${segment.samples.size * 1000 / SAMPLE_RATE} ms -> ${text.length} chars in ${System.currentTimeMillis() - started} ms")
                if (text.isEmpty()) {
                    dropped++
                } else {
                    phrases++
                    withContext(Dispatchers.Main) { onPhrase(text) }
                }
            }
        }
    }

    /** Each second's peak and RMS level, for the log: how loud, never what. */
    private class Levels {
        private val seconds = mutableListOf<String>()
        private var count = 0
        private var peak = 0f
        private var sumSquares = 0.0

        @Synchronized fun add(samples: FloatArray) {
            for (x in samples) {
                val a = kotlin.math.abs(x)
                if (a > peak) peak = a
                sumSquares += x * x
                if (++count == SAMPLE_RATE) close()
            }
        }

        private fun close() {
            val rms = kotlin.math.sqrt(sumSquares / count.coerceAtLeast(1))
            seconds += "${db(peak.toDouble())}/${db(rms)}"
            count = 0
            peak = 0f
            sumSquares = 0.0
        }

        private fun db(x: Double) = if (x <= 0.0) "-inf" else "%.0f".format(20 * kotlin.math.log10(x))

        @Synchronized fun summary(): String = seconds.joinToString(" ")
    }
}
