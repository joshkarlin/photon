# Contributing

Photon is a personal project that's open to bug reports, ideas and patches. This page covers reporting a problem, building from source, and how the code is laid out. [`AGENTS.md`](AGENTS.md) is the detailed guide to the code: the LP3 style rules, each platform's quirks and where things live.

## Reporting a problem

Open an [issue](https://github.com/joshkarlin/photon/issues) with:

- the Photon version (Settings › About) and which platform (WhatsApp, Signal or SMS);
- what you did, what you expected and what happened;
- logs if you can: `adb logcat -d | grep -E "GoBridge|BridgeClient|PhotonService|Signal|ChatScreen"`. Photon keeps message text and names out of its log lines and cuts numbers and ids to four characters, but read what you paste: issues are public.

Check the README's [Known issues](README.md#known-issues) first. Security problems: please use GitHub's private vulnerability reporting on the repository instead of a public issue.

WhatsApp and Signal change their protocols without notice. When linking or sending breaks for everyone at once, that's usually why, and an update is the fix.

## Building from source

You need Go 1.26+ (the WhatsApp bridge), JDK 17 (Android Studio's bundled JBR works) and the Android SDK (compileSdk 36).

The Light SDK's UI is built from source: [`lightphone/light-sdk`](https://github.com/lightphone/light-sdk) v0.2.0 is a git submodule at `third_party/light-sdk`, included as a Gradle composite build.

```bash
git clone --recurse-submodules https://github.com/joshkarlin/photon
```

```bash
# The WhatsApp bridge: pure Go, no NDK
cd gobridge
GOOS=android GOARCH=arm64 CGO_ENABLED=0 go build -buildvcs=false -trimpath -ldflags="-s -w" \
  -o ../app/src/main/jniLibs/arm64-v8a/libgobridge.so .
cd ..

# The APK (set JAVA_HOME and ANDROID_HOME for your machine)
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Use `./gradlew clean assembleDebug` after rebuilding the bridge, as Gradle can cache the old native library. The first build downloads sherpa-onnx's Android archive (about 50 MB) and checks its hash.

A debug build is signed with your own debug key, so it can't install over a release from GitHub: Android refuses an update signed by a different key. Uninstalling first loses the links and messages.

## Tests

```bash
cd gobridge && go test ./...
```

```bash
./gradlew testReleaseUnitTest
```

CI runs both on every push and pull request, with `govulncheck` on the bridge and Android Lint. Write a test with a fix. A Go test of anything that inserts messages should use `newFKClientBridge`, which turns foreign keys on as production does.

## Changes

- Follow the LP3 style guide in `AGENTS.md`: Light SDK components, no colour, no transitions, grid units. A deliberate difference from LightOS goes on its exceptions list with the reason.
- Platform behaviour belongs behind `ChatBackend`, not as `if (platform == …)` in a screen.
- A fix that hasn't been confirmed on an LP3 gets an entry in [`docs/VERIFY.md`](docs/VERIFY.md) with steps to check it. An open bug or limitation gets one line in the README's Known issues.
- User-visible changes get a line in [`CHANGELOG.md`](CHANGELOG.md).
- Photon stays on the phone: no servers, no analytics, no camera, no bulk contact checks against WhatsApp.
- Contributions are licensed under the AGPL-3.0-or-later, like the rest of Photon.

## Releases

Pushing a `v*` tag runs the release workflow: tests, a signed APK, checks on the APK (version, not debuggable, no camera or storage permissions), and a GitHub release with the APK and its SHA-256. A tag with a suffix (`v0.7.0-rc.1`) is published as a prerelease.

## How Photon is put together

```
┌───────────────────────────────────────────────┐
│  Android app (Kotlin/Compose, Light SDK UI)   │
│                                               │
│  ChatListScreen ── ChatScreen ── Contact      │
│   (All Chats or one platform; bottom bar:     │
│    Settings, platform filter, New message)    │
│        │                                      │
│        ▼                                      │
│  ChatBackend: WhatsApp / Signal / SMS         │
│        │                                      │
│  ┌─────▼──────────────────────────────────┐   │
│  │ PhotonService (foreground), publishing │   │
│  │ one session per platform via Sessions  │   │
│  │  WhatsAppSession: Go bridge process    │   │
│  │  SignalSession: libsignal in-process   │   │
│  │  SmsSession: SMS store + observer      │   │
│  └────────────────────────────────────────┘   │
└──────────────┬────────────────────────────────┘
               │ JSON lines over stdin/stdout
┌──────────────▼────────────────────────────────┐
│  Go bridge (whatsmeow)                        │
│  Cross-compiled for android/arm64             │
│  Pure Go — no CGO, no NDK                     │
│  WhatsApp protocol ←→ SQLite (messages)       │
└───────────────────────────────────────────────┘
```

One chat screen and one chat list serve all three platforms, each through its `ChatBackend`.

**WhatsApp.** The Go bridge runs as a native child process. It handles the WhatsApp protocol and writes to SQLite. Photon talks to it over the process's own stdin/stdout, one JSON message per line, so no other app can reach it (there is no network port). Kotlin reads the database directly (read-only, WAL mode).

**Signal.** In-process Java library (Turasa's signal-service-java + libsignal-android). Own SQLite databases for protocol state and messages. WebSocket connection to Signal servers for receiving. Pre-key management for session establishment.

**SMS.** Reads from Android's `content://sms` content provider and resolves names from the LP3's contacts. Sends via `SmsManager`, with a `sentIntent` per part so each send shows as sending until the radio reports back, then as sent or failed. Real-time updates via `ContentObserver`.

### Technical notes

- Go binary cross-compiled with `CGO_ENABLED=0` using `modernc.org/sqlite` (pure Go SQLite). No NDK required.
- Packaged as `libgobridge.so` in `jniLibs/arm64-v8a/` for Android extraction.
- SQLite uses WAL mode + `busy_timeout=5000` to prevent concurrent access errors.
- Signal uses a self-signed CA (bundled as `res/raw/signal_ca.pem`).
- Last-resort Kyber pre-keys stored as `is_last_resort=1` to prevent deletion after first use (one-time Kyber pre-keys are deleted on use).
- Turasa v143 uses Java Records (e.g. `LinkDeviceRequest`) that Android desugaring can't serialize via Jackson. `AndroidRecordFix.kt` patches JsonUtil's ObjectMapper via reflection to handle them.
- Failed-send recovery: outgoing rows are inserted with `status=sending` before the wire call (Go bridge pre-generates the stanza id for WhatsApp; Signal reuses the local id). Status flips to `sent`/`failed` on result. Retry reuses the same id + wire timestamp so recipients dedupe.
- SMS sends are tracked with a `sentIntent` per part. Photon shows the send as sending until the radio has reported every part. By then Android has stored it as sent or failed, and the stored row shows instead. A send `SmsManager` refuses outright never reaches the store: it shows as failed and retries as itself. A failed stored row retries as a new message.
- UI refresh is event-driven, through the same refresh flows on every platform: WhatsApp re-queries on bridge events (plus reconnect), Signal on a change flow emitted by its message DB, SMS via ContentObserver. A 45s fallback re-query catches missed events; queries stop when no screen is subscribed.
- Toolchain: Gradle 9.0, AGP 8.12.3, Kotlin 2.3.20, compileSdk 36, minSdk 34 (Android 14+), targetSdk 35, JDK 17, core library desugaring enabled.
