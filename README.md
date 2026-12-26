# Photon

WhatsApp, Signal and SMS in one app for the Light Phone III, built with the Light SDK so it looks and behaves like the rest of LightOS: monochrome, no bubbles, no colour, nothing that asks for your attention.

Photon links to the WhatsApp and Signal accounts you already have, as a linked device beside your main phone, and reads the LP3's own text messages. Everything runs on the phone. Photon has no servers, no account of its own, no analytics and no ads.

- **All your chats in one list**, newest first, or one platform at a time.
- **Messages**: text with its formatting, replies, reactions, photos, videos, files and voice notes on WhatsApp and Signal, in groups and one-to-one. Text on SMS.
- **WhatsApp voice calls**: answer and place one-to-one calls, with a ringing page over the lock screen.
- **New message**: find anyone by name or number across your LP3 contacts and every platform.
- **Dictation**: type by speaking, in English, entirely on the phone (an optional 108 MB download).
- **Follows your phone**: mutes, archived chats, disappearing-message timers and contact names come from your main phone and the LP3's contacts.
- **Keeps as much history as you choose**: everything, or a rolling window as short as a day.
- **Made for the LP3**: the scroll dial scrolls, the LP3 keyboard or your own, LightOS menus and type, haptics.

Photon is a community project. It isn't affiliated with or endorsed by WhatsApp, Meta, Signal or Light. WhatsApp's terms don't allow unofficial clients, so using Photon with WhatsApp may put your account at risk. Photon is free software under the [AGPL-3.0](LICENSE).

## Install

Photon needs a Light Phone III (Android 14, arm64).

- **Obtainium** (recommended, as it offers updates): add `https://github.com/joshkarlin/photon`. New to Obtainium? The [step-by-step guide](docs/OBTAINIUM.md) starts from a phone without it.
- **By hand**: download `photon-<version>.apk` from [Releases](https://github.com/joshkarlin/photon/releases) and install it:

  ```bash
  adb install -r photon-<version>.apk
  ```

Updates install over the old version and keep your chats and links. Going back to an older version isn't supported: an older build can't open the newer Signal database. What changed in each version, and anything to do after updating, is in the [changelog](CHANGELOG.md).

## Set up

The first page lists WhatsApp, Signal and SMS. Tap the ones you want; you can add the others later.

1. **Link WhatsApp**: on your main phone, WhatsApp › Linked devices › Link a device, then scan Photon's QR code (or use a pairing code). It uses one of your four linked-device slots, and your recent history arrives as it links.
2. **Link Signal**: on your main phone, Signal › Settings › Linked devices › Link new device, then scan Photon's QR code. Signal sends no history: only messages from then on appear.
3. **Choose how long to keep messages**: a week, a month or everything. Photon asks as you link the first account, and Settings › History changes it.
4. **Turn on SMS** if you want this phone's text messages in Photon too.
5. **Let calls ring**: LightOS shows no other app's notifications, so a WhatsApp call needs two of Android's permissions to ring on screen. Call Screen opens the page for each, on the setup page or in Settings › Notifications.

To link one later, tap ALL CHATS and choose it.

## Privacy

Photon connects to WhatsApp and Signal, as their own apps do, to Google's DNS (8.8.8.8) to look up WhatsApp's servers, and to GitHub once if you turn on Dictation, to download the speech model. Nothing else. Messages and keys stay in Photon's private storage on the phone and are left out of Android's backups. The full statement is in [PRIVACY.md](PRIVACY.md), and what Photon is built from is in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

## Using Photon

<p>
  <img src="docs/screenshots/1-chats.png" width="24%" alt="All Chats: every platform's chats in one list">
  <img src="docs/screenshots/2-thread.png" width="24%" alt="A chat">
  <img src="docs/screenshots/3-group.png" width="24%" alt="A group chat">
  <img src="docs/screenshots/4-settings.png" width="24%" alt="Settings">
</p>

The chat list has no top bar. Its bottom bar holds Settings, the platform filter (ALL CHATS, SMS, WHATSAPP, SIGNAL) and New message. Tap a chat's title for the person or group: Call, Call by Phone, Add or Edit Contact, and a group's members.

### Threads

Threads follow the LightOS look: no bubbles, received messages on the left, yours on the right.

- **DMs** use the LP3 thread style. A timestamp sits above the first message of each run (a change of sender, or a gap of more than 15 minutes). Tap any other message to see its time and delivery status.
- **Groups** use the LP2 style: a "Name  12:36" line above each run of incoming messages. Your own messages are right-aligned without a name.
- **Calls and timer changes** show as one centred line, e.g. "Missed voice call · 14:02" or "Disappearing messages · 1 week". A call you place from Photon and nobody answers is an "Unanswered voice call". While a chat's messages disappear, its title has "disappearing · 1 week" under it.
- **Formatting**: bold, italic, strikethrough, code and quotes are drawn as such. On WhatsApp, type `*bold*` or `_italic_` yourself. Tap a message with a covered spoiler to read it.
- **View-once media** reads "[ view-once photo · open on your phone ]", and a WhatsApp message your phone hasn't passed on yet reads "[ waiting for this message · open on your phone ]" until it arrives. Both count as unread. Photon never downloads view-once media.
- **Locations** (WhatsApp) show the place's name or address with its coordinates beneath. Tap one to open it in a map app (Organic Maps on the LP3).
- **Long-press** a message for its actions, whichever apply: Reply, React (not on your own messages), Retry, Copy, Delete (in Photon only) or Delete for Everyone (after a confirm page). View-once and waiting messages offer only Delete, and SMS messages Copy and Retry. A photo or video has Copy Photo or Copy Video, with Copy Text for its caption.
- **Paste** is a button under the Light keyboard. In the full-screen editor it's at the top right of an empty message, or in the bottom bar with the keyboard hidden. With the system keyboard, long-press the text field. A copied photo or video is shown before you send it.
- **Attach (+)** opens a sheet with Photos and Files, your favourite Stickers on WhatsApp, and Paste when a photo or video is on the clipboard. The voice-note mic stays beside the text field.
- **Stickers** show in the chat, in colour and still, two to a line when someone sends several in a row. Tap one to see it larger. One Photon can't draw or fetch reads "[ sticker ]". On WhatsApp, Attach (+) › Stickers has the stickers you've starred on your phone: tap one to send it.
- **Photos, videos and documents** open full screen when tapped. Save is at the top right: photos go to Pictures/Photon, videos to Movies/Photon and everything else to Download/Photon. Documents keep their real name.

### Settings

Seven rows. Archived Chats opens the chats you've archived on your main phone; the others each show how they're set:

#### WhatsApp and Signal
Each platform's row shows its connection: Connected, Connecting, Not linked, Update needed or Disconnected. Its page has the state under the name (Signal's with your number), then:

- **Reconnect** drops the connection and opens a new one. If it fails, the row says why.
- **Unlink** asks first, then removes Photon from your account's linked devices (WhatsApp logs out, Signal unlinks) and deletes that platform's messages from this phone. Your other phone keeps them. Pairing opens afterwards.
- **Link Device** is all an unlinked platform offers.

#### Notifications
| Setting | Options | Default |
|---|---|---|
| Messages | Sound / Vibrate / Silent / Off | Sound |
| Calls | Sound / Vibrate / Silent / Off | Your Messages level |
| Call Tones | Analog / Pulse / Marimba / Breath / Arcade / Cat | Analog |
| Call Screen | On, or the Android permission it needs | |

- **Messages** sets how message notifications alert. Sound, Vibrate and Silent each post through their own Android channel ("Messages", "Messages (vibrate)", "Messages (silent)"), so any system settings you made for "Messages" still apply.
- **Calls** sets how ringing, missed and group calls alert, through the "Calls", "Calls (vibrate)" and "Calls (silent)" channels. At Sound or Vibrate a ringing call keeps ringing or buzzing until it ends or 60 seconds pass. Every level but Off shows a call heads-up, even Silent. With Messages Off and Calls on Vibrate, messages stay quiet but you still know when someone calls.
- **Call Tones** are the ringback while you call and the tone as a call ends. Picking a set plays it.
- **Call Screen**: LightOS shows no other app's notifications, so a ringing WhatsApp call opens its own page. That needs two Android permissions (display over other apps, then full-screen notifications). The row names the one that's missing and opens Android's page for it.

#### Typing
| Setting | Options | Default |
|---|---|---|
| Compose | Inline / Full screen | Inline |
| Keyboard | System / Light | System |
| Dictation | Off / English | Off |
| Scroll Dial | Off / Slow / Medium / Fast | Medium |

- **Compose: Full screen** follows LightOS Messages: the thread has a bottom bar with attach (+), voice note and compose, and compose opens a full-screen editor. Inline keeps a text field under the thread.
- **Keyboard: Light** is the LP3 keyboard from the Light SDK. System is the phone's installed keyboard (Gboard, for example). Tap the text field to show the keyboard; tap the thread or turn the dial to hide it.
- **Dictation: English** downloads a speech model (108 MB) and adds a microphone under the LP3 keyboard and in the full-screen editor's bottom bar (the one beside the message field still records voice notes). While it listens the keyboard goes away; words go in at the cursor as you pause. It runs on the phone: nothing you say leaves it. Off deletes the model. With Compose: Inline and Keyboard: System there's no microphone for it, and the row says so.
- **Scroll Dial** sets how far one turn of the dial scrolls chats and menus. Off hands the dial back to LightOS, which uses it for brightness.

#### History
| Setting | Options |
|---|---|
| Keep | Everything / 1 year / 3 months / 1 month / 1 week / 1 day |
| Per Chat | No limit / 500 / 200 / 100 / 50 / 25 messages |
| Photos and Files | Deleted after viewing |

How much WhatsApp and Signal history Photon keeps on this phone. Your other phone keeps everything. A new install asks once, as you link the first account: a week, a month or everything. An install from before 0.7.0 keeps the limits it had.

Each limit opens a page of its values. One that keeps less deletes messages from this phone, so it asks first. Per Chat is off while Keep is Everything.

#### About
The version, then:

- **Permissions** shows only while Android withholds a permission Photon uses (notifications, contacts, SMS, microphone), names what's missing, and opens Android's page for Photon.
- **Privacy** says what Photon connects to and what it stores.
- **Licences** lists Photon's licence and those of the code it includes.

#### Permissions

Photon asks for each permission when it's first needed, once: notifications and contacts when the chat list first shows with a platform linked, SMS when you first choose SMS, the microphone when you record, call or dictate, and contact editing when you save a contact. One you refuse can be granted later from Settings › About › Permissions.

## Known issues

This section lists open bugs and by-design limitations, one line each. Fixes waiting for on-device confirmation are in [`docs/VERIFY.md`](docs/VERIFY.md).

### Bugs

- **A send while the WhatsApp bridge restarts vanishes**: if the bridge isn't running at that moment (it restarts within a minute of a crash), the message isn't stored, so there's no failed row to retry: Photon says "Send failed" and the text is lost.
- **WhatsApp can stop reconnecting until Settings › WhatsApp › Reconnect**: after WhatsApp replaces the session's stream or bans it temporarily, the bridge stops reconnecting until Settings › WhatsApp › Reconnect or a restart, and nothing on the chat screens says so.
- **Photos can omit recent Light Camera photos**: Android can retain an incomplete zero-byte media record for a valid photo, excluding it from the picker even though Album and Files can see it.
- **WhatsApp received images may not load**: tapping a received image can still fail to show it. The stale-cache cause is fixed, but real download failures (expired CDN media, bridge errors) need on-device logs to diagnose.
- **Signal sent-transcript results unchecked**: the sync transcript to your own devices ignores per-device results, so a sync failure that doesn't throw can leave a sent message missing from your other linked devices.
- **Replying from your phone can break a Signal contact's name**: a sent transcript's profile key is your own, but Photon stores it as the recipient's, so their profile name can fail to resolve until they next message you.

### Limitations

- **WhatsApp needs Google's DNS**: the bridge looks names up at 8.8.8.8, so WhatsApp can't connect on a network that blocks outside DNS servers.
- **No connection status in a chat**: while a platform is reconnecting, the chat screen doesn't say so; a send just fails after up to 30 seconds.
- **WhatsApp calls are voice and one-to-one only**: video and group calls ring but can't be answered in Photon. Signal calls can't be answered or placed at all; a Signal chat offers Call by Phone instead.
- **Only favourite stickers can be sent, and only on WhatsApp**: WhatsApp tells linked devices which stickers you've starred, but not which packs you have. Animated Lottie favourites are left out, as is one whose copy on WhatsApp's servers has expired. Star and unstar stickers on your phone.
- **WhatsApp calls rely on an unofficial library**: [meowcaller](https://github.com/purpshell/meowcaller), pinned at its last commit on upstream whatsmeow. A WhatsApp protocol change or a whatsmeow update can break calls.
- **Signal call edge cases**: a hangup that arrives without its offer is ignored, outgoing calls placed on the primary aren't recorded, and clearing the call log on the primary doesn't clear Photon's call rows.
- **Mutes and archives are read-only**: Photon follows mutes and archived chats set on your primary (WhatsApp and Signal) but can't mute or archive a chat itself. Calls still ring and missed calls still show in muted chats, and an @-mention doesn't break through a muted Signal group.
- **Signal mutes and archives need the storage key**: if Photon never got it, it asks the primary once, and the primary answers when it's online.
- **Unread Signal disappearing messages never expire**: as on Signal, a received message's timer only starts once it's read, in Photon or on another device.
- **A Signal read can be lost offline**: a message read in Photon starts its timer at once, and if it disappears before Photon can send the read sync, your other devices never learn it was read.
- **Signal timers are unknown until Photon learns them**: a DM's from its next message, transcript or contact sync (every DM after upgrading to 0.5.0), and a group's once Photon can fetch the group. Until then, Photon's messages there carry no timer and don't disappear.
- **Signal contact-sync timers without a version are ignored**, because they can't be ordered against what messages said.
- **Signal poll votes and poll endings aren't shown**: a poll shows as its question and options only.
- **A Signal @-mention keeps the name it arrived with**: it doesn't follow a later rename, someone Photon has no name or number for reads "@Signal contact", and mentions received before 0.7.0 still show a placeholder symbol.
- **Signal formatting can't be sent**: Photon shows bold, italic and spoilers from others, but typed markers such as `*bold*` go to Signal as plain characters. Signal messages received before 0.8.0 stay plain.
- **Long Signal messages are cut short**: a message over 2,000 characters shows only its first part, and the rest isn't downloaded.
- **Signal view-once media from before 0.5.0 can still be saved**: those rows don't record that they were view-once, so they stay ordinary photos and videos.
- **A WhatsApp DM's timer can be unknown after upgrading to 0.5.0**: if none of its stored messages showed one, Photon learns it from the next message that does, and until then Photon's messages there don't disappear.
- **WhatsApp "disappear after read" isn't followed**: Photon doesn't handle `afterReadDuration` timers or `EPHEMERAL_SYNC_RESPONSE` messages.
- **WhatsApp "Keep chats archived" is assumed on** until WhatsApp syncs the setting, so until then a new message leaves an archived chat archived.
- **Some stickers show only as "[ sticker ]"**: WhatsApp's Lottie animations, and Signal stickers received before 0.8.1. Other animated stickers don't move.
- **Live locations show only their starting point**: Photon doesn't follow a WhatsApp live location's updates.
- **The LP3's clock affects disappearing messages**: expiry is checked against it, and some start times come from other devices (a WhatsApp message's send time, a Signal transcript's), so a wrong clock deletes messages early or late.
- **Signal held envelopes are memory-only**: if Photon is killed after a message fails to process, the redelivered copy can't be decrypted again.
- **Signal message ids keep their random suffix**: Photon matches Signal messages by author and timestamp, and the rewrite of stored ids that would drop the suffix was deferred.
- **Signal chats drop off the list when all their messages age out**, as on WhatsApp.
- **Signal User-Agent impersonates Signal-Android 7.24.4**: a server-side minimum-version cutoff could block it.
- **Signal video send untested**: photo send works on device. Video uses the same path but hasn't been tried.
- **Voice notes untested**: recording and sending are wired up for WhatsApp and Signal, but neither has been tested on device.
- **Signal group admin**: Photon sends and receives in GroupV2 groups but can't create groups, add or remove members, rename, or leave. Changes made on other devices are picked up through the revision check on the next message.
- **Signal group sends fan out per recipient**: Photon doesn't use sender-key distribution, so sends to large groups are slower and `GroupSendEndorsements` are skipped.
- **Signal can only start chats with people it already knows**: New message reaches a number on Signal only when Photon already has its Signal account from the primary's contact sync or an earlier chat, because Photon doesn't use Signal's contact discovery.
- **No Signal history**: only messages received after linking appear. Importing history needs backup/restore support.
- **No Signal read receipts to senders**: Photon syncs read state to your own devices but never sends read receipts to message authors, because it can't see the account's read-receipt privacy setting.
- **Partial Signal verification state**: Photon only learns verified status from verification syncs received after linking. Accepting a changed safety number in Photon doesn't mark it verified on your other devices.
- **WhatsApp history doesn't gain new message types**: business templates, missed-call stubs and edits/revokes in rows stored by older versions only appear after a re-pair, because history sync only runs at pairing.
- **WhatsApp history that fails to arrive while linking isn't asked for again**: older chats can be missing until you unlink and link again.
- **WhatsApp reach check needs WhatsApp connected**: New message can only ask WhatsApp whether a number is on it while connected, and otherwise reads "WhatsApp disconnected", except for people you already have a WhatsApp chat with.
- **WhatsApp call-log dedupe is unverified**: it assumes a call-log message's id equals the call's id, which hasn't been confirmed.
- **A WhatsApp contact deleted on the phone keeps its name**, because whatsmeow ignores contact removals from app state.
- **A WhatsApp @-mention of an unknown LID stays as digits**: a mentioned member with no known number or name keeps the raw digits in the text.
- **SMS notifications come from the system SMS app** and linger after you read the chat in Photon, because Photon isn't the default SMS app.
- **SMS delivery reports aren't requested**: an SMS shows as sent once it leaves the phone, never as delivered.
- **SMS retry leaves the failed copy**: a failed SMS that the system already stored is sent again as a new message, and the failed one stays in the thread, because only the default SMS app can change the SMS store.
- **Delete only removes a message in Photon**: it doesn't sync to your primary or other linked devices. Delete for Everyone does.
- **Taking photos from Photon is unavailable**: take the photo in Light's Camera tool, then attach it with Photos or Files.
- **Fictional UK numbers written nationally aren't recognised** (low priority): Android's number parser rejects the reserved `07700 900xxx` range unless it's written with +44, so New message offers no "Send to" row for it.
- **The LP3 keyboard has empty space above it**: docked inline, the Light keyboard leaves about 30dp of blank space above its first row.
- **Media re-download expires**: viewed media is deleted after 5 minutes and downloaded again on tap. That fails once WhatsApp's CDN copy expires or Signal's attachment pointer lapses (about 45 days).
- **No dictation with the system keyboard inline**: Photon's microphone sits under the LP3 keyboard and in the full-screen editor, so Keyboard: System with Compose: Inline has none, and the system keyboard's own microphone can't use Photon's model.

## More

- [Changelog](CHANGELOG.md): what changed in each version.
- [Roadmap](docs/ROADMAP.md): what's planned, and what's out of scope.
- [Contributing](CONTRIBUTING.md): building from source, how Photon is put together, and how to report a problem.
- [Checks waiting for the phone](docs/VERIFY.md): fixes not yet confirmed on an LP3.

## License

Copyright (C) 2026 Josh Karlin

Photon is free software: you can redistribute it and/or modify it under the terms of the [GNU Affero General Public License](LICENSE), version 3 or (at your option) any later version. It's distributed without any warranty; see the licence for details.

Photon is AGPL because it includes [libsignal](https://github.com/signalapp/libsignal), which is AGPL-3.0. Other bundled code keeps its own licence: [whatsmeow](https://github.com/tulir/whatsmeow) (MPL-2.0), the [Light SDK](https://github.com/lightphone/light-sdk) (MIT), [signal-service-java](https://github.com/Turasa/libsignal-service-java) (GPL-3.0), [go.mau.fi/libsignal](https://pkg.go.dev/go.mau.fi/libsignal) (GPL-3.0), [meowcaller](https://github.com/purpshell/meowcaller) (MIT) and [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) with [ONNX Runtime](https://github.com/microsoft/onnxruntime) (Apache-2.0, MIT). The full list, with versions and notices, is in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

Dictation's model isn't bundled: turning it on downloads NVIDIA's [Parakeet TDT 110M](https://huggingface.co/nvidia/parakeet-tdt_ctc-110m) (CC-BY-4.0), as converted to ONNX and quantised by k2-fsa, and the [Silero VAD](https://github.com/snakers4/silero-vad) (MIT).

Photon isn't affiliated with or endorsed by WhatsApp, Meta, Signal or Light. WhatsApp's terms don't allow unofficial clients, so using Photon with WhatsApp may put your account at risk.
