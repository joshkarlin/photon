package main

import (
	"context"
	"database/sql"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"time"

	"go.mau.fi/whatsmeow"
	waE2E "go.mau.fi/whatsmeow/proto/waE2E"
	"go.mau.fi/whatsmeow/types"
	"google.golang.org/protobuf/proto"
)

// downloadableMedia returns the message's media part (all of which satisfy
// whatsmeow.DownloadableMessage), or nil if the message carries none.
func downloadableMedia(msg *waE2E.Message) whatsmeow.DownloadableMessage {
	switch {
	case msg.GetImageMessage() != nil:
		return msg.GetImageMessage()
	case videoOf(msg) != nil:
		return videoOf(msg)
	case msg.GetAudioMessage() != nil:
		return msg.GetAudioMessage()
	case msg.GetDocumentMessage() != nil:
		return msg.GetDocumentMessage()
	case msg.GetStickerMessage() != nil:
		return msg.GetStickerMessage()
	default:
		return nil
	}
}

// maxStickerBytes bounds the stickers Photon downloads, as nobody asks for
// them one by one. WhatsApp's own limit is 500 KB, for an animated one.
const maxStickerBytes = 2 << 20

// lottieStickerMime is an animated sticker sent as a zipped Lottie
// animation, not an image. Photon can't draw one.
const lottieStickerMime = "application/was"

// writeWhole writes a file so that it's never seen half-written: the chat
// may be drawing the same sticker as it downloads again.
func writeWhole(path string, data []byte) error {
	tmp, err := os.CreateTemp(filepath.Dir(path), filepath.Base(path)+".*.tmp")
	if err != nil {
		return err
	}
	_, err = tmp.Write(data)
	if closeErr := tmp.Close(); err == nil {
		err = closeErr
	}
	if err == nil {
		err = os.Rename(tmp.Name(), path)
	}
	if err != nil {
		os.Remove(tmp.Name())
	}
	return err
}

// DownloadMedia downloads media for a message and saves it to disk.
func (b *Bridge) DownloadMedia(msgID string, msg *waE2E.Message) (string, error) {
	media := downloadableMedia(msg)
	if media == nil {
		return "", fmt.Errorf("no downloadable media in message %s", msgID)
	}

	if stk := msg.GetStickerMessage(); stk.GetFileLength() > maxStickerBytes {
		return "", fmt.Errorf("sticker %s is too large (%d bytes)", msgID, stk.GetFileLength())
	}

	download := b.mediaDownloader
	if download == nil {
		download = b.client.Download
	}
	data, err := download(context.Background(), media)
	if err != nil {
		return "", fmt.Errorf("download failed for %s: %w", msgID, err)
	}
	ext := mediaExt(msg)

	filename := msgID + ext
	path := filepath.Join(b.dataDir, "media", filename)
	if err := writeWhole(path, data); err != nil {
		return "", fmt.Errorf("write failed for %s: %w", msgID, err)
	}

	if err := b.UpdateMediaURL(msgID, path); err != nil {
		b.log.Warnf("Failed to record the download of %s: %v", msgID, err)
	}
	return path, nil
}

// DownloadMediaByID looks up a message's raw proto and downloads its media.
// View-once media never is (its row keeps no proto anyway). A sticker
// already here isn't downloaded again.
func (b *Bridge) DownloadMediaByID(msgID string) (string, error) {
	var contentType, mediaURL string
	b.msgDB.QueryRow(`SELECT content_type, COALESCE(media_url, '') FROM messages WHERE id = ?`, msgID).Scan(&contentType, &mediaURL)
	if contentType == contentViewOnce {
		return "", fmt.Errorf("message %s is view-once: open it on your phone", msgID)
	}
	if contentType == "sticker" && mediaURL != "" {
		if _, err := os.Stat(mediaURL); err == nil {
			return mediaURL, nil
		}
	}
	raw, err := b.GetMessageRawProto(msgID)
	if err != nil {
		return "", err
	}

	msg := &waE2E.Message{}
	if err := proto.Unmarshal(raw, msg); err != nil {
		return "", fmt.Errorf("unmarshal failed for %s: %w", msgID, err)
	}

	return b.DownloadMedia(msgID, msg)
}

// isBridgeMediaPath reports whether path is a file the bridge itself wrote
// (downloaded media or a thumbnail), as opposed to a user's staged send file.
func (b *Bridge) isBridgeMediaPath(path string) bool {
	clean := filepath.Clean(path)
	for _, dir := range []string{"media", "thumbs"} {
		if filepath.Dir(clean) == filepath.Join(b.dataDir, dir) {
			return true
		}
	}
	return false
}

// saveThumbnail saves inline JPEG thumbnail bytes to disk.
func (b *Bridge) saveThumbnail(msgID string, data []byte) string {
	path := filepath.Join(b.dataDir, "thumbs", msgID+".jpg")
	if err := os.WriteFile(path, data, 0644); err != nil {
		b.log.Warnf("Failed to save thumbnail for %s: %v", msgID, err)
		return ""
	}
	return path
}

// UploadAndSend uploads a file and sends it as a media message.
//
// Mirrors SendTextMessage's pre-insert pattern so a failed upload or send
// leaves a "failed" row in the chat instead of vanishing silently. The
// row goes in with status="sending" before the upload starts so users see
// it the instant they tap send.
//
// ctx bounds the upload and the send together.
func (b *Bridge) UploadAndSend(ctx context.Context, p SendMediaPayload) (string, int64, error) {
	if err := b.sendableFile(p.FilePath); err != nil {
		return "", 0, err
	}
	target, err := types.ParseJID(p.JID)
	if err != nil {
		return "", 0, err
	}
	contentType, mediaType := mediaKind(p.MimeType)
	return b.sendFile(ctx, target, outgoingFile{
		id: b.outgoingID(p.MessageID), path: p.FilePath, contentType: contentType, mediaType: mediaType,
		mime: p.MimeType, text: mediaText{Caption: p.Caption, FileName: p.FileName}, replyToID: p.ReplyToID,
	})
}

// outgoingFile is a file to send as a message of its kind.
type outgoingFile struct {
	id          string // the message's
	path        string
	contentType string
	mediaType   whatsmeow.MediaType
	mime        string
	text        mediaText
	replyToID   string
}

// sendFile stores a media message as sending, then uploads and sends it.
func (b *Bridge) sendFile(ctx context.Context, targetJID types.JID, f outgoingFile) (string, int64, error) {
	// Resolve @lid targets so the conversation row keys by phone JID and
	// doesn't duplicate a row handleMessage stored under the resolved JID.
	targetJID = b.resolveLIDJID(targetJID)
	jid := targetJID.String()
	ts := time.Now().Unix()
	body := f.text.textBody(f.contentType)

	b.InsertMessage(&MessageRow{
		ID:              f.id,
		ConversationJID: jid,
		SenderJID:       b.client.Store.ID.String(),
		Timestamp:       ts,
		ContentType:     f.contentType,
		TextBody:        sql.NullString{String: body, Valid: body != ""},
		MediaMime:       sql.NullString{String: f.mime, Valid: true},
		MediaURL:        sql.NullString{String: f.path, Valid: true},
		ReplyToID:       sql.NullString{String: f.replyToID, Valid: f.replyToID != ""},
		IsFromMe:        true,
		Status:          "sending",
		ExpiresAt:       expiryAfter(ts, b.sendTimer(jid).seconds),
	})
	b.UpsertConversation(jid, rankedName{}, f.id, ts)
	b.BroadcastEvent("new_message", b.newMessageEvent(jid, f.id, b.client.Store.ID.ToNonAD().String(), body, f.contentType, true))

	data, err := os.ReadFile(f.path)
	if err != nil {
		b.markMessageFailed(jid, f.id)
		return f.id, ts, fmt.Errorf("read file failed: %w", err)
	}

	resp, err := b.uploadMedia(ctx, data, f.mediaType)
	if err != nil {
		b.markMessageFailed(jid, f.id)
		return f.id, ts, fmt.Errorf("upload failed: %w", err)
	}

	b.refreshGroupTimer(ctx, targetJID)
	ctxInfo, timer := b.outgoingContext(jid, f.replyToID)
	msg := buildFileMessage(resp, f.contentType, f.mime, f.text, ctxInfo, data)
	if note := msg.GetAudioMessage(); note != nil {
		b.log.Infof("Sending a voice note: %ds, %d bytes, %d-bar waveform", note.GetSeconds(), len(data), len(note.GetWaveform()))
	}
	sendResp, err := b.sendWithID(ctx, targetJID, msg, f.id)
	if err != nil {
		b.markMessageFailed(jid, f.id)
		return f.id, ts, fmt.Errorf("send failed: %w", err)
	}

	b.markMessageSent(jid, f.id, sendResp.Timestamp.Unix(), timer)
	return f.id, sendResp.Timestamp.Unix(), nil
}

// buildFileMessage is an uploaded file as a message of its content type.
func buildFileMessage(resp whatsmeow.UploadResponse, contentType, mimeType string, text mediaText, ctx *waE2E.ContextInfo, data []byte) *waE2E.Message {
	if contentType == "sticker" {
		return buildStickerMessage(resp, ctx, data)
	}
	return buildMediaMessage(resp, mimeType, text, ctx, data)
}

// uploadMedia uploads a media file's bytes to WhatsApp's CDN.
func (b *Bridge) uploadMedia(ctx context.Context, data []byte, mediaType whatsmeow.MediaType) (whatsmeow.UploadResponse, error) {
	if b.mediaUploader != nil {
		return b.mediaUploader(ctx, data, mediaType)
	}
	return b.client.Upload(ctx, data, mediaType)
}

// sendWithID sends msg under the message id the row was stored with, so a
// retry reuses the original's and recipients dedupe it.
func (b *Bridge) sendWithID(ctx context.Context, to types.JID, msg *waE2E.Message, id string) (whatsmeow.SendResponse, error) {
	return b.sendMessage(ctx, to, msg, whatsmeow.SendRequestExtra{ID: id})
}

// sendMessage sends msg to WhatsApp (or, in tests, to messageSender).
func (b *Bridge) sendMessage(ctx context.Context, to types.JID, msg *waE2E.Message, extra ...whatsmeow.SendRequestExtra) (whatsmeow.SendResponse, error) {
	if b.messageSender != nil {
		return b.messageSender(ctx, to, msg, extra...)
	}
	return b.client.SendMessage(ctx, to, msg, extra...)
}

// mediaText is what a media message carries besides the media: a caption,
// or a document's file name. A document carries its name and no caption
// (Photon writes none), so the one text_body column holds either.
type mediaText struct {
	Caption  string
	FileName string
}

// textBody is the text_body a sent media row stores: a document's file
// name, as a received document's is (directContent), else the caption.
func (t mediaText) textBody(contentType string) string {
	if contentType == "document" {
		return t.FileName
	}
	return t.Caption
}

// mediaTextOf reads a sent media row's text_body back, for a retry.
func mediaTextOf(contentType, textBody string) mediaText {
	if contentType == "document" {
		return mediaText{FileName: textBody}
	}
	return mediaText{Caption: textBody}
}

// mediaKind maps a mime type to both our content_type column value and
// whatsmeow's upload media type in one place.
func mediaKind(mimeType string) (contentType string, mediaType whatsmeow.MediaType) {
	switch {
	case strings.HasPrefix(mimeType, "image/"):
		return "image", whatsmeow.MediaImage
	case strings.HasPrefix(mimeType, "video/"):
		return "video", whatsmeow.MediaVideo
	case strings.HasPrefix(mimeType, "audio/"):
		return "audio", whatsmeow.MediaAudio
	default:
		return "document", whatsmeow.MediaDocument
	}
}

// buildMediaMessage is an uploaded file as a message of its kind, with ctx
// (see outgoingContext) as its context.
func buildMediaMessage(resp whatsmeow.UploadResponse, mimeType string, text mediaText, ctx *waE2E.ContextInfo, data []byte) *waE2E.Message {

	switch {
	case strings.HasPrefix(mimeType, "image/"):
		return &waE2E.Message{
			ImageMessage: &waE2E.ImageMessage{
				URL:           &resp.URL,
				DirectPath:    &resp.DirectPath,
				MediaKey:      resp.MediaKey,
				FileEncSHA256: resp.FileEncSHA256,
				FileSHA256:    resp.FileSHA256,
				FileLength:    ptrUint64(uint64(len(data))),
				Mimetype:      &mimeType,
				Caption:       nilIfEmpty(text.Caption),
				ContextInfo:   ctx,
			},
		}
	case strings.HasPrefix(mimeType, "video/"):
		return &waE2E.Message{
			VideoMessage: &waE2E.VideoMessage{
				URL:           &resp.URL,
				DirectPath:    &resp.DirectPath,
				MediaKey:      resp.MediaKey,
				FileEncSHA256: resp.FileEncSHA256,
				FileSHA256:    resp.FileSHA256,
				FileLength:    ptrUint64(uint64(len(data))),
				Mimetype:      &mimeType,
				Caption:       nilIfEmpty(text.Caption),
				ContextInfo:   ctx,
			},
		}
	case strings.HasPrefix(mimeType, "audio/"):
		ptt := true
		oggMime := "audio/ogg; codecs=opus"
		audioMime := &mimeType
		if strings.Contains(mimeType, "ogg") {
			audioMime = &oggMime
		}
		var seconds *uint32
		var waveform []byte
		if note, err := readVoiceNote(data); err == nil {
			seconds, waveform = &note.seconds, note.waveform
		}
		return &waE2E.Message{
			AudioMessage: &waE2E.AudioMessage{
				URL:           &resp.URL,
				DirectPath:    &resp.DirectPath,
				MediaKey:      resp.MediaKey,
				FileEncSHA256: resp.FileEncSHA256,
				FileSHA256:    resp.FileSHA256,
				FileLength:    ptrUint64(uint64(len(data))),
				Mimetype:      audioMime,
				PTT:           &ptt,
				Seconds:       seconds,
				Waveform:      waveform,
				ContextInfo:   ctx,
			},
		}
	default:
		// Recipients save a document under FileName, and some show Title,
		// so both are the name.
		return &waE2E.Message{
			DocumentMessage: &waE2E.DocumentMessage{
				URL:           &resp.URL,
				DirectPath:    &resp.DirectPath,
				MediaKey:      resp.MediaKey,
				FileEncSHA256: resp.FileEncSHA256,
				FileSHA256:    resp.FileSHA256,
				FileLength:    ptrUint64(uint64(len(data))),
				Mimetype:      &mimeType,
				FileName:      nilIfEmpty(text.FileName),
				Title:         nilIfEmpty(text.FileName),
				ContextInfo:   ctx,
			},
		}
	}
}

// documentName is a received document's name: its file name, else its
// title. The row's text_body holds it, and Save saves under it.
func documentName(doc *waE2E.DocumentMessage) string {
	return firstNonEmpty(strings.TrimSpace(doc.GetFileName()), strings.TrimSpace(doc.GetTitle()))
}

// mediaExt is the extension a downloaded file gets: a document's own (a
// .docx stays .docx whatever its MIME type), else its MIME type's.
func mediaExt(msg *waE2E.Message) string {
	if doc := msg.GetDocumentMessage(); doc != nil {
		if ext := fileExt(documentName(doc)); ext != "" {
			return ext
		}
	}
	return mimeToExt(getMediaMime(msg))
}

// fileExt is a file name's extension, if it's a plausible one: short, and
// letters and digits only, as it becomes part of a path.
func fileExt(name string) string {
	ext := filepath.Ext(name)
	if len(ext) < 2 || len(ext) > 10 {
		return ""
	}
	for _, r := range ext[1:] {
		if !(r >= 'a' && r <= 'z' || r >= 'A' && r <= 'Z' || r >= '0' && r <= '9') {
			return ""
		}
	}
	return strings.ToLower(ext)
}

// mimeExts are the extensions of the MIME types WhatsApp commonly carries.
var mimeExts = map[string]string{
	"image/jpeg":                    ".jpg",
	"image/png":                     ".png",
	"image/webp":                    ".webp",
	"image/gif":                     ".gif",
	"image/heic":                    ".heic",
	"video/mp4":                     ".mp4",
	"video/3gpp":                    ".3gp",
	"video/quicktime":               ".mov",
	"audio/ogg; codecs=opus":        ".ogg",
	"audio/ogg":                     ".ogg",
	"audio/mpeg":                    ".mp3",
	"audio/mp4":                     ".m4a",
	"audio/aac":                     ".aac",
	"audio/amr":                     ".amr",
	"application/pdf":               ".pdf",
	"application/zip":               ".zip",
	"application/rtf":               ".rtf",
	"application/epub+zip":          ".epub",
	"application/json":              ".json",
	"application/msword":            ".doc",
	"application/vnd.ms-excel":      ".xls",
	"application/vnd.ms-powerpoint": ".ppt",
	"application/vnd.openxmlformats-officedocument.wordprocessingml.document":   ".docx",
	"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet":         ".xlsx",
	"application/vnd.openxmlformats-officedocument.presentationml.presentation": ".pptx",
	"application/vnd.oasis.opendocument.text":                                   ".odt",
	"application/vnd.oasis.opendocument.spreadsheet":                            ".ods",
	"application/vnd.oasis.opendocument.presentation":                           ".odp",
	"text/plain":   ".txt",
	"text/csv":     ".csv",
	"text/html":    ".html",
	"text/vcard":   ".vcf",
	"text/x-vcard": ".vcf",
}

// mimeToExt is the extension for a MIME type: a known one's, else a guess
// from its kind, else .bin.
func mimeToExt(mime string) string {
	if ext, ok := mimeExts[strings.ToLower(strings.TrimSpace(mime))]; ok {
		return ext
	}
	switch {
	case strings.HasPrefix(mime, "image/"):
		return ".jpg"
	case strings.HasPrefix(mime, "video/"):
		return ".mp4"
	case strings.HasPrefix(mime, "audio/"):
		return ".ogg"
	}
	return ".bin"
}

func ptrUint64(v uint64) *uint64 { return &v }
func nilIfEmpty(s string) *string {
	if s == "" {
		return nil
	}
	return &s
}
