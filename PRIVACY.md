# Privacy

Photon is a messaging app that runs entirely on your Light Phone III. This page says what it connects to, what it stores, and what it never does.

## What Photon doesn't do

- It has no servers and no account of its own. Nobody runs a relay between you and WhatsApp or Signal.
- No analytics, no ads, no crash reports, no telemetry of any kind.
- It never uploads your contacts. WhatsApp is asked about one number at a time, only when you start a new chat with it.
- It doesn't follow where you are. Your location is read only while the page for sending it is open, and goes only to the chat you send it to.
- Dictation runs on the phone. Nothing you say leaves it.

## What Photon connects to

| Connects to | When | Why |
|---|---|---|
| WhatsApp's servers | While WhatsApp is linked | Sending and receiving, as a linked device of your account |
| Signal's servers | While Signal is linked | Sending and receiving, as a linked device of your account |
| The call relays Signal names | During a Signal call, and while one rings | Carrying the call's sound, which is end-to-end encrypted. Always through a relay, so the other person doesn't see your IP address |
| Google's DNS (8.8.8.8) | While WhatsApp is linked | The WhatsApp bridge looks up WhatsApp's server names there |
| GitHub (github.com) | Once, if you turn on Dictation | Downloading the speech model (108 MB) |

A location you send on Signal or by SMS is a Google Maps link. Writing the link contacts nobody; whoever opens it in a browser contacts Google. Photon shows no maps itself: a place you tap is handed to the map app you choose.

SMS goes through the phone's own radio, as in any SMS app.

WhatsApp and Signal see what they see of any linked device: your account, your IP address, who you message and when. Message contents are end-to-end encrypted by each service's own protocol. WhatsApp shows you as online only while Photon is on screen. Opening a chat tells its sender you've read it only if read receipts are on in that app on your main phone.

## What Photon stores on the phone

- **Messages, chats and contact names** from WhatsApp and Signal, in Photon's private app storage. How much is kept is your choice (Settings › History): everything, or a rolling window. Chats with disappearing messages also follow their own timer.
- **Encryption keys and the link to each account** (the WhatsApp session, the Signal identity).
- **Photos, videos and files** you open are downloaded, then deleted a few minutes after viewing unless you save them. Saved files go to Pictures/Photon, Movies/Photon or Download/Photon, where other apps can see them.
- **Stickers** are downloaded as they arrive and kept as long as their message, so the chat can show them. The stickers you've starred in WhatsApp are downloaded too, and kept until you unstar them. **Voice notes** are downloaded as they arrive too, and deleted a few minutes later.
- **A photo or video you copy** is kept, for the clipboard, until you copy something else, for a day at most. Only an app you paste it into can read it. Text you copy goes on Android's clipboard, which other apps can read while they're on screen.
- **SMS** is read from Android's own SMS store. Photon keeps only which SMS chats you've read.
- **The dictation model**, if you turned Dictation on. Turning it off deletes it.
- **Your settings.**

Other apps can't read Photon's private storage. It isn't encrypted beyond the phone's own storage encryption, so anyone who can unlock the phone can open Photon.

Nothing is backed up: Photon is excluded from Android's cloud backup and phone-to-phone transfer, because a copied WhatsApp session or Signal identity would put two devices on one link.

## Logs

Photon writes diagnostic lines to Android's system log, which stays on the phone and is readable only over USB debugging. They leave out message text and names, and cut phone numbers and account, chat and group ids to their last four characters. Read a log before you share it: an error can carry text Photon didn't write.

## Permissions

Each is asked for when first needed, and Photon works without any you refuse.

| Permission | Used for |
|---|---|
| Notifications | Message and call notifications |
| Contacts | Showing your LP3 contacts' names, New message, and saving a contact |
| SMS (read and send) | The SMS chats |
| Location | Sending your location, from its page in Attach |
| Microphone | Voice notes, calls and dictation |
| Display over other apps, full-screen notifications | Showing a ringing call (Settings › Notifications › Call Screen) |

Photon doesn't ask for the camera or your files. Attachments come through Android's own pickers, which hand over only what you choose.

## Removing your data

- **Settings › WhatsApp or Signal › Unlink** removes Photon from that account's linked devices and deletes that platform's messages and keys from the phone.
- **Uninstalling Photon** deletes everything it stored, except files you saved.
- Your main phone and the services keep their own copies; Photon can't delete those, other than with Delete for Everyone on a message you sent.

## Third parties

Photon isn't affiliated with WhatsApp, Meta, Signal or Light. Your use of WhatsApp and Signal through Photon is still covered by their own terms and privacy policies.

## Questions

Open an issue at <https://github.com/joshkarlin/photon/issues>.
