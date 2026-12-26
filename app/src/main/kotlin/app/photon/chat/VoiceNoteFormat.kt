package app.photon.chat

import android.media.MediaRecorder

/**
 * How Photon records a voice note: each platform's own format, as its other
 * apps only show a voice note they know as one. Signal on iPhone, for one,
 * takes Ogg Opus for a plain file.
 */
enum class VoiceNoteFormat(
    val mime: String,
    val extension: String,
    val outputFormat: Int,
    val encoder: Int,
    val sampleRate: Int,
) {
    /** WhatsApp's. */
    OGG_OPUS("audio/ogg", ".ogg", MediaRecorder.OutputFormat.OGG, MediaRecorder.AudioEncoder.OPUS, 16_000),

    /** Signal's, as Signal-Android records it. */
    AAC("audio/aac", ".aac", MediaRecorder.OutputFormat.AAC_ADTS, MediaRecorder.AudioEncoder.AAC, 44_100);

    companion object {
        /** Without one MediaRecorder uses 12 kbps at 8 kHz, as an old phone call sounds. */
        const val BIT_RATE = 32_000
    }
}
