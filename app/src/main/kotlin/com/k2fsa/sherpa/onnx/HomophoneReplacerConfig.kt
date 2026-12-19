// Vendored from k2-fsa/sherpa-onnx v2.0.4, sherpa-onnx/kotlin-api/HomophoneReplacerConfig.kt
// (Apache-2.0). Kept verbatim: the native library reads these classes' fields by name.
package com.k2fsa.sherpa.onnx

data class HomophoneReplacerConfig(
    var dictDir: String = "", // unused
    var lexicon: String = "",
    var ruleFsts: String = "",
)
