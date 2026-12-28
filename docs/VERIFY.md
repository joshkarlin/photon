# On-device verification queue

Fixes that are implemented (with tests where practical) but not yet confirmed on a real Light Phone III. Open bugs and limitations live in [README → Known issues](../README.md#known-issues).

Each check has an id (A1, W3, …) so a result can be reported in one line, for example "W3 fails: no missed-call row".

## Tools

**Logs.** The Go bridge's output appears under the `GoBridge` tag. A release build logs at INFO, with chat ids and numbers cut to their last four characters; a debug build logs every protocol message:

```sh
adb logcat -v time -s SignalMessageReceiver SignalMessageSender SignalRepository SignalGroupV2Manager GoBridge BridgeClient PhotonService SmsRepository LocalContacts ChatScreen MediaInput Dictation Settings
```

**Databases** (debug build only: `run-as` doesn't work on a release build, so checks that query a database need one). WhatsApp is `files/messages.db` and Signal is `databases/signal_messages.db`. Copy the `-wal` file too, or the copy will be missing recent writes:

```sh
db=files/messages.db   # or: db=databases/signal_messages.db
mkdir -p /tmp/photon
adb exec-out run-as app.photon cat "$db" > /tmp/photon/app.db
adb exec-out run-as app.photon sh -c "cat $db-wal 2>/dev/null" > /tmp/photon/app.db-wal
sqlite3 /tmp/photon/app.db
```

**Processes.** `adb shell pidof app.photon` gives Photon's pid. The bridge runs as a separate `libgobridge.so` process: `adb shell ps -A | grep libgobridge`.

**Re-pair.** Go to Settings › WhatsApp (or Signal) › Unlink, confirm with UNLINK, then link again. WhatsApp history sync only runs at pairing, so a WhatsApp fix applied when a message is stored doesn't change rows stored before the fix until you re-pair.

"Other phone" means your primary phone or a contact's phone, whichever the step needs.

## v0.9.0-rc.3 (and v0.8.2)

#### DT1. Signal on the main phone survives a send
- **Do:** with Signal 8.39.1 or later on an Android main phone, send from Photon in a DM and a group: a text, a photo, a reaction, and an edit. Then open Signal there.
- **Expect:** Signal doesn't close, and each message shows once, on the right. On the main phone, `adb logcat -b crash -d` has no new `Failed to insert message! Likely a duplicate`.
- **Was:** each one-to-one message Photon sent reached the user's other devices as two sent transcripts, and Signal crashed on the second.

#### DT2. Note to Self
- **Do:** send a text and a photo to Note to Self from Photon, then edit the text. Look on the main phone and on Signal Desktop.
- **Expect:** they show on the right, as sent by you, once each, and the edit changes the text. Photon shows them as sent.
- **Was:** they showed on the left, as if someone else had sent them.

## v0.9.0-rc.2

Start with ED1, PO1 and RR1. This build upgrades Signal's database: an older Photon can't open it afterwards.

### Editing

#### ED1. Edit a sent message
- **Do:** on WhatsApp and on Signal, in a DM and a group, send a text with a typo, then long-press it › Edit, fix it and send. Edit it once more. Look on the other phone and on your main phone. Do it with something half-typed in the field first, and with Compose: Full screen.
- **Expect:** the message changes in place everywhere, once. The half-typed text comes back after sending or tapping the cross. Tapping the message shows "edited · delivered".

#### ED2. When it's not offered
- **Do:** long-press a WhatsApp text sent over 15 minutes ago, a Signal one over a day ago, a photo, a failed message and someone else's message.
- **Expect:** no Edit on any. An edit sent in airplane mode says "Edit failed" and leaves the message as it was.

### Polls

#### PO1. Vote
- **Do:** have someone send a poll that takes one answer and one that takes several, on WhatsApp and Signal, in a group and a DM. Vote in each from Photon, change the vote, then remove it. Vote from the other phones too.
- **Expect:** each phone shows the same votes. The page names who voted for what. A vote made on your main phone shows as yours in Photon.
- **Logs:** on Signal, `Vote on … not counted` (`SignalMessageReceiver`) means one was ignored.

#### PO2. Ended and hidden polls
- **Do:** end a Signal poll from the phone that sent it. On WhatsApp, open one with an end time that's passed, and one that hides voters.
- **Expect:** an ended poll reads "ended" and takes no taps. A hidden one shows counts and "You", no other names.

### Signal reading

#### RR1. Read receipts follow the main phone
- **Do:** with Read receipts on in Signal on your main phone (Settings › Privacy), have someone message you and open the chat in Photon. Turn the setting off, wait a minute, and repeat. Turn it back on. Try a group too.
- **Expect:** the sender sees "read" the first time and not the second. Your main phone's unread badge clears both times.
- **Caveats:** after updating, the setting is known once Photon has read Signal's storage: look for `Storage manifest v…`.

#### RR2. Message requests aren't answered
- **Do:** open a chat with someone whose message request you haven't accepted on your main phone.
- **Expect:** they don't see "read".

#### LT1. Long messages
- **Do:** have someone send over 2,000 characters on Signal, with a mention and some bold near the end. Send one that long from Photon, and edit one to be that long.
- **Expect:** the whole text shows within seconds, name and bold included, and arrives whole on the other phone. In airplane mode only the start shows, and the rest follows once back online.

## v0.9.0-rc.1

### Locations

#### LO1. Sending where you are
- **Do:** in a WhatsApp, a Signal and an SMS chat, tap Attach (+) › Location. Allow the location the first time, wait for "within … m", check the coordinates, and tap Send. Look at each on the other phone.
- **Expect:** nothing goes before Send. WhatsApp shows a pin in the right place, and Signal and SMS a Google Maps link that opens there. In Photon each reads "Location" with its coordinates. In SMS, Attach has only Location. The time and "sent", "delivered" or "read" always show with it.
- **Caveats:** note how long the first fix takes, indoors and out.

#### LO2. Without permission, or with location off
- **Do:** refuse the permission, then open Location again. Allow it in Settings › About › Permissions, turn the phone's location off, and open it again. Also: refuse, press Home, allow it in Android's settings, and return to Photon by its icon.
- **Expect:** the page says why each time, has no Send, and finds you once both are put right.

#### LO3. A pin sent offline can be retried
- **Do:** open Location, wait for the fix, turn on airplane mode and tap Send. Turn it off, then long-press the message › Retry.
- **Expect:** it shows as failed, then goes as the same pin, once.

#### LO4. Opening places
- **Do:** from the other phone, share a place and your current location on WhatsApp, a location on Signal, and as text a Google Maps link copied from a computer's address bar, once alone and once with other words. Tap each; long-press the one with words for Open Map.
- **Expect:** each opens with a pin at the right point in the map app. Tapping the one with words shows its time instead. With two installed, "Open In" lists both first. A Signal location that came as a picture opens from its long-press menu, Open Map. A maps.app.goo.gl link stays plain text.

## Start here (v0.8.1)

VN2, CN2, SK4, SK5, PC1, SK3, SK1 and SK2. CP1 to CP3 (rc.2). SU1, then LK1 to LK7, on a copy of Photon that has never been set up. Then UP1.

## v0.8.1

### Voice notes and connection (rc.6)

#### VN2. A Signal voice note is a voice note everywhere
- **Was:** Photon sent Signal voice notes as Ogg Opus, which Signal on iPhone lists as a plain file.
- **Do:** send one in a Signal chat. Look at it on your main phone and on the other person's (an iPhone if you can). Play it in Photon too.
- **Expect:** a voice note with its length and waveform, which plays on each.

#### CN2. WhatsApp comes back by itself, and nothing sent meanwhile is lost
- **Was:** some errors from WhatsApp stopped reconnecting until Settings › WhatsApp › Reconnect, and a message sent while the bridge restarted was lost.
- **Do:** use Photon normally for a few days. To force a restart on a debug build, run `adb shell "run-as app.photon pkill -f libgobridge"` and send a message within a second.
- **Expect:** the message shows as sending, then sent, once. WhatsApp never stays disconnected while other apps are online.
- **Logs:** `WhatsApp automatic reconnect paused for … : <reason>` (`GoBridge`), then `WhatsApp is connected` (`BridgeClient`) by itself after that time.

### Calls placed from Photon (rc.4)

#### PC1. A call you place shows in the chat
- **Was:** a WhatsApp call placed from Photon left nothing in the thread.
- **Do:** from a WhatsApp chat in Photon, place three calls: one the other person answers, one they decline, and one you end while it rings. Look at the chat during the first call and after each.
- **Expect:** the first shows "Voice call" as soon as it's answered, with the time you placed it, and stays that after it ends. The other two show "Unanswered voice call" as they end. There's one line per call, none counts as unread, and the chat moves to the top of the list. Tapping one calls back.
- **Logs:** `Voice: call … ended (…)` (`GoBridge`). A second line for the same call would mean the phone's own log entry has a different id: note its `Call log message …`.

### Stickers (SK1 and SK2 rc.3, the rest rc.4)

#### SK1. A Signal sticker shows in the chat
- **Was:** every sticker read "[ sticker ]", and tapping a Signal one couldn't open it. WhatsApp's are confirmed.
- **Do:** have someone send you a sticker on Signal, with the chat open and with it closed. Send one from your other phone too. Tap one.
- **Expect:** each shows in colour on its sender's side, without tapping. An animated one shows its first frame. A tap opens it larger. The chat list and notifications still say "[ sticker ]". Signal stickers from before rc.3 read "[ sticker ]".
- **Logs:** `Stickers`, and `Attachment download failed for …` (`SignalMessageReceiver`).

#### SK2. Stickers stay
- **Do:** look at the same chats ten minutes later and in airplane mode. Scroll through a chat with a lot of stickers.
- **Expect:** stickers already shown are still there offline, and scrolling stays smooth.

#### SK4. Your WhatsApp favourites are in Attach
- **Do:** star a few stickers in WhatsApp on your phone if you have none. Install rc.4, wait a minute with WhatsApp connected, then open a WhatsApp chat › Attach (+) › Stickers. Star another on the phone, then unstar one, with the page open. Turn the dial.
- **Expect:** no re-pair is needed. The favourites show in colour, three to a line, the latest starred first, and the page follows both changes within a few seconds. Signal chats have no Stickers icon. With none starred, the page says how to add one.
- **Logs:** `Read N favourite stickers (…)` once after the update, then `Downloaded N favourite stickers (M failed)` (`GoBridge`). N at 0 with stickers starred would mean WhatsApp doesn't sync them to this account's linked devices.

#### SK5. Sending a favourite
- **Do:** tap one, in a DM and in a group. Send one as a reply. Send an animated one. Send one in airplane mode, then Retry it. Unstar one you've sent.
- **Expect:** each arrives as a sticker, not a photo, and an animated one moves on the other phone. It shows in Photon's thread at once. The retry sends the same sticker. The one you unstarred stays in the chat.

#### SK3. Stickers in a row go two to a line
- **Do:** have someone send three stickers in a row, with the chat open. Then long-press the second one, and swipe the first.
- **Expect:** the second joins the first's line and the third starts another, with nothing above moving. Each sticker's menu, tap and swipe are its own.

### Copy and paste (rc.2)

#### CP1. Copying a message
- **Do:** long-press a text on WhatsApp, Signal and SMS and tap Copy. Then a photo with a caption: Copy Photo, and again Copy Text. Copy a photo not opened for a while too.
- **Expect:** the menu closes and Photon says "Copied" (once: if LightOS also shows Android's own note, one of them should go). Copy sits above Delete, and the longest menu fits without scrolling. Offline, a photo that isn't on the phone says "Copy failed".

#### CP2. Pasting with the Light keyboard
- **Do:** copy a text, open a chat and tap the text field with Keyboard: Light. Tap Paste. Then Clear, and Paste again. The same in Compose: Full screen, with an empty message and, keyboard hidden, with words already typed.
- **Expect:** Paste shows left of Clear, and the text goes in at the cursor. After Clear, Undo and Paste are both there. In the full-screen editor Paste is top right while the message is empty.

#### CP3. Pasting a photo
- **Do:** copy a photo in Photon, then paste it in a WhatsApp and a Signal chat, from the keyboard bar and from Attach (+). Back out once, then Send. Paste it into another app that takes photos too.
- **Expect:** a page shows the photo and nothing goes until Send. Back sends nothing. SMS chats don't offer it.

#### CP4. Pasting with the system keyboard
- **Do:** with Keyboard: System, copy a text, then long-press the text field.
- **Expect:** Android's Paste shows and works. Not tried on the LP3 before.

### Linking and first setup

#### SU1. The setup page
- **Was:** a new install opened on a page about history, then left you to find the rest.
- **Do:** open a copy of Photon that has never been set up. Link WhatsApp and Signal and turn on SMS from its page, then Call Screen, then DONE.
- **Expect:** one page, "Set Up Photon", with WhatsApp, Signal and SMS. The first link asks how long to keep messages (1 Week, 1 Month, Everything) before the QR code, and the second doesn't. Each comes back to the page and reads "Linked". Call Screen shows once WhatsApp is linked and goes once both of Android's permissions are on. DONE opens the chat list, which asks for contacts and notifications. An updated install never sees the page.

#### SU2. Archived chats are in Settings
- **Do:** open the platform menu, then Settings › Archived Chats.
- **Expect:** the menu has only All Chats, SMS, WhatsApp and Signal. Archived Chats opens the archived chats, and Back returns to Settings.

#### LK1. Back from a linking page
- **Was:** on a new install, Back did nothing on both linking pages.
- **Do:** from the chat list, tap ALL CHATS and choose WhatsApp, then Back. The same for Signal.
- **Expect:** Back returns to the chat list each time. Before anything is linked, that list says to tap ALL CHATS to begin.

#### LK2. Signal's QR code is renewed
- **Was:** the code stopped working after 90 seconds with nothing said.
- **Do:** open Link Signal, wait two minutes, then scan. Another time, leave it eight minutes.
- **Expect:** the code changes by itself and the scan works: "linking…", then Signal's list. After about seven and a half minutes the page says "The QR code expired." with TRY AGAIN, which brings a new one. The screen stays on until then.

#### LK3. WhatsApp's QR code is renewed
- **Do:** open Link WhatsApp, wait three minutes, then scan.
- **Expect:** a new code comes by itself and the scan works. While history arrives, an empty list says "syncing" with a count, else "no messages yet".

#### LK4. Linking by pairing code
- **Was:** the code could already be dead when shown.
- **Do:** open Link WhatsApp, wait a minute, tap USE PAIRING CODE, enter the number and tap Get Code. Enter the code on the other phone.
- **Expect:** it links. Left alone, the code goes and the page says "The code expired. Tap Get Code for a new one."

#### LK5. A failed link says why
- **Do:** in airplane mode, open each linking page. Then turn airplane mode off and tap TRY AGAIN.
- **Expect:** "Couldn't reach WhatsApp." or "Couldn't reach Signal." with TRY AGAIN, and a code once back online.

#### LK7. After an unlink
- **Was:** Unlink opened a new QR code, and Back from it showed an empty list saying "pairing".
- **Do:** Settings › WhatsApp › Unlink. The same for Signal.
- **Expect:** "unlinking…", then the Set Up Photon page with that platform "Not linked" and the rest as they were. Unlinked from the other phone instead, WhatsApp's list says "not linked" with LINK DEVICE, which opens the QR code.

#### LK6. SMS alone asks for contacts
- **Do:** with nothing linked, choose SMS and allow it. Another time, refuse it.
- **Expect:** allowed, Photon then asks once for notifications and contacts, and texts show LP3 contact names. Refused, the SMS list points to Settings › About › Permissions.

### Service

#### UP1. Photon starts after an update
- **Was:** after an update nothing arrived until Photon was opened.
- **Do:** install this version over the last one and don't open Photon. Have someone send a WhatsApp or Signal message.
- **Expect:** within a minute `adb shell pidof app.photon` gives a pid, and the message is there when Photon is opened.

## Start here (v0.7.0)

1. [DI1](#di1-dictation-downloads-on-request) Dictation downloads on request.
2. [DI2](#di2-dictating-under-the-lp3-keyboard) Dictating under the LP3 keyboard.
3. [DI3](#di3-dictating-in-the-full-screen-editor) Dictating in the full-screen editor.
4. [DI4](#di4-hiding-the-keyboard-and-clearing-the-draft) Hiding the keyboard and clearing the draft.
5. [C7](#c7-a-ringing-call-has-no-back) A ringing call has no Back.
6. [U14](#u14-the-replys-x-is-full-size) The reply's X is full size.
7. [RP1](#rp1-a-voice-note-stopped-at-once) to [RP8](#rp8-dictation-says-why-it-stopped): the pre-release fixes in rc.3, RP7 (starting offline) first.
8. [CN1](#cn1-switching-between-wifi-and-mobile-data) Switching between WiFi and mobile data.
9. [CN2](#cn2-a-dead-connection-is-noticed) A dead connection is noticed.
10. [ST1](#st1-the-settings-tree) to [ST6](#st6-permissions-are-asked-when-first-needed): Settings in rc.4.

## v0.7.0

### Dictation

#### DI1. Dictation downloads on request
- **Was:** the LP3 has no speech-to-text, so Photon had no dictation.
- **Do:** Settings › Typing › Dictation. Read the page, tap English, leave the page and come back while it downloads. Then tap Off, and English again.
- **Expect:** the page says the microphone is under the LP3 keyboard and in the full-screen editor, and that the one beside the field still records voice notes. English reads "108 MB download", then "downloading… N%" rising (it carries on with the page closed), "unpacking… N%" rising, then "On"; Typing shows Dictation "English" ("Not with the system keyboard inline" with Compose: Inline and Keyboard: System). Off deletes it (Typing shows "Off", and no microphone appears anywhere). Without a network, English reads "couldn't download · tap to retry".
- `adb logcat -s Dictation` shows `Installed parakeet-tdt-110m-en` and `Removed parakeet-tdt-110m-en`. `adb shell run-as app.photon ls files/dictation/parakeet-tdt-110m-en` lists the four model files and `silero_vad.onnx`.

#### DI2. Dictating under the LP3 keyboard
- **Do:** Keyboard: Light, Compose: Inline, dictation on. Open a chat, tap the field, and tap the microphone under the keyboard (allow the microphone the first time). Say two sentences with a pause between, type a word, dictate again, then tap Stop. Also tap the thread while it listens.
- **Expect:** the keys go away while it listens, leaving the row with "listening…" beside a Stop icon. Each phrase appears at the cursor shortly after you pause, spaced from the text around it; the first starts with a capital. Stop brings the keys back and leaves what you said in the draft, ready to edit and send. Putting the keyboard away stops listening. Nothing is sent by itself. The phone doesn't get warm.
- Opening the keyboard loads the model (`Loaded parakeet-tdt-110m-en in N ms`, about 2 s). Tap the microphone at once and talk straight away: the bar says "listening · loading…", and the words you said meanwhile still arrive. A minute after the last use, `Released parakeet-tdt-110m-en`.

#### DI3. Dictating in the full-screen editor
- **Do:** Compose: Full screen, with each Keyboard setting. Open compose and tap the microphone right of Send in the bottom bar. Dictate, then tap Stop. Dictate again and press Back instead. Then press Back again.
- **Expect:** while it listens the keyboard is gone: the draft fills in under the title, which has "listening…" (then "writing it down…" after Stop) under it, with Stop in the bottom bar. Stop or Back returns to the editor with its keyboard and the words in the draft; the next Back closes the editor, keeping the draft. With dictation off there's no microphone.

#### DI4. Hiding the keyboard and clearing the draft
- **Do:** with each Compose and Keyboard setting, write a draft. Tap hide keyboard (bottom left), then bring the keyboard back (Full screen: the up arrow, or tap the draft; Inline: tap the field). Tap Clear (the bin: top right in full screen, the middle of the bar under the LP3 keyboard), then UNDO. Clear again and type a letter.
- **Expect:** hiding the keyboard shows the whole draft with Send still there. Clear empties the draft at once and UNDO puts it back as it was; once you type, UNDO goes. Clear doesn't show with an empty draft.

### Connection

#### CN1. Switching between WiFi and mobile data
- **Was:** after a switch, messages sometimes stopped going and arriving until airplane mode was toggled: the old connection looked connected but was dead. WhatsApp took 3 minutes to notice and Signal never checked.
- **Do:** with WhatsApp and Signal connected, walk out of WiFi range (or turn WiFi off) so the phone moves to mobile data, then send and receive on both. Come back to WiFi and do the same. Repeat a few times over a day.
- **Expect:** both work within a few seconds of the switch, without airplane mode.
- `adb logcat -s PhotonService SignalMessageReceiver BridgeClient GoBridge` shows `Default network validated: mobile data`, then `Network changed; replacing the WhatsApp socket` and `Replacing the Signal connection: network changed`, then `WhatsApp is connected` and `WebSocket opened`.

#### CN2. A dead connection is noticed
- **Do:** leave Photon connected on a network that stops working without dropping (WiFi whose router loses its uplink, or a weak signal), then send a message.
- **Expect:** within about a minute both platforms reconnect by themselves once there's a working network. A send that can't go shows as failed with Retry within 30 seconds, never "sending" for minutes, and never vanishes.
- Logs: `Replacing the Signal connection: keepalive unanswered after 10s`, `WhatsApp keepalive unanswered 2 times; replacing the socket`. A failed action logs `ChatScreen: Send failed in WHATSAPP chat: …`, and the bridge `Request send_message failed: …`.

### Settings and first run (rc.4)

#### ST1. The Settings tree
- **Was:** Settings had Connections, Chat, Calls and Storage, with the version as a caption.
- **Do:** open Settings. Read each row's value, then open each page: Notifications, Typing, and back. Change Messages, Calls, Call Tones, Compose, Keyboard and Scroll Dial, and leave and reopen Settings.
- **Expect:** six rows: WhatsApp, Signal, Notifications, Typing, History, About. Each has a value: the connection ("Connected", "Connecting", "Not linked", "Update needed", "Disconnected"), "Messages sound · calls vibrate", "Inline · system keyboard", "1 week" or "Everything", "Photon 0.7.0". A healthy "Connected" is grey; "Disconnected" and "Update needed" are white. Nothing flashes a default value as a page opens. Notifications has Messages, Calls, Call Tones (picking one plays it) and Call Screen. Typing has Compose, Keyboard, Dictation and Scroll Dial. Every setting kept the value it had before the update.

#### ST2. Reconnect and Unlink
- **Was:** each platform's page had Status, Phone and Device rows, Refresh Connection and Reset.
- **Do:** Settings › WhatsApp, then Settings › Signal. Read the line under the name. Tap Reconnect online, then in airplane mode. Tap Unlink and press Back on the question. On a platform that isn't linked, open its page.
- **Expect:** the line under the name is the state in lower case, and Signal's has your number ("connected · +44 7700 900123"). There are no Status, Phone or Device rows. Reconnect reads "Reconnecting…" while it works, and the state follows; if it fails, the row gives a short reason until the next tap. Unlink opens "Unlink WhatsApp" (or Signal) saying what's deleted, with UNLINK in the bottom bar; Back cancels. An unlinked platform shows "not linked" and only Link Device. ([RP3](#rp3-unlink-runs-to-the-end) covers the unlink itself, which needs a re-pair.)

#### ST3. History: Keep and Per Chat
- **Was:** Storage offered at most 30 days and 200 messages per chat.
- **Do:** Settings › History. Set Keep to Everything. Then set Keep to 1 Week and press Back on the question; pick it again and DELETE. Open Per Chat and pick No Limit, then 50 Messages. Tap Photos and Files.
- **Expect:** the page starts with a line saying what History is. With Everything, Per Chat is grey, reads "No limit" and doesn't open. Going from Everything to 1 Week asks first ("Keep 1 Week", what's deleted, DELETE), and Back keeps everything. No Limit applies at once; 50 Messages asks ("50 per Chat"). Photos and Files reads "Deleted after viewing" and does nothing. An install that had 3 or 14 days shows "3 days" or "2 weeks", with no value marked Current on the Keep page. After a DELETE, chats shrink within 5 minutes.
- With Everything, nothing is pruned by age or count: a chat keeps messages older than a week over the following days.

#### ST4. About
- **Do:** Settings › About. If Permissions shows, tap it, grant what's missing in Android's page and come back. Open Privacy and Licences and scroll each with the dial.
- **Expect:** "Photon 0.7.0" under the title. Permissions shows only while one is missing, naming them ("Contacts, microphone"), and opens Android's page for Photon; back in Photon the row has updated, and it goes once everything is granted. Granting Contacts there puts names on chats within a few seconds, and granting SMS lists the SMS chats, without restarting. Privacy and Licences are plain text pages with Back. Nothing opens a browser.

#### ST6. Permissions are asked when first needed
- **Was:** every launch asked for microphone, SMS, contacts and notifications together while any was missing.
- **Do:** on a fresh install, tap SKIP on the setup page, then link WhatsApp or Signal. Back on the chat list, answer the dialogs. Open the platform picker and choose SMS. Open a chat's title › Add Contact and save. Record a voice note. Deny one of them, restart Photon, and look at Settings › About.
- **Expect:** nothing is asked at launch. Notifications and contacts are asked together once a platform is linked and the chat list shows. SMS is asked when SMS is first chosen (or an SMS chat is opened from New message), and the SMS chats appear as soon as it's allowed. Saving a contact asks for contacts editing if it isn't allowed, and saves once it is; refusing shows "Save failed — check permissions." The microphone is asked on the first voice note, call or dictation. Nothing is asked twice by itself: a refused permission shows in Settings › About › Permissions instead.

### Pre-release fixes (rc.3)

#### RP1. A voice note stopped at once
- **Was:** Send or Cancel tapped right after starting a voice note could crash Photon.
- **Do:** in a WhatsApp or Signal chat, tap the voice-note microphone and tap Send immediately. Again with Cancel. Then record a few seconds and send.
- **Expect:** no crash. The instant ones send nothing; the real one sends.

#### RP2. Pairing WhatsApp by code *(needs a re-pair)*
- **Was:** asking for a pairing code after the QR page had opened failed, with a confusing error.
- **Do:** Settings › WhatsApp › Unlink › UNLINK, then on the pairing page choose the pairing code, enter your number, and enter the code on your phone (Linked devices › Link with phone number).
- **Expect:** a code appears and pairing completes. Offline, the page says why instead of doing nothing.

#### RP3. Unlink runs to the end
- **Was:** Back during an unlink's logout (up to 10s) could stop it half-way, and nothing showed it was working.
- **Do:** Settings › WhatsApp or Signal › Unlink › UNLINK, and press Back at once.
- **Expect:** the line under the platform's name reads "unlinking…" until it's done, with no rows; the platform ends up Not linked whether or not you left the page, and your phone no longer lists Photon.

#### RP4. History limits ask before deleting
- **Was:** the limits cycled on a tap, so one tap too many went from 30 days to 1 and deleted history.
- **Do:** Settings › History. Open Keep and pick a value that keeps more, then one that keeps less and press Back on the question, then one that keeps less and DELETE. Same for Per Chat. ([ST3](#st3-history-keep-and-per-chat) covers Everything.)
- **Expect:** each row shows its value ("1 week", "50 messages") and opens a page of values, the current one marked. Keeping more applies at once; keeping less asks first and Back keeps everything. After DELETE, within 5 minutes WhatsApp and Signal chats shrink to the limit, and their unread counts and previews still match what's left.

#### RP5. A quote follows its message
- **Was:** a reply kept showing a quoted message's old text after it was edited, deleted for everyone, or had disappeared, until the chat was reopened.
- **Do:** in a chat that's open, have someone send a message, reply to it, then have them edit it and then delete it for everyone.
- **Expect:** the quote in your reply changes with the edit, and loses the text when it's deleted.

#### RP6. Failures say so
- **Do:** in airplane mode, react to a message, retry a failed one, and delete one for everyone; send a text and a photo.
- **Expect:** "Reaction failed", "Retry failed", "Delete failed" appear briefly. The text shows as failed with Retry within 30 seconds, the photo within about 3 minutes; neither stays "sending".
- `adb logcat -s ChatScreen GoBridge` shows `Send failed in WHATSAPP chat: …` and `Request send_message failed: …`.

#### RP7. Starting offline, and slow networks
- **Was:** while offline the bridge started a new reconnect loop every 15 seconds, so its backoff never applied.
- **Do:** restart the phone in airplane mode, open Photon, wait a minute, then turn airplane mode off. Also make a WhatsApp call (its media library was updated).
- **Expect:** WhatsApp connects within about a minute of the network returning (Settings shows WhatsApp as Connected), and the call connects with audio both ways.
- `adb logcat -s GoBridge` shows `retrying in 5s`, then 10s, up to 1m, with no pile of `Error reconnecting` lines. No phone numbers appear in full in the bridge's lines (`…1234@s.whatsapp.net`).

#### RP8. Dictation says why it stopped
- **Do:** Compose: Inline, Keyboard: Light. Deny the microphone when dictation first asks (or revoke it in Android's app settings) and tap the microphone.
- **Expect:** the bar under the keyboard reads "microphone not allowed" until tapped; nothing looks like it's listening.

### From v0.6.1-rc.1

#### WhatsApp calls

##### C7. A ringing call has no Back
- **Was:** Back on the ringing page hid it while the call rang on, with nothing on screen to answer it.
- **Do:** have someone call your WhatsApp number. Look at the ringing page's top bar, and press the phone's back key if it has one.
- **Expect:** no Back: only the caller's name on top, and DECLINE and ANSWER below. The back key does nothing.

#### Layout

##### U14. The reply's X is full size
- **Was:** the X that cancels a reply was 1.5 units, smaller than every other button and a small tap target.
- **Do:** in a chat, swipe a message right to reply.
- **Expect:** the X at the right of the "Replying to …" line is drawn at the size of the bar's icons, and one tap cancels the reply. The line still fits above the input without crowding it.

## Earlier fixes

Checks from before 0.7.0 that nobody has confirmed on an LP3 yet, by the release that made them. Each release keeps the Start here list it shipped with.

Their steps use the names of their time. Since 0.7.0:

| Then | Now |
|---|---|
| Settings › Connections › WhatsApp or Signal | Settings › WhatsApp, Settings › Signal |
| Reset (confirm with RESET) | Unlink (confirm with UNLINK) |
| Refresh Connection | Reconnect |
| Settings › Storage | Settings › History |
| Settings › Chat | Settings › Typing |
| Settings › Calls | Settings › Notifications |

[ST1](#st1-the-settings-tree) to [ST3](#st3-history-keep-and-per-chat) replace the Settings parts of [U9](#u9-settings), [A5](#a5-reset-each-platform), [A7](#a7-reset-asks-first-and-whatsapp-reset-logs-out), [W8](#w8-retention-survives-restarts) and [S8](#s8-retention): run the new ones, and use the old ones only for what they check beyond the menus (the logout, the wipe, the prune).

### v0.6.0

#### Signal

##### S17. Signal group members follow the group
- **Was:** Photon kept everyone it had ever seen in a Signal group as a member, so messages kept going to people who had left or been removed, and the info page listed them.
- **Do:** install over an older build and connect. In a Signal group, from the primary, remove someone (or have someone leave) and make someone an admin. Without any message arriving, send a message from Photon. Then open the group's info page.
- **Expect:**
  - After the upgrade, connect upkeep refetches every group once (`Refreshing metadata for N Signal group(s)`, then `Resolved group …: <title> (N members, revision R)` for each).
  - The send fetches the group first (`Resolved group …` just before it) and goes to the current members only: the person removed doesn't get it (`Group send had failures` doesn't name them as unregistered or failed).
  - The info page lists the current members, the new admin marked "admin", you last. Someone who left and had written in the group still has their name on their old messages.
  - `adb shell "run-as app.photon sqlite3 databases/signal_messages.db \"SELECT jid, role FROM participants WHERE conversation_jid = '<group>'\""` matches the group's members on the primary.

### Start here (v0.5.0-rc.4)

1. [W11](#w11-linking-whatsapp-shows-a-qr-code-again) Link WhatsApp: rc.3's WhatsApp version is refused, so this is the first check.
2. [W12](#w12-an-outdated-photon-says-so) Read the update notice's wording (only seen when WhatsApp refuses a version).

### Start here (v0.5.0-rc.3)

rc.3 supersedes rc.2, whose APK still declared the SDK's unused CAMERA permission.

1. [AT5](#at5-the-release-apk-does-not-declare-camera-access) Check the release APK's permission cleanup.
2. [AT4](#at4-only-photos-and-files-are-offered) Check the two-icon attachment sheet and Photos/Files sending on rc.3.

### Start here (v0.5.0-rc.2)

1. [AT4](#at4-only-photos-and-files-are-offered) Upgrade in place, check the two-icon attachment sheet in both compose styles, and send through Photos and Files.
2. [AT2](#at2-photos-and-files-send) Check photo, video and document sending, including cancelling each picker.

The broader [v0.5.0-rc.1 checks](#start-here-v050-rc1) remain pending. Passing automated tests does not confirm these LP3 checks.

### Start here (v0.5.0-rc.1)

These cover the riskiest and most important changes in v0.5.0-rc.1. Run them first, in this order. The v0.4.0 checks still await confirmation too, with their own Start here lists for [rc.2](#start-here-v040-rc2) and [rc.1](#start-here-v040-rc1).

Use **throwaway chats** for anything with disappearing messages: a timer deletes messages on every device in the chat. Send only to yourself or a willing contact.

1. [A8](#a8-upgrade-in-place-over-v040) Upgrade in place over v0.4.0: migrations, and unread counts, mutes, names, document names and archive state survive
2. [T1](#t1-signal-a-timer-set-without-a-version-stays-on) Signal: a timer set without a version stays on when Photon sends
3. [T2](#t2-whatsapp-timers-in-both-directions) and [T3](#t3-signal-timers-in-both-directions) Disappearing timers in both directions, on each platform
4. [T4](#t4-signal-an-incoming-messages-clock-starts-when-its-read) Signal: an incoming message's clock starts only when it's read
5. [V1](#v1-view-once-media) View-once media from each platform
6. [N6](#n6-messages-and-calls) The Messages and Calls settings, insistent ringing and Signal group calls
7. [AR1](#ar1-archived-chats-follow-the-phone) Archived chats follow the phone

### v0.5.0-rc.4

#### WhatsApp

##### W11. Linking WhatsApp shows a QR code again
- **Was:** from about 5 December 2026, WhatsApp refused rc.3's WhatsApp version (`Client outdated (405)` in `adb logcat -s GoBridge`), so Link WhatsApp waited for a QR code forever and a linked session couldn't connect.
- **Do:** upgrade to rc.4, then Settings › Connections › WhatsApp and link. Also try USE PAIRING CODE.
- **Expect:** a QR code appears within a few seconds, scanning it links, and history syncs. Logcat shows no `Client outdated`.

##### W12. An outdated Photon says so
- **Do:** only testable when WhatsApp refuses a version again. Watch for `Adopted WhatsApp Web version` or `WhatsApp refused client version` in `adb logcat -s GoBridge`.
- **Expect:** the bridge first retries as WhatsApp Web's current version, and usually connects. If WhatsApp still refuses it: Link WhatsApp says "WhatsApp no longer accepts this version of Photon. Update Photon, then try again." A linked session shows "Update needed" in Settings › Connections, "update needed" on an empty WhatsApp list, and posts a "WhatsApp disconnected" notification (Calls channel, else Messages; none if both are Off), which clears once WhatsApp connects. An unscanned QR code that runs out says "The QR code expired. Go back and try again."

### v0.5.0-rc.3

#### Attachments

##### AT5. The release APK does not declare camera access
- **Was:** rc.2 removed Photon's camera request, but sdk-ui's manifest still added CAMERA to the APK.
- **Do:** inspect `photon-0.5.0-rc.3.apk` with `aapt2 dump permissions`, then upgrade in place and repeat AT4.
- **Expect:** CAMERA is absent from the APK's requested permissions. The release workflow's Verify release APK step passes before publication. Photos and Files work without a camera permission prompt.

### v0.5.0-rc.2

#### Attachments

##### AT4. Only Photos and Files are offered
- **Was:** confirming a photo in a camera app could return to the chat without sending or showing an error.
- **Do:** install the v0.5.0-rc.3 APK over rc.1 or rc.2 with `adb install -r`; chats and linked accounts should remain intact. Open + in WhatsApp and Signal in both compose styles; inspect the full page and close with Back and the down chevron. Check a long chat title too. Send an existing photo with Photos and a document with Files; cancel each picker once. Quit and reopen Photon and check the sheet again.
- **Expect:** only the two centred Photos and Files icons appear, with the usual top and bottom controls. No camera permission is requested and no camera app opens. Picked items send as before; cancellation sends nothing.

### v0.5.0-rc.1

Settings › Chat › Notifications is now Messages, so the v0.4.0 checks that cycle Notifications (N5, U1, U9) mean the Messages row. Received Signal documents now show their names, so AT3's caveat no longer holds (A8 and U12 check them).

#### Install & App

##### A8. Upgrade in place over v0.4.0
- **Do:** with v0.4.0 installed and WhatsApp and Signal linked, run `adb install -r` with the rc.1 APK and open Photon, watching logcat (see Tools). Keep the primary phones online for a few minutes. Afterwards, open both databases (see Tools) and Settings › Chat.
- **Expect:**
  - No re-pair is needed. Every chat, unread badge, mute and name is as it was.
  - `GoBridge` logs `Applied message DB migration 4`, `5`, `6` and `7`, once each and on the first start only. Along the way it logs `Backfilled disappearing timers for N chats`, `Marked N stored messages view-once`, `Gave N stored places their name and map link` and `Backfilled archive state for N chats`. `PRAGMA user_version;` on `messages.db` returns 7.
  - `PRAGMA user_version;` on `signal_messages.db` returns 8. If you had received Signal documents, `SignalRepository` logs `Named N received documents from their pointers`, and they show `[ document: <name> ]`.
  - On the next Signal connect, `SignalMessageReceiver` logs `Refreshing metadata for N Signal group(s)` (each group once, for its timer), and a `Storage manifest v…: read R chat records, … A archived` line that reads every chat record again, without a new keys request.
  - Once that read and the WhatsApp backfill are done, chats archived on the phone leave the list for the Archived page (AR1). WhatsApp view-once media stored before the upgrade is now a view-once placeholder, and its files are gone.
  - Settings › Chat shows Messages with your old Notifications value, and Calls with the same value.
- **Caveats:** the Signal re-read uses the storage key Photon got in 0.4.0. If it never got one, logcat shows `Requested keys sync from primary` and the read waits for the primary to come online. Going back to v0.4.0 breaks Signal, because it can't open a v8 database.

#### Disappearing messages

Throwaway chats only, with yourself or a willing contact.

##### T1. Signal: a timer set without a version stays on
- **Was:** in a 1:1 chat whose timer an older client had set (timer version 1), a message from Photon turned disappearing messages off for both people.
- **Do:** in a Signal DM, set a timer from an older Signal client, or anything that sends no timer version. Wait for Photon to show the change. Then send a text from Photon.
- **Expect:**
  - Photon shows the line `Disappearing messages · <timer>`, and the chat's title has `disappearing · <timer>` under it.
  - After Photon's send the timer is still on, on both phones. No "off" line appears anywhere.
  - Photon's message shows the timer on the other phone and disappears for the other person when it runs out.

##### T2. WhatsApp timers in both directions
- **Do:** in a DM and in a group, turn on 24 hours from the phone. From Photon send a text and a photo, then a text in airplane mode that fails, and retry it. Have the other person send a message and react to one. After 24 hours, turn the timer off from the phone and send again from Photon.
- **Expect:**
  - Each chat gets the line `Disappearing messages · 1 day` and the title line `disappearing · 1 day`. `GoBridge` logs `Disappearing timer of <chat> is now 86400s`.
  - The phone treats Photon's text, photo and retried text as disappearing messages.
  - 24 hours after each message was sent, it goes from Photon and the phone, with its reactions and any downloaded media, within a minute of its time. `GoBridge` logs `Deleting N disappeared messages`. An unread one takes its notification and badge with it.
  - Turning the timer off adds `Disappearing messages off`, the title line goes, and new messages stay.
- **Caveats:** status updates, broadcasts and channels never have a timer.

##### T3. Signal timers in both directions
- **Do:** in a DM and in a group, turn on 30 seconds from the phone, then 1 week. From Photon send a text and a photo after each change. Read the other person's messages. Then turn the timer off and send again.
- **Expect:**
  - Each change adds its line (`Disappearing messages · 30 seconds`, `… · 1 week`) and updates the title line. In the group the line appears once Photon has fetched the group's new state.
  - Photon's messages show the timer on the phone. At 30 seconds they go from Photon 30 seconds after sending, and from the other phone 30 seconds after it reads them. `SignalMessageReceiver` logs `Disappearing messages: deleted N (and M media files)`.
  - A message sent right after a group timer change carries the new timer.
  - Turning the timer off adds `Disappearing messages off`, the title line goes, and new messages stay.

##### T4. Signal: an incoming message's clock starts when it's read
- **Do:** with a 30-second timer in a DM, have the other person send a message while Photon is in the background, and leave it unread for over a minute. Then open the chat in Photon. Have them send another and read it on the primary instead. Finally, read one in Photon, then turn the LP3's screen off for a minute.
- **Expect:**
  - The unread message stays, with its badge and notification, for as long as it's unread.
  - Opened in Photon, it goes about 30 seconds later, and its notification goes.
  - Read on the primary (`Sync message kinds: read[1]`), it goes about 30 seconds later.
  - With the screen off past its time, it's gone as soon as the screen comes back on.

##### T5. Signal: a timer Photon hasn't learned yet
- **Do:** straight after the upgrade (A8), pick a DM that has a timer on the phone and no messages since. Send a message from Photon. Then have the other person send one, and send again from Photon. For another such DM, force-stop and reopen Photon to get a contact sync (`Sync message kinds: contacts`) before sending.
- **Expect:**
  - Before Photon learns the timer, the title has no disappearing line, and Photon's first message goes without a timer. The chat's timer stays on on both phones, and that message doesn't disappear (see README Limitations).
  - The other person's message teaches Photon the timer without adding a line, and the title line appears. Photon's next message disappears on both sides.
  - After the contact sync, the second DM's title shows its timer, and Photon's first send there disappears.

#### View-once and placeholders

##### V1. View-once media
- **Was:** WhatsApp dropped view-once media without a trace, and Signal kept it as an ordinary photo you could save.
- **Do:** from the other phone, send a view-once photo, then a view-once video, on WhatsApp and on Signal. Tap and long-press each. Open the Signal one on the primary.
- **Expect:**
  - Each reads `[ view-once photo · open on your phone ]` (or `video`), faint. It counts as unread and notifies as "view-once photo".
  - Tapping does nothing, and long-press offers only Delete. Nothing downloads: no thumbnail, no viewer, no Save.
  - `GoBridge` logs `Message <id> in <chat> couldn't be decrypted (unavailable=true, type "view_once"); stored as view_once`.
  - Opening it on the primary clears the Signal row's badge and notification (`Sync message kinds: viewOnceOpen`).
- **Caveats:** Signal view-once media received before 0.5.0 stays an ordinary photo.

##### V2. A WhatsApp message the phone resends replaces its placeholder
- **Do:** when a `[ waiting for this message · open on your phone ]` row appears (a message this device couldn't decrypt, common after a re-pair or when a contact reinstalls), leave the phone online and wait. Long-press the row while it's there.
- **Expect:**
  - `GoBridge` logs `Message <id> in <chat> couldn't be decrypted (…); stored as unavailable`. The row counts as unread, notifies as "waiting for this message", and offers only Delete.
  - When the phone resends it, the row becomes the real message in the same place. A notification still showing it changes to the real text without alerting again.
  - In a group, only the original sender's copy replaces it. A resend with nothing to show (a reaction, say) removes the placeholder.
- **Caveats:** this can't be triggered on demand. Check it when one comes up.

#### Signal messages

##### S14. Several photos, a poll, a shared contact and a long message
- **Was:** Signal kept only a message's first attachment, and dropped polls and shared contacts.
- **Do:** from the other phone, send three photos with a caption in one message, a poll, a shared contact, and a text over 2,000 characters.
- **Expect:**
  - Three photo rows, with the caption on the first (`[ image ] <caption>`). The badge goes up by 3 but there's one notification. Each photo opens when tapped.
  - The poll is one row: `Poll: <question>` and a `• <option>` line per option. Votes don't show.
  - The contact reads `[ contact: <Name> · <number> ]`.
  - The long text is one row, cut short, with no extra document row.

##### S15. Edits
- **Was:** Signal edits were dropped, so the old text stayed.
- **Do:** have the other person send a message, edit it, then edit it again. React to it from their phone after the second edit, and reply to it in Photon. Then edit a message on the primary that you sent from there.
- **Expect:**
  - Each edit replaces the text in place. The message keeps its position, read state and disappearing clock. An unread one's notification updates without alerting again.
  - The reaction lands on the edited message, and the reply quotes it.
  - The primary's edit shows in Photon (`Sync message kinds: sent,sentEdit`).
- **Caveats:** Photon can't send edits itself.

##### S16. A reply on the primary reads only what came before it
- **Was:** any sent transcript from the primary marked the whole chat read, including messages that arrived after it, and so did transcripts with nothing to show.
- **Do:**
  1. In a DM, have the other person send message A, and let it reach the primary and Photon. Turn on the primary's airplane mode and reply to A there, so the reply waits. Have them send B, and let Photon show it. Turn the primary's airplane mode off so the reply goes.
  2. Have them send C, then vote in a poll in that chat on the primary (S14's, for example) without replying.
- **Expect:**
  1. A turns read with your reply (its disappearing clock starts, if the chat has a timer). B stays unread, with its notification.
  2. C stays unread.

#### Thread and media

##### U11. Locations
- **Was:** WhatsApp locations read `[ location ]`, with no way to open them.
- **Do:** from the other phone, share a named place, your current location and a live location on WhatsApp. Tap each.
- **Expect:**
  - A named place reads `Location · <name or address>`, with its coordinates beneath (`51.5007, -0.1246`). A location without a name reads `Location`. A live location reads `Location · Live location` (or its caption), at its starting point.
  - A tap opens Organic Maps at the point, labelled with the place's name.
  - Locations stored before the upgrade read the same (A8).
- **Caveats:** WhatsApp only. Live locations don't update (see README Limitations).

##### U12. Saving documents
- **Was:** Save used Photon's download name, and Office files were saved as `.bin`.
- **Do:** receive a `.docx`, an `.odt` and an `.epub` on WhatsApp and on Signal. Open each and tap Save. Then save a received photo and video.
- **Expect:**
  - The thread shows `[ document: <name> ]`, and the viewer reads `Downloaded: <name>`.
  - The documents land in Download/Photon under their real names, with one extension (no `.docx.docx`, no `.bin`).
  - The photo lands in Pictures/Photon and the video in Movies/Photon, under Photon's own name with the right extension.

##### U13. The disappearing line under a long title
- **Do:** open a chat with a very long name and a timer on.
- **Expect:** the name ends in `…` with `disappearing · <timer>` in small lower case under it, both clear of the Back icon. Tapping a DM's title still opens the contact editor.

#### Notifications

##### N6. Messages and Calls
- **Was:** one Notifications setting covered messages and calls, so turning messages off silenced calls too.
- **Do:** in Settings › Chat, set Messages to Off and Calls to Vibrate. Receive a WhatsApp and a Signal message. Have someone call on WhatsApp and on Signal: let one ring out, and hang up another after 10 seconds. Have someone start a Signal group call in a group, and another in a muted group. Then try Calls at Silent and Off.
- **Expect:**
  - The rows read Messages and Calls, each cycling Sound, Vibrate, Silent and Off. Changing Messages doesn't move Calls.
  - Messages: nothing is posted, with no sound or buzz.
  - Calls: each ringing call shows heads-up and buzzes again and again until the caller hangs up or 60 seconds pass. A missed call then buzzes once.
  - The group call posts `<Name> started a group call` once, buzzing once. The muted group posts nothing.
  - At Silent a call shows heads-up with no sound or buzz. At Off nothing is posted.
  - Android's notification settings for Photon list "Calls", "Calls (vibrate)" and "Calls (silent)" beside the Messages channels.
- **Caveats:** Calls at Sound uses the default notification sound, not a ringtone. A group-call start that reaches Photon more than about 2 minutes late is recorded without alerting (`… arrived late; recorded without alerting`).

##### N7. Ringing on LightOS
- **Do:** with Calls at Sound, then Vibrate, take a WhatsApp call with the LP3 locked, then with Photon open.
- **Expect:** report what LightOS does: whether the sound or buzz repeats, whether it stops when the call ends, and whether the call shows heads-up.
- **Caveats:** this is an observation. LightOS may treat insistent and heads-up notifications its own way.

#### Archived chats

##### AR1. Archived chats follow the phone
- **Do:**
  1. On the phone, archive a WhatsApp DM and a Signal DM, then unarchive one of them.
  2. Open Settings › Archived Chats. Open a chat and go back, then press Back on the Archived page.
  3. With WhatsApp's "Keep chats archived" off, have someone message the archived WhatsApp chat. Turn the setting on and repeat.
  4. On Signal, have someone message an archived chat. Then mute another archived chat, with "Keep muted chats archived" on, and have them message it.
- **Expect:**
  1. Within seconds archived chats leave All Chats and their platform's list, and an unarchived one comes back. WhatsApp logs `Chat <chat> archived=true`; Signal logs a `Storage manifest v…` line counting it archived.
  2. The page lists archived chats from every platform, with platform icons, under Back and an "Archived" title (or "no archived chats"). Back returns to Settings.
  3. With the setting off, the message brings the chat back (`Chat <chat> unarchived by a new message`). With it on, the chat stays archived, but still counts unread and notifies.
  4. The unmuted Signal chat comes back. The muted one stays archived and silent.
- **Caveats:** Photon can't archive or unarchive a chat itself. WhatsApp's "Keep chats archived" counts as on until WhatsApp syncs it.

### v0.4.0-rc.2

#### Start here (v0.4.0-rc.2)

These cover the riskiest and most important changes in v0.4.0-rc.2. Run them after the v0.5.0-rc.1 list, in this order. The rc.1 checks still await confirmation too, with their own [Start here](#start-here-v040-rc1) list at the top of the rc.1 section.

1. [W9](#w9-re-pairing-recovers-history) and [W10](#w10-first-messages-to-and-from-someone-new) Re-pair WhatsApp to recover history, then check that first messages to and from someone new appear
2. [U6](#u6-lightos-layout-parity) LightOS layout parity: scroll bar, text size and margins, side by side with LightOS Messages and Settings
3. [NM1](#nm1-the-to-field-and-the-keyboard)–[NM4](#nm4-a-new-chat-on-each-platform) New message
4. [AT1](#at1-the-attachment-sheet) and [AT2](#at2-photos-and-files-send) The attachment sheet and pickers
5. [M1](#m1-what-a-long-press-offers) and [M2](#m2-the-action-pages) The long-press menu

#### WhatsApp

##### W9. Re-pairing recovers history
- **Was:** since June (v0.3.0), history sync at pairing stored empty chat rows and no messages, so a re-pair left chats missing or empty.
- **Do:** after installing rc.2, go to Settings → Connections → WhatsApp → Reset, confirm with RESET, then link again. Watch `adb logcat -s GoBridge | grep -E "History sync|Failed to store history"` until the list stops showing "syncing".
- **Expect:**
  - Logcat shows `History sync complete: N conversations, M messages` with M above 0, and no `Failed to store history for …`.
  - Your chats come back with their recent messages, within Settings › Storage (default 50 per chat, 7 days). Opening one shows its messages.
  - `SELECT COUNT(DISTINCT conversation_jid), COUNT(*) FROM messages;` on `messages.db` (see Tools) shows the chats and messages restored.
- **Caveats:** Reset clears Photon's WhatsApp messages before the re-sync. History only covers what WhatsApp sends at pairing, so this is the one way to recover chats lost since June.

##### W10. First messages to and from someone new
- **Was:** since June (v0.3.0), the first message of every new WhatsApp chat was dropped. A first send to someone new went out but never showed, a first message from someone new never appeared, and a missed call from a new number left no row.
- **Do:** with numbers that have never had a WhatsApp chat with you in Photon (yours, or a willing contact's):
  1. Start a chat from New message (NM4) and send one message.
  2. Have someone new message you first.
  3. Have a new number call you and let it ring out.
- **Expect:**
  1. The message shows as sent, and the chat is listed under their name.
  2. Their message appears in a new chat, with a notification.
  3. The new chat has a `Missed voice call` row.

  `GoBridge` never logs `Failed to store message`, `Failed to record call` or `FOREIGN KEY constraint failed`.
- **Caveats:** send only to yourself or a willing contact.

#### LightOS layout

##### U6. LightOS layout parity
- **Was:** on rc.1 the chat list's scroll bar sat too far from the screen's edge, with a gap between the times and the bar, and text was smaller than LightOS's.
- **Do:** compare Photon's chat list and Settings side by side with LightOS Messages and Settings. Scroll a long chat list and a long menu. For exact positions, take a screenshot of each (`adb shell screencap -p /data/local/tmp/s.png && adb pull /data/local/tmp/s.png && adb shell rm /data/local/tmp/s.png`) and measure it at 1080px wide.
- **Expect:**
  - Chat names and menu labels are the same size as LightOS Messages names and Settings items (56–59px cap height).
  - Content starts and ends at LightOS's margins, x 80 and x 1000.
  - The scroll bar is at the right edge, in the margin (track at about x 1040), as in LightOS Settings.
  - Times end at the right margin in one column, with only the margin between them and the bar. Unread counts sit just before the times.
  - Chat-list rows are 160px apart, as in LightOS Messages. Menu rows are 200px apart, as in LightOS Settings.
  - The main list starts below an empty top-bar height, as LightOS Messages does.

##### U7. Chat list bottom bar and the platform picker
- **Was:** the list had a top bar whose title opened the picker, with Settings at the top right. The picker had no Back and blocked the system's.
- **Do:** on the main list, tap each bottom-bar item in turn. In the picker, press its Back, then the system Back, then pick each platform. Look at a list while Photon starts, and an empty one.
- **Expect:**
  - There's no top bar. The bottom bar holds Settings (left), the filter (centre: ALL CHATS, SMS, WHATSAPP or SIGNAL) and New message (right), and stays put while the list scrolls.
  - The filter opens the picker, titled "Chats", with Back at the top left. Either Back returns to the list unchanged. Picking a platform lists its chats and shows its name in the bar.
  - While loading, the list shows nothing. An empty list reads "no messages" (Signal: "no messages yet"; WhatsApp: "connecting", "syncing" or "no messages yet"), in lower case, and the bar stays.

##### U8. Chat-list rows
- **Was:** a muted chat's mark sat between its count and its time, so its count stood further left than other rows'.
- **Do:** look at a list with unread chats, a muted chat with unread messages, and a chat with a very long name, in All Chats and in one platform.
- **Expect:**
  - Each row ends with the muted mark, the count and the time, in that order. Times form one column at the right margin, and counts line up beside them, muted or not.
  - Names are in the large LightOS size and end in `…` before the mark, count and time.
  - Only All Chats rows start with a platform icon.

##### U9. Settings
- **Was:** labels were in ALL CAPS and a size smaller than LightOS's, with values in capitals. Settings › Chat and Storage showed defaults (Sound, On, 50, 7 days) for a moment before the stored values.
- **Do:** open Settings and each page under it. Cycle Notifications, Compose and Keyboard in Settings › Chat. Turn the dial on a menu. Enter a phone number on WhatsApp's pairing-code screen (during W9).
- **Expect:**
  - Labels are in Title Case ("Scroll Dial", "Messages per Chat", "Refresh Connection"), with values beneath in sentence case ("Full screen", "Not linked", "Connected").
  - Rows are 5 grid units (200px) apart, starting straight under the top bar.
  - Chat and Storage show their rows only once the stored values load. No default flashes first.
  - Notifications, Compose and Keyboard still cycle and take effect (N5, U2, U3).
  - The dial moves a menu by whole rows.
  - The version line reads `Photon <version>`.
  - On the pairing-code screen, Get Code is a menu row, faint until a number is entered.

##### U10. Media viewer
- **Was:** Save was a SAVE TO DEVICE button in a bottom bar, confirmed by a toast, and tapping anywhere closed the viewer.
- **Do:** open a received photo, tap Save, then tap the photo, then press Back. Do the same with a video.
- **Expect:**
  - While it downloads, the page reads "downloading…".
  - Save is a download-arrow icon at the top right. Tapped, it turns into the "downloaded" arrow and stops responding, with no toast. The photo is in the phone's Pictures (a video in Movies).
  - There's no bottom bar. Tapping the media does nothing. Only Back, at the top left or the system's, closes the viewer.

#### New message

Send only to yourself or a willing contact.

##### NM1. The To field and the keyboard
- **Do:** with Keyboard: System, tap New message (bottom right of the chat list). Type part of a name, press Enter, then tap the field. Tap the keypad button, type digits, then tap ABC. Turn the dial. Press Back twice. Repeat with Keyboard: Light.
- **Expect:**
  1. The page opens with Back and "New message" in the top bar, and the keyboard is already up: the installed keyboard (System), or the LP3 keyboard docked above the bottom bar (Light). The empty field reads "Name or number".
  2. Matches change with every key. Enter puts the keyboard away and the matches stay. Tapping the field brings the keyboard back.
  3. The keypad button switches to number entry in both modes (the phone keypad, or the LP3 keyboard's number layer). ABC switches back.
  4. The dial scrolls the matches, putting the keyboard away first.
  5. The first Back puts the keyboard away. The next returns to the chat list.
  6. Nothing typed shows no matches. Text that matches nothing reads "no matches".

##### NM2. Finding people and groups
- **Do:** search for a contact by the start of their first name, by a later word of their name, and with different case or without accents ("zoe" for "Zoë"). Search for 3 or more digits of a number in national form ("07700") and in international form ("+44 7700"). Type a whole number nobody has. Search for a group. Pick a person whose chats are all on one platform, then a group.
- **Expect:**
  - Names match ignoring case and accents. Names that start with the query come first, then a later word, then anywhere, and within each the most recent chats first.
  - Digits find people by any of their numbers, written either way, with the matched number under the name.
  - A whole number gets a "Send to +44 …" row at the top.
  - People come before groups. An LP3 contact and their chats on each platform are one row, with the platforms under the name ("WhatsApp · SMS"). Groups read "WhatsApp group" or "Signal group".
  - A person whose chats are all on one platform opens that chat at once. A group opens.
  - The chat opens in New message's place, so Back from it returns to the chat list.

##### NM3. Send via
- **Do:** pick a person with chats on two platforms, then a contact with no chats. Turn airplane mode on and pick a contact with no WhatsApp chat. Pick someone Signal doesn't know.
- **Expect:**
  - A "Send via" page titled with the person lists WhatsApp, Signal and SMS. Each has a detail line: "existing chat", "new chat" (with the number, when they have more than one), or, greyed, why not: "not on WhatsApp", "not known to Signal", "WhatsApp disconnected" or "couldn't check WhatsApp". A row reads "checking…" while its platform answers.
  - In airplane mode, WhatsApp reads "WhatsApp disconnected". An existing WhatsApp chat still reads "existing chat".
  - Greyed rows don't respond. Back returns to the search with the query and matches kept.

##### NM4. A new chat on each platform
- **Do:** on each of WhatsApp, Signal and SMS, start a chat with someone you have no chat with there, through Send via → "new chat" (or "Send to" a typed number). Send one message, then press Back.
- **Expect:**
  - Before the first message, the chat is titled with the LP3 contact's name, or the formatted number. On Signal, a contact-sync or profile name can stand in for the LP3 name.
  - The message sends and arrives.
  - Back returns to the chat list, where the new chat is listed under the same name.
- **Caveats:** Signal only offers people it already knows (see README Limitations). The WhatsApp chat is also W10's first check, and the Signal one S12's.

#### Attachments

##### AT1. The attachment sheet
- **Was:** attach (+) opened the document picker straight away, for photos and videos only.
- **Do:** in a WhatsApp chat and a Signal chat, with Compose: Inline and then Full screen, tap +. Close it with the down chevron, then with the Back icon, then with the system Back. Then open an SMS chat.
- **Expect:**
  - A full page opens with Back and the chat's title in the top bar, unlabelled Photos and Files icons in a row in the lower part of the page, and a down chevron in the bottom bar.
  - Only Photos and Files are offered; there is no Camera action.
  - Each way of closing returns to the thread, with the keyboard down.
  - The mic stays where it was, with the same icon in both styles: inline `[+] [field] [mic]` (send once there's text), full screen `[+] [mic] [compose]`.
  - SMS chats have no +.

##### AT2. Photos and Files send
- **Do:**
  1. Tap Photos and pick a photo, then a video.
  2. Tap Files and pick a PDF. Look for an audio file in the picker.
- **Expect:**
  1. Android's photo picker opens, and both send and arrive.
  2. The document picker opens, and the PDF arrives on the other phone as a document. Audio files can't be picked.
- **Caveats:** the file name the recipient sees is AT3's check.

##### AT3. Sent documents keep their file name
- **Was:** a picked document went out without its own name: with none on WhatsApp, and as Photon's staged copy (`send_media_<time>.pdf`) on Signal. The thread showed a bare `[ document ]`.
- **Do:** in a WhatsApp chat with yourself or a willing contact, tap +, then Files, and send a PDF with a recognisable name. Do the same in a Signal chat. Then send another in airplane mode, let it fail, turn airplane mode off and tap `failed · tap to retry`.
- **Expect:**
  - Photon's thread shows `[ document: <name> ]`, with no caption.
  - The other phone receives the document under its real file name, on WhatsApp and on Signal.
  - The retried document keeps its name, in Photon and on the other phone.
- **Caveats:** a received Signal document still shows no name.

#### Message actions

##### M1. What a long-press offers
- **Was:** long-press opened one page with the emoji and Delete side by side, and offered reactions on your own messages.
- **Do:** in a WhatsApp chat and a Signal chat, long-press an incoming message, one of your sent messages, a failed one (send in airplane mode), a call row and a `[ deleted ]` message, and swipe right on each. In an SMS chat, long-press a sent message, a received one and a failed one.
- **Expect:** a full-screen menu with Back and a one-line preview of the message in the top bar, and large rows without dividers:
  - Incoming: Reply, React, Delete.
  - Your sent message: Reply, Delete, Delete for Everyone. Never React.
  - Failed: Retry, Delete.
  - Call row or deleted message: Delete.
  - SMS: sent and received messages have no long-press and don't buzz. A failed one offers Retry.

  Swipe-to-reply works on exactly the messages that offer Reply. Opening the menu puts the keyboard away, and turning the dial doesn't move the thread behind it.

##### M2. The action pages
- **Do:** from the menu, try each action: Reply; React, then an emoji; Delete; Delete for Everyone, then Back on its page; Delete for Everyone again, then DELETE. Press Back on the menu and on the React page.
- **Expect:**
  - Reply returns to the thread with the quote ready. With Compose: Full screen, it opens the editor with the quote.
  - React opens a page of emoji. Picking one returns to the thread with the reaction shown, on the other phone too.
  - Delete removes the message at once, in Photon only. It stays on the primary (see README Limitations).
  - Delete for Everyone opens a page that says what it does, with DELETE in the bottom bar. Back there leaves the message alone. DELETE removes it here and on the other phone.
  - Back on any page returns to the thread.

#### Signal

##### S12. A first DM starts its conversation
- **Was:** a first DM to someone Photon knew only from contact sync stored the message but no conversation, so the chat wasn't listed and vanished on leaving it.
- **Do:** from New message, start a Signal chat with someone known from contact sync who has no chat yet, send one message and go back (NM4). Then do the same with another such person in airplane mode, so the send fails.
- **Expect:** both chats are listed after you leave them. The failed one shows `failed · tap to retry`, and the retry sends it.

##### S13. The safety-number review page
- **Was:** the review was a Material dialog with ACCEPT CHANGE and CANCEL buttons.
- **Do:** when a contact's safety number changes (they reinstall Signal, for example), open their chat and tap the notice under the top bar ("Review" is underlined). Press Back. Open it again and tap ACCEPT CHANGE.
- **Expect:**
  - A full-screen page titled "Safety Number", with Back at the top left, the explanation, and ACCEPT CHANGE in the bottom bar.
  - It appears and goes without animation, with nothing showing behind it.
  - Its top and bottom bars sit where they do on other pages, clear of the status bar and the navigation area.
  - Back returns to the chat with the notice still there. Accepting removes the notice and allows sending.
- **Caveats:** needs a contact whose safety number has changed. Check it when one comes up.

#### App

##### A7. Reset asks first, and WhatsApp Reset logs out
- **Was:** Reset cleared a platform at once, with no confirmation. WhatsApp Reset deleted its session without telling WhatsApp, so the phone kept listing Photon under Linked devices and the slot stayed taken.
- **Do:** go to Settings → Connections → WhatsApp → Reset, then press Back. Tap Reset again and press the system Back. Tap Reset a third time and tap RESET. Afterwards, open Linked devices in WhatsApp on your phone. Then do the same for Signal. Watch `adb logcat -s PhotonService`.
- **Expect:**
  1. Reset opens a page titled "Reset WhatsApp" (or "Reset Signal") that says what it deletes, with RESET in the bottom bar. Either Back returns to the platform's page with nothing cleared.
  2. RESET opens the pairing screen.
  3. After the WhatsApp reset, your phone's Linked devices no longer lists Photon. Logcat shows no `WhatsApp logout before reset failed`. The Signal reset unlinks Photon from the primary too, as before.
- **Caveats:** the WhatsApp logout is best effort. If WhatsApp is offline or doesn't answer within 10s, Photon logs `WhatsApp logout before reset failed (…)` and resets anyway, and the phone may still list Photon until you remove it there. This check can be done alongside W9 and A5.

### v0.4.0-rc.1

#### Start here (v0.4.0-rc.1)

These cover the riskiest changes in v0.4.0-rc.1. Run them after the rc.2 list, in this order:

1. [A1](#a1-upgrade-in-place-over-v034) Upgrade in place over v0.3.4 (minSdk 34, data intact)
2. [A2](#a2-database-migrations-ran) Database migrations ran on both platforms
3. [S1](#s1-signal-works-on-the-production-libsignal-library) Signal works on the production libsignal library
4. [W1](#w1-the-bridge-runs-over-stdinstdout) WhatsApp bridge runs over stdin/stdout
5. [W2](#w2-the-bridge-restarts-and-resets-cleanly) WhatsApp bridge restarts and resets cleanly
6. [W3](#w3-calls) WhatsApp calls
7. [S2](#s2-calls) Signal calls
8. [D1](#d1-lp3-contacts-name-people-everywhere) LP3 contacts name people on every platform
9. [N1](#n1-tapping-a-notification-opens-its-chat) Tapping a notification opens its chat
10. [A3](#a3-every-platforms-chats-open-and-go-back) Every platform's chats open and go back (one chat screen for all)
11. [SMS1](#sms1-sends-show-sent-or-failed-and-failed-ones-retry) SMS sends show sent or failed, and retry
12. [S11](#s11-mutes-follow-the-primary) and [W7](#w7-mutes) Mutes from the primary silence chats on both platforms
13. [N5](#n5-notification-levels) Notification levels: Sound, Vibrate, Silent and Off

#### Install & App

##### A1. Upgrade in place over v0.3.4
- **Do:** with v0.3.4 installed and WhatsApp and Signal linked, run `adb install -r` with the rc.1 APK, then open Photon.
- **Expect:** it installs and opens on the chat list with every chat, unread badge and link intact. No re-pair is needed.
- **Caveats:** `INSTALL_FAILED_OLDER_SDK` means the phone is below Android 14 (check `adb shell getprop ro.build.version.sdk`, which needs to be 34 or higher). Going back to v0.3.4 afterwards breaks Signal, because v0.3.4 can't open the upgraded Signal database. It would need a Signal Reset.

##### A2. Database migrations ran
- **Do:** watch logcat during A1's first start. Afterwards, open the Signal database (see Tools).
- **Expect:**
  - `GoBridge` logs `Applied message DB migration 1`, `2` and `3`, once each, on the first start only.
  - Each WhatsApp chat's badge matches its unread messages, and opening the chat clears it.
  - `PRAGMA user_version;` on `signal_messages.db` returns 6. Signal unread badges survived the upgrade, and opening a Signal chat clears it on the primary too.
- **Caveats:** migration 1 also logs `Backfilled mute end time for N chats` when WhatsApp is paired. That line must not appear on later starts.

##### A3. Every platform's chats open and go back
- **Was:** each platform had its own chat screen, chat list and routes. There is now one chat screen and one chat list for all three.
- **Do:**
  1. From All Chats, open a WhatsApp DM, a WhatsApp group, a Signal DM, a Signal group and an SMS chat, pressing Back after each.
  2. Tap the filter in the bottom bar (ALL CHATS) and pick SMS, WhatsApp, Signal and All Chats in turn, opening a chat from each.
  3. In a WhatsApp chat and a Signal chat: open a photo, swipe to reply, long-press → React, long-press → Delete, and delete one of yours for everyone (long-press → Delete for Everyone).
  4. Open an SMS chat from an alphanumeric sender (a bank, for example).
- **Expect:**
  1. Every chat opens with its messages, and Back returns to the list you came from.
  2. A platform's list shows only that platform's chats. Only All Chats shows platform icons. Settings (bottom left) opens, and Back returns to the list.
  3. Each action works. The delete for everyone also goes from the other phone.
  4. SMS chats have only Location in Attach, and offer no voice note, reply, reaction or delete, and sent or received SMS have no long-press. An alphanumeric sender's title isn't tappable.

##### A4. Pairing only when unlinked
- **Do:**
  1. With WhatsApp linked, force-stop Photon, reopen it, and pick WhatsApp from the platform picker (the filter in the bottom bar) straight away, while it's still connecting.
  2. After a WhatsApp Reset (A5), pick WhatsApp again.
  3. With Signal unlinked, pick Signal.
- **Expect:**
  1. A cold start always lands on the chat list. Picking a linked WhatsApp shows its chats (or "connecting" while the list is empty), never the QR screen.
  2. An unlinked WhatsApp opens the WhatsApp pairing screen.
  3. An unlinked Signal opens the Signal pairing screen.
  
  After pairing, you land on that platform's chats.

##### A5. Reset each platform
- **Do:** Settings → Connections → WhatsApp → Reset, confirm with RESET, then link again. Then do the same for Signal.
- **Expect:**
  - Each Reset asks first (A7). RESET then opens that platform's pairing screen, and Back from it returns to the chat list.
  - After the WhatsApp Reset, `adb shell ps -A | grep -c libgobridge` prints 1 and the UI stays responsive.
  - The Signal Reset doesn't crash. It used to crash, because it navigated to pairing from a background thread.
  - The Signal re-link is clean: messages flow both ways, and Settings shows Connected.
- **Caveats:** Reset wipes the platform's messages. WhatsApp re-syncs history at pairing, but Signal has no history. The WhatsApp half can double as W9.

##### A6. One status vocabulary
- **Was:** each platform stored message status in its own words. Incoming WhatsApp messages were `sent`, and Signal and SMS ones were `received`.
- **Do:** on each platform, tap one of your sent messages. Then send one with airplane mode on.
- **Expect:**
  - The tapped message shows `sent`, `delivered` or `read` (SMS shows `sent`).
  - A send in progress shows `sending…`, and a failed one shows `failed · tap to retry`.
  - Incoming messages never show a status.

#### Notifications

##### N1. Tapping a notification opens its chat
- **Do:** with Photon in the background, have the other phone send a WhatsApp DM and a Signal group message, then call and hang up before you answer. Tap each notification in turn. Repeat once with Photon force-stopped, once with a different chat open, and once while you're in a filtered list (the SMS list, for example).
- **Expect:** Photon opens straight into the chat the notification is for, over the list you were on. Back returns to that list, not to a second copy of it.

##### N2. No notification for the chat on screen
- **Do:** keep a WhatsApp chat open while that contact messages you. Then do the same in a Signal chat. Then have someone else message you.
- **Expect:** messages in the open chat appear with no sound and no banner. Other chats still notify. A ringing call still notifies, even in its own chat.

##### N3. Read elsewhere clears the notification
- **Do:** get a WhatsApp notification and a Signal notification, then read both chats on the primary phone without touching Photon.
- **Expect:** both notifications and badges clear within a few seconds.

##### N4. Group notifications name the group
- **Do:** receive a group message on WhatsApp and on Signal, then a WhatsApp group call.
- **Expect:**
  - A group message is titled `<Group> · WhatsApp` (or `· Signal`), and its body reads `Alice: …`.
  - A WhatsApp group call is titled `Alice · <Group> · WhatsApp`.
  - A DM notification is titled with the person.

##### N5. Notification levels
- **Do:** after upgrading, open Settings › Chat. Then cycle Notifications through each level and receive a message, and a call, at each one.
- **Expect:**
  - It shows Sound if notifications were on before, Off if they were off.
  - Sound: heads-up, sound and vibration, as before.
  - Vibrate: heads-up and vibration, no sound.
  - Silent: shade and badge only, no sound or buzz. A call still shows, silently.
  - Off: nothing for messages or calls.
  - Android's notification settings for Photon list "Messages", "Messages (vibrate)" and "Messages (silent)", and any changes you'd made to "Messages" are kept.
  - After a Signal delete-for-everyone, the notification is corrected without alerting. At Off it's removed.

#### Display names

##### D1. LP3 contacts name people everywhere
- **Do:** in the LP3 Contacts app, save "Mum" for a number that reaches you on WhatsApp, Signal and SMS. Go back to Photon. Then rename her from Photon's own editor: tap her DM title.
- **Expect:** within a few seconds, both times, the list rows, chat titles, group sender labels, quotes and new notifications show the new name on all three platforms.

##### D2. No raw ids, and one fallback everywhere
- **Was:** unnamed WhatsApp DMs showed `…@s.whatsapp.net` in the list but `+<number>` in the header. Signal showed `aci[:8]` in the header but the full id in the list.
- **Do:** browse All Chats, a few groups and their quotes, and some notifications, including chats with unsaved numbers.
- **Expect:**
  - Unsaved numbers are formatted, for example `+44 7700 900123`, in the list and in the header alike.
  - No `@s.whatsapp.net`, `@lid`, ACI (uuid) or base64 group id appears anywhere.
  - A person with no name or number shows `WhatsApp contact` or `Signal contact`.

##### D3. WhatsApp names follow the phone's address book
- **Do:** on the primary phone, rename a contact who isn't saved on the LP3. Then look at a business chat (a bank or a delivery service).
- **Expect:**
  - The WhatsApp DM title and their name in group labels change within seconds, without reopening the chat.
  - The business chat keeps its verified name.

##### D4. Group member names arrive without reopening
- **Was:** a participant name learned after a group was opened could stay stale until the chat changed. Names now refresh as they're learned.
- **Do:** open a WhatsApp group that has members saved in your address book but known to WhatsApp only by LID. Wait about 60s after connecting.
- **Expect:** their sender labels change to address-book names while the group is open, and logcat shows `Backfill: updated N contact names`.

##### D5. Signal names stay put
- **Do:** open a Signal DM, send and receive a few messages, then go to Settings → Connections → Signal → Refresh Connection. Separately, take a contact saved only on the primary phone (not on the LP3) whose name there differs from their Signal profile name. Force-stop and reopen Photon, which requests a contact sync.
- **Expect:**
  - The DM title never changes.
  - After logcat shows `Sync message kinds: contacts`, the primary-only contact shows the primary's name.
  - The Signal list has no chats without messages.

##### D6. Quotes and the contact editor
- **Do:** reply to a message in a DM and in a group. Then tap a DM's title on each platform.
- **Expect:**
  - The DM quote reads `↳ text`, and the group quote reads `↳ Name: text` (or `↳ You: text` for your own message).
  - The editor's name field isn't prefilled with a number or a placeholder.
  - Tapping the title of an `@lid`-only WhatsApp chat, or of a Signal contact with no known number, does nothing. A Signal number learned while the chat is open works on the next tap.

#### WhatsApp

##### W1. The bridge runs over stdin/stdout
- **Was:** Photon talked to the bridge over a WebSocket on `127.0.0.1:8765`, which any app on the phone could reach.
- **Do:** open Photon and send and receive a WhatsApp message, then run `adb shell netstat -ltn | grep 8765`.
- **Expect:** messages flow both ways. `netstat` prints nothing, because nothing listens on a port. Logcat never shows `(517)` (a SQLite busy error).

##### W2. The bridge restarts and resets cleanly
- **Do:**
  1. Find the bridge's pid (see Tools) and kill it: `adb shell run-as app.photon kill <pid>` (debug build).
  2. Tap Settings → Connections → WhatsApp → Refresh Connection a few times.
  3. Reset is checked in A5.
- **Expect:**
  1. Within about a second, `PhotonService` logs `WhatsApp bridge not running; restarting in 1000ms`, and WhatsApp reconnects.
  2. `adb shell ps -T -p $(adb shell pidof app.photon) | grep -c gobridge-stdout` prints 1. `ps -A | grep -c libgobridge` also prints 1.

##### W3. Calls
- **Was:** call events carried raw `@lid` JIDs (typing events too, but Photon shows no typing indicator).
- **Do:** from another phone, call the LP3's WhatsApp number:
  1. Let a voice call ring out.
  2. Answer one on the primary.
  3. Decline one on the primary.
  4. Make a video call.
  5. Call from a contact you have no messages with, then open that chat.
- **Expect:**
  1. An `Incoming voice call` notification, then `Missed voice call`. The chat gets one centred `Missed voice call · 14:02` row and unread 1.
  2. The row reads `Voice call`.
  3. The row reads `Declined voice call`.
  4. The rows and notifications say `video`.
  5. Opening the chat clears its badge.
  
  Each call has exactly one row: the `Call log message call_X in …` id in `adb logcat -s GoBridge | grep "Call "` matches the `Call terminate X` id. A call from a contact WhatsApp knows by LID lands in their existing chat, under their name.

##### W4. Read state
- **Do:**
  1. While a chat is unread in Photon, let someone read one of your messages in it. In a group: post from Photon, let another member post, then have a third member read yours.
  2. Read an unread chat on the primary.
  3. On the primary, mark a chat unread, then read.
- **Expect:**
  1. The chat stays unread.
  2. The badge and the notification clear.
  3. Photon follows each change: unread shows a badge of 1, then read clears it.

##### W5. Delete for everyone and edits
- **Do:** have a contact send a message and delete it for everyone before you read it. Then have them send and edit a message.
- **Expect:**
  - The deleted message shows `[ deleted ]`. If it was the only unread message, the badge and the notification clear.
  - The edit replaces the text.
  - Deletes and edits only apply when they come from the sender. In a group, an admin can also delete.

##### W6. Business chats and other message types
- **Do:** receive messages from a business (a bank, a delivery service), and a poll in a group.
- **Expect:** the business chat is listed with its verified name and readable text. The poll shows as `Poll: …` with its options. Anything Photon can't show reads `[ unsupported message ]`.
- **Caveats:** rows stored before rc.1 only gain these types after a re-pair.

##### W7. Mutes
- **Do:**
  1. On the primary, mute a chat for 8 hours.
  2. Mute another chat "always".
  3. Unmute a chat, then force-stop and reopen Photon.
- **Expect:**
  1. The chat is silent until the mute ends, then notifies again.
  2. The "always" chat stays silent.
  3. The unmuted chat stays unmuted across the restart, with no `Backfilled mute end time` line. Each change logs `Mute update: … muted_until=…`.
  4. Muted chats show a speaker-off mark before their unread count and time in the chat list, and keep their unread badge. The mark goes when the mute ends or is removed (within about 45s for a timed mute). Calls in a muted chat still ring.

##### W8. Retention survives restarts
- **Do:** set Settings → Storage to 200 messages and 30 days. Force-stop and reopen Photon.
- **Expect:** `GoBridge` logs `Retention: {MaxMessages:200 MaxDays:30 …}`, and older history is still there after the 5-minute prune.

#### Signal

##### S1. Signal works on the production libsignal library
- **Was:** the APK shipped libsignal's testing native library, and libsignal's loader picked it over the production one.
- **Do:** link Signal if needed. Send and receive DM text, group text, a photo each way and a reaction. Then delete one of your messages for everyone.
- **Expect:**
  - Everything arrives on both sides, and the delete shows as deleted on the other phone.
  - `unzip -l <apk> | grep signal_jni` lists only `lib/arm64-v8a/libsignal_jni.so`.
- **Caveats:** this also covers the rewritten send pipeline.

##### S2. Calls
- **Do:** from another phone, call the LP3's Signal account:
  1. Let one ring out.
  2. Answer one on the primary.
  3. Decline one.
  4. Make a video call.
  5. Turn the LP3's airplane mode on, call, wait more than 2 minutes, then turn airplane mode off.
  6. Ring and have the caller's network drop so no hangup arrives.
  7. In the primary's Calls tab, mark a missed call read, then delete one.
  8. Start a group call in a group.
- **Expect:**
  1. A ringing notification, then a missed one, a `Missed voice call` row and unread 1.
  2. `Voice call`.
  3. `Declined voice call`.
  4. The rows and notifications say `video`.
  5. A missed row and notification with no ringing: `Call offer … is stale; recording as missed without ringing`.
  6. After 2 minutes it turns missed: `Call …: RINGING -> MISSED (RING_EXPIRED)`.
  7. Marking read clears the notification if the chat has nothing else unread. Deleting removes the row.
  8. A `Group call started` row and a notification titled with the group, reading `<Name> started a group call`.

##### S3. Connection and reconnects
- **Do:**
  1. Turn airplane mode on until logcat shows `Reconnecting in 160s`, then turn it off.
  2. Tap Refresh Connection three times.
  3. Unlink Photon on the primary.
- **Expect:**
  1. `Network validated; reconnecting now` within seconds, without waiting out the 160s.
  2. Each tap logs one `WebSocket opened, reading messages...`, and a new message then arrives exactly once.
  3. Settings shows Not linked, and logcat shows `Signal server rejected our credentials (HTTP 401/403) 2 times`, with no further retries.

##### S4. Notifications and deletes
- **Do:**
  1. Have a contact send one message and delete it for everyone before you read it.
  2. Have them send A, then B, and delete B for everyone.
- **Expect:**
  1. The badge goes to 0 and the notification clears.
  2. The notification now shows A, without sounding or buzzing again.

##### S5. Retry sends exactly once
- **Do:** turn airplane mode on, send a DM, and let it fail. Turn airplane mode off, tap `failed · tap to retry`, then have the recipient react to it.
- **Expect:** the recipient gets exactly one message, and their reaction shows on Photon's message.

##### S6. Reaction removal
- **Do:** have a contact react to a message, then remove the reaction.
- **Expect:** the reaction disappears in Photon.

##### S7. Mark read once per new message
- **Was:** Signal sent a mark-read on every message-list update, not only for new messages.
- **Do:**
  1. Keep a Signal chat open while the other phone sends three messages a few seconds apart.
  2. In a group open in Photon, have member A turn airplane mode on and send a message, have member B send one, then have A turn airplane mode off. A's message lands above B's in the thread, because Signal orders messages by send time.
- **Expect:**
  1. `SignalMessageSender` logs one `Sent read sync for N message(s)` per new message and nothing in between. The primary shows the messages read.
  2. A's late message is read-synced too, and the group's badge clears on the primary.
  
  A read sync that fails while offline goes out once Signal reconnects, if the chat is still open.

##### S8. Retention
- **Do:** set Messages per Chat to 25 and open a Signal chat with more than 25 messages.
- **Expect:** within about 5 minutes, logcat shows `Pruned N Signal messages (cap=25/chat, …)`, and the chat keeps its newest 25.

##### S9. PNI conversations merge into the ACI
- **Was:** a contact known by their phone-number identity (PNI) could get a second chat, separate from their account-id (ACI) chat.
- **Do:** after an upgrade, or after a contact messages you for the first time, check logcat and the Signal database.
- **Expect:** any PNI chat merges into the ACI chat, with the log `Merged conversation PNI:… into ACI …`. Once contacts have synced, `SELECT jid FROM conversations WHERE jid LIKE 'PNI:%';` returns nothing.
- **Caveats:** until a mapping is known, Photon keeps the raw id, so no message is lost: `non-ACI service id … has no ACI mapping`.

##### S10. Pre-key refill uses KeysApi only
- **Was:** if `KeysApi` failed, pre-keys were uploaded through a reflection fallback.
- **Do:** watch logcat on connect.
- **Expect:**
  - Logcat shows `Server ACI pre-key counts: ec=…, kyber=… (refill threshold=10)`.
  - When a count drops below 10, it shows `Uploaded fresh keys via KeysApi: …`.
  - `Failed to upload pre-keys` never appears. A failed refill would be retried on the next connect.

##### S11. Mutes follow the primary
- **Do:**
  1. After upgrading, keep the primary online for a minute.
  2. On the primary, mute a Signal DM and a group for 1 hour.
  3. Change the mute to forever, then unmute.
  4. Let a 1-hour mute run out.
  5. Force-stop Photon, change a mute on the primary, then reopen Photon.
- **Expect:**
  1. logcat shows `Requested keys sync from primary`, then `Stored the storage key…`, then a `Storage manifest v…` line.
  2. Within seconds a `fetchLatest(STORAGE_MANIFEST)` arrives and both chats show the muted mark. New messages raise unread but post no notification, and a group call start posts nothing. A 1:1 call in the muted DM still rings and shows as missed.
  3. Each change applies within seconds.
  4. Notifications resume and the mark clears within about 45s.
  5. The change applies on connect.

#### SMS

##### SMS1. Sends show sent or failed, and failed ones retry
- **Do:**
  1. Send an SMS, then a long one (over 160 characters).
  2. Turn airplane mode on and send one. Turn airplane mode off and tap `failed · tap to retry`.
  3. Run `adb shell pm revoke app.photon android.permission.SEND_SMS`, reopen Photon and send one. Run `adb shell pm grant app.photon android.permission.SEND_SMS` and tap `failed · tap to retry`.
- **Expect:**
  1. Each shows `sending…`, then a single message that shows `sent` when tapped, with no duplicate. The long one arrives as one message.
  2. The message turns into a failed row. The retry sends it again as a new message, and the recipient gets one copy. The failed row stays in the thread, because Photon isn't the default SMS app (see README Limitations).
  3. The message shows `failed · tap to retry` at once. The retry sends that same message, with no second copy in the thread.
- **Caveats:** delivery reports aren't requested, so an SMS never shows `delivered`.

##### SMS2. Threads and the list stay live
- **Was:** the SMS list didn't use the shared refresh flow, so a provider error could blank or stall it.
- **Do:** open a long SMS conversation. Then have someone text you while the SMS list is open.
- **Expect:**
  - The chat opens quickly, showing its newest 50 messages in both directions, in the same order as the system SMS app.
  - The new text moves its chat to the top within a second or two.
  - `SmsRepository` logs no repeating `DB read error`.

##### SMS3. Mark read once
- **Was:** SMS marked a chat read on every message-list update, and each mark triggered another update.
- **Do:** open an unread SMS chat, wait for a new text to arrive in it, then go back.
- **Expect:** opening the chat clears its badge. The thread doesn't flicker or reload over and over, and the chat isn't unread when you go back.

#### UI and settings

##### U1. Settings › Chat
- **Do:** open Settings › Chat. Tap Scroll Dial, Compose and Keyboard to cycle each, and use the dial at each Scroll Dial value.
- **Expect:**
  - The rows read Notifications, Thumbnails, Scroll Dial, Compose, Keyboard (Title Case since rc.2, see U9), each with its value beneath.
  - Slow, Medium and Fast move lists and threads further per turn.
  - Off leaves the dial to LightOS, so turning it changes brightness.
  - After the upgrade, Scroll Dial shows your old Chat scroll speed.

##### U2. Full-screen compose
- **Do:** set Compose to Full screen. In a WhatsApp chat:
  1. Tap compose with Keyboard set to Light, then with it set to System.
  2. Send.
  3. Swipe right on a message.
  4. Type, then press Back.
  5. Record a voice note, and attach a photo (+, then Photos) from the bottom bar.
  6. Open an SMS chat.
- **Expect:**
  1. A full-screen editor opens, with the LP3 keyboard and no system keyboard (Light), or with Gboard (System).
  2. Send returns to the thread.
  3. Compose opens with the quote.
  4. The draft is kept.
  5. Both send.
  6. The bottom bar shows only compose.

##### U3. Inline compose
- **Do:** set Compose to Inline and Keyboard to Light. Tap the text field, then tap the thread. Show the keyboard again and turn the dial, then press Back. Show it again, swipe a message, send a message, then long-press a message.
- **Expect:**
  - The LP3 keyboard docks under the field.
  - Tapping the thread, turning the dial or pressing Back hides it.
  - A swipe leaves it up, and so does sending.
  - A long-press opens the full-screen action menu (M1) and puts the keyboard away, as any full-screen page does.

##### U4. Look and feel
- **Was:** long chat titles overlapped the back button.
- **Do:** browse the lists, a chat, Settings and a chat with a very long name.
- **Expect:**
  - Text is in Akkurat, the LightOS font.
  - Tapping a row or button gives a haptic tick and no ripple.
  - Menus are large left-aligned rows in Title Case, without dividers.
  - Long titles end in `…` clear of the Back icon.

##### U5. Thread styles
- **Do:** open a busy DM and a busy group.
- **Expect:**
  - DM: a timestamp above the first message of each run (a sender change, or a gap of more than 15 minutes). Tapping any other message reveals its time.
  - Group: a `Name  12:36` line above each run of incoming messages, and your messages right-aligned without a name.
  - Calls: one centred line.

### Before v0.4.0

Fixes from releases before v0.4.0-rc.1 that still await confirmation.

#### WhatsApp

##### Received images not loading *(partial, open in README)*
- **Was:** tapping a received image opened the viewer, but no image appeared.
- **Changed:** the viewer now re-downloads when the cached file has been pruned, instead of drawing a broken fallback. When a download fails, it shows the bridge's error text.
- **Verify:** receive a photo, wait more than 5 minutes (the media TTL), then tap it. It should re-download and display. If it fails, write down the red error text in the viewer and capture `adb logcat -s GoBridge BridgeClient` around the tap. A fresh image (minutes old) that fails is the case still under investigation.
- **Caveats:** very old images can fail for a legitimate reason: WhatsApp's CDN copy expires.

##### Ghost conversations
- **Was:** history sync left message-less rows with blank names in the chat list (about 117 on device). The retention prune that should delete them never ran, because its query used the wrong column.
- **Changed:** the list only shows conversations that have a message. The prune query is fixed, so empty rows and messages over the per-chat cap are deleted every 5 minutes.
- **Verify:** the chat list has no message-less rows with blank or `…@s.whatsapp.net` names. After at least 5 minutes connected:
  - `SELECT COUNT(*) FROM conversations WHERE jid NOT IN (SELECT DISTINCT conversation_jid FROM messages);` returns 0.
  - `SELECT conversation_jid, COUNT(*) n FROM messages GROUP BY 1 ORDER BY n DESC LIMIT 3;` shows no chat above the Messages per chat setting (default 50).

##### Group switches to DM layout after sending
- **Was:** sending into a group set its `is_group` to 0, so the chat jumped from the group layout to the DM layout.
- **Changed:** every write to a conversation sets `is_group` from the JID (`@g.us`).
- **Verify:** in a group, send a text, then a photo. The thread keeps its group style (a sender name above incoming runs), including after you leave and reopen the chat. `SELECT is_group FROM conversations WHERE jid = '<group>@g.us';` stays 1.

##### Stale "last message" date and group/DM misclassification
- **Was:** a group could show an old preview date (6/6, while newer messages had arrived that day). A chat could also be stored as the wrong type (DM vs group).
- **Changed:** every write sets `is_group` from the JID, so a row an older build got wrong is corrected by the chat's next write. There's no connect-time repair any more. The history-sync preview comes from the newest inserted message, and deleting a chat's newest message moves the preview back.
- **Verify:** after connecting, every chat in the list shows the time of its newest message. Both of these return no rows:
  - `SELECT jid FROM conversations c WHERE last_timestamp < (SELECT MAX(timestamp) FROM messages m WHERE m.conversation_jid = c.jid);`
  - `SELECT jid, is_group FROM conversations WHERE (jid LIKE '%@g.us') <> (is_group = 1);`

##### @-mentions show a number instead of a name
- **Was:** mentions showed the raw `@447…` number from the message body.
- **Changed:** when it stores a message, the bridge resolves each mentioned JID (LID to phone, then address-book name or push name) and puts the name in its place.
- **Verify:** in a group, ask someone to @-mention a member who is in your contacts. Photon shows `@Name`.
- **Caveats:** only messages received after the fix are affected. Older messages keep the number until a re-pair. A mentioned LID with a known number but no name becomes the number. One with neither stays as digits (see README Limitations).

##### Push names win over address-book names
- **Was:** DM names came from WhatsApp push names, even for contacts saved in your address book. The push-name handler also wrote rows under malformed JID keys.
- **Changed:** names follow one ranking. An LP3 contact comes first, then the primary's address-book name (`FullName`), then a verified business name, then the push name. The bridge stores each name with its source's rank and never lets a lower rank replace a higher one. A backfill about 60s after connect upgrades existing rows.
- **Verify:** pick a contact who isn't saved on the LP3 and whose WhatsApp profile name differs from their name in your primary phone's address book. Photon's list and chat header show the address-book name. About 60s after connect, logcat shows `Backfill: updated N contact names`.

##### Duplicate conversations from `@lid` JIDs
- **Was:** one person could appear as two chats, one under their phone JID and one under an `@lid` JID.
- **Changed:** every write path (push names, history sync, sends) now resolves LIDs to phone JIDs. A merge about 60s after each connect folds existing `@lid` rows into the matching phone-JID rows.
- **Verify:** the list has no duplicate chats for the same person. `SELECT jid, name FROM conversations WHERE jid LIKE '%@lid';` returns nothing, or only contacts WhatsApp hasn't mapped to a number. If any duplicates existed, logcat shows `Merged N LID conversations into phone-based rows`.

##### Photo send silently vanished
- **Was:** picking a photo to send could do nothing at all when the file couldn't be read. No sending message and no failed message appeared.
- **Changed:** the picker copies the file off the main thread and only sends a non-empty file. If the copy fails, it shows a "Couldn't attach that file" toast.
- **Verify:** in a WhatsApp chat, tap attach (+), then Photos, and send a photo. It appears in the thread and the recipient gets the photo. If you can find a file the picker can't read (a cloud-only item, for example), the toast appears instead of nothing happening.

##### Unread badge stuck after opening a chat
- **Was:** the badge only cleared if the read receipt to WhatsApp went through, so offline and `@lid` chats stayed unread.
- **Changed:** opening a chat always clears the local unread state through the newest message shown. The read receipt is still sent; if it fails, Photon sends it again once WhatsApp reconnects while the chat is open.
- **Verify:** with airplane mode on, open a WhatsApp chat that has an unread badge, then go back. The badge is gone.

##### Group chats stay unread on the primary phone
- **Was:** reading a group in Photon never cleared it on your main WhatsApp. The group read receipt named you as the participant, so the server ignored it.
- **Changed:** `MarkRead` groups the message ids by sender and sends one correctly attributed receipt per sender.
- **Verify:** get unread messages from at least two different people in one group. Open the group in Photon without reading it on the primary. Within a few seconds, the group's unread badge clears on the primary phone.

##### Failed media couldn't be retried
- **Was:** tap-to-retry only worked for text. The bridge rejected retries of failed photos, videos and voice notes.
- **Changed:** retry re-reads the original local file, uploads it again, and re-sends it with the original message id so the recipient's app treats it as the same message.
- **Verify:** turn airplane mode on and send a photo, then a voice note, so that both end up failed. Turn airplane mode off and tap each failed message. Each one sends, and the recipient gets exactly one copy.
- **Caveats:** retry needs the staged source file, and staged files are deleted 24 hours after sending.

##### Reactions and mark-read used unresolved `@lid` JIDs
- **Was:** outgoing reactions, edits and mark-read used the raw JID, while incoming handlers used the resolved phone JID. As a result, group reactions could get detached from their message, edits didn't refresh, and unread badges could stick on `@lid` chats.
- **Changed:** all three now resolve LIDs to phone JIDs the same way the incoming path does. Edits also broadcast `message_updated`.
- **Verify:** in a group, long-press another member's message, then React. The reaction shows on Photon and on the other phone. Then open a group that has unread messages: the badge clears in Photon and on the primary.
- **Caveats:** Photon has no edit UI yet, so the edit path can't be tested on the device.

#### Signal

##### Send results not fully checked *(partial, open in the roadmap)*
- **Was:** sends ignored the library's per-recipient results, so identity failures and other failures could show as sent.
- **Changed:** DM sends check `SendMessageResult.isSuccess`, including identity failures, and mark the message failed when it's false. Group sends log each recipient that failed, and only fail the message when every recipient fails.
- **Verify:** send a DM to a contact whose verified safety number has changed, before accepting the change. The message shows `failed · tap to retry`, not sent. For groups, logcat `Group send had failures (n/m): …` lists who failed and why.
- **Still open:** the sent transcript to your own devices doesn't check per-device results (see the roadmap).

##### Group name shows a base64 id
- **Was:** every reconnect and contact sync overwrote group titles with null, so groups showed their base64 id instead.
- **Changed:**
  - Name re-resolution never writes null.
  - Connect upkeep (at most every 10 minutes) re-fetches the title of any group whose name is blank, showing "Signal group" until the fetch succeeds.
  - Titles go through the shared naming policy, which never shows a raw id.
- **Verify:** go to Settings → Connections → Signal → Refresh Connection. Groups show their real titles in the list and in chat headers, and logcat shows `Resolved group …: <title> (N members)`. Once the fetches succeed, `SELECT jid FROM conversations WHERE is_group = 1 AND (name IS NULL OR name = '');` returns nothing.

##### Group messages from others not received
- **Was:** in groups, Photon could send but never showed messages from other members, for two reasons:
  - Sender-key distribution messages were dropped.
  - The retry receipt for a failed decrypt named Photon's device instead of the sender's, so senders never re-sent their key.

  When decryption did work, every redelivery was stored again: one message appeared 36 times.
- **Changed:**
  - Sender-key distributions are stored.
  - A failed decrypt sends a retry receipt addressed to the sender's device.
  - Photon sends session pings to GroupV2 members so their messages include Photon's device.
  - Incoming messages are deduplicated on author + timestamp.
- **Verify:**
  1. Ask two other members of a group to send messages. Each message appears exactly once on Photon.
  2. If logcat shows `Protocol decrypt failed … ProtocolNoSessionException`, the next lines should be `Sent retry receipt to …` and later `Stored sender-key distribution from …`. That member's next messages should then decrypt.
  3. On the Signal DB, `SELECT substr(id, 1, 50) p, COUNT(*) n FROM messages GROUP BY p HAVING n > 1;` returns no rows. The first 50 characters of an id are the author ACI, `_`, and the timestamp in milliseconds.
- **Caveats:** messages that older builds acknowledged and discarded can't be recovered.

##### Linked-device name garbled
- **Was:** the primary's Linked devices list showed text like "Photog==", because Photon sent the device name as plaintext.
- **Changed:** registration encrypts the name with the identity key (`DeviceNameUtil.encryptDeviceName`).
- **Verify:** after linking, on the primary phone go to Signal → Settings → Linked devices. Photon is listed as "Photon".
- **Caveats:** only new links get the fix. A device linked before the fix needs Settings → Connections → Signal → Reset, then a new link.

##### Incoming media dropped
- **Was:** Photon dropped incoming Signal attachments, so photos never appeared.
- **Changed:**
  - Attachments are stored with their CDN pointer, and the caption becomes the message text.
  - Voice notes download automatically. Photos and videos download when tapped.
  - Downloads are deleted after the same 5-minute TTL as WhatsApp media.
- **Verify:**
  1. From another phone, send a photo with a caption, a video and a voice note. All three appear, and the caption shows as text.
  2. Tap the photo and the video. Each one downloads and plays or displays, and logcat shows `Downloaded attachment for … (NB)`. The voice note plays.
  3. After 5 minutes, logcat shows `Pruned N downloaded Signal media files`. Tap the photo again and it downloads again.
- **Caveats:** re-downloading only works while Signal's attachment pointer is valid (about 45 days).

##### Sent messages missing on the primary
- **Was:** messages sent from Photon never appeared on the primary or on other linked devices. The sent transcript carried no destination id.
- **Changed:** the message sender is built with both binary and string service ids enabled.
- **Verify:** send a DM and a group message from Photon. Both appear in the right threads on the primary phone, and on Signal Desktop if it's linked, and not in a separate "Unknown contact" thread. Logcat shows no `sync transcript failed` warnings.

##### Video send untested *(partial, open in README)*
- **Was:** Signal chats had no + attach button, so media couldn't be sent.
- **Changed:** the attach button calls `SignalRepository.sendMedia`, and attachments upload through a REST upload-form request. Photo send was confirmed on device in v0.3.2-rc.2.
- **Verify:** tap attach (+), then Photos, pick a short video, and send it in a DM and in a group. It arrives and plays on the other phone.

##### Read state not synced to the primary
- **Was:** messages read in Photon stayed unread on the primary, because Photon never sent `SyncMessage.read`.
- **Changed:** opening a Signal chat sends a read sync for incoming messages that haven't been synced yet. Each message is synced once.
- **Verify:** receive messages that are unread on both devices, then open the chat in Photon. The primary's unread badge for that chat clears, and logcat shows `Sent read sync for N message(s)`.
- **Caveats:** Photon deliberately doesn't send read receipts to the message author (see README Limitations).

##### Reads on other devices not applied
- **Was:** reading a message on the primary left it unread, with its notification, in Photon.
- **Changed:** Photon matches incoming `sync.read` entries to stored messages by author and timestamp, and clears the unread count and notification for the affected chat only. Group messages are found through their stored conversation.
- **Verify:** receive a DM and a group message, then read both on the primary without opening Photon. Photon's badges and notifications for both chats clear, and logcat shows `Sync message kinds: read[N]`.

##### Replying on the primary left Photon unread
- **Was:** after you replied on the primary, Photon could get the sent transcript without the read sync, so the chat stayed unread.
- **Changed:** a valid sent transcript from the primary marks that conversation's incoming messages read and clears its notification, in DMs and groups.
- **Verify:** receive a message so it's unread in Photon, then reply from the primary. Photon shows your reply and the chat is no longer unread. Logcat shows `Sync message kinds: sent`.

##### Receiver socket dropped when sending
- **Was:** the receiver's authenticated WebSocket closed soon after the sender opened its own, and no incoming messages were decrypted after that.
- **Changed:** the sender reuses the receiver's sockets, so the linked device keeps a single authenticated connection. The sender never disconnects sockets it doesn't own.
- **Verify:** start Photon, send a few messages, then have someone message you. Their messages keep arriving. Logcat shows `Attached sender to receiver-owned Signal WebSockets`, and no `Reconnecting in …` line right after the sends.

##### Incoming reactions never displayed
- **Was:** incoming reactions were stored under the `{author}_{timestamp}` prefix but looked up by the full message id, so none showed.
- **Changed:** `getReactions` queries by prefix and maps the results back to full ids.
- **Verify:** from another phone, react to one message they sent and one you sent, in a DM and in a group. Each emoji shows under its message on Photon.

##### "Delete for everyone" ignored on receive
- **Was:** a remote delete looked for the message by its exact id, which never matched the stored id, so nothing was deleted.
- **Changed:** `markDeletedByPrefix` finds the message by prefix and clears its body and media.
- **Verify:** from another phone, send a message, then delete it for everyone. On Photon the message shows as `[ deleted ]`.

#### SMS

##### Voice-note button did nothing
- **Was:** SMS chats showed a mic button, but SMS can't send audio, so recordings were thrown away.
- **Changed:** the chat only offers what the platform supports, so SMS chats have no mic, and Attach has only Location.
- **Verify:** with the text input empty, an SMS chat shows attach (+) but no mic, with Compose: Inline and Full screen. WhatsApp and Signal chats still show both.

#### App

##### Service notification badged the launcher icon
- **Was:** the always-on service notification showed up as an unread asterisk on launcher icons (inkOS, for example).
- **Changed:** the service channel is now `photon_service_v3` at `IMPORTANCE_NONE`, and the old `photon_service_v2` channel is deleted. This hides the notification from the shade, but the service keeps running.
- **Verify:**
  1. With no unread messages, the launcher shows no badge on Photon, and the shade has no Photon service notification.
  2. WhatsApp and Signal stay connected: have someone message you and check it arrives.
  3. `adb shell dumpsys notification | grep photon_service_v3` shows `mImportance=0`.
- **Caveats:** turning the "Background Service" channel back on in Android settings brings the status line back, which is expected. What still needs checking is whether this Android build shows foreground-service notifications in a minimal form anyway.

##### No way to link from Settings
- **Was:** the WhatsApp and Signal settings pages showed only a status when unlinked, with no way to link.
- **Changed:** both pages show a Link Device row when unlinked, which opens the pairing screen. Both show the status as Not linked.
- **Verify:** the next time a platform is unlinked (during A5, for example), open Settings → Connections → WhatsApp, then Signal. Each shows Status: Not linked and a Link Device row that opens pairing.

##### Voice notes untested
- **State:** recording and sending are wired up for WhatsApp and Signal, but neither has been tested on device.
- **Verify:**
  1. In a WhatsApp chat, with the text input empty, tap the mic and grant microphone permission. A `● 0:07`-style timer appears between cancel (✕) and send icons. With Compose: Full screen, the bottom bar shows the same.
  2. Tap send. The other phone receives a voice note that plays. Tapping ✕ instead discards the recording.
  3. Repeat steps 1–2 in a Signal chat.
  4. Check that incoming voice notes play on both platforms.

## Maintaining this file

- **Fix lands**: its README Known issues line moves here with verification steps, under the release it ships in. A *(partial)* entry also keeps a one-line open entry in the README.
- **User confirms on device**: delete the entry, and any *(partial)* README line it has. Only delete on the user's explicit confirmation. A code change or a passing test doesn't count. The fix history stays in git.
- **Verification fails**: move it back to README Known issues as an open bug, saying what you saw.
- When a release section empties, delete it. Each release candidate of the version in progress keeps its own section. Entries still open when the next version is released move under Earlier fixes, a section per release.
