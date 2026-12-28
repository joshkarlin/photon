# Changelog

What changed in each release of Photon, newest first, with anything to do after updating. Release candidates aren't listed; each version's entry covers them. The APKs are on the [Releases](https://github.com/joshkarlin/photon/releases) page.

## Unreleased

No re-pair is needed. This version upgrades Signal's message database, so you can't go back to 0.8.1 afterwards without clearing Photon's data.

**Edit messages**
- Long-press a text you've sent for Edit, for 15 minutes on WhatsApp and a day on Signal. Messages that were edited say so when you tap them.

**Polls**
- Polls show their options and votes on WhatsApp and Signal. Tap one to vote, change your vote, or see who voted for what. Polls received before this version stay as text.

**Signal**
- People see that you've read their messages, if read receipts are on in Signal on your main phone.
- Long messages show in full, and you can send them. Ones received before this version stay cut short.

**Locations**
- Send where you are: Attach (+) › Location, on WhatsApp, Signal and SMS. It shows how close it is before you send it. WhatsApp gets a pin, Signal and SMS a Google Maps link.
- A Google, Apple or OpenStreetMap link with coordinates in it opens in a map app when tapped, as WhatsApp's pins do. If the message has other words, long-press it for Open Map.
- With more than one map app installed, Photon asks which to open.

## 0.8.2 (28 December 2026)

No re-pair is needed.

**Signal**
- Sending a one-to-one Signal message from Photon no longer makes Signal crash on an Android main phone. Signal 8.39.1 and later closed when it got one, because Photon told it about each message twice. Group messages weren't affected.
- Note to Self messages sent from Photon show on your other devices as sent by you, on the right. Ones sent before this version stay on the left.

## 0.8.1 (27 December 2026)

No re-pair is needed. This version upgrades Signal's message database, so you can't go back to 0.8.0 afterwards without clearing Photon's data.

**Copy and paste**
- Long-press a message for Copy, on WhatsApp, Signal and SMS. A photo or video has Copy Photo or Copy Video, and its caption Copy Text.
- With the Light keyboard, a Paste button shows when there's something to paste. Pasting a photo or video shows it first, with Send. It's in Attach (+) too.

**Stickers**
- WhatsApp and Signal stickers show in the chat, in colour, instead of "[ sticker ]", two to a line when several are sent in a row. They don't move, and WhatsApp's Lottie animations still read "[ sticker ]", as do Signal stickers received before this version.
- Send the stickers you've starred in WhatsApp: Attach (+) › Stickers in a WhatsApp chat. Star or unstar one on your phone and Photon follows.

**Calls**
- A WhatsApp call you place from Photon now shows in the chat, as "Voice call", "Unanswered voice call" or "Failed voice call". Ones placed before this version don't appear.

**Photos**
- Attach (+) › Photos no longer leaves out photos just taken with Light's Camera.

**Voice notes**
- Voice notes sent on WhatsApp arrive with their length and waveform. They used to show neither.
- On Signal they're sent in the format Signal's own apps use. Signal on iPhone took the old format for a plain file.
- They're recorded in better quality.

**Connection**
- A chat says "connecting" or "disconnected" under its title when its platform has been offline for a few seconds.
- WhatsApp reconnects by itself after an error that used to need Settings › WhatsApp › Reconnect. It waits a minute, and longer each time it happens again.
- A WhatsApp message sent while its connection restarts is kept and sent when it's back. It used to be lost.

**Setup**
- A new install opens on one setup page: tap WhatsApp, Signal or SMS to add it, or skip.
- How long to keep messages is asked as you link the first account, and 1 Month joins 1 Week and Everything.
- Archived chats moved from the platform menu to Settings.

**Linking**
- Back works on the WhatsApp and Signal linking pages.
- A QR code that runs out is replaced by a new one, for over ten minutes on WhatsApp and seven on Signal. After that the page says so and offers TRY AGAIN. Signal's used to stop working after 90 seconds with nothing said.
- A WhatsApp pairing code works again if the page has been open a while, and one that runs out is taken away.
- After an unlink you're back on the setup page. A chat list with nothing linked says "not linked" with LINK DEVICE; it used to say "pairing".
- When linking fails, the page says why, in place of the dead QR code.
- The screen stays on while you link.
- An empty chat list on a new install says how to begin.

**Fixes**
- A Signal contact no longer loses their name after you message them from your main phone. Names lost before come back once Photon next connects, for people on your main phone's Signal contact list.
- Photon starts again by itself after an update. Messages and calls used to wait until you opened it.
- With SMS alone, Photon asks for your contacts, so texts show names.
- A Signal message built to crash Photon is dropped instead.
- Signal's lines in the phone's log no longer carry whole account ids, group names or numbers.

## 0.8.0 (22 December 2026)

No re-pair is needed. This version upgrades Signal's message database, so you can't go back to 0.7.0 afterwards without clearing Photon's data.

**Text formatting**
- WhatsApp's bold, italic, strikethrough, code, quotes and bulleted lists are drawn as formatting instead of showing their markers, in older messages too. Type the markers yourself (`*bold*`) and they work as they do in WhatsApp.
- Signal's bold, italic, strikethrough and monospace are drawn too, in messages received from now on.
- Signal spoilers are covered until you tap the message, and stay covered in notifications and quotes.

**Fixes**
- A Signal message made of thousands of @-mentions can no longer make its chat unreadable (possible in 0.7.0).

## 0.7.0 (22 December 2026)

No re-pair is needed.

**Dictation**
- Type by speaking, in English, entirely on the phone. It's opt-in: Settings › Typing › Dictation downloads a 108 MB speech model, and Off deletes it.
- A microphone appears under the LP3 keyboard and beside Send in the full-screen editor. The keyboard gives way while it listens, and each phrase is written in at the cursor as you pause.

**Compose**
- Hide the keyboard to read the whole draft, and Clear the draft in one tap, with Undo.

**Connection**
- WhatsApp and Signal reconnect at once when the phone moves between WiFi and mobile data. Before, the old connection could look alive while dead, until airplane mode was toggled.
- Dead connections are noticed within a minute on both platforms.
- Every WhatsApp send gives up cleanly and shows as failed with Retry (text within 30 seconds, photos and files within about 3 minutes) instead of staying "sending".

**Settings**
- Six pages: WhatsApp, Signal, Notifications, Typing, History and About. Your settings carry over. Reset is now Unlink and Refresh Connection is Reconnect, each on its platform's page.
- History replaces Storage and can keep everything. A new install chooses first; an upgraded install keeps the limits it had (50 messages and 7 days unless you changed them).
- About shows the version, any missing permissions, a privacy page and licences.
- Permissions are asked when first needed, not all at launch.
- WhatsApp shows you as online only while Photon is on screen.

**Calls**
- A ringing call has no Back: it stays until you answer or decline.
- While a call rings or is under way, a banner at the top of every Photon page shows it, and a tap returns to it.
- A ringing call's page comes back when you unlock the phone or open Photon.
- A missed WhatsApp call is recorded in its chat even if WhatsApp never says the call ended, and missed calls stand out in the thread.

**Fixes**
- Stopping a voice note straight after starting it no longer crashes Photon.
- Pairing WhatsApp by code works after the QR page has opened, and says why when it can't.
- Unlink finishes even if you leave the page.
- A reply's quote follows the message it quotes when that's edited, deleted or disappears.
- A failed send, reaction, retry or delete says so on screen.
- An @-mention in a Signal message shows the person's name instead of a placeholder symbol. Messages already received don't change.

**Privacy and security**
- Phone numbers, names and message text are kept out of the phone's log.
- Three unused storage permissions are gone.
- Android's backup and phone-to-phone transfer can no longer copy your WhatsApp or Signal link.
- The WhatsApp bridge is checked for known vulnerabilities on every change.

## 0.6.0 (18 December 2026)

No re-pair is needed.

- **WhatsApp voice calls**: answer one-to-one calls on a full-screen ringing page, even over the lock screen, and place them from a chat. Mute, speaker or earpiece, and a choice of call tones.
- **Chat info**: tap a chat's title for the person or group, with Call, Call by Phone (LightOS Phone) and Add or Edit Contact. Groups list their members.
- **Calls have their own settings**: how they alert, their tones, and Call Screen.
- WhatsApp chats muted before you paired are muted again: Photon reads those mutes once on the first start after updating.
- Signal group members follow each group: people who left or were removed stop getting your messages.
- Photon is now licensed under the AGPL-3.0.

**After updating:** LightOS shows no other app's notifications, so for a call to ring on screen, open Call Screen in Settings (since 0.7.0, under Notifications) and allow what it names.

## 0.5.0 (5 December 2026)

No re-pair is needed.

- **Disappearing messages** on WhatsApp and Signal: Photon follows each chat's timer, sends with it and deletes messages when their time is up. It never changes a timer.
- **View-once media** shows as a notice to open on your phone, and is never downloaded.
- **Signal**: edits, every attachment of a message, polls and shared contacts (as text).
- **WhatsApp**: messages that couldn't be decrypted show a placeholder until your phone resends them; locations show their name and open in a map app.
- **Archived chats** follow your phone, and open from Archived in the platform picker.
- **Calls notify separately from messages**, and a ringing call keeps ringing.
- **WhatsApp linking works again** after WhatsApp began refusing older builds as outdated.
- The attachment sheet offers Photos and Files only, and Photon no longer asks for camera access. Take a photo in Light's Camera tool, then attach it.
- Saved documents keep their real name.

**After updating:** Signal learns each chat's disappearing-messages timer as messages arrive. Until it knows a chat's timer, Photon's own messages there don't disappear.

## 0.4.0 (12 October 2026)

- **LightOS look**: built on the Light SDK, with LightOS menus, bars, type and margins.
- **New message**: find anyone by name or number, and start a chat on WhatsApp, Signal or SMS.
- **Attachments**: Photos and Files, with documents sent under their own name.
- **Message actions**: long-press for Reply, React, Retry, Delete and Delete for Everyone.
- **One set of display names** on every platform, led by your LP3 contacts.
- **Fixed: the first message of every new WhatsApp chat was dropped**, sent or received, since 0.3.0.

**After updating from 0.3.x:** re-pair WhatsApp (Unlink, then link again) to get those messages back. WhatsApp only sends history when you pair.

## 0.3.1 to 0.3.4 (September and October 2026)

- Signal sends recover when a saved session can no longer encrypt (0.3.1).
- Signal photo sending fixed, Signal reactions added, and a contact's changed safety number is shown and can be accepted (0.3.2 to 0.3.4).

## 0.3.0 (3 August 2026)

The first public release: WhatsApp, Signal and SMS in one chat list, with text, replies, reactions, media, groups and notifications.
