# Roadmap

Where Photon goes next. What has shipped is in the [changelog](../CHANGELOG.md), and open bugs and limits are in the README's [Known issues](../README.md#known-issues). Effort is S, M or L.

Out of scope on purpose: setting a chat's disappearing-messages timer (Photon follows the phone's), sticker images, link previews, stories, payments, MMS and group SMS, taking photos, and anything that needs a server. LightOS already handles SMS, so SMS in Photon is only for completeness.

## Next

- **0.7.0 on the phone.** Confirm the checks in [`VERIFY.md`](VERIFY.md), then release it and list Photon on BrightMarket.
- **Text formatting (S–M), straight after 0.7.0.** Show WhatsApp's markers (`*bold*`, `_italic_`, `~strike~`, `` `mono` ``, quotes, lists) and Signal's style ranges as formatting, with Signal spoilers covered until tapped, and strip markers from previews, notifications and quotes. No formatting toolbar, and no styled sends on Signal at first. Check which Akkurat weights the LP3 has before choosing how bold and italic look: faked ones don't belong on that screen.
- **Connection, the rest (S–M).**
  - Say in a chat when its platform is reconnecting.
  - Store a WhatsApp send made while the bridge restarts, so it can be retried.
  - Use the phone's own DNS for WhatsApp, not 8.8.8.8.
  - Don't let a replaced WhatsApp stream stop reconnecting until Settings › Reconnect.
- **Old WhatsApp media (S–M).** Ask the phone to re-upload media whose copy on WhatsApp's servers has expired.
- **WhatsApp calls, the rest.** A call row for calls placed from Photon. Later: Android's calling framework (ConnectionService) for Bluetooth headsets, video calls, group calls.
- **Signal calls (research).** Whether RingRTC can run in Photon, and what it costs.

## Later

- **Signal and WhatsApp loose ends (S each).**
  - Download a long Signal message's full text.
  - Follow WhatsApp's "disappear after read" timers.
  - Stop storing a sent transcript's profile key (yours) as the recipient's.
  - Test that a group transcript with no rows reads nothing, and that one leaves an unknown timer unknown. Test version 0 on media sends and retries.
  - Compare the transcript read cutoff against receive time, as Signal-Android does, not the sender's timestamp.
- **Polls (M per platform).** Both libraries support them. Both platforms show a poll as text for now.
  - WhatsApp: `DecryptPollVote` / `BuildPollVote`. Options are SHA-256 hashes; the latest vote per voter counts.
  - Signal: `pollCreate` / `pollVote` / `pollTerminate`, at protocol version 8.
  - In the chat: the question and options with counts. Tap to vote from a LightOS pick-list.
  - Risks: building a WhatsApp vote needs the poll sender's original JID (LID), and Signal's `voteCount` must go up across devices.
- **Notification batching (M).** A Delivery setting: Immediate / Hourly / 3 a day.
  - Use an alarm from the foreground service, not WorkManager.
  - Count unread at delivery time: "5 messages in 3 chats", one line per chat.
  - Calls always come through immediately.
  - Open: fixed or chosen times? Do mentions break through?
- **Location page and sending your location (M).** A page with a greyscale OpenStreetMap tile, cached like Journey's, and OPEN IN MAPS. Sending needs the location permission and one fix: WhatsApp sends a `LocationMessage`, Signal a maps link.
- **Editing your own messages (S–M).** The WhatsApp bridge already has `edit_message`. Signal has `sendEditMessage`.
- **Contact cards (S):** show the numbers, with Save. **Stickers (S):** show as their emoji. **GIFs (S):** label them.
- **Live locations (S).** Photon shows only the starting point. Update that row instead of notifying again, after checking whether updates reach linked devices at all.
- **Mute and archive from Photon.** WhatsApp is straightforward (app-state mute and archive). Signal needs a Storage Service write, which is riskier.
- **Signal reach and admin (L).** Reaching new numbers (contact discovery), group admin, and history restore.
- **Dictation (M).** Other languages, the system keyboard with inline compose, and dictation for other apps as Android's speech recogniser.
- **Message search (M).**
- **Storage used (S).** Show how much space history takes, in Settings › History.

## Maybe

- **PDF viewer (M).** Nothing on the LP3 opens PDFs or Office files. An in-app viewer would use `PdfRenderer`, in greyscale and scrolled with the dial, and show `text/*` as text. "Open with" only appears when another app can open the file.
- **Clearing LightOS's SMS notification (S–M).** LightOS holds the SMS role and posts a single message notification that ignores the provider's read flag. A NotificationListenerService could cancel it, all or nothing, once every SMS chat is read in Photon. Parked: SMS is only for completeness.

## Light SDK readiness

Photon will remain fully on-device; a developer-operated messaging relay is out of scope. Distribution through the Light SDK depends on Light supporting individually approved real-time/background capabilities and vetted protocol dependencies. See [lightphone/light-sdk#128](https://github.com/lightphone/light-sdk/issues/128) for the current discussion.

- [ ] Establish an on-device reliability baseline for each protocol: idle battery drain, memory use, socket uptime, reconnect frequency and backoff, and message latency over a representative 24-48 hour run
- [ ] Test and document lifecycle behavior for app foreground/background, screen lock, Wi-Fi/cellular transitions, airplane mode, process death, and reboot, with Signal and WhatsApp results recorded separately
- [ ] Add explicit per-protocol background-operation controls and status, including one action that closes connections and prevents automatic restart
- [ ] Publish a dependency inventory covering source, license, pinned version or commit, native artifacts and ABIs, update procedure, and reproducible build path
- [ ] Document protocol-specific distribution risks and support boundaries separately for WhatsApp, Signal, and SMS
- [ ] State clearly in the README and release notes that Photon is community-supported and that Light does not own protocol outages or compatibility failures
- [ ] Prototype Light SDK UI and navigation integration independently of protocol and background-service approval
- [ ] If Light exposes restricted real-time APIs, build a no-cloud SDK compatibility target and validate it against the lifecycle and reliability baseline above
- [ ] If Light accepts third-party protocol dependencies, request precise allowlist changes for Turasa `signal-service-java`, Signal's `libsignal-android`, and a vetted, reproducible Go/whatsmeow native artifact
