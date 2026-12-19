package main

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"time"

	"go.mau.fi/whatsmeow"
)

const (
	connectionWatchdogInterval = 15 * time.Second
	initialReconnectDelay      = 5 * time.Second
	maxReconnectDelay          = 5 * time.Minute

	// keepAliveFailuresBeforeReset is how many keepalive pings in a row may go
	// unanswered before the socket is replaced. whatsmeow itself waits three
	// minutes; a socket left half-dead by a network switch looks connected
	// all that time, and every send on it hangs.
	keepAliveFailuresBeforeReset = 2

	// sendTimeout bounds one text send or retry, so the row is marked failed
	// and the reply sent before the app's own 30 s wait runs out. It also
	// bounds how long a send on a dead socket holds up the ones behind it.
	sendTimeout = 25 * time.Second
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
	if b.client.Store.ID == nil {
		b.connectionStateMu.RLock()
		reason := b.connectionReason
		b.connectionStateMu.RUnlock()
		return "logged_out", reason
	}

	b.connectionStateMu.RLock()
	state, reason := b.connectionState, b.connectionReason
	b.connectionStateMu.RUnlock()
	if state == "" {
		if b.client.IsConnected() && b.client.IsLoggedIn() {
			return "connected", ""
		}
		if b.client.IsConnected() {
			return "connecting", "WhatsApp socket is open but not authenticated"
		}
		return "disconnected", ""
	}
	return state, reason
}

func (b *Bridge) markConnectionConnected() {
	b.reconnectMu.Lock()
	b.resetReconnectStateLocked()
	b.reconnectPaused = false
	b.reconnectMu.Unlock()
	b.setConnectionState("connected", "")
}

func (b *Bridge) resetReconnectStateLocked() {
	b.reconnectDelay = 0
	b.reconnectNext = time.Time{}
}

func (b *Bridge) pauseReconnect(reason string) {
	b.reconnectMu.Lock()
	b.reconnectPaused = true
	b.reconnectMu.Unlock()
	b.log.Warnf("WhatsApp automatic reconnect paused: %s", reason)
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
				if b.client.Store.ID == nil || (b.client.IsConnected() && b.client.IsLoggedIn()) {
					continue
				}
				if err := b.ensureConnection(false, "retrying WhatsApp connection"); err != nil {
					b.log.Warnf("WhatsApp connection retry failed: %v", err)
				}
			}
		}
	}()
}

// ensureConnection either resets a live WhatsApp socket or creates a new one
// for the existing stored session. It never deletes session data or initiates
// pairing; a permanent auth/device failure is handled by the event handler.
func (b *Bridge) ensureConnection(force bool, reason string) error {
	if b.client.Store.ID == nil {
		b.setConnectionState("logged_out", "no paired WhatsApp session")
		return errors.New("WhatsApp is not paired")
	}

	b.reconnectMu.Lock()
	defer b.reconnectMu.Unlock()

	now := time.Now()
	if !force {
		if b.reconnectPaused || now.Before(b.reconnectNext) {
			return nil
		}
	} else {
		// A user-requested refresh is an explicit request to try again after a
		// permanent/retryable state, but it still does not erase credentials.
		b.reconnectPaused = false
		b.reconnectDelay = 0
		b.reconnectNext = time.Time{}
	}

	b.setConnectionState("connecting", reason)
	if b.client.IsConnected() {
		if !force && b.client.IsLoggedIn() {
			b.resetReconnectStateLocked()
			b.reconnectPaused = false
			b.setConnectionState("connected", "")
			return nil
		}
		// ResetConnection lets whatsmeow's own reconnect loop preserve the
		// session and perform the correct socket teardown.
		b.client.ResetConnection()
		return nil
	}

	err := b.client.Connect()
	if errors.Is(err, whatsmeow.ErrAlreadyConnected) {
		b.resetReconnectStateLocked()
		b.reconnectPaused = false
		b.setConnectionState("connected", "")
		return nil
	}
	if err == nil {
		b.reconnectDelay = 0
		b.reconnectNext = time.Time{}
		return nil
	}

	if b.reconnectDelay == 0 {
		b.reconnectDelay = initialReconnectDelay
	} else {
		b.reconnectDelay *= 2
		if b.reconnectDelay > maxReconnectDelay {
			b.reconnectDelay = maxReconnectDelay
		}
	}
	b.reconnectNext = now.Add(b.reconnectDelay)
	b.setConnectionState("connecting", fmt.Sprintf("%s; retrying in %s", err, b.reconnectDelay.Round(time.Second)))
	return err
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
// pause: a replaced stream or a ban isn't cured by a new network.
func (b *Bridge) handleNetworkChanged() (json.RawMessage, error) {
	if b.client.Store.ID == nil {
		return mustMarshal(struct{}{}), nil
	}
	b.reconnectMu.Lock()
	paused := b.reconnectPaused
	if !paused {
		b.resetReconnectStateLocked()
	}
	b.reconnectMu.Unlock()
	if paused {
		b.log.Infof("Network changed; WhatsApp reconnect is paused, leaving it")
		return mustMarshal(struct{}{}), nil
	}
	if b.client.IsConnected() {
		b.log.Infof("Network changed; replacing the WhatsApp socket")
		b.setConnectionState("connecting", "network changed")
		b.client.ResetConnection()
		return mustMarshal(struct{}{}), nil
	}
	b.log.Infof("Network changed; connecting to WhatsApp now")
	if err := b.ensureConnection(false, "network changed"); err != nil {
		return nil, err
	}
	return mustMarshal(struct{}{}), nil
}

// keepAliveTimedOut replaces the socket once enough keepalives in a row have
// gone unanswered. Reports whether it did.
func (b *Bridge) keepAliveTimedOut(errorCount int) bool {
	if errorCount < keepAliveFailuresBeforeReset {
		return false
	}
	b.log.Warnf("WhatsApp keepalive unanswered %d times; replacing the socket", errorCount)
	b.client.ResetConnection()
	return true
}
