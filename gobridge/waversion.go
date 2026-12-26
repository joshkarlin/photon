package main

import (
	"context"
	"sync"
	"time"

	"go.mau.fi/whatsmeow"
	"go.mau.fi/whatsmeow/store"
)

// outdatedState is the connection state for a paired session WhatsApp
// refuses as too old, even after Photon adopted the current web version.
// Only a newer Photon (a newer whatsmeow) can fix it.
const outdatedState = "outdated"

// pairErrorClientOutdated is the pair_error the app shows as "update Photon".
const pairErrorClientOutdated = "client_outdated"

const latestVersionTimeout = 15 * time.Second

// fetchLatestVersion reads the current WhatsApp Web version. A variable so
// tests can stand in for web.whatsapp.com.
var fetchLatestVersion = func(ctx context.Context) (*store.WAVersionContainer, error) {
	return whatsmeow.GetLatestVersion(ctx, nil)
}

var waVersionMu sync.Mutex

// newerVersion reports whether a is a later version than b.
func newerVersion(a, b store.WAVersionContainer) bool {
	for i := range a {
		if a[i] != b[i] {
			return a[i] > b[i]
		}
	}
	return false
}

// refreshWAVersion adopts WhatsApp Web's current version when it's newer
// than the one whatsmeow was built with, and reports whether it changed.
// WhatsApp rejects a client older than it accepts with 405 "client
// outdated", which otherwise needs a new whatsmeow and a new Photon build.
// It only ever moves forward, so retrying after a change can't loop.
func (b *Bridge) refreshWAVersion() bool {
	waVersionMu.Lock()
	defer waVersionMu.Unlock()
	ctx, cancel := context.WithTimeout(context.Background(), latestVersionTimeout)
	defer cancel()
	latest, err := fetchLatestVersion(ctx)
	if err != nil {
		b.log.Warnf("Couldn't fetch the current WhatsApp Web version: %v", err)
		return false
	}
	current := store.GetWAVersion()
	if !newerVersion(*latest, current) {
		b.log.Warnf("WhatsApp Web's current version %s is no newer than ours (%s)", latest, current)
		return false
	}
	store.SetWAVersion(*latest)
	b.log.Infof("Adopted WhatsApp Web version %s (was %s)", latest, current)
	return true
}

// handleClientOutdated follows WhatsApp refusing a paired session as too
// old: it retries with the current web version, or else reports
// [outdatedState] so the app can ask for an update. Pairing handles its own
// refusals (StartQRPairing).
func (b *Bridge) handleClientOutdated() {
	b.log.Errorf("WhatsApp refused client version %s as outdated", store.GetWAVersion())
	b.pauseReconnect("client outdated", outdatedPause)
	if b.client.Store.ID == nil {
		return
	}
	go func() {
		if b.refreshWAVersion() {
			b.waitDisconnected(5 * time.Second)
			if err := b.ensureConnection(true, "retrying with the current WhatsApp version"); err != nil {
				b.log.Warnf("Reconnect after a version update failed: %v", err)
			}
			return
		}
		b.setConnectionState(outdatedState, "WhatsApp needs a newer version of Photon")
	}()
}

// waitDisconnected waits up to limit for whatsmeow to close a socket it was
// told to drop: a refused client is disconnected just after the refusal is
// reported, and a new QR channel can't start until it is.
func (b *Bridge) waitDisconnected(limit time.Duration) {
	for deadline := time.Now().Add(limit); b.client.IsConnected() && time.Now().Before(deadline); {
		time.Sleep(50 * time.Millisecond)
	}
}
