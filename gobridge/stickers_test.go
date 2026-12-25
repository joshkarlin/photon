package main

import (
	"bytes"
	"context"
	"errors"
	"os"
	"path/filepath"
	"sync/atomic"
	"testing"
	"time"

	"go.mau.fi/whatsmeow"
	waE2E "go.mau.fi/whatsmeow/proto/waE2E"
	"google.golang.org/protobuf/proto"
)

// stickerBridge is a bridge whose downloads return "webp" and are counted.
func stickerBridge(t *testing.T) (*Bridge, *atomic.Int32) {
	t.Helper()
	b := newFKClientBridge(t)
	b.dataDir = t.TempDir()
	for _, dir := range []string{"media", "thumbs"} {
		if err := os.MkdirAll(filepath.Join(b.dataDir, dir), 0o755); err != nil {
			t.Fatal(err)
		}
	}
	var downloads atomic.Int32
	b.mediaDownloader = func(context.Context, whatsmeow.DownloadableMessage) ([]byte, error) {
		downloads.Add(1)
		return []byte("webp"), nil
	}
	return b, &downloads
}

func sticker(mime string, size uint64) *waE2E.Message {
	return &waE2E.Message{StickerMessage: &waE2E.StickerMessage{Mimetype: s(mime), FileLength: proto.Uint64(size)}}
}

func storedMediaURL(t *testing.T, b *Bridge, id string) string {
	t.Helper()
	var url string
	if err := b.msgDB.QueryRow(`SELECT COALESCE(media_url, '') FROM messages WHERE id = ?`, id).Scan(&url); err != nil {
		t.Fatal(err)
	}
	return url
}

// A sticker is downloaded as it arrives, and the chat is told once it's here.
func TestSticker_arrivesWithItsImage(t *testing.T) {
	b, downloads := stickerBridge(t)
	events := captureEvents(b)

	b.HandleEvent(messageEvent(alice, alice, "s1", time.Now().Unix(), sticker("image/webp", 4)))

	updated := eventually(t, events, "message_updated", 1)
	if updated[0]["message_id"] != "s1" || updated[0]["conversation_jid"] != alice.String() {
		t.Errorf("message_updated = %v", updated[0])
	}
	path := storedMediaURL(t, b, "s1")
	if data, err := os.ReadFile(path); err != nil || !bytes.Equal(data, []byte("webp")) {
		t.Fatalf("sticker file %q: %q, %v", path, data, err)
	}
	if entries, _ := os.ReadDir(filepath.Join(b.dataDir, "media")); len(entries) != 1 {
		t.Errorf("%d files left in media, want the sticker alone", len(entries))
	}

	// The chat asking for it again gets the file that's here.
	if got, err := b.DownloadMediaByID("s1"); err != nil || got != path {
		t.Errorf("DownloadMediaByID = %q, %v", got, err)
	}
	if n := downloads.Load(); n != 1 {
		t.Errorf("downloaded %d times", n)
	}
	// Unless the file has gone.
	os.Remove(path)
	if _, err := b.DownloadMediaByID("s1"); err != nil || downloads.Load() != 2 {
		t.Errorf("a missing sticker wasn't fetched again: %v, %d downloads", err, downloads.Load())
	}
}

// A sticker Photon can't draw, or an outsized one, isn't downloaded unasked.
func TestSticker_notDownloaded(t *testing.T) {
	b, downloads := stickerBridge(t)
	now := time.Now().Unix()
	b.HandleEvent(messageEvent(alice, alice, "lottie", now, sticker(lottieStickerMime, 4)))
	b.HandleEvent(messageEvent(alice, alice, "huge", now, sticker("image/webp", maxStickerBytes+1)))
	if _, err := b.DownloadMediaByID("huge"); err == nil {
		t.Error("an outsized sticker was downloaded")
	}
	time.Sleep(50 * time.Millisecond)
	if n := downloads.Load(); n != 0 {
		t.Errorf("downloaded %d times", n)
	}
}

func TestSticker_failedDownloadLeavesNoFile(t *testing.T) {
	b, _ := stickerBridge(t)
	b.InsertMessage(&MessageRow{ID: "s1", ConversationJID: alice.String(), SenderJID: alice.String(), Timestamp: 1, ContentType: "sticker", Status: "read"})
	b.mediaDownloader = func(context.Context, whatsmeow.DownloadableMessage) ([]byte, error) {
		return nil, errors.New("gone")
	}
	if _, err := b.DownloadMedia("s1", sticker("image/webp", 4)); err == nil {
		t.Error("no error")
	}
	if url := storedMediaURL(t, b, "s1"); url != "" {
		t.Errorf("media_url = %q", url)
	}
}

// Media goes a few minutes after its download, but a sticker stays until its
// message goes or is deleted for everyone.
func TestPruneMedia_keepsStickers(t *testing.T) {
	b, _ := stickerBridge(t)
	b.retention.MediaTTLMins = 5
	old := time.Now().Add(-time.Hour)
	file := func(id, contentType string) string {
		path := filepath.Join(b.dataDir, "media", id+".webp")
		if err := os.WriteFile(path, []byte("x"), 0o600); err != nil {
			t.Fatal(err)
		}
		os.Chtimes(path, old, old)
		if contentType != "" {
			b.InsertMessage(&MessageRow{ID: id, ConversationJID: alice.String(), SenderJID: alice.String(), Timestamp: 1, ContentType: contentType, Status: "read"})
			b.UpdateMediaURL(id, path)
		}
		return path
	}
	kept := file("sticker", "sticker")
	gone := []string{file("photo", "image"), file("orphan", ""), file("revoked", "sticker")}
	if _, found, err := b.RevokeMessage("revoked", alice.String(), nil); err != nil || !found {
		t.Fatalf("revoke: %v, %v", found, err)
	}

	b.pruneMedia()

	if _, err := os.Stat(kept); err != nil {
		t.Errorf("the sticker went: %v", err)
	}
	if storedMediaURL(t, b, "sticker") != kept {
		t.Error("the sticker lost its media_url")
	}
	for _, path := range gone {
		if _, err := os.Stat(path); err == nil {
			t.Errorf("%s stayed", filepath.Base(path))
		}
	}
	if storedMediaURL(t, b, "photo") != "" {
		t.Error("the photo kept its media_url")
	}
}
