# Third-party notices

Photon is free software under the GNU Affero General Public License, version 3 or (at your option) any later version (`AGPL-3.0-or-later`). The full text is in [`LICENSE`](LICENSE).

It's AGPL because it includes [libsignal](https://github.com/signalapp/libsignal), which is AGPL-3.0. Every other component keeps its own licence, listed below. Where a component is under the GPL or AGPL version 3 only, the APK as a whole can be conveyed under version 3 of those licences only.

This file lists what the released APK (arm64-v8a) bundles, and what the app downloads when asked. It was taken from `gobridge/go.mod` (the modules `go list -deps` reports for android/arm64), Gradle's resolved `releaseRuntimeClasspath`, the pinned Light SDK submodule and the app's sources. Versions are the ones resolved, which for some Android libraries are newer than the ones `app/build.gradle.kts` asks for.

"How" says how each component gets into the app:

- **compiled in**: linked into Photon's code (the Go bridge binary, or the app's dex).
- **native library**: a prebuilt `.so` in the APK.
- **vendored source**: source files copied into this repository.
- **downloaded on request**: not in the APK; fetched on the phone when the user turns a feature on.

Photon isn't affiliated with or endorsed by WhatsApp, Meta, Signal or Light. The WhatsApp and Signal marks on chat rows (`ic_whatsapp.xml`, `ic_signal.xml`) are those companies' trademarks, used only to say which service a chat belongs to.

## WhatsApp bridge (Go)

The bridge is one static binary, `libgobridge.so`, built from `gobridge/` and run as a child process. Everything here is compiled into it.

### Copyleft

| Component | Version | Licence | How |
|---|---|---|---|
| [whatsmeow](https://github.com/tulir/whatsmeow) (`go.mau.fi/whatsmeow`) | v0.0.0-20261202155347-f9f3b1a41006 (commit `f9f3b1a41006`) | MPL-2.0 | compiled in |
| [go.mau.fi/util](https://github.com/mautrix/go-util) | v0.11.1 | MPL-2.0 | compiled in |
| [go.mau.fi/libsignal](https://pkg.go.dev/go.mau.fi/libsignal@v0.2.3) | v0.2.3 | GPL-3.0-only | compiled in |

### Permissive

| Component | Version | Licence | How |
|---|---|---|---|
| [meowcaller](https://github.com/purpshell/meowcaller) | v0.0.0-20260811012811-27a3c6b18657 (commit `27a3c6b18657`) | MIT | compiled in |
| Pion: [datachannel](https://github.com/pion/datachannel) v1.6.0, [dtls](https://github.com/pion/dtls) v3.1.16, [logging](https://github.com/pion/logging) v0.2.4, [opus](https://github.com/pion/opus) v0.1.0, [randutil](https://github.com/pion/randutil) v0.1.0, [sctp](https://github.com/pion/sctp) v1.9.4, [transport](https://github.com/pion/transport) v4.0.1 and v5.0.0 | as listed | MIT | compiled in |
| [zerolog](https://github.com/rs/zerolog) | v1.35.1 | MIT | compiled in |
| [argo-go](https://github.com/beeper/argo-go) | v1.1.2 | MIT | compiled in |
| [gqlparser](https://github.com/vektah/gqlparser) | v2.5.27 | MIT | compiled in |
| [orderedmap](https://github.com/elliotchance/orderedmap) | v3.1.0 | MIT | compiled in |
| [go-humanize](https://github.com/dustin/go-humanize) | v1.0.1 | MIT | compiled in |
| [go-colorable](https://github.com/mattn/go-colorable) v0.1.14, [go-isatty](https://github.com/mattn/go-isatty) v0.0.20 | as listed | MIT | compiled in |
| [coder/websocket](https://github.com/coder/websocket) | v1.8.15 | ISC | compiled in |
| [go-mp3](https://github.com/hajimehoshi/go-mp3) | v0.3.4 | Apache-2.0 | compiled in |
| [goid](https://github.com/petermattis/goid) | v0.0.0-20261109124353-7cfa343ad0ab | Apache-2.0 | compiled in |
| [modernc.org/sqlite](https://gitlab.com/cznic/sqlite) | v1.48.1 | BSD-3-Clause; the SQLite code it carries is public domain (`SQLITE-LICENSE`) | compiled in |
| [modernc.org/libc](https://gitlab.com/cznic/libc) | v1.70.0 | BSD-3-Clause; carries code from Go (BSD-3-Clause), musl libc (MIT), go-netdb and NixOS/nixpkgs, per its `LICENSE-3RD-PARTY.md` | compiled in |
| [modernc.org/mathutil](https://gitlab.com/cznic/mathutil) v1.7.1, [modernc.org/memory](https://gitlab.com/cznic/memory) v1.11.0 | as listed | BSD-3-Clause (memory also carries mmap-go, BSD, © 2011 Evan Shaw) | compiled in |
| [bigfft](https://github.com/remyoudompheng/bigfft) | v0.0.0-20230129092748-24d4a6f8daec | BSD-3-Clause | compiled in |
| [filippo.io/edwards25519](https://github.com/FiloSottile/edwards25519) | v1.2.0 | BSD-3-Clause | compiled in |
| [google/uuid](https://github.com/google/uuid) | v1.6.0 | BSD-3-Clause | compiled in |
| [google.golang.org/protobuf](https://github.com/protocolbuffers/protobuf-go) | v1.36.12 | BSD-3-Clause | compiled in |
| golang.org/x: [crypto](https://pkg.go.dev/golang.org/x/crypto) v0.62.0, [exp](https://pkg.go.dev/golang.org/x/exp) v0.0.0-20261113113407-e3970619a1a4, [net](https://pkg.go.dev/golang.org/x/net) v0.65.0, [sync](https://pkg.go.dev/golang.org/x/sync) v0.25.0, [sys](https://pkg.go.dev/golang.org/x/sys) v0.51.0, [text](https://pkg.go.dev/golang.org/x/text) v0.45.0 | as listed | BSD-3-Clause, with Google's patent grant (`PATENTS`) | compiled in |
| [Go](https://go.dev) standard library and runtime | go1.26.12 | BSD-3-Clause, with Google's patent grant | compiled in |

## Signal

| Component | Version | Licence | How |
|---|---|---|---|
| [libsignal](https://github.com/signalapp/libsignal) (`org.signal:libsignal-android`, `org.signal:libsignal-client`) | 0.92.1 | AGPL-3.0-only | compiled in (Java API), and native library `libsignal_jni.so`. The testing build and the desktop natives in the artifacts are left out of the APK. The native library statically links Rust crates and BoringSSL, listed in libsignal's own [acknowledgments](https://github.com/signalapp/libsignal/tree/main/acknowledgments). |
| [RingRTC](https://github.com/signalapp/ringrtc) (`org.signal:ringrtc-android`) | 2.78.2 | AGPL-3.0-only | compiled in (Java API, with WebRTC's, BSD-3-Clause), and native libraries `libringrtc.so` and `libringrtc_rffi.so`. They statically link WebRTC (BSD-3-Clause) and Rust crates, listed in the acknowledgments file RingRTC puts in the APK's assets. |
| [signal-service-java](https://github.com/Turasa/libsignal-service-java) (Turasa's build: `com.github.turasa:signal-service-java`, `models-jvm`, `util-jvm`) | 2.15.3_unofficial_143 | GPL-3.0-only | compiled in |
| [Jackson](https://github.com/FasterXML/jackson) (`jackson-core`, `jackson-databind` 2.20.2, `jackson-annotations` 2.20, `jackson-module-kotlin` 2.20.2) | as listed | Apache-2.0, with NOTICE (below). `jackson-core` carries a shaded FastDoubleParser (MIT, with parts under BSL-1.0 and BSD-2-Clause). | compiled in |
| [RxJava](https://github.com/ReactiveX/RxJava) 3.0.13, [RxKotlin](https://github.com/ReactiveX/RxKotlin) 3.0.1 | as listed | Apache-2.0 | compiled in |
| [Reactive Streams](https://github.com/reactive-streams/reactive-streams-jvm) | 1.0.3 | CC0-1.0 | compiled in |
| [libphonenumber](https://github.com/google/libphonenumber) | 8.13.50 | Apache-2.0 | compiled in |
| [Wire runtime](https://github.com/square/wire) | 4.9.11 | Apache-2.0 | compiled in |
| [JSR-305 annotations](https://github.com/findbugsproject/findbugs) (`com.google.code.findbugs:jsr305`) | 3.0.2 | Apache-2.0 | compiled in |
| Signal's service CA certificate (`res/raw/signal_ca.pem`) | — | not a licensed work; Signal's public certificate, bundled so the app trusts Signal's servers | resource |

OkHttp, Okio, Kotlin and kotlinx libraries that the Signal libraries also use are listed in the next section.

## UI and Android

| Component | Version | Licence | How |
|---|---|---|---|
| [Light SDK](https://github.com/lightphone/light-sdk) `sdk-ui` (and its icons) | v0.2.0 (submodule `third_party/light-sdk`, commit `0577efc`) | MIT | compiled in, built from the submodule's source, unmodified |
| [light-keyboard](https://github.com/lightphone/light-keyboard) (`com.github.lightphone:light-keyboard`, via the Light SDK) | v0.0.19 | MIT | compiled in |
| [ZXing core](https://github.com/zxing/zxing) | 3.5.3 | Apache-2.0 | compiled in |
| [OkHttp](https://github.com/square/okhttp) 5.3.2, [Okio](https://github.com/square/okio) 3.16.4 | as listed | Apache-2.0 | compiled in |
| [Coil](https://github.com/coil-kt/coil) (`coil`, `coil-base`, `coil-compose`, `coil-compose-base`) | 2.6.0 | Apache-2.0 | compiled in |
| [Accompanist drawablepainter](https://github.com/google/accompanist) (via Coil) | 0.32.0 | Apache-2.0 | compiled in |
| [Apache Commons](https://commons.apache.org): Compress 1.27.1, IO 2.16.1, Codec 1.17.1, Lang 3.16.0 | as listed | Apache-2.0, with NOTICE (below) | compiled in |
| [Kotlin](https://github.com/JetBrains/kotlin) standard library 2.3.20 (`kotlin-stdlib`; `-jdk7`, `-jdk8` and `kotlin-reflect` 2.1.0; `kotlin-parcelize-runtime`, `kotlin-android-extensions-runtime` 1.9.22) | as listed | Apache-2.0 | compiled in |
| [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) 1.10.2, [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization) 1.9.0 | as listed | Apache-2.0 | compiled in |
| [AndroidX and Jetpack Compose](https://developer.android.com/jetpack/androidx): Compose BOM 2026.03.01 (`ui`, `foundation`, `animation`, `runtime`, `material` 1.10.6, `material3` 1.4.0, `ui-tooling` 1.10.6), `activity` 1.13.0, `core` 1.18.0, `lifecycle` 2.10.0, `navigation` 2.9.8, `navigationevent` 1.0.0, `savedstate` 1.4.0, `datastore` 1.1.1, `collection` 1.5.0, `annotation` 1.9.1, `window` 1.5.0, `emoji2` 1.4.0, `profileinstaller` 1.4.0, `startup` 1.2.0, `exifinterface` 1.3.7, `graphics-path` 1.0.1, `tracing` 1.2.0, and the view libraries light-keyboard brings (`appcompat` 1.6.1, `constraintlayout` 2.0.1, `fragment` 1.3.6, `recyclerview` 1.1.0, `transition` 1.6.0, `viewpager2` 1.0.0, `cardview`, `coordinatorlayout`, `drawerlayout`, `vectordrawable`, `customview`, `loader`, `documentfile`, `print`, `dynamicanimation`, `legacy-support-core-utils`, `localbroadcastmanager`, `concurrent-futures`, `arch.core`, `autofill`, `versionedparcelable`, `interpolator`, `cursoradapter`, `resourceinspection`) | as listed | Apache-2.0 | compiled in |
| [Material Components for Android](https://github.com/material-components/material-components-android) (via light-keyboard) | 1.11.0 | Apache-2.0 | compiled in |
| Annotation-only libraries: [JetBrains annotations](https://github.com/JetBrains/java-annotations) 23.0.0, [JSpecify](https://github.com/jspecify/jspecify) 1.0.0, [Error Prone annotations](https://github.com/google/error-prone) 2.15.0, [Guava ListenableFuture](https://github.com/google/guava) 1.0 | as listed | Apache-2.0 | compiled in |
| [desugar_jdk_libs](https://github.com/google/desugar_jdk_libs) (core library desugaring; OpenJDK-derived classes) | 2.1.4 | GPL-2.0-only WITH Classpath-exception-2.0 | compiled in |

The Light SDK's QR scanner dependencies (CameraX, ML Kit, Google Play services, Firebase and Google's data-transport libraries) are excluded in `app/build.gradle.kts` and don't ship.

**Fonts.** Photon bundles no font. The Light SDK looks for Akkurat among the phone's own system fonts (the Light Phone III ships it), then for font resources named `akkuratll_*`, which neither the SDK nor Photon contains, and otherwise uses the platform default. Akkurat is a commercial typeface and isn't covered by the SDK's MIT licence; the SDK's source says as much (`LightFont.kt`: "Can build with akkurat locally if you have the files, BUT FOLLOW LICENSE!!").

**Sounds.** The call tones in `res/raw/call_*.ogg` are Photon's own, synthesised by `tools/call-tones/make_tones.py`. They use no samples.

## Dictation

### Bundled

| Component | Version | Licence | How |
|---|---|---|---|
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) Kotlin API (`app/src/main/kotlin/com/k2fsa/sherpa/onnx`) | v2.0.4 | Apache-2.0 | vendored source, unmodified apart from a header naming where each file came from |
| sherpa-onnx `libsherpa-onnx-jni.so` | v2.0.4, from [`sherpa-onnx-v2.0.4-android.tar.bz2`](https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.4), SHA-256 `f173fd0253aba5a2258816a72dc2789e34f9a7ac27d29994e347adb9bdfe7305` | Apache-2.0. It statically links sherpa-onnx's own dependencies, which that project's build names: kaldi-native-fbank, kaldi-decoder, kaldifst and OpenFst (Apache-2.0), Eigen (MPL-2.0), simple-sentencepiece, kissfft, nlohmann/json, utf8proc and others. Which of them are in the Android build wasn't checked. | native library, downloaded at build time and checked against the hash |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime) `libonnxruntime.so` | as packed in the same archive (sherpa-onnx v2.0.4's Android build script defaults to 1.28.2) | MIT; its third-party components are listed in ONNX Runtime's [`ThirdPartyNotices.txt`](https://github.com/microsoft/onnxruntime/blob/main/ThirdPartyNotices.txt) | native library, from the same archive |

### Downloaded on request

Nothing here is in the APK. Settings › Typing › Dictation downloads both files from k2-fsa's `asr-models` release on GitHub, checks each against its pinned size and SHA-256 (`DictationModel.kt`), and deletes them when dictation is turned off.

| Component | File | Licence | How |
|---|---|---|---|
| [NVIDIA Parakeet TDT-CTC 110M](https://huggingface.co/nvidia/parakeet-tdt_ctc-110m) (English), as converted to ONNX and quantised to int8 by k2-fsa | [`sherpa-onnx-nemo-parakeet_tdt_transducer_110m-en-36000-int8.tar.bz2`](https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-parakeet_tdt_transducer_110m-en-36000-int8.tar.bz2), 108,035,095 bytes, SHA-256 `f628312e9fdf8686374cb01a69425c41732529d540860311f16f37cbc32cfe9b`. Photon keeps `encoder.int8.onnx`, `decoder.int8.onnx`, `joiner.int8.onnx` and `tokens.txt`. | CC-BY-4.0 | downloaded on request |
| [Silero VAD](https://github.com/snakers4/silero-vad) | [`silero_vad.onnx`](https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx), 643,854 bytes, SHA-256 `9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6` | MIT | downloaded on request |

## Build-time only

These build or test Photon and aren't in the APK: Gradle 9.0, the Android Gradle Plugin 8.12.3, the Kotlin compiler and its Compose and serialization plugins 2.3.20 (Apache-2.0); the Go toolchain 1.26.12 (BSD-3-Clause; its runtime and standard library are compiled into the bridge and listed above); the Android SDK and build tools (Android SDK licence); JUnit 4.13.2 (EPL-1.0), Robolectric 4.16.1 (MIT), AndroidX Test and Compose UI test (Apache-2.0); `govulncheck` in CI (BSD-3-Clause). Commons Compress 1.21 and other older versions in the Gradle cache belong to the build tools, not the app.

## Attribution

### Dictation model (CC-BY-4.0)

> Dictation uses **Parakeet TDT-CTC 110M** by **NVIDIA**, <https://huggingface.co/nvidia/parakeet-tdt_ctc-110m>, licensed under the Creative Commons Attribution 4.0 International licence, <https://creativecommons.org/licenses/by/4.0/>. The copy Photon downloads was changed: k2-fsa exported it to ONNX and quantised it to 8-bit integers for sherpa-onnx (<https://github.com/k2-fsa/sherpa-onnx>). The model is provided without warranty.

### Apache NOTICE files

The Apache-2.0 components below ship a `NOTICE` file, which the licence requires be carried.

```
Apache Commons Compress
Copyright 2002-2024 The Apache Software Foundation

Apache Commons IO
Copyright 2002-2024 The Apache Software Foundation

Apache Commons Codec
Copyright 2002-2024 The Apache Software Foundation

Apache Commons Lang
Copyright 2001-2024 The Apache Software Foundation

This product includes software developed at
The Apache Software Foundation (https://www.apache.org/).
```

```
# Jackson JSON processor

Jackson is a high-performance, Free/Open Source JSON processing library.
It was originally written by Tatu Saloranta (tatu.saloranta@iki.fi), and has
been in development since 2007.
It is currently developed by a community of developers.

## Copyright

Copyright 2007-, Tatu Saloranta (tatu.saloranta@iki.fi)

## Licensing

Jackson 2.x core and extension components are licensed under Apache License 2.0
To find the details that apply to this artifact see the accompanying LICENSE file.

## Credits

A list of contributors may be found from CREDITS(-2.x) file, which is included
in some artifacts (usually source distributions); but is always available
from the source code management (SCM) system project uses.

## FastDoubleParser

jackson-core bundles a shaded copy of FastDoubleParser <https://github.com/wrandelshofer/FastDoubleParser>.
That code is available under an MIT license <https://github.com/wrandelshofer/FastDoubleParser/blob/main/LICENSE>
under the following copyright.

Copyright © 2023 Werner Randelshofer, Switzerland. MIT License.

See FastDoubleParser-NOTICE for details of other source code included in FastDoubleParser
and the licenses and copyrights that apply to that code.
```

FastDoubleParser's own notice credits fast_double_parser (© 2022 Daniel Lemire, BSL-1.0), fast_float (© 2021 The fast_float authors, MIT) and bigint (© 2020 Tim Buktu, BSD-2-Clause).

### Copyright notices (MIT, ISC, BSD)

These licences ask that the copyright notice and the licence text travel with copies. The notices, as each component's `LICENSE` states them:

- Light SDK: Copyright (c) 2026 The Light Phone
- meowcaller: Copyright (c) 2026 Rajeh Taher
- Pion datachannel, dtls, logging, sctp, transport: Copyright (c) The Pion community <https://pion.ly>; randutil: Copyright (c) 2020 Pion; opus: Copyright (c) 2018
- zerolog: Copyright (c) 2017 Olivier Poitrey
- argo-go: Copyright 2025 Automattic Inc.
- gqlparser: Copyright (c) 2018 Adam Scarr
- orderedmap: Copyright (c) 2020 Elliot Chance
- go-humanize: Copyright (c) 2005-2008 Dustin Sallings
- go-colorable: Copyright (c) 2016 Yasuhiro Matsumoto; go-isatty: Copyright (c) Yasuhiro MATSUMOTO
- coder/websocket: Copyright (c) 2025 Coder
- modernc.org/sqlite: Copyright (c) 2017 The Sqlite Authors; libc: Copyright (c) 2017 The Libc Authors; mathutil: Copyright (c) 2014 The mathutil Authors; memory: Copyright (c) 2017 The Memory Authors, and Copyright (c) 2011, Evan Shaw
- musl libc (in modernc.org/libc): Copyright © 2005-2020 Rich Felker, et al.
- Go, golang.org/x, filippo.io/edwards25519, bigfft: Copyright 2009 The Go Authors (bigfft: 2012); protobuf: Copyright (c) 2018 The Go Authors
- google/uuid: Copyright (c) 2009,2014 Google Inc.
- sherpa-onnx Kotlin API: Copyright (c) 2023 Xiaomi Corporation
- light-keyboard, ONNX Runtime, Silero VAD: see each project's `LICENSE`

### Source for copyleft components

- Photon's own source, including the bridge and the build that produces the APK: <https://github.com/joshkarlin/photon>.
- whatsmeow and go.mau.fi/util (MPL-2.0), go.mau.fi/libsignal (GPL-3.0), libsignal (AGPL-3.0), signal-service-java (GPL-3.0) and desugar_jdk_libs (GPL-2.0 with the Classpath exception) are used unmodified, at the versions above, from the sources linked in the tables. `gobridge/go.sum` pins the Go modules by hash.

## Licence texts

- AGPL-3.0: [`LICENSE`](LICENSE) in this repository.
- GPL-3.0: <https://www.gnu.org/licenses/gpl-3.0.txt>. GPL-2.0 with the Classpath exception: <https://github.com/google/desugar_jdk_libs/blob/master/LICENSE>.
- MPL-2.0: <https://www.mozilla.org/MPL/2.0/>.
- Apache-2.0: <https://www.apache.org/licenses/LICENSE-2.0.txt>.
- CC-BY-4.0: <https://creativecommons.org/licenses/by/4.0/legalcode>. CC0-1.0: <https://creativecommons.org/publicdomain/zero/1.0/legalcode>.
- MIT, ISC and BSD: each component's own `LICENSE` file, at the source linked in its row, which carries its copyright notice.
