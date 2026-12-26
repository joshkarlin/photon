# Photon

WhatsApp, Signal and SMS in one app for the Light Phone III (LP3). Photon is built with the Light SDK, so it looks and works like the rest of LightOS: black and white, no bubbles, nothing that asks for your attention.

Photon joins the WhatsApp and Signal accounts you already have as a linked device, the way WhatsApp Web and Signal Desktop do, and shows the LP3's own text messages beside them. Everything runs on the phone. Photon has no servers, no account of its own, no analytics and no ads.

- **One chat list** for all three, newest first, or one platform at a time.
- **Messages**: text, replies, reactions, photos, videos, files, voice notes and stickers on WhatsApp and Signal, in groups and one-to-one. Text only on SMS.
- **WhatsApp voice calls**: answer and place one-to-one calls. A call rings on its own page, over the lock screen too.
- **New message**: find anyone by name or number, across your LP3 contacts and every platform.
- **Dictation**: type by speaking, in English, entirely on the phone (optional, a 108 MB download).
- **Follows your main phone**: mutes, archived chats, disappearing messages and contact names.
- **Made for the LP3**: the scroll dial scrolls, and you type with the LP3 keyboard or your own.

## Before you install

- **Photon is unofficial.** It's a community project, not affiliated with or endorsed by WhatsApp, Meta, Signal or Light. WhatsApp's terms don't allow unofficial apps, so WhatsApp could restrict or ban an account that uses one. That risk is yours to weigh.
- **It can stop working.** WhatsApp and Signal change without notice. When one does, Photon needs an update before that platform works again.
- **You keep your main phone.** WhatsApp and Signal stay set up on another phone, and Photon links to them. WhatsApp unlinks its linked devices if you don't use it on that phone for about two weeks.
- **Some things are missing**: Signal calls, video and group calls, Signal messages from before you link, and taking photos. [Known issues](#known-issues) has the full list.
- **You need** a Light Phone III. Photon costs nothing, and its code is open under the [AGPL-3.0](LICENSE).

## Install

- **With Obtainium** (recommended, as it also offers updates): add `https://github.com/joshkarlin/photon`. The [step-by-step guide](docs/OBTAINIUM.md) starts from a phone without Obtainium.
- **By hand**: download `photon-<version>.apk` from [Releases](https://github.com/joshkarlin/photon/releases) and install it from a computer with `adb install -r photon-<version>.apk`. The same guide covers setting up `adb`.

An update installs over the old version and keeps your chats and links. Don't uninstall Photon to update it: that deletes its messages and unlinks it. Going back to an older version isn't supported. The [changelog](CHANGELOG.md) says what changed in each version.

## Set up

Photon opens on a page listing WhatsApp, Signal and SMS. Tap the ones you want, then DONE. You can add the others later: tap ALL CHATS on the chat list and choose one.

1. **WhatsApp**: on your main phone, open WhatsApp › Linked devices › Link a device and scan Photon's QR code. If you can't scan, USE PAIRING CODE links with your phone number instead. Photon takes one of your account's four linked-device places. Your recent chats arrive as it links.
2. **Signal**: on your main phone, open Signal › Settings › Linked devices › Link new device and scan Photon's QR code. Signal sends no history, so only messages from then on appear.
3. **How long to keep messages**: Photon asks as you link the first account: a week, a month or everything. Settings › History changes it later.
4. **SMS**: tap SMS and allow the permission to see this phone's text messages in Photon. The LP3's own Messages tool keeps working as before.
5. **Call Screen**: LightOS doesn't show other apps' notifications, so a WhatsApp call rings on a page of Photon's own. That needs two Android permissions. The Call Screen row, on the setup page and in Settings › Notifications, names the one that's missing and opens Android's page for it.

Photon asks for notifications, contacts and the microphone when it first needs them. It works without any you refuse.

## Using Photon

<p>
  <img src="docs/screenshots/1-chats.png" width="24%" alt="All Chats: every platform's chats in one list">
  <img src="docs/screenshots/2-thread.png" width="24%" alt="A chat">
  <img src="docs/screenshots/3-group.png" width="24%" alt="A group chat">
  <img src="docs/screenshots/4-settings.png" width="24%" alt="Settings">
</p>

- **The chat list** has three buttons along the bottom: Settings, the platform filter (ALL CHATS, SMS, WHATSAPP or SIGNAL) and New message.
- **New message**: type a name or a number. If the person is on more than one platform, Photon asks which to send by.
- **In a chat**, received messages are on the left and yours on the right. Tap a message to see its time and whether it was delivered or read.
- **Long-press a message** for Reply, React, Copy, Retry, Delete (from Photon only) or Delete for Everyone, whichever apply. Swiping a message also replies.
- **Attach (+)** has Photos, Files and, on WhatsApp, the stickers you've starred on your main phone. The microphone beside the text field records a voice note.
- **Photos, videos and files** open full screen when tapped, with Save at the top right.
- **Tap a chat's title** for the person or group: Call (WhatsApp), Call by Phone, Add or Edit Contact, and a group's members.
- **Calls**: a banner at the top of every page takes you back to a call that's ringing or under way.
- **Back** is the only way out of a page. There are no Cancel buttons.
- **Settings** has WhatsApp and Signal (reconnect, unlink), Notifications, Typing (keyboard, dictation, scroll dial), History, About and Archived Chats.

The [guide](docs/GUIDE.md) describes every setting and what each kind of message looks like.

## Privacy

Photon connects to WhatsApp and Signal, as their own apps do; to Google's DNS (8.8.8.8), to find WhatsApp's servers; and to GitHub, once, if you turn on Dictation, to download the speech model. It connects to nothing else.

Your messages and keys stay in Photon's private storage on the phone and are left out of Android's backups. Anyone who can unlock the phone can open Photon.

The full statement is in [PRIVACY.md](PRIVACY.md).

## Known issues

Open bugs, and limits you're likely to meet. Where there's a plan to fix one, it's in the [roadmap](docs/ROADMAP.md).

### Bugs

- **A WhatsApp message sent at the wrong moment is lost**: if Photon's WhatsApp connection is restarting as you send, it says "Send failed" and the text isn't kept to retry.
- **WhatsApp can stay disconnected**: after some errors from WhatsApp, Photon stops reconnecting until you tap Settings › WhatsApp › Reconnect, and the chat screens don't say so.
- **A photo just taken can be missing from Photos**: Android sometimes doesn't list a new Light Camera photo in the photo picker. Attach it with Files instead.
- **A Signal contact can lose their name**: after you reply to someone from your main phone, they can show as their number in Photon until they next message you. Saving them as an LP3 contact avoids it.

### Limitations

Everywhere:

- **A new message doesn't appear on screen by itself**: LightOS doesn't show other apps' notifications. Photon can sound or vibrate, and you open it to read the message.
- **No connection status in a chat**: while a platform reconnects, the chat doesn't say so, and a send fails after up to 30 seconds.
- **Not yet built**: editing a sent message, searching messages, voting in polls (a poll shows as text) and sending your location.
- **Groups can't be created or managed**: Photon sends and receives in the groups you're already in.
- **Mutes, archives and disappearing-message timers can't be changed in Photon**: it follows what you set on your main phone.
- **Delete removes a message from Photon only**: your main phone keeps it. Delete for Everyone removes it for everyone.
- **View-once photos, videos and voice notes can't be opened**: Photon shows that one arrived, and you open it on your main phone.
- **Old photos and files can stop opening**: Photon deletes media five minutes after you view it and downloads it again on a tap, which fails once WhatsApp or Signal has dropped its copy (after some weeks). Save what you want to keep.
- **Photon can't take photos**: take one with the LP3's Camera, then attach it.
- **Animated stickers don't move**, and some WhatsApp ones show only as "[ sticker ]".
- **Dictation is English only**, and isn't available with Compose: Inline and Keyboard: System together.
- **Voice notes and Signal videos are lightly tested**: both are built, but sending them hasn't been checked thoroughly on a phone.

WhatsApp:

- **Calls are voice and one-to-one only**: video and group calls ring but can't be answered in Photon.
- **History arrives only while linking**: if older chats are missing afterwards, unlink and link again.
- **Only starred stickers can be sent**: WhatsApp tells linked devices which stickers you've starred, not which packs you have.
- **A chat's disappearing-message timer can be unknown at first**: until a message in that chat carries it, what you send there from Photon doesn't disappear. "Disappear after read" timers aren't followed.
- **Live locations show only their starting point.**
- **It needs Google's DNS**: WhatsApp can't connect on a network that blocks 8.8.8.8.

Signal:

- **No calls**: Signal calls can't be answered or placed. Photon tells you one is ringing and notes it in the chat, and the chat's title offers Call by Phone.
- **No history**: only messages received after linking appear.
- **New chats only with people Signal already knows**: someone in your main phone's Signal contacts, or who has messaged you before. Photon can't look up a new number on Signal.
- **Senders don't get read receipts**: reading a message in Photon marks it read on your own devices, but the sender isn't told.
- **Formatting and stickers can't be sent**: Photon shows bold, italic and spoilers from others, but what you type goes as plain text.
- **Long messages are cut short**: only the first 2,000 characters or so are shown.
- **A chat's disappearing-message timer can be unknown at first**, as on WhatsApp: until Photon learns it, what you send there doesn't disappear.
- **Sends to large groups are slow**: Photon sends to each member in turn.

SMS:

- **Text only**: no picture messages (MMS) and no group texts.
- **The LP3's own Messages still notifies you**: Photon sends no SMS notifications, and LightOS's stays after you read the chat in Photon.
- **Photon can't change the phone's SMS store**: it can't delete a text, a retried text leaves its failed copy behind, and a text shows as sent, never as delivered.

## Help

- **Something's wrong?** Check Known issues above, then open an [issue](https://github.com/joshkarlin/photon/issues) with your Photon version (Settings › About), the platform, and what happened. [CONTRIBUTING.md](CONTRIBUTING.md) says how to attach logs. Issues are public, so leave out numbers and names.
- **Linking or sending broke for everyone at once?** WhatsApp or Signal has probably changed something. Look for an update.
- **More to read**: the [guide](docs/GUIDE.md), the [changelog](CHANGELOG.md), the [roadmap](docs/ROADMAP.md) and, for building from source, [CONTRIBUTING.md](CONTRIBUTING.md). Fixes waiting to be confirmed on a phone are in [docs/VERIFY.md](docs/VERIFY.md).

## Thanks

Photon stands on other people's work. If it's useful to you, consider supporting them:

- [whatsmeow](https://github.com/tulir/whatsmeow) by Tulir Asokan makes WhatsApp possible here. [Sponsor](https://github.com/sponsors/tulir)
- [meowcaller](https://github.com/purpshell/meowcaller) by purpshell makes the WhatsApp calls. [Sponsor](https://github.com/sponsors/purpshell)
- [libsignal](https://github.com/signalapp/libsignal) is Signal's own encryption library. Signal is a nonprofit. [Donate](https://signal.org/donate/)
- [signal-service-java](https://github.com/Turasa/libsignal-service-java), kept up by Turasa from Signal's code, connects Photon to Signal.
- The [Light SDK](https://github.com/lightphone/light-sdk) by Light gives Photon its look, its icons and the LP3 keyboard.
- [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) by the k2-fsa project runs dictation, with NVIDIA's [Parakeet TDT 110M](https://huggingface.co/nvidia/parakeet-tdt_ctc-110m) speech model (CC-BY-4.0, converted by k2-fsa) and [Silero VAD](https://github.com/snakers4/silero-vad).

None of them is involved in Photon or endorses it.

## License

Copyright (C) 2026 Josh Karlin

Photon is free software: you can redistribute it and/or modify it under the terms of the [GNU Affero General Public License](LICENSE), version 3 or (at your option) any later version. It comes with no warranty; see the licence for details.

Photon is AGPL because it includes libsignal, which is AGPL-3.0. Everything else it includes keeps its own licence: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) has the full list, with versions and notices.
