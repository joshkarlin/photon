// Vendored from k2-fsa/sherpa-onnx v2.0.4, sherpa-onnx/kotlin-api/FeatureConfig.kt
// (Apache-2.0). Kept verbatim: the native library reads these classes' fields by name.
package com.k2fsa.sherpa.onnx

data class FeatureConfig(
    var sampleRate: Int = 16000,
    var featureDim: Int = 80,
    var dither: Float = 0.0f
)

fun getFeatureConfig(sampleRate: Int, featureDim: Int): FeatureConfig {
    return FeatureConfig(sampleRate = sampleRate, featureDim = featureDim)
}
