package app.photon.dictation

import android.content.Context
import java.io.File

/**
 * A file the dictation model is downloaded from: its URL, size and SHA-256, so
 * a download is only kept when it's exactly the file Photon was built for.
 */
internal data class ModelDownload(val url: String, val bytes: Long, val sha256: String)

/**
 * The dictation model: NVIDIA Parakeet TDT 110M (English, CC-BY-4.0) as
 * k2-fsa packages it for sherpa-onnx, plus the Silero voice activity detector
 * (MIT), which splits speech into phrases at each pause.
 *
 * It's downloaded from Settings › Typing › Dictation into [dir] and nothing is
 * bundled, so Photon only carries it for people who turn dictation on.
 */
internal object DictationModel {
    const val NAME = "parakeet-tdt-110m-en"

    /** The model archive. Only [ARCHIVE_FILES] are kept from it. */
    val archive = ModelDownload(
        url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/" +
            "sherpa-onnx-nemo-parakeet_tdt_transducer_110m-en-36000-int8.tar.bz2",
        bytes = 108_035_095,
        sha256 = "f628312e9fdf8686374cb01a69425c41732529d540860311f16f37cbc32cfe9b",
    )

    val vad = ModelDownload(
        url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx",
        bytes = 643_854,
        sha256 = "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6",
    )

    const val ENCODER = "encoder.int8.onnx"
    const val DECODER = "decoder.int8.onnx"
    const val JOINER = "joiner.int8.onnx"
    const val TOKENS = "tokens.txt"
    const val VAD = "silero_vad.onnx"

    val ARCHIVE_FILES = setOf(ENCODER, DECODER, JOINER, TOKENS)

    /** What Settings says the download is. */
    val downloadMegabytes: Long get() = (archive.bytes + vad.bytes + 500_000) / 1_000_000

    fun dir(context: Context): File = File(context.filesDir, "dictation/$NAME")

    /** True once every file is in place: an install only moves into [dir] complete. */
    fun isInstalled(context: Context): Boolean = isComplete(dir(context))

    internal fun isComplete(dir: File): Boolean =
        (ARCHIVE_FILES + VAD).all { File(dir, it).let { f -> f.isFile && f.length() > 0 } }
}
