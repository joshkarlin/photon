package main

import (
	"context"
	"database/sql"
	"testing"
	"time"

	"go.mau.fi/whatsmeow/proto/waSyncAction"
	"go.mau.fi/whatsmeow/store"
	"go.mau.fi/whatsmeow/types"
	"go.mau.fi/whatsmeow/types/events"
	waLog "go.mau.fi/whatsmeow/util/log"
	"google.golang.org/protobuf/proto"
)

func TestMutedUntil(t *testing.T) {
	mute := func(muted bool, endMs int64) *waSyncAction.MuteAction {
		return &waSyncAction.MuteAction{Muted: proto.Bool(muted), MuteEndTimestamp: proto.Int64(endMs)}
	}
	cases := []struct {
		name string
		act  *waSyncAction.MuteAction
		want int64
	}{
		{"no action", nil, 0},
		{"unmuted", mute(false, 1_900_000_000_000), 0},
		{"always (-1)", mute(true, -1), -1},
		{"muted with no end", &waSyncAction.MuteAction{Muted: proto.Bool(true)}, -1},
		{"until a time, in ms", mute(true, 1_900_000_000_000), 1_900_000_000},
		{"partial second rounds up", mute(true, 1_900_000_000_001), 1_900_000_001},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			if got := mutedUntil(tc.act); got != tc.want {
				t.Errorf("mutedUntil = %d, want %d", got, tc.want)
			}
		})
	}
}

func mutedUntilColumn(t *testing.T, b *Bridge, jid string) int64 {
	t.Helper()
	var until int64
	if err := b.msgDB.QueryRow(`SELECT muted_until FROM conversations WHERE jid = ?`, jid).Scan(&until); err != nil {
		t.Fatalf("muted_until for %s: %v", jid, err)
	}
	return until
}

func TestHandleMute_storesEndTime(t *testing.T) {
	b := newClientBridge(t)
	chat := types.NewJID("447700900001", types.DefaultUserServer)

	// Muted for 8 hours from the phone; the event can precede any message.
	b.HandleEvent(&events.Mute{JID: chat, Action: &waSyncAction.MuteAction{
		Muted: proto.Bool(true), MuteEndTimestamp: proto.Int64(1_900_000_000_000),
	}})
	if got := mutedUntilColumn(t, b, chat.String()); got != 1_900_000_000 {
		t.Errorf("muted_until = %d", got)
	}

	b.HandleEvent(&events.Mute{JID: chat, Action: &waSyncAction.MuteAction{Muted: proto.Bool(false)}})
	if got := mutedUntilColumn(t, b, chat.String()); got != 0 {
		t.Errorf("muted_until after unmute = %d", got)
	}
}

// legacyMessageDB is a messages.db as builds before muted_until and
// versioned migrations left it: a conversations table with only a mute flag.
func legacyMessageDB(t *testing.T) *sql.DB {
	t.Helper()
	db, err := sql.Open("sqlite", ":memory:")
	if err != nil {
		t.Fatal(err)
	}
	db.SetMaxOpenConns(1)
	t.Cleanup(func() { db.Close() })
	if _, err := db.Exec(`CREATE TABLE conversations (
		jid TEXT PRIMARY KEY, name TEXT, is_group INTEGER NOT NULL DEFAULT 0,
		last_message_id TEXT, last_timestamp INTEGER NOT NULL DEFAULT 0,
		unread_count INTEGER NOT NULL DEFAULT 0, is_muted INTEGER NOT NULL DEFAULT 0,
		avatar_url TEXT, updated_at INTEGER NOT NULL DEFAULT 0)`); err != nil {
		t.Fatal(err)
	}
	return db
}

func TestMigrateMessageDB_addsMutedUntilInPlace(t *testing.T) {
	db := legacyMessageDB(t)
	db.Exec(`INSERT INTO conversations (jid, name, is_muted, unread_count) VALUES ('m@s.whatsapp.net', 'Muted', 1, 3), ('u@s.whatsapp.net', 'Open', 0, 0)`)

	b := &Bridge{msgDB: db, log: waLog.Noop}
	for i := 0; i < 2; i++ { // the second run must be a no-op
		if err := b.InitMessageDB(context.Background()); err != nil {
			t.Fatalf("InitMessageDB run %d: %v", i+1, err)
		}
	}
	if got := mutedUntilColumn(t, b, "m@s.whatsapp.net"); got != -1 {
		t.Errorf("previously muted chat: muted_until = %d, want -1 (no session to backfill from)", got)
	}
	if got := mutedUntilColumn(t, b, "u@s.whatsapp.net"); got != 0 {
		t.Errorf("unmuted chat: muted_until = %d, want 0", got)
	}
	if got := unreadCount(t, b, "m@s.whatsapp.net"); got != 3 {
		t.Errorf("migration lost data: unread = %d", got)
	}
	if v := rowCount(t, b, `PRAGMA user_version`); v != len(migrations) {
		t.Errorf("user_version = %d, want %d", v, len(migrations))
	}
}

// The mute end times come from whatsmeow's chat settings once, when
// muted_until is added — never again at startup, where a stale entry under
// the chat's other JID form would undo an unmute.
func TestMigrateMutedUntil_backfillsOnce(t *testing.T) {
	ctx := context.Background()
	timed := types.NewJID("447700900001", types.DefaultUserServer)
	timedLID := types.NewJID("11223344", types.HiddenUserServer)
	always := types.NewJID("447700900002", types.DefaultUserServer)

	// An old build stored the 8h mute as a bare flag and an "always" mute as
	// unmuted; whatsmeow recorded both properly, the 8h one under the LID.
	db := legacyMessageDB(t)
	db.Exec(`INSERT INTO conversations (jid, is_muted) VALUES (?, 1), (?, 0)`, timed.String(), always.String())
	b := &Bridge{msgDB: db, log: waLog.Noop, client: newTestClient(t)}
	b.client.Store.LIDs.PutLIDMapping(ctx, timedLID, timed)
	b.client.Store.ChatSettings.PutPinned(ctx, timed, true) // a settings row without the mute
	b.client.Store.ChatSettings.PutMutedUntil(ctx, timedLID, time.Unix(1_900_000_000, 0))
	b.client.Store.ChatSettings.PutMutedUntil(ctx, always, store.MutedForever)

	if err := b.InitMessageDB(ctx); err != nil {
		t.Fatal(err)
	}
	if got := mutedUntilColumn(t, b, timed.String()); got != 1_900_000_000 {
		t.Errorf("timed mute = %d, want its real end", got)
	}
	if got := mutedUntilColumn(t, b, always.String()); got != -1 {
		t.Errorf("always mute = %d, want -1", got)
	}

	// Unmuted on the phone; whatsmeow's LID entry still says muted.
	b.HandleEvent(&events.Mute{JID: timed, Action: &waSyncAction.MuteAction{Muted: proto.Bool(false)}})
	if err := b.InitMessageDB(ctx); err != nil { // the next start
		t.Fatal(err)
	}
	if got := mutedUntilColumn(t, b, timed.String()); got != 0 {
		t.Errorf("muted_until after restart = %d: a stale whatsmeow entry re-muted the chat", got)
	}
}

func TestMigrateMessageDB_freshDatabase(t *testing.T) {
	b := newTestBridge(t)
	if v := rowCount(t, b, `PRAGMA user_version`); v != len(migrations) {
		t.Errorf("user_version = %d, want %d", v, len(migrations))
	}
}

// A full app-state sync (pairing) stores mutes in whatsmeow's chat settings
// without an event for each. Photon must still learn them: for chats it has
// when the sync completes, for chats a history sync adds afterwards, and for
// a chat whose first message arrives live.
func TestMutesFromAFullSync(t *testing.T) {
	ctx := context.Background()
	b := newFKClientBridge(t)
	log := captureEvents(b)
	forever := types.NewJID("120363000000000001", types.GroupServer)
	timed := types.NewJID("447700900002", types.DefaultUserServer)
	later := types.NewJID("447700900003", types.DefaultUserServer)
	plain := types.NewJID("447700900004", types.DefaultUserServer)
	end := time.Unix(1_900_000_000, 0)
	b.client.Store.ChatSettings.PutMutedUntil(ctx, forever, store.MutedForever)
	b.client.Store.ChatSettings.PutMutedUntil(ctx, timed, end)
	b.client.Store.ChatSettings.PutMutedUntil(ctx, later, store.MutedForever)

	// Chats Photon already has when regular_high's sync completes.
	for _, jid := range []types.JID{forever, timed, plain} {
		ensureConversation(b.msgDB, jid.String())
	}
	b.syncMutesFromStore(nil)
	for jid, want := range map[types.JID]int64{forever: -1, timed: 1_900_000_000, plain: 0} {
		if got := mutedUntilColumn(t, b, jid.String()); got != want {
			t.Errorf("%s muted_until = %d, want %d", jid, got, want)
		}
	}
	if n := len(log.ofType("conversation_updated")); n != 2 {
		t.Errorf("%d conversation_updated events, want 2 (the chats that changed)", n)
	}

	// A chat new to Photon takes its mute with its first message, before
	// the message is announced.
	if _, err := b.InsertMessage(&MessageRow{ID: "m1", ConversationJID: later.String(), SenderJID: later.String(),
		Timestamp: time.Now().Unix(), ContentType: "text", TextBody: sql.NullString{String: "hi", Valid: true}, Status: "received"}); err != nil {
		t.Fatal(err)
	}
	if got := mutedUntilColumn(t, b, later.String()); got != -1 {
		t.Errorf("new chat muted_until = %d, want -1", got)
	}

	// An existing chat isn't re-read on each message: an unmute stays.
	b.HandleEvent(&events.Mute{JID: later, Action: &waSyncAction.MuteAction{Muted: proto.Bool(false)}})
	b.client.Store.ChatSettings.PutMutedUntil(ctx, later, store.MutedForever) // stale
	b.InsertMessage(&MessageRow{ID: "m2", ConversationJID: later.String(), SenderJID: later.String(),
		Timestamp: time.Now().Unix(), ContentType: "text", TextBody: sql.NullString{String: "again", Valid: true}, Status: "received"})
	if got := mutedUntilColumn(t, b, later.String()); got != 0 {
		t.Errorf("an existing chat was re-muted from the store: %d", got)
	}
}

// Migration 8: a database made after migration 1 (a re-pair) picks up the
// mutes the pairing sync left only in whatsmeow's chat settings.
func TestMigrateMutesFromStore(t *testing.T) {
	ctx := context.Background()
	b := newClientBridge(t)
	muted := types.NewJID("447700900005", types.DefaultUserServer)
	b.client.Store.ChatSettings.PutMutedUntil(ctx, muted, store.MutedForever)
	if err := b.InitMessageDB(ctx); err != nil {
		t.Fatal(err)
	}
	ensureConversation(b.msgDB, muted.String())
	b.msgDB.Exec(`PRAGMA user_version = 7`)
	if err := b.InitMessageDB(ctx); err != nil {
		t.Fatal(err)
	}
	if got := mutedUntilColumn(t, b, muted.String()); got != -1 {
		t.Errorf("muted_until = %d, want -1", got)
	}
}
