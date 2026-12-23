package main

import (
	"context"
	"errors"
	"fmt"
	"strings"
	"sync"
	"testing"
	"time"

	"go.mau.fi/whatsmeow"
	"go.mau.fi/whatsmeow/store"
)

// fakePairSocket stands in for WhatsApp while pairing: each Open hands out
// the next of sockets, and Drop ends the open one as whatsmeow does.
type fakePairSocket struct {
	mu      sync.Mutex
	opened  int
	dropped int
	openErr error
	pairErr error
	open    chan whatsmeow.QRChannelItem
	// each socket's opening items; it then stays open.
	sockets [][]whatsmeow.QRChannelItem
}

func (f *fakePairSocket) Open(context.Context) (<-chan whatsmeow.QRChannelItem, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	if f.openErr != nil {
		return nil, f.openErr
	}
	f.open = make(chan whatsmeow.QRChannelItem, 8)
	if f.opened < len(f.sockets) {
		for _, item := range f.sockets[f.opened] {
			f.open <- item
		}
	}
	f.opened++
	return f.open, nil
}

func (f *fakePairSocket) Drop() {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.dropped++
	f.open <- whatsmeow.QRChannelTimeout
	close(f.open)
}

func (f *fakePairSocket) PairPhone(context.Context, string) (string, error) {
	return "ABCD1234", f.pairErr
}

func (f *fakePairSocket) opens() int {
	f.mu.Lock()
	defer f.mu.Unlock()
	return f.opened
}

func qr(code string) whatsmeow.QRChannelItem {
	return whatsmeow.QRChannelItem{Event: whatsmeow.QRChannelEventCode, Code: code}
}

func newPairingBridge(t *testing.T, sockets ...[]whatsmeow.QRChannelItem) (*Bridge, *fakePairSocket, *eventLog) {
	b := newTestBridge(t)
	f := &fakePairSocket{sockets: sockets}
	b.pairing.override = f
	return b, f, captureEvents(b)
}

// eventually waits for events of a type to number want, and returns them.
func eventually(t *testing.T, events *eventLog, typ string, want int) []map[string]any {
	t.Helper()
	for deadline := time.Now().Add(2 * time.Second); time.Now().Before(deadline); time.Sleep(5 * time.Millisecond) {
		if got := events.ofType(typ); len(got) >= want {
			return got
		}
	}
	t.Fatalf("got %v %s events, want %d", events.ofType(typ), typ, want)
	return nil
}

// Opening the page again showed nothing until the next code, up to a minute.
func TestQRPairing_sendsTheCurrentCodeAgain(t *testing.T) {
	b, f, events := newPairingBridge(t, []whatsmeow.QRChannelItem{qr("one"), qr("two")})
	b.StartQRPairing(context.Background())
	eventually(t, events, "qr_code", 2)

	b.StartQRPairing(context.Background())
	got := eventually(t, events, "qr_code", 3)
	if codes := fmt.Sprint(got[2]["codes"]); codes != "[two]" || f.opens() != 1 {
		t.Errorf("sent %s over %d sockets, want the current code over one", codes, f.opens())
	}
}

// Whatever ends pairing is said, and asking again starts afresh.
func TestQRPairing_saysWhyItEnded(t *testing.T) {
	for _, tc := range []struct {
		name  string
		items []whatsmeow.QRChannelItem
		want  string
	}{
		{"the codes ran out", []whatsmeow.QRChannelItem{qr("one"), whatsmeow.QRChannelTimeout}, pairErrorQRTimeout},
		{"dropped before a code", []whatsmeow.QRChannelItem{whatsmeow.QRChannelTimeout}, pairErrorConnection},
		{"an error after a scan", []whatsmeow.QRChannelItem{qr("one"), {Event: whatsmeow.QRChannelEventError, Error: errors.New("x")}}, pairErrorFailed},
		{"an old phone app", []whatsmeow.QRChannelItem{qr("one"), whatsmeow.QRChannelScannedWithoutMultidevice}, pairErrorOldPhoneApp},
		{"a passkey", []whatsmeow.QRChannelItem{qr("one"), {Event: whatsmeow.QRChannelEventPasskeyRequest}}, pairErrorPasskey},
	} {
		t.Run(tc.name, func(t *testing.T) {
			b, f, events := newPairingBridge(t, tc.items, []whatsmeow.QRChannelItem{qr("again")})
			b.StartQRPairing(context.Background())
			if got := eventually(t, events, "pair_error", 1)[0]["error"]; got != tc.want {
				t.Errorf("pair_error %v, want %s", got, tc.want)
			}
			<-b.pairing.current.done
			b.StartQRPairing(context.Background())
			for deadline := time.Now().Add(time.Second); f.opens() < 2 && time.Now().Before(deadline); {
				time.Sleep(5 * time.Millisecond)
			}
			if f.opens() != 2 {
				t.Error("trying again didn't open a new socket")
			}
		})
	}
}

func TestQRPairing_offlineAndSuccess(t *testing.T) {
	b, f, events := newPairingBridge(t)
	f.openErr = errors.New("dial tcp: no route to host")
	b.StartQRPairing(context.Background())
	if got := eventually(t, events, "pair_error", 1)[0]["error"]; got != pairErrorConnection {
		t.Errorf("offline: pair_error %v", got)
	}

	b, _, events = newPairingBridge(t, []whatsmeow.QRChannelItem{qr("one"), whatsmeow.QRChannelSuccess})
	b.StartQRPairing(context.Background())
	<-b.pairing.current.done
	if got := events.ofType("pair_error"); len(got) != 0 {
		t.Errorf("a linked phone reported %v", got)
	}
}

func TestQRPairing_retriesARefusedVersionOnce(t *testing.T) {
	refused := []whatsmeow.QRChannelItem{whatsmeow.QRChannelClientOutdated}
	b, f, events := newPairingBridge(t, refused, []whatsmeow.QRChannelItem{qr("one")})
	newer := store.GetWAVersion()
	newer[2]++
	fakeLatestVersion(t, &newer, nil)
	b.StartQRPairing(context.Background())
	eventually(t, events, "qr_code", 1)
	if f.opens() != 2 || len(events.ofType("pair_error")) != 0 {
		t.Errorf("%d sockets, errors %v", f.opens(), events.ofType("pair_error"))
	}

	b, _, events = newPairingBridge(t, refused)
	b.StartQRPairing(context.Background())
	if got := eventually(t, events, "pair_error", 1)[0]["error"]; got != pairErrorClientOutdated {
		t.Errorf("pair_error %v, want the update", got)
	}
}

// A code lives as long as its socket, so it never shares one the QR page
// has been using up, and replacing that one isn't an error.
func TestPairingCode_getsANewSocket(t *testing.T) {
	b, f, events := newPairingBridge(t, []whatsmeow.QRChannelItem{qr("one")}, []whatsmeow.QRChannelItem{qr("two")})
	b.StartQRPairing(context.Background())
	eventually(t, events, "qr_code", 1)

	code, err := b.RequestPairingCode(context.Background(), "+447700900123")
	if err != nil || code != "ABCD1234" {
		t.Fatalf("code %q, %v", code, err)
	}
	if f.opens() != 2 || f.dropped != 1 {
		t.Errorf("%d sockets, %d dropped", f.opens(), f.dropped)
	}
	if got := events.ofType("pair_error"); len(got) != 0 {
		t.Errorf("replacing the socket reported %v", got)
	}
}

func TestPairingCode_errors(t *testing.T) {
	b, f, _ := newPairingBridge(t, []whatsmeow.QRChannelItem{qr("one")})
	f.pairErr = whatsmeow.ErrPhoneNumberTooShort
	if _, err := b.RequestPairingCode(context.Background(), "123"); err == nil || err.Error() != pairErrorPhoneNumber {
		t.Errorf("a short number: %v", err)
	}
	b, f, _ = newPairingBridge(t)
	f.openErr = errors.New("offline")
	if _, err := b.RequestPairingCode(context.Background(), "+447700900123"); err == nil || err.Error() != pairErrorConnection {
		t.Errorf("offline: %v", err)
	}
}

// whatsmeow's own lines name whole JIDs and numbers.
func TestRedactText(t *testing.T) {
	for in, want := range map[string]string{
		"Successfully paired 447700900123:4@s.whatsapp.net":                                      "Successfully paired …0123@s.whatsapp.net",
		"from 447700900123@s.whatsapp.net in 120363000000001234@g.us: bad":                       "from …0123@s.whatsapp.net in …1234@g.us: bad",
		"No LID found for 100000000005678@lid":                                                   "No LID found for …5678@lid",
		"no session with 447700900123:4":                                                         "no session with …0123:4",
		"no session with 100000000005678_1:0":                                                    "no session with …5678_1:0",
		"Error 405 on 3EB0ABCDEF1234567890, retrying in 5s (group 447700900123-1500000000@g.us)": "Error 405 on 3EB0ABCDEF1234567890, retrying in 5s (group …0000@g.us)",
	} {
		if got := redactText(in); got != want {
			t.Errorf("redactText(%q)\n got %q\nwant %q", in, got, want)
		}
	}
	if got := fmt.Sprintf("%T", newLogger("Client", "INFO").Sub("Socket")); !strings.Contains(got, "redactingLogger") {
		t.Errorf("a sublogger is %s", got)
	}
}
