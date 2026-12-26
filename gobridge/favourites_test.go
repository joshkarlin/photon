package main

import (
	"context"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"testing"
	"time"

	"go.mau.fi/whatsmeow"
	"go.mau.fi/whatsmeow/appstate"
	"go.mau.fi/whatsmeow/proto/waServerSync"
	"go.mau.fi/whatsmeow/proto/waSyncAction"
	"go.mau.fi/whatsmeow/types/events"
	"google.golang.org/protobuf/proto"
)

// favouritesBridge is stickerBridge with somewhere to keep favourites.
func favouritesBridge(t *testing.T) *Bridge {
	t.Helper()
	b, _ := stickerBridge(t)
	if err := os.MkdirAll(filepath.Join(b.dataDir, favouritesDir), 0o755); err != nil {
		t.Fatal(err)
	}
	return b
}

func stickerHash(name string) string {
	sum := sha256.Sum256([]byte(name))
	return base64.StdEncoding.EncodeToString(sum[:])
}

// starred is the app-state entry of a sticker starred (or unstarred) at.
func starred(name string, on bool, at int64) *events.AppState {
	return &events.AppState{
		Index: []string{"favoriteSticker", stickerHash(name)},
		SyncActionValue: &waSyncAction.SyncActionValue{Timestamp: proto.Int64(at), StickerAction: &waSyncAction.StickerAction{
			IsFavorite: proto.Bool(on), Mimetype: s("image/webp"), DirectPath: s("/v/" + name),
			MediaKey: make([]byte, 32), FileEncSHA256: make([]byte, 32), FileLength: proto.Uint64(4),
		}},
	}
}

func favouriteStickers(t *testing.T, b *Bridge) FavouriteStickersResponse {
	t.Helper()
	var resp FavouriteStickersResponse
	if err := json.Unmarshal(request(t, b, "favourite_stickers", struct{}{}).Payload, &resp); err != nil {
		t.Fatal(err)
	}
	return resp
}

// settled waits for the downloads to finish, and lists what's there.
func settled(t *testing.T, b *Bridge, want int) []FavouriteSticker {
	t.Helper()
	deadline := time.Now().Add(5 * time.Second)
	for {
		resp := favouriteStickers(t, b)
		if !resp.Loading && len(resp.Stickers) == want {
			return resp.Stickers
		}
		if time.Now().After(deadline) {
			t.Fatalf("favourites = %+v, want %d", resp, want)
		}
		time.Sleep(5 * time.Millisecond)
	}
}

func TestFavourites_followThePhone(t *testing.T) {
	b := favouritesBridge(t)
	b.HandleEvent(starred("cat", true, 1000))
	b.HandleEvent(starred("dog", true, 2000))

	all := settled(t, b, 2)
	if all[0].ID != stickerHash("dog") || all[1].ID != stickerHash("cat") {
		t.Errorf("not the latest starred first: %+v", all)
	}
	if data, err := os.ReadFile(all[0].Path); err != nil || string(data) != "webp" {
		t.Errorf("image = %q, %v", data, err)
	}

	b.HandleEvent(starred("dog", false, 3000))
	left := settled(t, b, 1)
	if left[0].ID != stickerHash("cat") {
		t.Errorf("left with %+v", left)
	}
	if _, err := os.Stat(all[0].Path); !os.IsNotExist(err) {
		t.Errorf("an unstarred sticker's image was kept: %v", err)
	}
	b.HandleEvent(starred("dog", true, 2500)) // late
	settled(t, b, 1)
}

func TestFavourites_ignoresWhatItCantUse(t *testing.T) {
	b := favouritesBridge(t)
	lottie := starred("lottie", true, 1)
	lottie.StickerAction.IsLottie = proto.Bool(true)
	noFlag := starred("noflag", true, 1)
	noFlag.StickerAction.IsFavorite = nil
	badHash := starred("bad", true, 1)
	badHash.Index[1] = "../../messages"
	for _, evt := range []*events.AppState{lottie, noFlag, badHash,
		{Index: []string{"favoriteSticker"}, SyncActionValue: &waSyncAction.SyncActionValue{}},
		{Index: []string{"mute", "x"}, SyncActionValue: &waSyncAction.SyncActionValue{}}} {
		b.HandleEvent(evt)
	}
	settled(t, b, 0)
	if n := rowCount(t, b, `SELECT COUNT(*) FROM favourite_stickers`); n != 1 {
		t.Errorf("%d rows stored, want only the Lottie one", n)
	}
}

// The first connect reads every favourite, once; a failed read is tried
// again on the next.
func TestFavourites_readOnceOnConnect(t *testing.T) {
	b := favouritesBridge(t)
	reads, offline := 0, true
	b.appStateFetcher = func(_ context.Context, name appstate.WAPatchName) ([]appstate.Mutation, error) {
		reads++
		if name != appstate.WAPatchRegularLow {
			t.Errorf("read %s", name)
		}
		if offline {
			return nil, errors.New("offline")
		}
		cat, dog := starred("cat", true, 1), starred("dog", false, 1)
		return []appstate.Mutation{
			{Operation: waServerSync.SyncdMutation_SET, Index: cat.Index, Action: cat.SyncActionValue},
			{Operation: waServerSync.SyncdMutation_SET, Index: dog.Index, Action: dog.SyncActionValue},
			{Operation: waServerSync.SyncdMutation_SET, Index: []string{"pin_v1", "x"}, Action: &waSyncAction.SyncActionValue{}},
		}, nil
	}
	log := captureEvents(b)
	b.catchUpFavourites()
	settled(t, b, 0)
	// The page, open meanwhile, is told that nothing more is coming.
	if got := log.ofType("favourite_stickers_changed"); len(got) != 1 {
		t.Errorf("favourite_stickers_changed = %v, want one", got)
	}
	offline = false
	b.catchUpFavourites()
	settled(t, b, 1)
	b.catchUpFavourites()
	if reads != 2 {
		t.Errorf("read %d times, want 2", reads)
	}
}

// A link that no longer works isn't asked for on every connect.
func TestFavourites_aDeadLinkIsAskedOnce(t *testing.T) {
	b := favouritesBridge(t)
	asked := 0
	failure := error(whatsmeow.ErrMediaDownloadFailedWith410)
	b.mediaDownloader = func(context.Context, whatsmeow.DownloadableMessage) ([]byte, error) {
		asked++
		return nil, failure
	}
	f, _ := parseFavourite(starred("cat", true, 1).Index, starred("cat", true, 1).SyncActionValue)
	if err := b.storeFavourites([]favourite{f}); err != nil {
		t.Fatal(err)
	}
	b.fetchFavourites(context.Background())
	b.fetchFavourites(context.Background())
	if asked != 1 {
		t.Errorf("asked %d times, want 1", asked)
	}
	// The phone syncing it again brings a new link; a dropped connection
	// is tried again.
	failure = errors.New("connection reset")
	b.storeFavourites([]favourite{f})
	b.fetchFavourites(context.Background())
	b.fetchFavourites(context.Background())
	if asked != 3 {
		t.Errorf("asked %d times, want 3", asked)
	}
}

// The scratch store verifies nothing away: a read never touches whatsmeow's
// own version of the collection.
func TestScratchAppState_keepsMACsForTheRead(t *testing.T) {
	ctx := context.Background()
	s := &scratchAppState{macs: map[string][]byte{}}
	out := []byte("v")
	s.PutAppStateMutationMACs(ctx, "regular_low", 1, nil)
	s.macs["i"] = out
	if got, err := s.GetAppStateMutationMAC(ctx, "regular_low", []byte("i")); err != nil || string(got) != "v" {
		t.Errorf("mac = %q, %v", got, err)
	}
	s.DeleteAppStateMutationMACs(ctx, "regular_low", [][]byte{[]byte("i")})
	if got, _ := s.GetAppStateMutationMAC(ctx, "regular_low", []byte("i")); got != nil {
		t.Errorf("a removed mac was kept: %q", got)
	}
}

// webp is an extended-format WebP header.
func webpHeader(width, height int, animated bool) []byte {
	h := make([]byte, 30)
	copy(h, "RIFF\x00\x00\x00\x00WEBPVP8X")
	if animated {
		h[20] = 0x02
	}
	h[24], h[25] = byte(width-1), byte((width-1)>>8)
	h[27], h[28] = byte(height-1), byte((height-1)>>8)
	return h
}

func TestWebpInfo(t *testing.T) {
	for name, c := range map[string]struct {
		data     []byte
		w, h     uint32
		animated bool
	}{
		"animated": {webpHeader(512, 300, true), 512, 300, true},
		"still":    {webpHeader(256, 512, false), 256, 512, false},
		"simple":   {[]byte("RIFF\x00\x00\x00\x00WEBPVP8 012345678901234567890"), 512, 512, false},
		"short":    {[]byte("RIFF"), 512, 512, false},
	} {
		if w, h, a := webpInfo(c.data); w != c.w || h != c.h || a != c.animated {
			t.Errorf("%s: %dx%d animated=%v", name, w, h, a)
		}
	}
}

func TestSendSticker(t *testing.T) {
	b := favouritesBridge(t)
	image := webpHeader(512, 512, true)
	b.mediaDownloader = func(context.Context, whatsmeow.DownloadableMessage) ([]byte, error) { return image, nil }
	b.HandleEvent(starred("cat", true, 1))
	cat := settled(t, b, 1)[0]

	wa := &timedWhatsApp{}
	wa.attach(b)
	var uploadedAs whatsmeow.MediaType
	upload := b.mediaUploader
	b.mediaUploader = func(ctx context.Context, data []byte, kind whatsmeow.MediaType) (whatsmeow.UploadResponse, error) {
		uploadedAs = kind
		return upload(ctx, data, kind)
	}
	send := SendStickerPayload{JID: dmJID, StickerID: cat.ID, ReplyToID: "Q1"}
	if resp := request(t, b, "send_sticker", send); failed(resp) {
		t.Fatalf("failed: %s", resp.Payload)
	}
	if !within(wa.uploadLimit, mediaSendTimeout) || !within(wa.sendLimit, mediaSendTimeout) {
		t.Errorf("not bounded: upload %v, send %v", wa.uploadLimit, wa.sendLimit)
	}
	stk := wa.sent[0].GetStickerMessage()
	if stk == nil || stk.GetMimetype() != "image/webp" || !stk.GetIsAnimated() || stk.GetWidth() != 512 ||
		stk.GetContextInfo().GetStanzaID() != "Q1" || uploadedAs != whatsmeow.MediaImage {
		t.Errorf("sent %+v as %s", wa.sent[0], uploadedAs)
	}

	// The message keeps its own copy, so unstarring the sticker leaves it.
	var id, status, path string
	if err := b.msgDB.QueryRow(`SELECT id, status, media_url FROM messages WHERE content_type = 'sticker' AND is_from_me = 1`).Scan(&id, &status, &path); err != nil {
		t.Fatal(err)
	}
	if status != "sent" || path != filepath.Join(b.dataDir, "media", id+".webp") {
		t.Errorf("row %s: %s, %s", id, status, path)
	}
	b.HandleEvent(starred("cat", false, 2))
	if _, err := os.Stat(path); err != nil {
		t.Errorf("the message lost its image: %v", err)
	}
	if resp := request(t, b, "send_sticker", send); !failed(resp) {
		t.Error("sent a sticker that's no longer a favourite")
	}
	if n := rowCount(t, b, `SELECT COUNT(*) FROM messages`); n != 1 {
		t.Errorf("%d messages, want 1", n)
	}
}

// A sticker that fails to send is retried as a sticker, not as a photo.
func TestSendSticker_retry(t *testing.T) {
	b := favouritesBridge(t)
	b.HandleEvent(starred("cat", true, 1))
	cat := settled(t, b, 1)[0]
	wa := &timedWhatsApp{offline: true}
	wa.attach(b)
	if resp := request(t, b, "send_sticker", SendStickerPayload{JID: dmJID, StickerID: cat.ID}); !failed(resp) {
		t.Fatal("sent while offline")
	}
	var id, status string
	if err := b.msgDB.QueryRow(`SELECT id, status FROM messages`).Scan(&id, &status); err != nil || status != "failed" {
		t.Fatalf("row %s is %s, %v", id, status, err)
	}
	wa.offline = false
	if resp := request(t, b, "retry_message", RetryMessagePayload{MessageID: id}); failed(resp) {
		t.Fatalf("retry: %s", resp.Payload)
	}
	if len(wa.sent) != 1 || wa.sent[0].GetStickerMessage() == nil {
		t.Errorf("retried as %+v", wa.sent)
	}
}
