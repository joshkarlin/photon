package main

import (
	"errors"
	"sync"
	"testing"
	"time"

	"go.mau.fi/whatsmeow/types/events"
)

// fakeConn stands in for whatsmeow's socket. With dial set, Connect waits
// for a value on it and returns that.
type fakeConn struct {
	mu         sync.Mutex
	connected  bool
	loggedIn   bool
	connectErr error
	dial       chan error
	dialing    chan struct{}
	connects   int
	resets     int
}

func (f *fakeConn) IsConnected() bool { f.mu.Lock(); defer f.mu.Unlock(); return f.connected }
func (f *fakeConn) IsLoggedIn() bool  { f.mu.Lock(); defer f.mu.Unlock(); return f.loggedIn }
func (f *fakeConn) ResetConnection()  { f.mu.Lock(); defer f.mu.Unlock(); f.resets++ }
func (f *fakeConn) Connect() error {
	f.mu.Lock()
	f.connects++
	err, dial := f.connectErr, f.dial
	f.mu.Unlock()
	if dial != nil {
		f.dialing <- struct{}{}
		return <-dial
	}
	return err
}

func (f *fakeConn) counts() (connects, resets int) {
	f.mu.Lock()
	defer f.mu.Unlock()
	return f.connects, f.resets
}

// connBridge is a paired bridge whose connection is conn.
func connBridge(t *testing.T, conn *fakeConn) *Bridge {
	t.Helper()
	b := newClientBridge(t)
	b.connOverride = conn
	captureEvents(b)
	return b
}

// backoff reads the wait before the next unforced attempt.
func backoff(b *Bridge) time.Duration {
	b.reconnectMu.Lock()
	defer b.reconnectMu.Unlock()
	return b.reconnectDelay
}

// elapse makes the backoff's wait over.
func elapse(b *Bridge) {
	b.reconnectMu.Lock()
	b.reconnectNext = time.Time{}
	b.reconnectMu.Unlock()
}

var errOffline = errors.New("no route to host")

// Offline, the watchdog dials once per backoff period, not once per tick,
// and the period doubles up to the limit.
func TestWatchdog_backsOffWhileOffline(t *testing.T) {
	conn := &fakeConn{connectErr: errOffline}
	b := connBridge(t, conn)

	b.watchdogTick()
	b.watchdogTick()
	b.watchdogTick()
	if connects, _ := conn.counts(); connects != 1 {
		t.Fatalf("dialed %d times within the first backoff, want 1", connects)
	}
	if got := backoff(b); got != initialReconnectDelay {
		t.Errorf("first backoff = %s, want %s", got, initialReconnectDelay)
	}
	if state, reason := b.currentConnectionState(); state != "connecting" || reason == "" {
		t.Errorf("state = %q (%q), want connecting with the error", state, reason)
	}

	for i := 0; i < 10; i++ {
		elapse(b)
		b.watchdogTick()
	}
	if connects, _ := conn.counts(); connects != 11 {
		t.Errorf("dialed %d times over 11 periods", connects)
	}
	if got := backoff(b); got != maxReconnectDelay {
		t.Errorf("backoff grew to %s, want the %s limit", got, maxReconnectDelay)
	}
}

// A dial that succeeds clears the backoff; the socket then logs in.
func TestEnsureConnection_aSuccessfulDialClearsTheBackoff(t *testing.T) {
	conn := &fakeConn{connectErr: errOffline}
	b := connBridge(t, conn)
	b.watchdogTick()
	elapse(b)

	conn.mu.Lock()
	conn.connectErr = nil
	conn.mu.Unlock()
	if err := b.ensureConnection(false, "retrying"); err != nil {
		t.Fatal(err)
	}
	if got := backoff(b); got != 0 {
		t.Errorf("backoff = %s after connecting", got)
	}
	if state, _ := b.currentConnectionState(); state != "connecting" {
		t.Errorf("state = %q before login, want connecting", state)
	}
}

// A manual reconnect dials whatever the backoff or a pause says.
func TestEnsureConnection_forcedIgnoresBackoffAndPause(t *testing.T) {
	conn := &fakeConn{connectErr: errOffline}
	b := connBridge(t, conn)
	b.watchdogTick()
	b.pauseReconnect("stream replaced", 0)

	b.watchdogTick()
	if connects, _ := conn.counts(); connects != 1 {
		t.Fatalf("the watchdog dialed while paused")
	}
	if err := b.ensureConnection(true, "manual"); !errors.Is(err, errOffline) {
		t.Fatalf("forced reconnect = %v, want the dial's error", err)
	}
	if connects, _ := conn.counts(); connects != 2 {
		t.Errorf("forced reconnect dialed %d times in all, want 2", connects)
	}
	b.reconnectMu.Lock()
	paused := b.reconnectPaused
	b.reconnectMu.Unlock()
	if paused {
		t.Error("a manual reconnect left the pause on")
	}
}

// A socket that is open but still logging in is left alone for loginGrace,
// then replaced. A manual reconnect replaces it at once.
func TestWatchdog_leavesASocketThatIsLoggingIn(t *testing.T) {
	conn := &fakeConn{connected: true}
	b := connBridge(t, conn)

	b.watchdogTick()
	b.watchdogTick()
	if connects, resets := conn.counts(); connects != 0 || resets != 0 {
		t.Fatalf("a socket logging in got %d dials and %d resets", connects, resets)
	}

	b.reconnectMu.Lock()
	b.loginPendingSince = time.Now().Add(-loginGrace - time.Second)
	b.reconnectMu.Unlock()
	b.watchdogTick()
	if _, resets := conn.counts(); resets != 1 {
		t.Errorf("a socket stuck logging in was reset %d times, want 1", resets)
	}

	// The replacement gets its own grace.
	b.watchdogTick()
	if _, resets := conn.counts(); resets != 1 {
		t.Errorf("the replacement socket was reset straight away")
	}

	if err := b.ensureConnection(true, "manual"); err != nil {
		t.Fatal(err)
	}
	if _, resets := conn.counts(); resets != 2 {
		t.Errorf("a manual reconnect didn't replace the socket")
	}
}

// A socket that dropped and came back starts its grace again.
func TestWatchdog_loginGraceRestartsWithEachSocket(t *testing.T) {
	conn := &fakeConn{connected: true}
	b := connBridge(t, conn)
	b.reconnectMu.Lock()
	b.loginPendingSince = time.Now().Add(-loginGrace - time.Second)
	b.reconnectMu.Unlock()

	b.clearLoginPending() // as the Disconnected event does
	b.watchdogTick()
	if _, resets := conn.counts(); resets != 0 {
		t.Error("a new socket was reset on the old one's clock")
	}
}

func TestWatchdog_leavesALoggedInSocket(t *testing.T) {
	conn := &fakeConn{connected: true, loggedIn: true}
	b := connBridge(t, conn)
	b.watchdogTick()
	if err := b.ensureConnection(false, "retrying"); err != nil {
		t.Fatal(err)
	}
	if connects, resets := conn.counts(); connects != 0 || resets != 0 {
		t.Errorf("a healthy socket got %d dials and %d resets", connects, resets)
	}
	if state, _ := b.currentConnectionState(); state != "connected" {
		t.Errorf("state = %q, want connected", state)
	}
}

// One dial at a time, and nothing waits behind it: the watchdog, a manual
// reconnect and a network change all return while it's under way. A network
// change during it retries at once when it fails.
func TestEnsureConnection_nothingQueuesBehindADial(t *testing.T) {
	conn := &fakeConn{dial: make(chan error), dialing: make(chan struct{}, 4)}
	b := connBridge(t, conn)

	first := make(chan error, 1)
	go func() { first <- b.ensureConnection(false, "retrying") }()
	<-conn.dialing

	done := make(chan struct{})
	go func() {
		b.watchdogTick()
		if _, err := b.handleNetworkChanged(); err != nil {
			t.Errorf("network_changed: %v", err)
		}
		close(done)
	}()
	select {
	case <-done:
	case <-time.After(5 * time.Second):
		t.Fatal("calls made during a dial waited for it")
	}
	if connects, _ := conn.counts(); connects != 1 {
		t.Fatalf("%d dials under way at once", connects)
	}

	conn.dial <- errOffline // the dial on the old network fails
	<-conn.dialing          // and is retried at once
	if connects, _ := conn.counts(); connects != 2 {
		t.Fatalf("dialed %d times, want a second after the network changed", connects)
	}
	conn.dial <- nil
	if err := <-first; err != nil {
		t.Errorf("ensureConnection = %v after the retry connected", err)
	}
	if got := backoff(b); got != 0 {
		t.Errorf("backoff = %s after connecting", got)
	}
}

// A network change replaces an open socket, logged in or not.
func TestNetworkChanged_replacesAnOpenSocket(t *testing.T) {
	conn := &fakeConn{connected: true, loggedIn: true}
	b := connBridge(t, conn)
	b.reconnectOnNewNetwork()
	if connects, resets := conn.counts(); connects != 0 || resets != 1 {
		t.Errorf("got %d dials and %d resets, want one reset", connects, resets)
	}
	if state, reason := b.currentConnectionState(); state != "connecting" || reason != "network changed" {
		t.Errorf("state = %q (%q)", state, reason)
	}
}

// With no socket, a network change dials now, whatever the backoff.
func TestNetworkChanged_dialsDespiteTheBackoff(t *testing.T) {
	conn := &fakeConn{connectErr: errOffline}
	b := connBridge(t, conn)
	b.watchdogTick()

	conn.dial, conn.dialing = make(chan error, 1), make(chan struct{}, 1)
	conn.dial <- nil
	if _, err := b.handleNetworkChanged(); err != nil {
		t.Fatal(err)
	}
	select {
	case <-conn.dialing:
	case <-time.After(5 * time.Second):
		t.Fatal("a network change didn't dial")
	}
}

// The log names chats by their last four digits.
func TestRedact(t *testing.T) {
	for in, want := range map[string]string{
		"447700900123@s.whatsapp.net":    "…0123@s.whatsapp.net",
		"447700900123:12@s.whatsapp.net": "…0123@s.whatsapp.net",
		"120363041234567890@g.us":        "…7890@g.us",
		"98765432101234@lid":             "…1234@lid",
		"+447700900123":                  "…0123",
		"0@s.whatsapp.net":               "0@s.whatsapp.net",
		"":                               "",
	} {
		if got := redact(in); got != want {
			t.Errorf("redact(%q) = %q, want %q", in, got, want)
		}
	}
	if got := redact(ownJID); got != "…0000@s.whatsapp.net" {
		t.Errorf("redact(JID) = %q", got)
	}
}

// endPause makes the current pause's wait over.
func endPause(b *Bridge) {
	b.reconnectMu.Lock()
	b.pausedUntil = wallClock().Add(-time.Second)
	b.reconnectMu.Unlock()
}

// pauseLeft reads how long the current pause has to run, to the minute.
func pauseLeft(b *Bridge) time.Duration {
	b.reconnectMu.Lock()
	defer b.reconnectMu.Unlock()
	return b.pausedUntil.Sub(wallClock()).Round(time.Minute)
}

// WhatsApp ending a connection used to stop reconnecting until the user
// tapped Reconnect.
func TestWatchdog_reconnectsOnceAPauseIsOver(t *testing.T) {
	conn := &fakeConn{}
	b := connBridge(t, conn)
	b.HandleEvent(&events.StreamReplaced{})
	if state, _ := b.currentConnectionState(); state != "disconnected" {
		t.Errorf("state = %q while paused, want disconnected", state)
	}

	b.watchdogTick()
	if connects, _ := conn.counts(); connects != 0 {
		t.Fatal("the watchdog dialed while paused")
	}
	endPause(b)
	b.watchdogTick()
	if connects, _ := conn.counts(); connects != 1 {
		t.Errorf("dialed %d times after the pause, want 1", connects)
	}
}

// Two clients taking the session from each other mustn't do it every minute,
// but one takeover after a long connection starts afresh.
func TestPauseReconnect_doublesUntilAConnectionLasts(t *testing.T) {
	b := connBridge(t, &fakeConn{})
	for i, want := range []time.Duration{1, 2, 4, 8, 16, 32, 60, 60} {
		b.HandleEvent(&events.StreamReplaced{})
		if got := pauseLeft(b); got != want*time.Minute {
			t.Errorf("pause %d = %s, want %dm", i+1, got, want)
		}
		b.markConnectionConnected() // for a moment
	}

	b.reconnectMu.Lock()
	b.connectedSince = wallClock().Add(-stableConnection)
	b.reconnectMu.Unlock()
	b.HandleEvent(&events.StreamReplaced{})
	if got := pauseLeft(b); got != initialPause {
		t.Errorf("pause after a lasting connection = %s, want %s", got, initialPause)
	}
}

func TestPauseReconnect_waitsOutABan(t *testing.T) {
	b := connBridge(t, &fakeConn{})
	b.HandleEvent(&events.TemporaryBan{Expire: 6 * time.Hour})
	if got := pauseLeft(b); got != 6*time.Hour {
		t.Errorf("pause for a 6h ban = %s", got)
	}
	b.HandleEvent(&events.TemporaryBan{})
	if got := pauseLeft(b); got != maxPause {
		t.Errorf("pause for a ban of unknown length = %s, want %s", got, maxPause)
	}
}

func TestLoggedOut_neverReconnectsByItself(t *testing.T) {
	conn := &fakeConn{}
	b := connBridge(t, conn)
	b.HandleEvent(&events.StreamReplaced{})
	b.HandleEvent(&events.LoggedOut{})
	b.reconnectMu.Lock()
	over := b.pauseOverLocked(wallClock().Add(100 * 24 * time.Hour))
	b.reconnectMu.Unlock()
	if over {
		t.Error("a logout's pause ends by itself")
	}
	b.watchdogTick()
	if connects, _ := conn.counts(); connects != 0 {
		t.Error("the watchdog dialed after a logout")
	}
}
