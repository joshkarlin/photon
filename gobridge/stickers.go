package main

import (
	"bytes"
	"context"
	"crypto/sha256"
	"database/sql"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"sync"
	"time"

	"go.mau.fi/whatsmeow"
	"go.mau.fi/whatsmeow/appstate"
	waE2E "go.mau.fi/whatsmeow/proto/waE2E"
	"go.mau.fi/whatsmeow/proto/waServerSync"
	"go.mau.fi/whatsmeow/proto/waSyncAction"
	"go.mau.fi/whatsmeow/store"
	"go.mau.fi/whatsmeow/types"
	"go.mau.fi/whatsmeow/types/events"
	"google.golang.org/protobuf/proto"
)

// The user's favourite stickers, to send from Photon. The phone syncs them
// to its linked devices as app state: one entry per sticker, keyed by its
// file's SHA-256, saying whether it's a favourite and where its file is.
// Photon follows them and never changes them. Each one's image is downloaded
// as soon as it's known, since its link stops working after a while.

const (
	// favouritesReadKey is the settings row that says every favourite has
	// been read once (readFavourites).
	favouritesReadKey = "favourite_stickers_read"

	// favouritesDir holds the favourites' images, apart from the messages'
	// media, which is pruned.
	favouritesDir = "stickers"

	// webpMime is what favourites are, and what Photon sends.
	webpMime = "image/webp"

	// favouritesTimeout bounds reading the list, favouriteTimeout each
	// image's download.
	favouritesTimeout = 2 * time.Minute
	favouriteTimeout  = time.Minute
)

// favourite is one favourite sticker as WhatsApp's sync describes it.
type favourite struct {
	hash       string // the file's SHA-256, in base64
	on         bool   // false once it's been unstarred
	setAt      int64  // unix ms
	mime       string
	directPath string
	mediaKey   []byte
	encSHA256  []byte
	fileLength uint64
	lottie     bool
}

// favouriteFetcher downloads favourites one run at a time.
type favouriteFetcher struct {
	running sync.Mutex // held for a whole run

	mu   sync.Mutex
	busy int
	// gone are those whose link no longer works, not asked for again until
	// the bridge restarts or the phone syncs them again.
	gone map[string]bool
}

func (f *favouriteFetcher) setBusy(by int) {
	f.mu.Lock()
	f.busy += by
	f.mu.Unlock()
}

func (f *favouriteFetcher) isBusy() bool {
	f.mu.Lock()
	defer f.mu.Unlock()
	return f.busy > 0
}

func (f *favouriteFetcher) setGone(hash string, gone bool) {
	f.mu.Lock()
	defer f.mu.Unlock()
	if f.gone == nil {
		f.gone = map[string]bool{}
	}
	f.gone[hash] = gone
}

func (f *favouriteFetcher) isGone(hash string) bool {
	f.mu.Lock()
	defer f.mu.Unlock()
	return f.gone[hash]
}

// parseFavourite reads a favoriteSticker app-state entry; ok is false for
// any other, and for one that says nothing usable.
func parseFavourite(index []string, value *waSyncAction.SyncActionValue) (f favourite, ok bool) {
	act := value.GetStickerAction()
	if len(index) < 2 || index[0] != appstate.IndexFavoriteSticker || act == nil || act.IsFavorite == nil {
		return favourite{}, false
	}
	if sum, err := base64.StdEncoding.DecodeString(index[1]); err != nil || len(sum) != sha256.Size {
		return favourite{}, false
	}
	return favourite{
		hash:       index[1],
		on:         act.GetIsFavorite(),
		setAt:      value.GetTimestamp(),
		mime:       act.GetMimetype(),
		directPath: act.GetDirectPath(),
		mediaKey:   act.GetMediaKey(),
		encSHA256:  act.GetFileEncSHA256(),
		fileLength: act.GetFileLength(),
		lottie:     act.GetIsLottie() || act.GetMimetype() == lottieStickerMime,
	}, true
}

// handleAppState follows a sticker starred or unstarred on another device.
func (b *Bridge) handleAppState(evt *events.AppState) {
	f, ok := parseFavourite(evt.Index, evt.SyncActionValue)
	if !ok {
		return
	}
	if err := b.storeFavourites([]favourite{f}); err != nil {
		b.log.Errorf("Failed to store a favourite sticker: %v", err)
		return
	}
	b.log.Infof("A sticker was starred=%v on another device", f.on)
	b.favouritesChanged()
	if f.on {
		go b.fetchFavourites(context.Background())
	}
}

// storeFavourites records favourites as WhatsApp last had them. A late entry
// never undoes a newer one, which is why unstarred ones keep their row.
func (b *Bridge) storeFavourites(all []favourite) error {
	var unstarred []string
	err := b.inTx(func(tx *sql.Tx) error {
		unstarred = nil
		for _, f := range all {
			res, err := tx.Exec(`
				INSERT INTO favourite_stickers (hash, is_favourite, set_at, mime, direct_path, media_key, enc_sha256, file_length, is_lottie)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
				ON CONFLICT(hash) DO UPDATE SET
					is_favourite = excluded.is_favourite, set_at = excluded.set_at, mime = excluded.mime,
					direct_path = excluded.direct_path, media_key = excluded.media_key,
					enc_sha256 = excluded.enc_sha256, file_length = excluded.file_length, is_lottie = excluded.is_lottie
				WHERE excluded.set_at >= favourite_stickers.set_at`,
				f.hash, f.on, f.setAt, f.mime, f.directPath, f.mediaKey, f.encSHA256, f.fileLength, f.lottie)
			if err != nil {
				return err
			}
			if n, _ := res.RowsAffected(); n > 0 && !f.on {
				unstarred = append(unstarred, f.hash)
			}
		}
		return nil
	})
	if err != nil {
		return err
	}
	for _, f := range all {
		b.favourites.setGone(f.hash, false)
	}
	for _, hash := range unstarred {
		os.Remove(b.favouritePath(hash))
	}
	return nil
}

// favouritePath is where a favourite's image is kept: named by its hash in
// hex, as base64 can hold a slash.
func (b *Bridge) favouritePath(hash string) string {
	sum, _ := base64.StdEncoding.DecodeString(hash)
	return filepath.Join(b.dataDir, favouritesDir, hex.EncodeToString(sum)+".webp")
}

// listFavourites are the favourites Photon can send, the latest starred
// first. Animations it can't draw (Lottie) are left out.
func (b *Bridge) listFavourites() ([]favourite, error) {
	rows, err := b.msgDB.Query(`
		SELECT hash, set_at, mime, direct_path, media_key, enc_sha256, file_length
		  FROM favourite_stickers WHERE is_favourite = 1 AND is_lottie = 0
		 ORDER BY set_at DESC, hash`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var all []favourite
	for rows.Next() {
		f := favourite{on: true}
		if err := rows.Scan(&f.hash, &f.setAt, &f.mime, &f.directPath, &f.mediaKey, &f.encSHA256, &f.fileLength); err != nil {
			return nil, err
		}
		all = append(all, f)
	}
	return all, rows.Err()
}

func (b *Bridge) isFavourite(hash string) bool {
	var on bool
	err := b.msgDB.QueryRow(`SELECT is_favourite FROM favourite_stickers WHERE hash = ?`, hash).Scan(&on)
	return err == nil && on
}

func (b *Bridge) favouritesChanged() {
	b.BroadcastEvent("favourite_stickers_changed", struct{}{})
}

// fetchFavourites downloads the favourites whose images aren't here yet, and
// announces them as they arrive.
func (b *Bridge) fetchFavourites(ctx context.Context) {
	b.favourites.setBusy(1)
	defer func() {
		// The page stops saying "downloading".
		b.favourites.setBusy(-1)
		b.favouritesChanged()
	}()
	b.favourites.running.Lock()
	defer b.favourites.running.Unlock()

	all, err := b.listFavourites()
	if err != nil {
		b.log.Errorf("Failed to read the favourite stickers: %v", err)
		return
	}
	fetched, failed := 0, 0
	for _, f := range all {
		path := b.favouritePath(f.hash)
		if _, err := os.Stat(path); err == nil || b.favourites.isGone(f.hash) {
			continue
		}
		if err := b.fetchFavourite(ctx, f, path); err != nil {
			failed++
			b.log.Warnf("Couldn't download a favourite sticker: %v", err)
			if linkGone(err) {
				b.favourites.setGone(f.hash, true)
			}
			continue
		}
		if !b.isFavourite(f.hash) {
			os.Remove(path) // unstarred meanwhile
			continue
		}
		fetched++
		b.favouritesChanged()
	}
	if fetched+failed > 0 {
		b.log.Infof("Downloaded %d favourite stickers (%d failed)", fetched, failed)
	}
}

func (b *Bridge) fetchFavourite(ctx context.Context, f favourite, path string) error {
	if f.fileLength > maxStickerBytes {
		return fmt.Errorf("it's too large (%d bytes)", f.fileLength)
	}
	sum, err := base64.StdEncoding.DecodeString(f.hash)
	if err != nil {
		return err
	}
	download := b.mediaDownloader
	if download == nil {
		download = b.client.Download
	}
	ctx, cancel := context.WithTimeout(ctx, favouriteTimeout)
	defer cancel()
	data, err := download(ctx, &waE2E.StickerMessage{
		DirectPath: &f.directPath, MediaKey: f.mediaKey, Mimetype: &f.mime,
		FileSHA256: sum, FileEncSHA256: f.encSHA256, FileLength: &f.fileLength,
	})
	if err != nil {
		return err
	}
	if len(data) > maxStickerBytes {
		return fmt.Errorf("it's too large (%d bytes)", len(data))
	}
	return writeWhole(path, data)
}

// linkGone reports a download that won't work later either.
func linkGone(err error) bool {
	return errors.Is(err, whatsmeow.ErrMediaDownloadFailedWith403) ||
		errors.Is(err, whatsmeow.ErrMediaDownloadFailedWith404) ||
		errors.Is(err, whatsmeow.ErrMediaDownloadFailedWith410) ||
		errors.Is(err, whatsmeow.ErrInvalidMediaSHA256)
}

// catchUpFavourites runs on each connect: it reads every favourite the first
// time, and downloads those still missing.
func (b *Bridge) catchUpFavourites() {
	var read string
	b.msgDB.QueryRow(`SELECT value FROM settings WHERE key = ?`, favouritesReadKey).Scan(&read)
	if read == "" {
		b.readFavourites()
		return
	}
	b.fetchFavourites(context.Background())
}

// readFavourites reads every favourite there is. whatsmeow reports only
// changes: those starred before pairing arrive in a full sync, which it
// doesn't report, and it says nothing of ones synced before Photon looked.
func (b *Bridge) readFavourites() {
	b.favourites.setBusy(1)
	defer func() {
		b.favourites.setBusy(-1)
		b.favouritesChanged()
	}()
	ctx, cancel := context.WithTimeout(context.Background(), favouritesTimeout)
	defer cancel()
	fetch := b.appStateFetcher
	if fetch == nil {
		fetch = b.fetchWholeAppState
	}
	mutations, err := fetch(ctx, appstate.WAPatchRegularLow)
	if err != nil {
		b.log.Warnf("Couldn't read the favourite stickers: %v", err)
		return
	}
	var all []favourite
	starred, lottie := 0, 0
	for _, m := range mutations {
		if m.Operation != waServerSync.SyncdMutation_SET {
			continue
		}
		f, ok := parseFavourite(m.Index, m.Action)
		if !ok {
			continue
		}
		all = append(all, f)
		if f.on {
			starred++
			if f.lottie {
				lottie++
			}
		}
	}
	if err := b.storeFavourites(all); err != nil {
		b.log.Errorf("Failed to store the favourite stickers: %v", err)
		return
	}
	if _, err := b.msgDB.Exec(`INSERT INTO settings (key, value, set_at) VALUES (?, '1', ?)
		ON CONFLICT(key) DO UPDATE SET value = excluded.value, set_at = excluded.set_at`,
		favouritesReadKey, time.Now().Unix()); err != nil {
		b.log.Errorf("Failed to record that the favourite stickers were read: %v", err)
	}
	b.log.Infof("Read %d favourite stickers (%d of them animations Photon can't show)", starred, lottie)
	b.fetchFavourites(context.Background())
}

// fetchWholeAppState reads an app-state collection from its start, leaving
// whatsmeow's own copy of it alone: it's decoded with the account's keys
// against a store of its own.
func (b *Bridge) fetchWholeAppState(ctx context.Context, name appstate.WAPatchName) ([]appstate.Mutation, error) {
	proc := appstate.NewProcessor(&store.Device{
		AppStateKeys: b.client.Store.AppStateKeys,
		AppState:     &scratchAppState{macs: map[string][]byte{}},
	}, b.log)
	var state appstate.HashState
	var all []appstate.Mutation
	for snapshot, more := true, true; more; snapshot = false {
		patches, err := b.client.DangerousInternals().FetchAppStatePatches(ctx, name, state.Version, snapshot)
		if err != nil {
			return nil, err
		}
		before := state.Version
		mutations, next, err := proc.DecodePatches(ctx, patches, state, true)
		if err != nil {
			return nil, err
		}
		all, state = append(all, mutations...), next
		more = patches.HasMorePatches
		if more && state.Version == before {
			return nil, fmt.Errorf("%s stopped at version %d with more to come", name, before)
		}
	}
	return all, nil
}

// scratchAppState is an app-state store for one read (fetchWholeAppState):
// the entries' MACs, which verifying a later patch needs, and nothing kept.
type scratchAppState struct{ macs map[string][]byte }

func (s *scratchAppState) PutAppStateVersion(context.Context, string, uint64, [128]byte) error {
	return nil
}
func (s *scratchAppState) GetAppStateVersion(context.Context, string) (uint64, [128]byte, error) {
	return 0, [128]byte{}, nil
}
func (s *scratchAppState) DeleteAppStateVersion(context.Context, string) error { return nil }
func (s *scratchAppState) PutAppStateMutationMACs(_ context.Context, _ string, _ uint64, macs []store.AppStateMutationMAC) error {
	for _, m := range macs {
		s.macs[string(m.IndexMAC)] = m.ValueMAC
	}
	return nil
}
func (s *scratchAppState) DeleteAppStateMutationMACs(_ context.Context, _ string, indexMACs [][]byte) error {
	for _, m := range indexMACs {
		delete(s.macs, string(m))
	}
	return nil
}
func (s *scratchAppState) GetAppStateMutationMAC(_ context.Context, _ string, indexMAC []byte) ([]byte, error) {
	return s.macs[string(indexMAC)], nil
}

// ---- requests ----

// handleFavouriteStickers lists the favourites whose images are here, and
// says whether more are on their way.
func (b *Bridge) handleFavouriteStickers() (json.RawMessage, error) {
	all, err := b.listFavourites()
	if err != nil {
		return nil, err
	}
	resp := FavouriteStickersResponse{Stickers: []FavouriteSticker{}, Loading: b.favourites.isBusy()}
	for _, f := range all {
		path := b.favouritePath(f.hash)
		if _, err := os.Stat(path); err == nil {
			resp.Stickers = append(resp.Stickers, FavouriteSticker{ID: f.hash, Path: path})
		}
	}
	return mustMarshal(resp), nil
}

func (b *Bridge) handleSendSticker(ctx context.Context, raw json.RawMessage) (json.RawMessage, error) {
	var p SendStickerPayload
	if err := json.Unmarshal(raw, &p); err != nil {
		return nil, err
	}
	id, ts, err := b.SendSticker(ctx, p)
	if err != nil {
		return nil, err
	}
	return mustMarshal(SendMessageResponse{MessageID: id, Timestamp: ts}), nil
}

// SendSticker sends a favourite to a chat. The message gets a copy of the
// image, which outlives an unstarring.
func (b *Bridge) SendSticker(ctx context.Context, p SendStickerPayload) (string, int64, error) {
	if !b.isFavourite(p.StickerID) {
		return "", 0, errors.New("that sticker is no longer a favourite")
	}
	data, err := os.ReadFile(b.favouritePath(p.StickerID))
	if err != nil {
		return "", 0, errors.New("that sticker hasn't been downloaded")
	}
	target, err := types.ParseJID(p.JID)
	if err != nil {
		return "", 0, err
	}
	id := b.client.GenerateMessageID()
	path := filepath.Join(b.dataDir, "media", id+".webp")
	if err := writeWhole(path, data); err != nil {
		return "", 0, err
	}
	return b.sendFile(ctx, target, outgoingFile{
		id: id, path: path, contentType: "sticker", mediaType: whatsmeow.MediaImage,
		mime: webpMime, replyToID: p.ReplyToID,
	})
}

// buildStickerMessage is an uploaded sticker as its message.
func buildStickerMessage(resp whatsmeow.UploadResponse, ctx *waE2E.ContextInfo, data []byte) *waE2E.Message {
	width, height, animated := webpInfo(data)
	return &waE2E.Message{StickerMessage: &waE2E.StickerMessage{
		URL:           &resp.URL,
		DirectPath:    &resp.DirectPath,
		MediaKey:      resp.MediaKey,
		FileEncSHA256: resp.FileEncSHA256,
		FileSHA256:    resp.FileSHA256,
		FileLength:    ptrUint64(uint64(len(data))),
		Mimetype:      proto.String(webpMime),
		Width:         &width,
		Height:        &height,
		IsAnimated:    &animated,
		StickerSentTS: proto.Int64(time.Now().UnixMilli()),
		ContextInfo:   ctx,
	}}
}

// webpInfo reads a WebP's size and whether it's animated from its extended
// header. One without that is a still, taken as 512 by 512, the size
// WhatsApp's stickers are.
func webpInfo(data []byte) (width, height uint32, animated bool) {
	if len(data) < 30 || !bytes.Equal(data[:4], []byte("RIFF")) || !bytes.Equal(data[8:16], []byte("WEBPVP8X")) {
		return 512, 512, false
	}
	size := func(at int) uint32 {
		return 1 + (uint32(data[at]) | uint32(data[at+1])<<8 | uint32(data[at+2])<<16)
	}
	return size(24), size(27), data[20]&0x02 != 0
}
