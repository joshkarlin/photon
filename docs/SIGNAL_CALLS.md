# Signal voice calls: the experiment

This branch lets Photon answer and place one-to-one Signal voice calls as a linked device. It uses RingRTC, Signal's own calling library. It compiles and its tests pass, but **no call has been made with it yet**.

## What there is

- An incoming voice call opens the same ringing page as a WhatsApp call, with DECLINE and ANSWER.
- A Signal chat's title and its call lines offer Call.
- Mute, speaker, the call banner, the call tones, the microphone with the screen off, and the chat's call lines all work as they do for WhatsApp calls, through the same code.
- The user's other Signal devices are told when Photon answers, declines or places a call.

There is no video, no group calls, no call links and no Bluetooth. Video calls still ring and can only be answered on the main phone.

## How it works

RingRTC does the encryption, the connection, the microphone and the speaker. Photon carries its messages over the Signal connection it already has.

| File | What it does |
|---|---|
| `signal/calls/SignalVoice.kt` | One call from ring to end: the state the call page shows, the chat's call line, the messages to the other devices |
| `signal/calls/RingRtcEngine.kt` | The only file that touches RingRTC itself. It loads at the first call, not at start |
| `signal/calls/CallMessages.kt` | Turns Signal's call messages into RingRTC's and back |
| `signal/receiver/CallHandler.kt` | Hands offers, answers and hangups to `SignalVoice` as well as noting them in the chat |
| `service/VoiceCalls.kt` | What the call page, banner and service need from a platform's calls. WhatsApp and Signal both provide it |
| `service/CallRoute.kt` | Earpiece or speaker, audio focus, and the screen going off against the cheek |

What a linked device needs is what Photon already has: its device number, the two identity keys, and Signal's list of relays (`getTurnServerInfo`). Signal Desktop, also a linked device, calls the same way. Nothing in RingRTC needs Google services.

## Tested, and not

Tested in CI, with a stand-in for RingRTC and no network:

- the message mapping in both directions
- every call state: answering or declining before RingRTC is ready, no answer, busy, answered elsewhere, a lost relay list, a library that fails
- the chat's call lines
- that a call Photon can't take still rings as before

Only a phone can show:

- that RingRTC's native library loads on the Light Phone III
- that a call connects, with sound both ways
- echo, loudness, delay and battery use
- that the ringing page opens over the lock screen for Signal, as it does for WhatsApp
- how it copes with a change between Wi-Fi and mobile data during a call

## Size

RingRTC adds about **25 MB** to the APK. Photon 0.8.1 is 85 MB, so the next release would be about 110 MB.

| Added | In the APK | Unpacked |
|---|---|---|
| `libringrtc_rffi.so` (WebRTC) | 23.4 MB | 32.1 MB |
| `libringrtc.so` | 1.6 MB | 4.6 MB |
| Its licence list | 0.1 MB | 0.4 MB |

Its Java classes add under 1 MB more. The 110 MB is worked out from these, not measured on a signed release. It adds no permission: the APK built in CI asks for no camera and no storage. Nothing clashes with libsignal's classes or libraries.

## Risks

- **RingRTC and libsignal move together.** Signal changes its calling protocol from time to time, and old versions stop connecting. RingRTC will need updating every few months, as libsignal does.
- **Two WebRTC-sized native libraries.** They are Signal's own prebuilt files, not built here. RingRTC is AGPL-3.0, the same as Photon.
- **Strangers.** RingRTC prepares a call while it rings, before anyone answers. Signal's own apps let people you haven't accepted ring too, or not, by rules Photon doesn't have. Photon rings for everyone, as it already did, and sends all calls through a relay so a caller never learns the phone's IP address.
- **Relays always.** Signal connects directly to people you've accepted, which can sound better. Photon would first need to know who they are.
- **One call at a time.** While Photon is on a Signal call, a second Signal caller hears "busy", on the main phone too. That is how Signal's linked devices behave. During a WhatsApp call, a Signal call rings on the main phone and is noted in Photon.
- **The key check.** If someone's safety number has changed and hasn't been accepted in Photon, a call to them fails, as a message does.

## Trying it

### Install

The build must be signed with the same key as the Photon on the phone. Otherwise Android refuses it, and uninstalling Photon first would lose both links. `keystore.properties` and `release.jks` in the main checkout are that key.

1. See which version number is installed. Using the same one lets you go back afterwards by installing the old APK over it.

   ```sh
   adb shell dumpsys package app.photon | grep versionCode
   ```

2. In this branch's folder, get the Light SDK, build the WhatsApp bridge, and build the app. Replace `CODE` with the number from step 1. `JAVA_HOME` and `ANDROID_HOME` must be set.

   ```sh
   git submodule update --init
   cp /path/to/main/checkout/{keystore.properties,release.jks} .
   (cd gobridge && GOOS=android GOARCH=arm64 CGO_ENABLED=0 go build -buildvcs=false -trimpath -ldflags="-s -w" -o ../app/src/main/jniLibs/arm64-v8a/libgobridge.so .)
   ./gradlew assembleRelease -PversionCodeOverride=CODE -PversionNameOverride=0.9.0-signalcalls
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```

   Git ignores both copied files. Delete them afterwards.

3. Open Photon and wait until Signal shows as connected. Check that Settings › Notifications › Call Screen says On.

This branch includes everything in v0.9.0-rc.2, which upgrades the message databases. It changes nothing in them itself. So you can go back to v0.9.0-rc.2, but from there not to v0.9.0-rc.1 or older. If the phone has a newer Photon than v0.9.0-rc.2, merge `main` into this branch before building.

### Watch the log

```sh
adb logcat -v time -s SignalVoice RingRTC SignalMessageReceiver SignalMessageSender PhotonService AndroidRuntime
```

Read the log before sharing it. RingRTC writes much of it, and Photon only cuts account ids and phone numbers.

### One incoming call

Ask someone you already chat with on Signal to place a **voice** call to you.

1. Photon opens the ringing page. Your main phone rings too.
2. Press ANSWER, and allow the microphone if asked. The page goes from connecting to a running clock, and the main phone stops ringing.
3. Speak, and check each side hears the other. Try mute, then speaker.
4. Press END. The other phone's call ends, and the chat shows "Voice call".

In the log, `SignalVoice` should say `LOCAL_RINGING`, then `LOCAL_CONNECTED` or `REMOTE_CONNECTED`.

### One outgoing call

1. Open the same person's Signal chat, tap the title, then Call.
2. The page says "calling…", then "ringing…" once their phone rings, and you hear the ringing tone.
3. They answer. The tone stops, the clock starts, and you hear each other.
4. They hang up. The page says "Call ended" and closes, and the chat shows "Voice call".

### If it fails

| What you see | Likely cause |
|---|---|
| "Call failed" at once, and `Couldn't place a call` or `Couldn't take an incoming call` in the log | RingRTC didn't load. The lines after it say why |
| "Call failed" and `no relays` | Signal's relay list couldn't be fetched |
| It rings and is answered, then "Call failed" while connecting | The two ends couldn't connect through the relay |
| It connects with no sound | Audio. Note which direction, and whether speaker changes it |

## Before this could be merged

- Try both calls above, then a locked phone, a declined call, a missed call, and a call answered on the main phone.
- Put `.github/workflows/ci.yml` back to what `main` has. The "TEMP" commits change only that file.
- Update `README.md` ("Some things are missing", "No calls", "Tap a chat's title"), `docs/GUIDE.md` (Calls), `docs/ROADMAP.md`, `CHANGELOG.md` and `AGENTS.md`, which all still say Signal calls can't be answered.
- Decide whether calls to and from people the user knows should connect directly.
