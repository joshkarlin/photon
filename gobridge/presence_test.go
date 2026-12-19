package main

import (
	"context"
	"encoding/json"
	"testing"

	"go.mau.fi/whatsmeow/types"
)

// The bridge is connected all day; the user is online only while Photon is
// on screen.
func TestPresence_followsWhetherPhotonIsOpen(t *testing.T) {
	b := newClientBridge(t)
	if got := b.userPresence(); got != types.PresenceUnavailable {
		t.Fatalf("at start: %s, want unavailable", got)
	}

	set := func(available bool) {
		t.Helper()
		raw, _ := json.Marshal(SetPresencePayload{Available: available})
		// Offline: the setting is kept for the next connect, with no error.
		if _, err := b.handleSetPresence(context.Background(), raw); err != nil {
			t.Fatalf("set_presence %v: %v", available, err)
		}
	}
	set(true)
	if got := b.userPresence(); got != types.PresenceAvailable {
		t.Errorf("Photon open: %s, want available", got)
	}
	set(false)
	if got := b.userPresence(); got != types.PresenceUnavailable {
		t.Errorf("Photon closed: %s, want unavailable", got)
	}
}
