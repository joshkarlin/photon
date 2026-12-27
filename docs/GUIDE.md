# Using Photon

Every kind of message and every setting. For installing and first setup, see the [README](../README.md).

- [The chat list](#the-chat-list)
- [In a chat](#in-a-chat)
- [Calls](#calls)
- [Settings](#settings)
- [Permissions](#permissions)

## The chat list

The bottom bar holds Settings, the platform filter and New message. The filter reads ALL CHATS, SMS, WHATSAPP or SIGNAL: tap it to switch, or to link a platform you haven't yet. All Chats shows every platform's chats, newest first, with an icon for each one's platform.

A row shows the chat's name, a crossed-out speaker if it's muted, its unread count and the time of its last message. Chats you've archived on your main phone are in Settings › Archived Chats.

**New message** searches your LP3 contacts and every platform's chats by name or number. Type a whole phone number to message someone new. The keypad button at the bottom switches to number entry. If a person can be reached more than one way, a Send via page lists WhatsApp, Signal and SMS, each as "existing chat" or "new chat", or greyed out with the reason.

## In a chat

Threads follow the LightOS look: no bubbles, received messages on the left, yours on the right.

- **One-to-one chats** have a time above the first message of each run (a change of sender, or a gap of more than 15 minutes). Tap any other message to see its time and whether it was delivered or read.
- **Groups** have a "Name  12:36" line above each run of incoming messages.
- **Calls and timer changes** are one centred line, such as "Missed voice call · 14:02" or "Disappearing messages · 1 week". While a chat's messages disappear, its title has "disappearing · 1 week" under it.
- **When a platform is offline** for more than a few seconds, its chats have "connecting" or "disconnected" under the title.
- **Formatting**: bold, italic, strikethrough, code and quotes are drawn as such. On WhatsApp, type `*bold*` or `_italic_` yourself. Tap a message with a covered spoiler to read it.
- **View-once media** reads "[ view-once photo · open on your phone ]". A WhatsApp message your main phone hasn't passed on yet reads "[ waiting for this message · open on your phone ]" until it arrives.
- **Locations** show the place's name or address with its coordinates beneath. Tap one to open it in a map app. With more than one installed, Photon asks which.
- **Map links** from Google Maps, Apple Maps and OpenStreetMap are places too, when the link has its coordinates in it. Tap a message that's only a link. With other words, or on a photo or video, long-press for Open Map. Short links (maps.app.goo.gl) don't have the coordinates, nor do directions to a place by name.
- **Polls** show the options with their votes. Tap one to open it, pick, and tap VOTE. Opening it again shows who voted for what, unless whoever sent it hid that, and lets you change or remove your vote. The results count the votes Photon has seen: ones from before you linked are missing.
- **Stickers** show in colour and don't move. Tap one to see it larger.
- **Photos, videos and files** open full screen when tapped. Save is at the top right: photos go to Pictures/Photon, videos to Movies/Photon and everything else to Download/Photon.

### Message actions

Long-press a message for its actions. Only the ones that apply are listed:

- **Reply**. Swiping the message does the same.
- **React**, on other people's messages.
- **Edit**, on a text you've sent: for 15 minutes on WhatsApp, and a day on Signal. Your message goes in the text field; send it to change it for everyone, or tap the cross to stop. What you were writing comes back afterwards. An edited message says "edited" when you tap it.
- **Retry**, on a message that failed to send.
- **Open Map**, on a message with a map link among its words, or in a photo's or video's caption.
- **Copy**. A photo or video has Copy Photo or Copy Video, and Copy Text for its caption.
- **Delete** removes the message from Photon only.
- **Delete for Everyone**, on your own messages, asks first.

SMS messages offer only Copy and Retry.

### Writing and sending

- **Attach (+)** opens Photos, Files and Location. On WhatsApp it also has Stickers: the ones you've starred on your main phone. Tap one to send it.
- **Location** finds where you are and says how close it is ("within 12 m"). Nothing goes until you tap Send. WhatsApp gets a pin; Signal and SMS get a Google Maps link, which any phone can open. It needs the phone's location turned on, and can take a minute indoors.
- **Voice notes**: the microphone beside the text field records one.
- **A message that doesn't go** says "Send failed" and stays in the chat: long-press it for Retry.
- **Paste** is a button under the Light keyboard, shown when there's something to paste. In the full-screen editor it's at the top right of an empty message. With the system keyboard, long-press the text field. A pasted photo or video is shown before you send it.
- **The keyboard** shows when you tap the text field, and hides when you tap the thread or turn the dial.

SMS chats send text only: Attach has just Location, and there are no voice notes.

### Read receipts

Opening a chat marks it read on your other devices. Whether the people you're talking to are told follows your main phone's Read receipts setting, on WhatsApp and Signal. On Signal, someone whose message request you haven't accepted is never told.

### A chat's title

Tap the title for the person or group:

- **Call** places a WhatsApp voice call.
- **Call by Phone** hands the number to the LP3's Phone tool. Nothing is dialled until you press call there.
- **Add Contact** or **Edit Contact** saves the person to the LP3's contacts.
- **A group** lists its members. Tap one for their own page, which adds Message.

## Calls

Photon answers and places one-to-one WhatsApp voice calls.

- **A ringing call** opens its own page with DECLINE and ANSWER, over the lock screen too. This needs Call Screen turned on (see [Notifications](#notifications)).
- **During a call** the page has mute, END and speaker. Back leaves the call running.
- **The call banner** at the top of every Photon page shows a call that's ringing or under way. Tap it to go back to the call.
- **A call line in a chat** calls back when tapped.

Video and group calls ring, but can only be answered on your main phone. Signal calls can't be answered or placed in Photon.

## Settings

Settings is the gear at the bottom left of the chat list. Each row shows how it's set.

### WhatsApp and Signal

Each row shows its connection: Connected, Connecting, Not linked, Update needed or Disconnected. Its page has:

- **Reconnect** drops the connection and opens a new one. If it fails, the row says why.
- **Unlink** asks first. Then it removes Photon from your account's linked devices and deletes that platform's messages from this phone. Your main phone keeps them.
- **Link Device** is all an unlinked platform offers.

### Notifications

| Setting | Options | Default |
|---|---|---|
| Messages | Sound / Vibrate / Silent / Off | Sound |
| Calls | Sound / Vibrate / Silent / Off | Your Messages level |
| Call Tones | Analog / Pulse / Marimba / Breath / Arcade / Cat | Analog |
| Call Screen | On, or the Android permission it needs | |

- **Messages** sets how a new WhatsApp or Signal message alerts you. Muted chats stay quiet. SMS alerts come from the LP3's own Messages tool, not Photon.
- **Calls** sets how ringing and missed calls alert you. At Sound or Vibrate, a call keeps ringing or buzzing until it ends or 60 seconds pass. Calls ring in muted chats too. With Messages Off and Calls on Vibrate, messages stay quiet but you still know when someone calls.
- **Call Tones** are the ringing tone you hear while you call someone, and the tone as a call ends. Picking a set plays it.
- **Call Screen**: LightOS doesn't show other apps' notifications, so a ringing WhatsApp call opens a page of Photon's own. That needs two Android permissions: display over other apps, and full-screen notifications. The row names the one that's missing and opens Android's page for it.

### Typing

| Setting | Options | Default |
|---|---|---|
| Compose | Inline / Full screen | Inline |
| Keyboard | System / Light | System |
| Dictation | Off / English | Off |
| Scroll Dial | Off / Slow / Medium / Fast | Medium |

- **Compose**: Inline keeps a text field under the thread. Full screen follows LightOS Messages: the thread has attach (+), voice note and compose along the bottom, and compose opens a full-screen editor.
- **Keyboard**: System is the keyboard installed on the phone. Light is the LP3 keyboard from the Light SDK.
- **Dictation**: English downloads a speech model (108 MB) and adds a microphone under the LP3 keyboard and in the full-screen editor's bottom bar. The microphone beside the message field still records voice notes. Words go in at the cursor as you pause. It runs on the phone: nothing you say leaves it. Off deletes the model. With Compose: Inline and Keyboard: System there's no microphone for it, and the row says so.
- **Scroll Dial** sets how far one turn of the dial scrolls chats and menus. Off hands the dial back to LightOS, which uses it for brightness.

### History

| Setting | Options |
|---|---|
| Keep | Everything / 1 year / 3 months / 1 month / 1 week / 1 day |
| Per Chat | No limit / 500 / 200 / 100 / 50 / 25 messages |
| Photos and Files | Deleted after viewing |

How much WhatsApp and Signal history Photon keeps on this phone. Your main phone keeps everything. Photon asks once, as you link the first account: a week, a month or everything.

Choosing a limit that keeps less deletes messages from this phone, so it asks first. Per Chat is off while Keep is Everything.

### About

The version, then:

- **Permissions** shows only while Android withholds a permission Photon uses. It names what's missing and opens Android's page for Photon.
- **Privacy** says what Photon connects to and what it stores. The same statement is in [PRIVACY.md](../PRIVACY.md).
- **Licences** lists Photon's licence and those of the code it includes.

### Archived Chats

The chats you've archived on your main phone, from every platform. Archive and unarchive them there.

## Permissions

Photon asks for each permission when it's first needed:

- **Notifications and contacts**: when the chat list first shows with a platform linked.
- **SMS**: when you first choose SMS.
- **Microphone**: when you record a voice note, call or dictate.
- **Location**: when you open Attach › Location. Approximate will do, but the page then finds you only roughly.
- **Contact editing**: when you save a contact.

Photon works without any you refuse. Grant one later from Settings › About › Permissions.
