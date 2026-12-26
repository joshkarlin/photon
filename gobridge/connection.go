package main

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"time"

	"go.mau.fi/whatsmeow"
	"go.mau.fi/whatsmeow/types/events"
)

const (
	connectionWatchdogInterval = 15 * time.Second
	initialReconnectDelay      = 5 * time.Second
	maxReconnectDelay          = time.Minute

	// loginGrace is how long the watchdog leaves a socket that is open but
	// not yet logged in before replacing it.
	loginGrace = 30 * time.Second

	// keepAliveFailuresBeforeReset is how many keepalive pings in a row may go
	// unanswered before the socket is replaced. whatsmeow itself waits three
	// minutes; a socket left half-dead by a network switch looks connected
	// all that time, and every send on it hangs.
	keepAliveFailuresBeforeReset = 2

	// initialPause and maxPause bound how long reconnecting pauses after
	// WhatsApp ends a connection for good (another client took it over, a
	// refusal): it doubles each time that happens again.
	initialPause = time.Minute
	maxPause     = time.Hour

	// outdatedPause is how long until WhatsApp is asked again about a client
	// version it refused. A newer version number may have been published.
	outdatedPause = 24 * time.Hour

	// stableConnection is how long a connection must last for the next pause
	// to start from initialPause again. Two clients taking the session from
	// each other each connect for a moment.
	stableConnection = 10 * time.Minute

	// sendTimeout bounds one text send or retry, a reaction, an edit or a
	// delete for everyone, so the row is marked failed
	// and the reply sent before the app's own 30 s wait runs out. It also
	// bounds how long a send on a dead socket holds up the ones behind it.
	sendTimeout = 25 * time.Second

	// mediaSendTimeout bounds a media send or retry: the upload and the send
	// together. The app must wait at least this long for the reply.
	mediaSendTimeout = 3 * time.Minute
)

// setConnectionState stores and publishes the WhatsApp state. Keeping this in
// the bridge (rather than only in the Android client) means a restarted
// connection gets the real WhatsApp state immediately.
//
// Without a paired session the state is always logged_out, whatever went
// wrong: the app offers linking only then, and a refusal or dropped socket
// while pairing (or after a reset) used to leave it showing "disconnected".
func (b *Bridge) setConnectionState(state, reason string) {
	if b.client != nil && b.client.Store.ID == nil {
		state = "logged_out"
	}
	b.connectionStateMu.Lock()
	b.connectionState = state
	b.connectionReason = reason
	b.connectionStateMu.Unlock()

	b.BroadcastEvent("connection_state", ConnectionStateEvent{
		State:  state,
		Reason: reason,
	})
}

func (b *Bridge) currentConnectionState() (string, string) {
	b.connectionStateMu.RLock()
	state, reason := b.connectionState, b.connectionReason
	b.connectionStateMu.RUnlock()
	if b.client.Store.ID == nil {
		return "logged_out", reason
	}
	return state, reason
}

// waConnection is what the reconnect logic asks of the whatsmeow client.
type waConnection interface {
	IsConnected() bool
	IsLoggedIn() bool
	Connect() error
	ResetConnection()
}

// conn is the client's connection (or, in tests, connOverride).
func (b *Bridge) conn() waConnection {
	if b.connOverride != nil {
		return b.connOverride
	}
	return b.client
}

func (b *Bridge) markConnectionConnected() {
	b.reconnectMu.Lock()
	b.resetReconnectStateLocked()
	b.reconnectPaused = false
	b.loginPendingSince = time.Time{}
	if b.connectedSince.IsZero() {
		b.connectedSince = wallClock()
	}
	b.reconnectMu.Unlock()
	b.setConnectionState("connected", "")
}

func (b *Bridge) resetReconnectStateLocked() {
	b.reconnectDelay = 0
	b.reconnectNext = time.Time{}
}

// wallClock is the time without Go's monotonic reading, which stops while
// the phone sleeps: a pause counted by it could last for days.
func wallClock() time.Time { return time.Now().Round(0) }

// stopReconnecting ends automatic reconnects until the user links or
// reconnects: the session is gone.
func (b *Bridge) stopReconnecting(reason string) {
	b.reconnectMu.Lock()
	b.reconnectPaused = true
	b.pausedUntil = time.Time{}
	b.connectionEndedLocked(wallClock())
	b.reconnectMu.Unlock()
	b.log.Warnf("WhatsApp automatic reconnect stopped: %s", reason)
}

// pauseReconnect holds automatic reconnects back for a while, at least
// atLeast. WhatsApp ended the connection, so trying again at once is no use
// (or makes it worse), but none of the reasons lasts for ever.
func (b *Bridge) pauseReconnect(reason string, atLeast time.Duration) {
	now := wallClock()
	b.reconnectMu.Lock()
	b.connectionEndedLocked(now)
	if b.pauseDelay == 0 {
		b.pauseDelay = initialPause
	} else {
		b.pauseDelay = min(b.pauseDelay*2, maxPause)
	}
	wait := max(b.pauseDelay, atLeast)
	b.reconnectPaused = true
	b.pausedUntil = now.Add(wait)
	b.reconnectMu.Unlock()
	b.log.Warnf("WhatsApp automatic reconnect paused for %s: %s", wait.Round(time.Second), reason)
}

// pauseOverLocked reports whether a pause has run its course.
func (b *Bridge) pauseOverLocked(now time.Time) bool {
	return !b.pausedUntil.IsZero() && !now.Before(b.pausedUntil)
}

// connectionEndedLocked notes that WhatsApp is no longer connected. A
// connection that had lasted clears the next pause's doubling.
func (b *Bridge) connectionEndedLocked(now time.Time) {
	if !b.connectedSince.IsZero() && now.Sub(b.connectedSince) >= stableConnection {
		b.pauseDelay = 0
	}
	b.connectedSince = time.Time{}
}

// connectionEnded is connectionEndedLocked for a dropped socket, which also
// ends any login it was in.
func (b *Bridge) connectionEnded() {
	b.reconnectMu.Lock()
	b.loginPendingSince = time.Time{}
	b.connectionEndedLocked(wallClock())
	b.reconnectMu.Unlock()
}

// pauseFor is the least time to stay away after d.
func pauseFor(d events.PermanentDisconnect) time.Duration {
	if ban, ok := d.(*events.TemporaryBan); ok {
		if ban.Expire > 0 {
			return ban.Expire
		}
		return maxPause
	}
	return 0
}

// clearLoginPending forgets how long a socket has been logging in: the
// socket it was measured on has gone, or has logged in.
func (b *Bridge) clearLoginPending() {
	b.reconnectMu.Lock()
	b.loginPendingSince = time.Time{}
	b.reconnectMu.Unlock()
}

// loginOverdue reports whether the open socket has been logging in for
// longer than loginGrace, counted from the first time it was seen doing so.
func (b *Bridge) loginOverdue(now time.Time) bool {
	b.reconnectMu.Lock()
	defer b.reconnectMu.Unlock()
	if b.loginPendingSince.IsZero() {
		b.loginPendingSince = now
		return false
	}
	return now.Sub(b.loginPendingSince) > loginGrace
}

// StartConnectionWatchdog retries a paired session when whatsmeow's socket is
// gone without relying solely on a refresh request from the app. It deliberately
// uses a bounded backoff so a phone/network outage does not create a tight
// reconnect loop.
func (b *Bridge) StartConnectionWatchdog(ctx context.Context) {
	go func() {
		ticker := time.NewTicker(connectionWatchdogInterval)
		defer ticker.Stop()

		for {
			select {
			case <-ctx.Done():
				return
			case <-ticker.C:
				b.watchdogTick()
			}
		}
	}()
}

func (b *Bridge) watchdogTick() {
	if b.client.Store.ID == nil {
		return
	}
	if conn := b.conn(); conn.IsConnected() && conn.IsLoggedIn() {
		return
	}
	if err := b.ensureConnection(false, "retrying WhatsApp connection"); err != nil {
		b.log.Warnf("WhatsApp connection retry failed: %v", err)
	}
}

// ensureConnection either resets a live WhatsApp socket or creates a new one
// for the existing stored session. It never deletes session data or initiates
// pairing; a permanent auth/device failure is handled by the event handler.
//
// Unforced (the watchdog, a network change) it keeps to the backoff and the
// pause, and leaves a socket that is still logging in alone for loginGrace.
// Forced (a manual reconnect) it lifts both and replaces any open socket.
//
// One attempt runs at a time, and reconnectMu isn't held while it dials: a
// call that arrives during a dial returns at once.
func (b *Bridge) ensureConnection(force bool, reason string) error {
	if b.client.Store.ID == nil {
		b.setConnectionState("logged_out", "no paired WhatsApp session")
		return errors.New("WhatsApp is not paired")
	}

	b.reconnectMu.Lock()
	if force {
		// A user-requested refresh is an explicit request to try again after a
		// permanent/retryable state, but it still does not erase credentials.
		b.reconnectPaused = false
		b.pauseDelay = 0
		b.resetReconnectStateLocked()
	} else if b.reconnectPaused && b.pauseOverLocked(wallClock()) {
		b.reconnectPaused = false
		b.resetReconnectStateLocked()
	} else if b.reconnectPaused || time.Now().Before(b.reconnectNext) {
		b.reconnectMu.Unlock()
		return nil
	}
	if b.dialing {
		// The dial under way is the attempt. If it fails, a forced call wants
		// another straight away rather than after the backoff.
		b.redial = b.redial || force
		b.reconnectMu.Unlock()
		return nil
	}
	b.dialing = true
	b.reconnectMu.Unlock()

	for {
		dialed, err := b.connectOnce(force, reason)

		b.reconnectMu.Lock()
		redial := b.redial
		b.redial = false
		if err != nil && redial {
			// The network changed, or the user asked, during the dial.
			b.reconnectMu.Unlock()
			continue
		}
		b.dialing = false
		if err == nil {
			if dialed {
				b.resetReconnectStateLocked()
			}
			b.reconnectMu.Unlock()
			return nil
		}
		delay := b.backOffLocked(time.Now())
		b.reconnectMu.Unlock()
		b.setConnectionState("connecting", fmt.Sprintf("%s; retrying in %s", err, delay.Round(time.Second)))
		return err
	}
}

// backOffLocked doubles the wait before the next unforced attempt, from
// initialReconnectDelay up to maxReconnectDelay, and returns it.
func (b *Bridge) backOffLocked(now time.Time) time.Duration {
	if b.reconnectDelay == 0 {
		b.reconnectDelay = initialReconnectDelay
	} else {
		b.reconnectDelay = min(b.reconnectDelay*2, maxReconnectDelay)
	}
	b.reconnectNext = now.Add(b.reconnectDelay)
	return b.reconnectDelay
}

// connectOnce is one attempt of ensureConnection's: it replaces an open
// socket that should be, or dials when there's none. dialed reports whether
// it called Connect.
func (b *Bridge) connectOnce(force bool, reason string) (dialed bool, err error) {
	conn := b.conn()
	if conn.IsConnected() {
		if !force {
			if conn.IsLoggedIn() {
				b.markConnectionConnected()
				return false, nil
			}
			if !b.loginOverdue(time.Now()) {
				return false, nil
			}
			b.log.Warnf("WhatsApp socket still not logged in after %s; replacing it", loginGrace)
		}
		b.clearLoginPending()
		b.setConnectionState("connecting", reason)
		// ResetConnection lets whatsmeow's own reconnect loop preserve the
		// session and perform the correct socket teardown.
		conn.ResetConnection()
		return false, nil
	}

	b.clearLoginPending()
	b.setConnectionState("connecting", reason)
	err = conn.Connect()
	if errors.Is(err, whatsmeow.ErrAlreadyConnected) {
		// whatsmeow's own reconnect got there first.
		if conn.IsLoggedIn() {
			b.markConnectionConnected()
		}
		return true, nil
	}
	return true, err
}

func (b *Bridge) handleReconnect() (json.RawMessage, error) {
	if err := b.ensureConnection(true, "manual reconnect requested"); err != nil {
		return nil, err
	}
	return mustMarshal(struct{}{}), nil
}

// handleNetworkChanged replaces the WhatsApp socket after Android's default
// network changed (WiFi to mobile data, or back). The old socket is bound to
// the old network and can look connected for minutes without carrying
// anything, so it isn't trusted. Unlike a manual reconnect this respects a
// pause: a replaced stream or a ban isn't cured by a new network, and the
// watchdog lifts the pause when it's over.
//
// It answers at once and reconnects in the background, as asking whatsmeow
// about its socket waits for any dial whatsmeow has under way.
func (b *Bridge) handleNetworkChanged() (json.RawMessage, error) {
	if b.client.Store.ID == nil {
		return mustMarshal(struct{}{}), nil
	}
	b.reconnectMu.Lock()
	paused, dialing := b.reconnectPaused, b.dialing
	if !paused {
		b.resetReconnectStateLocked()
		// A dial begun on the old network is retried at once if it fails.
		b.redial = dialing
	}
	b.reconnectMu.Unlock()
	switch {
	case paused:
		b.log.Infof("Network changed; WhatsApp reconnect is paused, leaving it")
	case dialing:
		b.log.Infof("Network changed; a WhatsApp connection attempt is under way")
	default:
		go b.reconnectOnNewNetwork()
	}
	return mustMarshal(struct{}{}), nil
}

func (b *Bridge) reconnectOnNewNetwork() {
	conn := b.conn()
	if conn.IsConnected() {
		b.log.Infof("Network changed; replacing the WhatsApp socket")
		b.clearLoginPending()
		b.setConnectionState("connecting", "network changed")
		conn.ResetConnection()
		return
	}
	b.log.Infof("Network changed; connecting to WhatsApp now")
	if err := b.ensureConnection(false, "network changed"); err != nil {
		b.log.Warnf("WhatsApp connection after a network change failed: %v", err)
	}
}

// keepAliveTimedOut replaces the socket once enough keepalives in a row have
// gone unanswered. Reports whether it did.
func (b *Bridge) keepAliveTimedOut(errorCount int) bool {
	if errorCount < keepAliveFailuresBeforeReset {
		return false
	}
	b.log.Warnf("WhatsApp keepalive unanswered %d times; replacing the socket", errorCount)
	b.conn().ResetConnection()
	return true
}
