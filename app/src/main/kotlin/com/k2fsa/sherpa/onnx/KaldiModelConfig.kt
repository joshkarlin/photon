// Vendored from k2-fsa/sherpa-onnx v2.0.4, sherpa-onnx/kotlin-api/KaldiModelConfig.kt
// (Apache-2.0). Kept verbatim: the native library reads these classes' fields by name.
package com.k2fsa.sherpa.onnx

/**
 * An exported Vosk ONNX model directory. No separate tokens file is needed.
 * On Android, copy the directory to the filesystem and create the recognizer
 * without an AssetManager.
 */
data class KaldiModelConfig(
    var modelDir: String = "",
)
