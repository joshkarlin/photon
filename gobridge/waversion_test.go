package main

import (
	"context"
	"errors"
	"testing"
	"time"

	"go.mau.fi/whatsmeow/store"
)

// fakeLatestVersion stands in for web.whatsapp.com for one test, and puts
// the built-in version back afterwards.
func fakeLatestVersion(t *testing.T, v *store.WAVersionContainer, err error) {
	t.Helper()
	original, built := fetchLatestVersion, store.GetWAVersion()
	fetchLatestVersion = func(context.Context) (*store.WAVersionContainer, error) { return v, err }
	t.Cleanup(func() {
		fetchLatestVersion = original
		store.SetWAVersion(built)
	})
}

func TestNewerVersion(t *testing.T) {
	base := store.WAVersionContainer{2, 3000, 100}
	for _, tc := range []struct {
		v    store.WAVersionContainer
		want bool
	}{
		{store.WAVersionContainer{2, 3000, 101}, true},
		{store.WAVersionContainer{2, 3001, 0}, true},
		{store.WAVersionContainer{2, 3000, 100}, false},
		{store.WAVersionContainer{2, 3000, 99}, false},
		{store.WAVersionContainer{1, 9999, 999}, false},
	} {
		if got := newerVersion(tc.v, base); got != tc.want {
			t.Errorf("newerVersion(%v, %v) = %v, want %v", tc.v, base, got, tc.want)
		}
	}
}

func TestRefreshWAVersion_adoptsOnlyANewerVersion(t *testing.T) {
	b := newTestBridge(t)
	built := store.GetWAVersion()
	newer := built
	newer[2]++

	fakeLatestVersion(t, &newer, nil)
	if !b.refreshWAVersion() || store.GetWAVersion() != newer {
		t.Fatalf("a newer web version wasn't adopted: now %v", store.GetWAVersion())
	}
	// The same version again: nothing to retry with.
	if b.refreshWAVersion() {
		t.Fatal("refresh reported a change when the version was already current")
	}

	older := built
	older[2]--
	fakeLatestVersion(t, &older, nil)
	if b.refreshWAVersion() || store.GetWAVersion() != newer {
		t.Fatalf("an older web version replaced ours: now %v", store.GetWAVersion())
	}

	fakeLatestVersion(t, nil, errors.New("offline"))
	if b.refreshWAVersion() {
		t.Fatal("a failed fetch reported a change")
	}
}

func TestClientOutdated_reportsOutdatedWhenNoNewerVersionExists(t *testing.T) {
	b := newClientBridge(t)
	events := captureEvents(b)
	current := store.GetWAVersion()
	fakeLatestVersion(t, &current, nil)

	b.handleClientOutdated()

	deadline := time.Now().Add(2 * time.Second)
	for time.Now().Before(deadline) {
		if state, reason := b.currentConnectionState(); state == outdatedState {
			if reason == "" {
				t.Fatal("outdated state has no reason")
			}
			if got := events.ofType("connection_state"); len(got) == 0 || got[len(got)-1]["state"] != outdatedState {
				t.Fatalf("connection_state events = %v, want the last to be %q", got, outdatedState)
			}
			return
		}
		time.Sleep(10 * time.Millisecond)
	}
	t.Fatal("a paired session refused as outdated never reported it")
}

func TestClientOutdated_leavesAnUnpairedBridgeToPairing(t *testing.T) {
	b := newClientBridge(t)
	b.client.Store.ID = nil
	events := captureEvents(b)
	fakeLatestVersion(t, nil, errors.New("must not be called"))

	b.handleClientOutdated()
	time.Sleep(50 * time.Millisecond)

	if got := events.ofType("connection_state"); len(got) != 0 {
		t.Fatalf("an unpaired bridge reported %v; pairing must stay logged_out", got)
	}
}

func TestConnectionState_isLoggedOutWithoutAPairedSession(t *testing.T) {
	b := newClientBridge(t)
	b.client.Store.ID = nil
	events := captureEvents(b)

	for _, state := range []string{"disconnected", "connecting", outdatedState} {
		b.setConnectionState(state, "after a reset")
		if got, _ := b.currentConnectionState(); got != "logged_out" {
			t.Errorf("%s while unpaired reads as %q", state, got)
		}
		all := events.ofType("connection_state")
		if last := all[len(all)-1]["state"]; last != "logged_out" {
			t.Errorf("%s while unpaired was broadcast as %v", state, last)
		}
	}
}
