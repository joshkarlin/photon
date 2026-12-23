package main

import (
	"context"
	"errors"
	"sync"
	"time"

	"go.mau.fi/whatsmeow"
	"go.mau.fi/whatsmeow/types/events"
)

// What a pair_error can say; the app words them (WhatsAppUpdate). Anything
// else is "it didn't work".
const (
	// pairErrorQRTimeout: the codes ran out unused (about 160 seconds).
	pairErrorQRTimeout = "qr_timeout"
	// pairErrorConnection: WhatsApp couldn't be reached, or dropped the
	// socket before showing a code.
	pairErrorConnection = "connection"
	// pairErrorPasskey: the account wants a passkey, which Photon can't give.
	pairErrorPasskey = "passkey"
	// pairErrorOldPhoneApp: the phone's WhatsApp can't link devices.
	pairErrorOldPhoneApp = "phone_outdated"
	// pairErrorPhoneNumber: not a whole international number.
	pairErrorPhoneNumber = "phone_number"
	// pairErrorRateLimited: WhatsApp wants fewer attempts.
	pairErrorRateLimited = "rate_limited"
	pairErrorFailed      = "failed"
)

// firstCodeTimeout is how long a pairing code request waits for its socket
// to be ready. The app waits 30 s for the answer.
const firstCodeTimeout = 20 * time.Second

// pairSocket is what pairing asks of the whatsmeow client.
type pairSocket interface {
	// Open connects, unpaired, and returns the QR codes and what ends them.
	Open(ctx context.Context) (<-chan whatsmeow.QRChannelItem, error)
	// Drop closes the socket; the channel Open returned then ends.
	Drop()
	PairPhone(ctx context.Context, phone string) (string, error)
}

type clientPairSocket struct{ b *Bridge }

func (s clientPairSocket) Open(ctx context.Context) (<-chan whatsmeow.QRChannelItem, error) {
	// A refused or dropped socket may still be closing.
	s.b.waitDisconnected(5 * time.Second)
	items, err := s.b.client.GetQRChannel(ctx)
	if err != nil {
		return nil, err
	}
	if err := s.b.client.Connect(); err != nil {
		// No event ends the channel of a connection that never was. Left
		// listening, it would time the next one's codes too, and close it.
		s.b.client.DangerousInternals().DispatchEvent(&events.Disconnected{})
		return nil, err
	}
	return items, nil
}

// Drop resets rather than disconnects: whatsmeow reports only a reset, and
// without a report the old codes' timer lives on and closes the next socket.
// Nothing reconnects by itself while unpaired.
func (s clientPairSocket) Drop() { s.b.client.ResetConnection() }

func (s clientPairSocket) PairPhone(ctx context.Context, phone string) (string, error) {
	return s.b.client.PairPhone(ctx, phone, true, whatsmeow.PairClientChrome, "Chrome (Linux)")
}

// pairing is linking a phone: one socket at a time, shared by the QR codes
// and the pairing code.
type pairing struct {
	mu      sync.Mutex // held while a session is opened or replaced
	current *pairSession
	// override stands in for the client in tests.
	override pairSocket
}

// pairSession is one socket's worth of codes.
type pairSession struct {
	ready chan struct{} // closed at the first code
	done  chan struct{} // closed when it's over

	mu      sync.Mutex
	code    string // the QR code to scan now
	dropped bool   // replaced: how it ends is nobody's business
	failure string // the pair_error it ended with
}

func (s *pairSession) showing() string {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.code
}

func (s *pairSession) live() bool {
	select {
	case <-s.done:
		return false
	default:
		return true
	}
}

func (b *Bridge) pairSocket() pairSocket {
	if b.pairing.override != nil {
		return b.pairing.override
	}
	return clientPairSocket{b}
}

// StartQRPairing shows QR codes, as qr_code events, until they run out. If
// they're already coming, the one to scan now is sent again, so a page
// opened again doesn't wait for the next.
func (b *Bridge) StartQRPairing(ctx context.Context) {
	b.pairing.mu.Lock()
	defer b.pairing.mu.Unlock()
	if s := b.pairing.current; s != nil && s.live() {
		if code := s.showing(); code != "" {
			b.BroadcastEvent("qr_code", QrCodeEvent{Codes: []string{code}})
		}
		return
	}
	b.openPairing(ctx)
}

// RequestPairingCode asks for an 8-character code to type on the phone with
// that number. It works only as long as its socket, about 160 seconds, so
// it always gets a new one: the QR page may have used up most of the last.
func (b *Bridge) RequestPairingCode(ctx context.Context, phone string) (string, error) {
	b.pairing.mu.Lock()
	defer b.pairing.mu.Unlock()
	if s := b.pairing.current; s != nil && s.live() {
		s.mu.Lock()
		s.dropped = true
		s.mu.Unlock()
		b.pairSocket().Drop()
		select {
		case <-s.done:
		case <-time.After(5 * time.Second):
			b.log.Warnf("The last pairing socket didn't close")
		}
	}
	s := b.openPairing(ctx)
	// The socket is ready once it has a QR code (see PairPhone).
	select {
	case <-s.ready:
	case <-s.done:
		s.mu.Lock()
		defer s.mu.Unlock()
		return "", errors.New(s.failure)
	case <-time.After(firstCodeTimeout):
		return "", errors.New(pairErrorConnection)
	}
	code, err := b.pairSocket().PairPhone(ctx, phone)
	if err != nil {
		b.log.Warnf("WhatsApp gave no pairing code: %v", err)
		return "", errors.New(pairingCodeError(err))
	}
	return code, nil
}

func pairingCodeError(err error) string {
	switch {
	case errors.Is(err, whatsmeow.ErrPhoneNumberTooShort),
		errors.Is(err, whatsmeow.ErrPhoneNumberIsNotInternational),
		errors.Is(err, whatsmeow.ErrIQBadRequest):
		return pairErrorPhoneNumber
	case errors.Is(err, whatsmeow.ErrIQRateOverLimit):
		return pairErrorRateLimited
	case errors.Is(err, whatsmeow.ErrIQTimedOut), errors.Is(err, whatsmeow.ErrNotConnected):
		return pairErrorConnection
	}
	return pairErrorFailed
}

// openPairing starts a session. pairing.mu must be held.
func (b *Bridge) openPairing(ctx context.Context) *pairSession {
	s := &pairSession{ready: make(chan struct{}), done: make(chan struct{})}
	b.pairing.current = s
	go func() {
		defer close(s.done)
		failure := b.runPairing(ctx, s)
		s.mu.Lock()
		s.code, s.failure = "", failure
		report := failure != "" && !s.dropped
		s.mu.Unlock()
		if report {
			b.BroadcastEvent("pair_error", PairErrorEvent{Error: failure})
		}
	}()
	return s
}

// runPairing passes on a session's codes until it ends, and returns the
// pair_error, or "" if the phone was linked.
func (b *Bridge) runPairing(ctx context.Context, s *pairSession) string {
	socket := b.pairSocket()
	for {
		items, err := socket.Open(ctx)
		if err != nil {
			b.log.Warnf("Couldn't connect to WhatsApp to pair: %v", err)
			return pairErrorConnection
		}
		failure := b.passOnCodes(s, items)
		// WhatsApp refused this version before showing a code: try again as
		// the current web version, else the app asks for an update.
		if failure == pairErrorClientOutdated && b.refreshWAVersion() {
			continue
		}
		return failure
	}
}

func (b *Bridge) passOnCodes(s *pairSession, items <-chan whatsmeow.QRChannelItem) string {
	first := true
	// fail gives up on a socket that is still open.
	fail := func(reason string) string {
		b.pairSocket().Drop()
		for range items {
		}
		return reason
	}
	for item := range items {
		switch item.Event {
		case whatsmeow.QRChannelEventCode:
			s.mu.Lock()
			s.code = item.Code
			s.mu.Unlock()
			b.BroadcastEvent("qr_code", QrCodeEvent{Codes: []string{item.Code}})
			if first {
				first = false
				close(s.ready)
			}
		case whatsmeow.QRChannelSuccess.Event:
			return ""
		case whatsmeow.QRChannelTimeout.Event:
			// Also what a dropped connection looks like.
			if first {
				return pairErrorConnection
			}
			return pairErrorQRTimeout
		case whatsmeow.QRChannelClientOutdated.Event:
			return pairErrorClientOutdated
		case whatsmeow.QRChannelScannedWithoutMultidevice.Event:
			b.log.Warnf("Pairing failed: the phone's WhatsApp can't link devices")
			return fail(pairErrorOldPhoneApp)
		case whatsmeow.QRChannelEventPasskeyRequest, whatsmeow.QRChannelEventPasskeyResponse:
			b.log.Warnf("Pairing failed: WhatsApp asked for a passkey")
			return fail(pairErrorPasskey)
		default:
			b.log.Warnf("Pairing failed: %s (%v)", item.Event, item.Error)
			return fail(pairErrorFailed)
		}
	}
	return pairErrorFailed
}
