package app.photon.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.util.Log
import app.photon.R
import app.photon.data.CallSounds
import app.photon.data.PhotonPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The sounds Photon makes around a call: ringback while calling, and a tone as it ends. */
interface CallTonesPort {
    /** Loop the ringback until [stopRingback]. A second start does nothing. */
    fun startRingback()
    fun stopRingback()

    /** Play the end tone once, then run [then] (or at once if it can't play). */
    fun playEnd(then: () -> Unit)

    /** Cut a playing end tone short, running its [playEnd] `then` now. */
    fun cancelEnd()
}

/**
 * [CallTonesPort] on the phone, in the set Settings › Notifications › Call Tones
 * picks ([CallSounds]), followed for the life of [scope]. The tones are
 * synthesised by `tools/call-tones/make_tones.py` into `res/raw`. They play
 * as call signalling, so they follow the call's earpiece or speaker.
 */
class CallTones(private val context: Context, scope: CoroutineScope) : CallTonesPort {
    @Volatile private var sounds = CallSounds.DEFAULT

    init {
        scope.launch { PhotonPreferences(context).callSounds.collect { sounds = it } }
    }

    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
    private var ringback: MediaPlayer? = null
    private var end: MediaPlayer? = null
    private var afterEnd: (() -> Unit)? = null

    @Synchronized
    override fun startRingback() {
        if (ringback != null) return
        ringback = player(ringbackOf(sounds))?.apply {
            isLooping = true
            start()
        }
    }

    @Synchronized
    override fun stopRingback() {
        ringback?.release()
        ringback = null
    }

    @Synchronized
    override fun playEnd(then: () -> Unit) {
        cancelEnd()
        val p = player(endOf(sounds))
        if (p == null) {
            then()
            return
        }
        end = p
        afterEnd = then
        p.setOnCompletionListener { finishEnd(p) }
        p.start()
    }

    @Synchronized
    override fun cancelEnd() {
        end?.let { finishEnd(it) }
    }

    @Synchronized
    private fun finishEnd(p: MediaPlayer) {
        if (end !== p) return
        p.release()
        end = null
        afterEnd?.also { afterEnd = null }?.invoke()
    }

    private fun player(res: Int): MediaPlayer? = try {
        val session = context.getSystemService(AudioManager::class.java).generateAudioSessionId()
        MediaPlayer.create(context, res, attributes, session)
    } catch (e: RuntimeException) {
        Log.w(TAG, "Couldn't play a call tone", e)
        null
    }

    private companion object {
        const val TAG = "PhotonService"
    }
}

/** A set's ringback, in `res/raw`. */
fun ringbackOf(sounds: CallSounds): Int = when (sounds) {
    CallSounds.ANALOG -> R.raw.call_analog_ringback
    CallSounds.PULSE -> R.raw.call_pulse_ringback
    CallSounds.MARIMBA -> R.raw.call_marimba_ringback
    CallSounds.BREATH -> R.raw.call_breath_ringback
    CallSounds.ARCADE -> R.raw.call_arcade_ringback
    CallSounds.CAT -> R.raw.call_cat_ringback
}

/** A set's end tone, in `res/raw`. */
fun endOf(sounds: CallSounds): Int = when (sounds) {
    CallSounds.ANALOG -> R.raw.call_analog_end
    CallSounds.PULSE -> R.raw.call_pulse_end
    CallSounds.MARIMBA -> R.raw.call_marimba_end
    CallSounds.BREATH -> R.raw.call_breath_end
    CallSounds.ARCADE -> R.raw.call_arcade_end
    CallSounds.CAT -> R.raw.call_cat_end
}

/**
 * Play [sounds]' ringback once and then its end tone, as Settings previews
 * a set when it's picked. Stops any preview still playing.
 */
object CallSoundsPreview {
    private var player: MediaPlayer? = null

    @Synchronized
    fun play(context: Context, sounds: CallSounds) {
        stop()
        val first = MediaPlayer.create(context, ringbackOf(sounds)) ?: return
        player = first
        first.setOnCompletionListener {
            synchronized(this) {
                it.release()
                if (player !== it) return@setOnCompletionListener
                player = MediaPlayer.create(context, endOf(sounds))?.apply {
                    setOnCompletionListener { p -> synchronized(this@CallSoundsPreview) { p.release(); if (player === p) player = null } }
                    start()
                }
            }
        }
        first.start()
    }

    @Synchronized
    fun stop() {
        player?.release()
        player = null
    }
}

/** No sounds: for tests. */
object SilentCallTones : CallTonesPort {
    override fun startRingback() {}
    override fun stopRingback() {}
    override fun playEnd(then: () -> Unit) = then()
    override fun cancelEnd() {}
}
