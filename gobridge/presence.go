package main

import (
	"context"
	"encoding/json"

	"go.mau.fi/whatsmeow/types"
)

// SetPresencePayload says whether Photon is on screen.
type SetPresencePayload struct {
	Available bool `json:"available"`
}

// userPresence is what contacts should see: online only while Photon is on
// screen. The bridge stays connected in the background all day to receive
// messages, and "available" then would show the user online all day.
// Typing indicators only arrive while available, which is when a chat can
// be looked at.
func (b *Bridge) userPresence() types.Presence {
	if b.appOpen.Load() {
		return types.PresenceAvailable
	}
	return types.PresenceUnavailable
}

// sendPresence tells WhatsApp the current presence: on each connect, and
// when Photon comes on or leaves the screen.
func (b *Bridge) sendPresence(ctx context.Context) error {
	return b.client.SendPresence(ctx, b.userPresence())
}

func (b *Bridge) handleSetPresence(ctx context.Context, raw json.RawMessage) (json.RawMessage, error) {
	var p SetPresencePayload
	if err := json.Unmarshal(raw, &p); err != nil {
		return nil, err
	}
	changed := b.appOpen.Swap(p.Available) != p.Available
	// Offline, the next connect sends it.
	if changed && b.client.Store.ID != nil && b.conn().IsConnected() && b.conn().IsLoggedIn() {
		sendCtx, cancel := context.WithTimeout(ctx, sendTimeout)
		defer cancel()
		if err := b.sendPresence(sendCtx); err != nil {
			return nil, err
		}
	}
	return mustMarshal(struct{}{}), nil
}
