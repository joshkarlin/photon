package main

import (
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"testing"
	"time"

	"go.mau.fi/whatsmeow"
	waE2E "go.mau.fi/whatsmeow/proto/waE2E"
	"go.mau.fi/whatsmeow/types"
)

// timedWhatsApp stands in for WhatsApp, recording how long each call was
// given (zero = no deadline).
type timedWhatsApp struct {
	offline                bool
	sent                   []*waE2E.Message
	sendLimit, uploadLimit time.Duration
	groupLimit             time.Duration
	groupFetches           int
}

func limitOf(ctx context.Context) time.Duration {
	if d, ok := ctx.Deadline(); ok {
		return time.Until(d)
	}
	return 0
}

func (f *timedWhatsApp) attach(b *Bridge) {
	b.mediaUploader = func(ctx context.Context, _ []byte, _ whatsmeow.MediaType) (whatsmeow.UploadResponse, error) {
		f.uploadLimit = limitOf(ctx)
		return whatsmeow.UploadResponse{URL: "https://mmg.example/x", DirectPath: "/x"}, nil
	}
	b.messageSender = func(ctx context.Context, _ types.JID, msg *waE2E.Message, _ ...whatsmeow.SendRequestExtra) (whatsmeow.SendResponse, error) {
		f.sendLimit = limitOf(ctx)
		if f.offline {
			return whatsmeow.SendResponse{}, errors.New("offline")
		}
		f.sent = append(f.sent, msg)
		return whatsmeow.SendResponse{Timestamp: time.Unix(1_900_000_000, 0)}, nil
	}
	b.groupInfoFetcher = func(ctx context.Context, jid types.JID) (*types.GroupInfo, error) {
		f.groupLimit = limitOf(ctx)
		f.groupFetches++
		return &types.GroupInfo{JID: jid, GroupName: types.GroupName{Name: "Family"}}, nil
	}
}

// within reports whether a call's limit is the given timeout's: set, and
// no longer than it.
func within(limit, timeout time.Duration) bool {
	return limit > timeout-10*time.Second && limit <= timeout
}

func request(t *testing.T, b *Bridge, typ string, payload any) Envelope {
	t.Helper()
	return b.handleRequest(context.Background(), Envelope{ID: "r1", Type: typ, Payload: mustMarshal(payload)})
}

func failed(resp Envelope) bool {
	var e ErrorResponse
	return json.Unmarshal(resp.Payload, &e) == nil && e.Error != ""
}

const dmJID = "447700900123@s.whatsapp.net"

// A group send fetches the group's info first; that fetch counts against
// the send's time too.
func TestSendMessage_toAGroupBoundsTheInfoFetch(t *testing.T) {
	b := newFKClientBridge(t)
	fake := &timedWhatsApp{}
	fake.attach(b)

	resp := request(t, b, "send_message", SendMessagePayload{JID: "120363041234567890@g.us", Text: "hi"})
	if failed(resp) {
		t.Fatalf("send_message: %s", resp.Payload)
	}
	if fake.groupFetches != 1 || !within(fake.groupLimit, sendTimeout) {
		t.Errorf("group info fetched %d times with %s, want once within %s", fake.groupFetches, fake.groupLimit, sendTimeout)
	}
	if !within(fake.sendLimit, sendTimeout) {
		t.Errorf("send given %s, want %s", fake.sendLimit, sendTimeout)
	}
}

// Media gets longer than text, for the upload and the send together, as a
// first send and as a retry.
func TestSendMedia_isBounded(t *testing.T) {
	b := newFKClientBridge(t)
	b.dataDir = t.TempDir()
	path := filepath.Join(b.dataDir, "send_media_1.jpg")
	if err := os.WriteFile(path, []byte("jpeg"), 0o600); err != nil {
		t.Fatal(err)
	}
	fake := &timedWhatsApp{offline: true}
	fake.attach(b)

	resp := request(t, b, "send_media", SendMediaPayload{JID: dmJID, FilePath: path, MimeType: "image/jpeg"})
	if !failed(resp) {
		t.Fatalf("the offline send succeeded: %s", resp.Payload)
	}
	if !within(fake.uploadLimit, mediaSendTimeout) || !within(fake.sendLimit, mediaSendTimeout) {
		t.Errorf("upload given %s and send %s, want %s", fake.uploadLimit, fake.sendLimit, mediaSendTimeout)
	}
	var id string
	if err := b.msgDB.QueryRow(`SELECT id FROM messages WHERE status = 'failed'`).Scan(&id); err != nil {
		t.Fatalf("the failed send left no failed row: %v", err)
	}

	*fake = timedWhatsApp{}
	fake.attach(b)
	if resp := request(t, b, "retry_message", RetryMessagePayload{MessageID: id}); failed(resp) {
		t.Fatalf("retry_message: %s", resp.Payload)
	}
	if !within(fake.uploadLimit, mediaSendTimeout) || !within(fake.sendLimit, mediaSendTimeout) {
		t.Errorf("retry: upload given %s and send %s, want %s", fake.uploadLimit, fake.sendLimit, mediaSendTimeout)
	}
}

func TestRetryMessage_aTextIsBoundedAsAFirstSend(t *testing.T) {
	b := newFKClientBridge(t)
	fake := &timedWhatsApp{offline: true}
	fake.attach(b)
	request(t, b, "send_message", SendMessagePayload{JID: dmJID, Text: "hi"})
	var id string
	if err := b.msgDB.QueryRow(`SELECT id FROM messages WHERE status = 'failed'`).Scan(&id); err != nil {
		t.Fatal(err)
	}

	fake.offline, fake.sendLimit = false, 0
	if resp := request(t, b, "retry_message", RetryMessagePayload{MessageID: id}); failed(resp) {
		t.Fatalf("retry_message: %s", resp.Payload)
	}
	if !within(fake.sendLimit, sendTimeout) {
		t.Errorf("retry given %s, want %s", fake.sendLimit, sendTimeout)
	}
}

func TestSendReaction_isBounded(t *testing.T) {
	b := newFKClientBridge(t)
	fake := &timedWhatsApp{}
	fake.attach(b)

	resp := request(t, b, "send_reaction", SendReactionPayload{JID: dmJID, SenderJID: dmJID, MessageID: "m1", Emoji: "👍"})
	if failed(resp) {
		t.Fatalf("send_reaction: %s", resp.Payload)
	}
	if len(fake.sent) != 1 || fake.sent[0].GetReactionMessage().GetText() != "👍" {
		t.Fatalf("sent %v, want one reaction", fake.sent)
	}
	if !within(fake.sendLimit, sendTimeout) {
		t.Errorf("reaction given %s, want %s", fake.sendLimit, sendTimeout)
	}
	if n := rowCount(t, b, `SELECT COUNT(*) FROM reactions WHERE message_id = 'm1'`); n != 1 {
		t.Errorf("stored %d reactions", n)
	}
}

// Delete for Everyone that can't reach WhatsApp keeps the message; one that
// does sends a revoke, within the send timeout.
func TestDeleteForEveryone_isBoundedAndKeepsTheRowOnFailure(t *testing.T) {
	b := newFKClientBridge(t)
	fake := &timedWhatsApp{offline: true}
	fake.attach(b)
	b.InsertMessage(&MessageRow{
		ID: "mine", ConversationJID: dmJID, SenderJID: ownJID.String(), Timestamp: 1700000000,
		ContentType: "text", TextBody: sql.NullString{String: "oops", Valid: true}, IsFromMe: true, Status: "sent",
	})
	del := DeleteMessagePayload{JID: dmJID, MessageID: "mine", ForEveryone: true}

	if resp := request(t, b, "delete_message", del); !failed(resp) {
		t.Fatalf("the offline revoke succeeded: %s", resp.Payload)
	}
	if got := textBody(t, b, "mine"); got != "oops" {
		t.Errorf("a failed revoke changed the message to %q", got)
	}

	fake.offline = false
	if resp := request(t, b, "delete_message", del); failed(resp) {
		t.Fatalf("delete_message: %s", resp.Payload)
	}
	if len(fake.sent) != 1 || fake.sent[0].GetProtocolMessage().GetType() != waE2E.ProtocolMessage_REVOKE {
		t.Fatalf("sent %v, want one revoke", fake.sent)
	}
	if !within(fake.sendLimit, sendTimeout) {
		t.Errorf("revoke given %s, want %s", fake.sendLimit, sendTimeout)
	}
}

func TestEditMessage_isBounded(t *testing.T) {
	b := newFKClientBridge(t)
	fake := &timedWhatsApp{}
	fake.attach(b)
	b.InsertMessage(&MessageRow{
		ID: "mine", ConversationJID: dmJID, SenderJID: ownJID.String(), Timestamp: time.Now().Unix(),
		ContentType: "text", TextBody: sql.NullString{String: "helo", Valid: true}, IsFromMe: true, Status: "sent",
	})

	resp := request(t, b, "edit_message", EditMessagePayload{JID: dmJID, MessageID: "mine", NewText: "hello"})
	if failed(resp) {
		t.Fatalf("edit_message: %s", resp.Payload)
	}
	if !within(fake.sendLimit, sendTimeout) {
		t.Errorf("edit given %s, want %s", fake.sendLimit, sendTimeout)
	}
}

// Messages pruned by the retention settings go as disappeared ones do: the
// unread ones leave the count, the preview moves to what's left, and Kotlin
// is told.
func TestPruneMessages_fixesUnreadCountAndPreview(t *testing.T) {
	b := newFKClientBridge(t)
	events := captureEvents(b)
	chat := types.NewJID("447700900123", types.DefaultUserServer)
	now := time.Now().Unix()
	// Three unread messages; the newest by time was stored first.
	b.handleMessage(textEvent(chat, chat, "newest", "three", now-10))
	b.handleMessage(textEvent(chat, chat, "old1", "one", now-30))
	b.handleMessage(textEvent(chat, chat, "old2", "two", now-20))
	if got := unreadCount(t, b, chat.String()); got != 3 {
		t.Fatalf("unread = %d before pruning", got)
	}
	b.msgDB.Exec(`UPDATE conversations SET last_message_id = 'old2' WHERE jid = ?`, chat.String())

	b.retention = RetentionConfig{MaxMessages: 1}
	b.pruneMessages()

	if n := rowCount(t, b, `SELECT COUNT(*) FROM messages`); n != 1 {
		t.Fatalf("%d messages left, want the newest only", n)
	}
	if got := unreadCount(t, b, chat.String()); got != 1 {
		t.Errorf("unread = %d after pruning two unread messages, want 1", got)
	}
	if last := lastMessageOf(t, b, chat.String()); last != "newest" {
		t.Errorf("preview = %q, want the message left", last)
	}
	removed := events.ofType("messages_removed")
	if len(removed) != 1 {
		t.Fatalf("%d messages_removed events, want 1", len(removed))
	}
	evt := removed[0]
	if evt["reason"] != "retention" || evt["conversation_jid"] != chat.String() || evt["unread_count"] != float64(1) ||
		evt["was_unread"] != true || evt["newest_removed"] != false || len(evt["message_ids"].([]any)) != 2 {
		t.Errorf("messages_removed = %v", evt)
	}
}

// Messages past the age limit go the same way, and a chat left empty goes
// with them.
func TestPruneMessages_byAgeEmptiesAndRemovesAChat(t *testing.T) {
	b := newFKClientBridge(t)
	events := captureEvents(b)
	chat := types.NewJID("447700900123", types.DefaultUserServer)
	b.handleMessage(textEvent(chat, chat, "ancient", "hi", time.Now().Unix()-9*86400))

	b.retention = RetentionConfig{MaxDays: 7}
	b.pruneMessages()

	if n := rowCount(t, b, `SELECT COUNT(*) FROM conversations`); n != 0 {
		t.Errorf("the emptied chat wasn't removed")
	}
	removed := events.ofType("messages_removed")
	if len(removed) != 1 || removed[0]["reason"] != "retention" || removed[0]["unread_count"] != float64(0) {
		t.Errorf("messages_removed = %v", removed)
	}
}

// A database whose pragmas can't be set isn't used.
func TestFKDriver_failsWhenAPragmaFails(t *testing.T) {
	registerFKDriver()
	path := filepath.Join(t.TempDir(), "messages.db")
	if err := os.WriteFile(path, []byte("this is not a SQLite database, not at all"), 0o600); err != nil {
		t.Fatal(err)
	}
	db, err := sql.Open("sqlite_fk", path)
	if err != nil {
		t.Fatal(err)
	}
	defer db.Close()
	if err := db.Ping(); err == nil {
		t.Error("opened a file whose pragmas failed")
	}
}

// The app names a message before asking for it, so it can ask again after a
// bridge stopped in between without the chat getting it twice.
func TestSends_goOutUnderTheAppsMessageID(t *testing.T) {
	const jid = "447700900123@s.whatsapp.net"
	b, fake, path := mediaBridge(t, "voice_1.ogg")
	request := func(kind string, payload any) string {
		resp := b.handleRequest(context.Background(), Envelope{ID: "r", Type: kind, Payload: mustMarshal(payload)})
		var r SendMessageResponse
		if err := json.Unmarshal(resp.Payload, &r); err != nil || r.MessageID == "" {
			t.Fatalf("%s: %s", kind, resp.Payload)
		}
		return r.MessageID
	}

	text, media := "3EB00123456789ABCDEF01", "3EB00123456789ABCDEF02"
	if got := request("send_message", SendMessagePayload{JID: jid, Text: "hi", MessageID: text}); got != text {
		t.Errorf("text sent as %s", got)
	}
	if got := request("send_media", SendMediaPayload{JID: jid, FilePath: path, MimeType: "audio/ogg", MessageID: media}); got != media {
		t.Errorf("media sent as %s", got)
	}
	if len(fake.ids) != 2 || fake.ids[0] != text || fake.ids[1] != media {
		t.Errorf("WhatsApp got %v", fake.ids)
	}
	if got := request("send_message", SendMessagePayload{JID: jid, Text: "hi", MessageID: "../x"}); got == "../x" {
		t.Error("an ID of another shape was used")
	}
}
