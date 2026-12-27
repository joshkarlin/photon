package main

import (
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"go.mau.fi/whatsmeow"
	"go.mau.fi/whatsmeow/appstate"
	waE2E "go.mau.fi/whatsmeow/proto/waE2E"
	"go.mau.fi/whatsmeow/types"
	waLog "go.mau.fi/whatsmeow/util/log"
	"google.golang.org/protobuf/proto"
)

// RetentionConfig controls how long messages and media are kept.
type RetentionConfig struct {
	MaxMessages  int // Max messages per conversation (0 = unlimited)
	MaxDays      int // Max age in days (0 = unlimited)
	MediaTTLMins int // Minutes before temp media files are deleted
}

// Bridge holds the whatsmeow client, the message DB, and the line to Kotlin.
type Bridge struct {
	client *whatsmeow.Client
	// voice answers and places calls (voice.go); nil until setupVoice.
	voice   *voiceCalls
	msgDB   *sql.DB
	dataDir string
	log     waLog.Logger

	// appOpen is whether Photon is on screen, which is when the user shows
	// as online (presence.go).
	appOpen atomic.Bool

	mu        sync.RWMutex
	retention RetentionConfig

	// out carries responses and events to Kotlin (stdout); see transport.go.
	out *lineWriter
	// emit delivers one outbound event envelope to Kotlin. NewBridge wires it
	// to the transport; tests swap in a recorder.
	emit func(Envelope)

	connectionStateMu sync.RWMutex
	connectionState   string
	connectionReason  string
	reconnectMu       sync.Mutex
	reconnectNext     time.Time
	reconnectDelay    time.Duration
	reconnectPaused   bool
	// dialing: an ensureConnection attempt is under way. redial: retry it at
	// once if it fails. loginPendingSince: when the open socket was first
	// seen not logged in (zero = not seen). All under reconnectMu.
	dialing           bool
	redial            bool
	loginPendingSince time.Time
	// pausedUntil: when a pause (reconnectPaused) ends by itself (zero = only
	// the user ends it). pauseDelay: the last pause's length, doubled for the
	// next. connectedSince: zero while not connected. All under reconnectMu.
	pausedUntil    time.Time
	pauseDelay     time.Duration
	connectedSince time.Time
	// connOverride stands in for the client's connection in tests.
	connOverride waConnection

	// reconcileTimer runs the reconcile a while after the latest connect.
	reconcileTimerMu sync.Mutex
	reconcileTimer   *time.Timer

	groupNameMu sync.Mutex
	groupNames  map[string]cachedGroupName

	pairing    pairing
	calls      callTracker
	reconciler coalescer
	favourites favouriteFetcher

	// retryDelay is the first wait before retrying a database write that
	// failed (see applyRevoke).
	retryDelay time.Duration

	// isOnWhatsApp asks WhatsApp which phone numbers it knows (see
	// CheckOnWhatsApp). Nil uses the client; tests answer instead.
	isOnWhatsApp func(ctx context.Context, phones []string) ([]types.IsOnWhatsAppResponse, error)

	// groupInfoFetcher fetches a group's info for GroupMembers. Nil uses
	// the client; tests answer instead.
	groupInfoFetcher func(ctx context.Context, jid types.JID) (*types.GroupInfo, error)

	// mediaUploader and messageSender reach WhatsApp for media sends and
	// retries (see uploadMedia and sendWithID). Nil uses the client; tests
	// stand in for WhatsApp instead.
	mediaUploader func(ctx context.Context, data []byte, mediaType whatsmeow.MediaType) (whatsmeow.UploadResponse, error)
	messageSender func(ctx context.Context, to types.JID, msg *waE2E.Message, extra ...whatsmeow.SendRequestExtra) (whatsmeow.SendResponse, error)

	// mediaDownloader fetches a message's media for DownloadMedia. Nil uses
	// the client; tests answer instead.
	mediaDownloader func(ctx context.Context, media whatsmeow.DownloadableMessage) ([]byte, error)

	// appStateFetcher reads a whole app-state collection for readFavourites.
	// Nil uses the client; tests answer instead.
	appStateFetcher func(ctx context.Context, name appstate.WAPatchName) ([]appstate.Mutation, error)
}

// NewBridge creates a new Bridge instance.
func NewBridge(client *whatsmeow.Client, msgDB *sql.DB, dataDir string, log waLog.Logger) *Bridge {
	b := &Bridge{
		client:          client,
		msgDB:           msgDB,
		dataDir:         dataDir,
		log:             log,
		connectionState: "disconnected",
		retryDelay:      time.Second,
		groupNames:      make(map[string]cachedGroupName),
		retention: RetentionConfig{
			MaxMessages:  50,
			MaxDays:      7,
			MediaTTLMins: 5,
		},
	}
	b.emit = b.writeEvent
	return b
}

// SetRetention updates the retention configuration.
func (b *Bridge) SetRetention(maxMessages, maxDays, mediaTTLMins int) {
	b.mu.Lock()
	defer b.mu.Unlock()
	// 0 keeps everything; a negative value wasn't given, and leaves the limit.
	if maxMessages >= 0 {
		b.retention.MaxMessages = maxMessages
	}
	if maxDays >= 0 {
		b.retention.MaxDays = maxDays
	}
	if mediaTTLMins > 0 {
		b.retention.MediaTTLMins = mediaTTLMins
	}
}

// StartPruning runs periodic cleanup of old messages and temp media, and
// deletes disappearing messages as their timers run out: at once (they may
// have run out while the bridge was down), then every minute.
func (b *Bridge) StartPruning(ctx context.Context) {
	go func() {
		b.expireMessages(time.Now().Unix())
		ticker := time.NewTicker(5 * time.Minute)
		defer ticker.Stop()
		expiry := time.NewTicker(expiryInterval)
		defer expiry.Stop()
		for {
			select {
			case <-ctx.Done():
				return
			case <-expiry.C:
				b.expireMessages(time.Now().Unix())
			case <-ticker.C:
				b.pruneMessages()
				b.pruneMedia()
			}
		}
	}()
}

// expiryInterval is how often disappeared messages are looked for; one
// lingers at most this long past its time.
const expiryInterval = time.Minute

// pruneMessages deletes what the retention settings no longer keep: messages
// past the age limit, then each chat's oldest beyond the count limit. They
// go as disappeared ones do (removeMessages), so unread counts, previews and
// notifications follow. Chats left empty go too.
func (b *Bridge) pruneMessages() {
	b.mu.RLock()
	cfg := b.retention
	b.mu.RUnlock()

	if cfg.MaxDays > 0 {
		cutoff := time.Now().Unix() - int64(cfg.MaxDays*86400)
		ids, err := b.messageIDs(`SELECT id FROM messages WHERE timestamp < ?`, cutoff)
		if err != nil {
			b.log.Warnf("Prune by age failed: %v", err)
		} else if len(ids) > 0 {
			b.log.Infof("Pruning %d messages older than %d days", len(ids), cfg.MaxDays)
			b.removeMessages(ids, removedByRetention, 0)
		}
	}

	if cfg.MaxMessages > 0 {
		ids, err := b.messageIDs(`SELECT id FROM (
				SELECT id, ROW_NUMBER() OVER (PARTITION BY conversation_jid ORDER BY timestamp DESC, _rowid_ DESC) AS n
				FROM messages
			) WHERE n > ?`, cfg.MaxMessages)
		if err != nil {
			b.log.Warnf("Prune by count failed: %v", err)
		} else if len(ids) > 0 {
			b.log.Infof("Pruning %d messages over the %d per chat limit", len(ids), cfg.MaxMessages)
			b.removeMessages(ids, removedByRetention, 0)
		}
	}

	// Reactions to messages deleted some other way, and polls.
	for _, table := range attachedTables {
		if _, err := b.msgDB.Exec(`DELETE FROM ` + table + ` WHERE message_id NOT IN (SELECT id FROM messages)`); err != nil {
			b.log.Warnf("Pruning orphaned %s failed: %v", table, err)
		}
	}

	// Remove empty conversations (no messages left), except those holding
	// state that arrives once: a disappearing timer (which Photon's sends
	// must keep carrying), a mute still in force, or an archive.
	if _, err := b.msgDB.Exec(`DELETE FROM conversations WHERE jid NOT IN (SELECT DISTINCT conversation_jid FROM messages)
		AND disappearing_seconds = 0 AND is_archived = 0 AND muted_until <> -1 AND muted_until <= ?`, time.Now().Unix()); err != nil {
		b.log.Warnf("Pruning empty conversations failed: %v", err)
	}
}

// removedByRetention is the messages_removed reason for pruned messages.
const removedByRetention = "retention"

// messageIDs runs a query that selects message ids and returns them, with
// the cursor closed before anything is deleted.
func (b *Bridge) messageIDs(query string, args ...any) ([]string, error) {
	rows, err := b.msgDB.Query(query, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var ids []string
	for rows.Next() {
		var id string
		if err := rows.Scan(&id); err != nil {
			return nil, err
		}
		ids = append(ids, id)
	}
	return ids, rows.Err()
}

func (b *Bridge) pruneMedia() {
	b.mu.RLock()
	ttl := b.retention.MediaTTLMins
	b.mu.RUnlock()

	if ttl <= 0 {
		return
	}

	cutoff := time.Now().Add(-time.Duration(ttl) * time.Minute)
	// Thumbnails (saveThumbnail) follow the same age policy as full media.
	b.pruneMediaDir(filepath.Join(b.dataDir, "media"), cutoff, "media_url")
	b.pruneMediaDir(filepath.Join(b.dataDir, "thumbs"), cutoff, "thumbnail_path")
}

// pruneMediaDir deletes files older than cutoff and NULLs the given messages
// column (files are named <messageID>.<ext>) so the UI stops referencing the
// deleted path and offers re-download where applicable. A sticker's file is
// kept for as long as its message, as the chat shows it.
func (b *Bridge) pruneMediaDir(dir string, cutoff time.Time, column string) {
	entries, err := os.ReadDir(dir)
	if err != nil {
		return
	}

	for _, entry := range entries {
		if entry.IsDir() {
			continue
		}
		info, err := entry.Info()
		if err != nil {
			continue
		}
		if info.ModTime().Before(cutoff) {
			msgID := strings.TrimSuffix(entry.Name(), filepath.Ext(entry.Name()))
			if b.isSticker(msgID) {
				continue
			}
			os.Remove(filepath.Join(dir, entry.Name()))
			b.msgDB.Exec(`UPDATE messages SET `+column+` = NULL WHERE id = ?`, msgID)
		}
	}
}

// isSticker reports whether msgID is a stored sticker. One deleted for
// everyone no longer is.
func (b *Bridge) isSticker(msgID string) bool {
	var found int
	err := b.msgDB.QueryRow(`SELECT 1 FROM messages WHERE id = ? AND content_type = 'sticker'`, msgID).Scan(&found)
	return err == nil
}

// BroadcastEvent sends a JSON event to Kotlin.
func (b *Bridge) BroadcastEvent(eventType string, payload interface{}) {
	payloadBytes, err := json.Marshal(payload)
	if err != nil {
		b.log.Errorf("Failed to marshal event payload: %v", err)
		return
	}

	if b.emit != nil {
		b.emit(Envelope{Type: eventType, Payload: payloadBytes})
	}
}

// markMessageFailed flips an outgoing row to "failed" and notifies the UI so
// it can offer retry.
func (b *Bridge) markMessageFailed(jid, id string) {
	b.UpdateMessageStatus(id, "failed")
	b.BroadcastEvent("message_updated", MessageUpdatedEvent{
		ConversationJID: jid, MessageID: id,
	})
}

// markMessageSent records a server-confirmed send. The row adopts the
// server's timestamp (replacing the optimistic local one) so it sorts
// correctly relative to messages that arrived during the send.
func (b *Bridge) markMessageSent(jid, id string, ts int64, timer uint32) {
	b.UpdateMessageStatusAndTimestamp(id, "sent", ts, expiryAfter(ts, timer))
	b.UpsertConversation(jid, rankedName{}, id, ts)
	b.BroadcastEvent("message_updated", MessageUpdatedEvent{
		ConversationJID: jid, MessageID: id,
	})
}

// appMessageID matches the IDs the app gives messages it asks for: shaped as
// WhatsApp Web's (whatsmeow's GenerateMessageID).
var appMessageID = regexp.MustCompile(`^3EB0[0-9A-F]{18}$`)

// outgoingID is the ID to send a message under: the one the app asked for,
// so that it can tell whether a bridge that stopped had stored the message,
// and ask the next one to send it without the chat getting it twice.
func (b *Bridge) outgoingID(requested string) string {
	if appMessageID.MatchString(requested) {
		return requested
	}
	return b.client.GenerateMessageID()
}

// SendTextMessage sends a text message to the given JID.
//
// The message is written to the local DB BEFORE the network send with
// status="sending" using a client-generated stanza ID, so the UI can show
// the outgoing message immediately and reflect the final state once the
// send returns. On failure the status flips to "failed" instead of the row
// being discarded — the UI then offers retry via RetryMessage(id), which
// reuses the same stanza ID so WhatsApp's server deduplicates if the
// original happened to reach the server before the error propagated.
// messageID is the ID the app gave the message (outgoingID), or empty.
func (b *Bridge) SendTextMessage(ctx context.Context, jid, text, replyToID, messageID string) (string, int64, error) {
	return b.sendInline(ctx, jid, "text", text, "", replyToID, messageID)
}

// sendInline stores and sends a message that needs no upload: a text, or a
// place (mediaURL its geo: URI).
func (b *Bridge) sendInline(ctx context.Context, jid, contentType, text, mediaURL, replyToID, messageID string) (string, int64, error) {
	targetJID, err := types.ParseJID(jid)
	if err != nil {
		return "", 0, err
	}
	// Resolve @lid targets so the conversation row keys by phone JID and
	// doesn't duplicate a row handleMessage stored under the resolved JID.
	targetJID = b.resolveLIDJID(targetJID)
	jid = targetJID.String()

	id := b.outgoingID(messageID)
	ts := time.Now().Unix()

	b.InsertMessage(&MessageRow{
		ID:              id,
		ConversationJID: jid,
		SenderJID:       b.client.Store.ID.String(),
		Timestamp:       ts,
		ContentType:     contentType,
		TextBody:        sql.NullString{String: text, Valid: text != ""},
		MediaURL:        sql.NullString{String: mediaURL, Valid: mediaURL != ""},
		ReplyToID:       sql.NullString{String: replyToID, Valid: replyToID != ""},
		IsFromMe:        true,
		Status:          "sending",
		ExpiresAt:       expiryAfter(ts, b.sendTimer(jid).seconds),
	})
	b.UpsertConversation(jid, rankedName{}, id, ts)
	b.BroadcastEvent("new_message", b.newMessageEvent(jid, id, b.client.Store.ID.ToNonAD().String(), text, contentType, true))

	b.refreshGroupTimer(ctx, targetJID)
	ctxInfo, timer := b.outgoingContext(jid, replyToID)
	msg, err := inlineMessage(contentType, text, mediaURL, ctxInfo)
	if err != nil {
		b.markMessageFailed(jid, id)
		return id, ts, err
	}
	resp, err := b.sendWithID(ctx, targetJID, msg, id)
	if err != nil {
		b.markMessageFailed(jid, id)
		return id, ts, err
	}

	b.markMessageSent(jid, id, resp.Timestamp.Unix(), timer)
	return id, resp.Timestamp.Unix(), nil
}

// isInline reports whether a stored message is sent without an upload
// (sendInline).
func isInline(contentType string) bool {
	return contentType == "text" || contentType == "" || contentType == contentLocation
}

// inlineMessage is the message a row that needs no upload goes out as.
func inlineMessage(contentType, text, mediaURL string, ctxInfo *waE2E.ContextInfo) (*waE2E.Message, error) {
	if contentType == contentLocation {
		return buildLocationMessage(mediaURL, text, ctxInfo)
	}
	if text == "" {
		return nil, errors.New("text row has empty body")
	}
	return buildTextMessage(text, ctxInfo), nil
}

// RetryMessage re-attempts a failed outgoing message, text or media, under
// its original stanza ID. Returns an error if the row can't be found, isn't
// from us, or has nothing left to send.
func (b *Bridge) RetryMessage(ctx context.Context, messageID string) error {
	var jid, text, replyToID, contentType, mediaMime, mediaURL string
	err := b.msgDB.QueryRowContext(ctx, `
		SELECT conversation_jid, COALESCE(text_body, ''), COALESCE(reply_to_id, ''),
		       content_type, COALESCE(media_mime, ''), COALESCE(media_url, '')
		  FROM messages WHERE id = ? AND is_from_me = 1
	`, messageID).Scan(&jid, &text, &replyToID, &contentType, &mediaMime, &mediaURL)
	if err != nil {
		return fmt.Errorf("retry: row not found: %w", err)
	}

	targetJID, err := types.ParseJID(jid)
	if err != nil {
		b.markMessageFailed(jid, messageID)
		return err
	}

	b.UpdateMessageStatus(messageID, "sending")
	b.BroadcastEvent("message_updated", MessageUpdatedEvent{
		ConversationJID: jid, MessageID: messageID,
	})

	// Inline messages (texts and places) and media diverge only in how the *.Message is built. Media must
	// re-read the original local source file (media_url for outgoing rows is
	// the file the user picked, not a downloaded copy) and re-upload to the
	// CDN before sending — the original upload's URL/keys aren't persisted.
	// Both reuse the original stanza ID so recipients dedupe a retry that
	// actually went through the first time.
	inline := isInline(contentType)
	// As a first send: an upload may take longer, a text may not.
	timeout := mediaSendTimeout
	if inline {
		timeout = sendTimeout
	}
	ctx, cancel := context.WithTimeout(ctx, timeout)
	defer cancel()
	b.refreshGroupTimer(ctx, targetJID)
	ctxInfo, timer := b.outgoingContext(jid, replyToID)
	var msg *waE2E.Message
	if inline {
		if msg, err = inlineMessage(contentType, text, mediaURL, ctxInfo); err != nil {
			b.markMessageFailed(jid, messageID)
			return fmt.Errorf("retry: %w", err)
		}
	} else {
		if mediaURL == "" {
			b.markMessageFailed(jid, messageID)
			return fmt.Errorf("retry: media row has no source file path")
		}
		if err := b.sendableFile(mediaURL); err != nil {
			b.markMessageFailed(jid, messageID)
			return fmt.Errorf("retry: %w", err)
		}
		data, err := os.ReadFile(mediaURL)
		if err != nil {
			b.markMessageFailed(jid, messageID)
			return fmt.Errorf("retry: source file gone (%s): %w", mediaURL, err)
		}
		_, mediaType := mediaKind(mediaMime)
		resp, err := b.uploadMedia(ctx, data, mediaType)
		if err != nil {
			b.markMessageFailed(jid, messageID)
			return fmt.Errorf("retry: upload failed: %w", err)
		}
		// text_body holds the caption, or a document's file name.
		msg = buildFileMessage(resp, contentType, mediaMime, mediaTextOf(contentType, text), ctxInfo, data)
	}

	resp, err := b.sendWithID(ctx, targetJID, msg, messageID)
	if err != nil {
		b.markMessageFailed(jid, messageID)
		return err
	}
	b.markMessageSent(jid, messageID, resp.Timestamp.Unix(), timer)
	return nil
}

// DeleteMessage removes a message locally and, when forEveryone is set,
// revokes it on the network first (WhatsApp's "delete for everyone"). The
// revoke reuses the original stanza ID via BuildRevoke. If the revoke send
// fails we leave the local row intact so the user can retry rather than
// being left thinking it was deleted everywhere when it wasn't.
func (b *Bridge) DeleteMessage(ctx context.Context, jid, messageID string, forEveryone bool) error {
	if forEveryone {
		targetJID, err := types.ParseJID(jid)
		if err != nil {
			return err
		}
		targetJID = b.resolveLIDJID(targetJID)
		revoke := b.client.BuildRevoke(targetJID, types.EmptyJID, messageID)
		if _, err := b.sendMessage(ctx, targetJID, revoke); err != nil {
			return fmt.Errorf("revoke failed: %w", err)
		}
	}
	b.DeleteMessageRow(messageID)
	b.BroadcastEvent("message_updated", MessageUpdatedEvent{
		ConversationJID: jid, MessageID: messageID,
	})
	return nil
}

// SendTyping sends a typing or paused indicator.
func (b *Bridge) SendTyping(ctx context.Context, jid string, composing bool) error {
	targetJID, err := types.ParseJID(jid)
	if err != nil {
		return err
	}

	state := types.ChatPresenceComposing
	if !composing {
		state = types.ChatPresencePaused
	}
	return b.client.SendChatPresence(ctx, targetJID, state, "")
}

// MarkRead marks messages as read.
//
// For DMs, the sender (participant) is ignored by whatsmeow, so a single call
// covers all message IDs. For group chats the participant MUST be the actual
// user who sent each message, and whatsmeow requires one MarkRead call per
// distinct sender — passing our own JID produced malformed receipts that never
// cleared the unread badge on the primary device. So for groups we look up each
// message's sender and batch the read receipts per sender.
func (b *Bridge) MarkRead(ctx context.Context, jid string, messageIDs []string) error {
	targetJID, err := types.ParseJID(jid)
	if err != nil {
		return err
	}

	isGroup := targetJID.Server == types.GroupServer
	if !isGroup {
		ids := make([]types.MessageID, len(messageIDs))
		for i, id := range messageIDs {
			ids[i] = types.MessageID(id)
		}
		return b.client.MarkRead(ctx, ids, time.Now(), targetJID, types.EmptyJID)
	}

	// Group: bucket message IDs by their sender, then one receipt per sender.
	senders := b.SendersForMessages(messageIDs)
	bySender := make(map[string][]types.MessageID)
	for _, id := range messageIDs {
		sender := senders[id]
		if sender == "" {
			continue
		}
		bySender[sender] = append(bySender[sender], types.MessageID(id))
	}
	var firstErr error
	for sender, ids := range bySender {
		senderJID, perr := types.ParseJID(sender)
		if perr != nil {
			if firstErr == nil {
				firstErr = perr
			}
			continue
		}
		if err := b.client.MarkRead(ctx, ids, time.Now(), targetJID, senderJID); err != nil && firstErr == nil {
			firstErr = err
		}
	}
	return firstErr
}

// Logout disconnects and removes the device from WhatsApp.
func (b *Bridge) Logout() error {
	return b.client.Logout(context.Background())
}

// buildTextMessage is a text message; one with a context (a reply, a
// disappearing timer; see outgoingContext) is an extended text.
func buildTextMessage(text string, ctx *waE2E.ContextInfo) *waE2E.Message {
	if ctx == nil {
		return &waE2E.Message{
			Conversation: proto.String(text),
		}
	}

	return &waE2E.Message{
		ExtendedTextMessage: &waE2E.ExtendedTextMessage{
			Text:        proto.String(text),
			ContextInfo: ctx,
		},
	}
}
