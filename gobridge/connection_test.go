package main

import (
	"testing"
)

// A bridge killed mid-send left its row "sending" for ever, with no Retry.
func TestFailInterruptedSends_onlyTouchesOwnUnfinishedSends(t *testing.T) {
	b := newFKClientBridge(t)
	jid := "441111111111@s.whatsapp.net"
	for _, m := range []MessageRow{
		{ID: "stuck", IsFromMe: true, Status: "sending"},
		{ID: "sent", IsFromMe: true, Status: "sent"},
		{ID: "incoming", IsFromMe: false, Status: "received"},
	} {
		m.ConversationJID, m.SenderJID, m.Timestamp, m.ContentType = jid, jid, 1700000000, "text"
		b.InsertMessage(&m)
	}

	b.failInterruptedSends()

	for id, want := range map[string]string{"stuck": "failed", "sent": "sent", "incoming": "received"} {
		if got := messageStatus(t, b, id); got != want {
			t.Errorf("%s: status %q, want %q", id, got, want)
		}
	}
}

// One missed keepalive can be a blip; the second replaces the socket rather
// than waiting out whatsmeow's three minutes.
func TestKeepAliveTimedOut_replacesTheSocketOnTheSecondMiss(t *testing.T) {
	b := newClientBridge(t)
	if b.keepAliveTimedOut(1) {
		t.Error("the first missed keepalive replaced the socket")
	}
	if !b.keepAliveTimedOut(keepAliveFailuresBeforeReset) {
		t.Error("the second missed keepalive didn't replace the socket")
	}
}

// A replaced stream or a ban isn't cured by a new network: only a manual
// reconnect lifts the pause.
func TestNetworkChanged_leavesAPausedReconnectAlone(t *testing.T) {
	b := newClientBridge(t)
	b.pauseReconnect("stream replaced", 0)
	b.setConnectionState("disconnected", "stream replaced")

	if _, err := b.handleNetworkChanged(); err != nil {
		t.Fatalf("network_changed: %v", err)
	}

	b.reconnectMu.Lock()
	paused := b.reconnectPaused
	b.reconnectMu.Unlock()
	if !paused {
		t.Error("a network change lifted the pause")
	}
	if state, _ := b.currentConnectionState(); state != "disconnected" {
		t.Errorf("state %q, want it left as disconnected", state)
	}
}
