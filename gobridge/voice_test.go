package main

import (
	"context"
	"strings"
	"testing"

	"github.com/purpshell/meowcaller"
)

func TestPCM_roundTripsAFrame(t *testing.T) {
	frame := make([]float32, meowcaller.FrameSamples)
	for i := range frame {
		frame[i] = float32(i%200-100) / 100 // -1 .. 0.99
	}
	frame[0], frame[1] = 1.5, -1.5 // clipped, not wrapped

	got, err := decodePCM(encodePCM(frame))
	if err != nil {
		t.Fatal(err)
	}
	if got[0] < 0.99 || got[1] > -0.99 {
		t.Fatalf("out-of-range samples wrapped: %v, %v", got[0], got[1])
	}
	for i := 2; i < len(frame); i++ {
		if d := got[i] - frame[i]; d > 1e-4 || d < -1e-4 {
			t.Fatalf("sample %d: got %v, want %v", i, got[i], frame[i])
		}
	}
}

func TestPCM_refusesAFrameOfTheWrongLength(t *testing.T) {
	if _, err := decodePCM(encodePCM(make([]float32, 100))); err == nil {
		t.Fatal("a short frame was accepted")
	}
	if _, err := decodePCM("not base64!"); err == nil {
		t.Fatal("bad base64 was accepted")
	}
}

func TestMicSource_givesSilenceWhenEmptyAndDropsOldFrames(t *testing.T) {
	m := newMicSource()
	silence, err := m.ReadFrame()
	if err != nil || len(silence) != meowcaller.FrameSamples || silence[0] != 0 {
		t.Fatalf("empty source: %v, %d samples", err, len(silence))
	}

	for i := 0; i < micBufferFrames+3; i++ {
		f := make([]float32, meowcaller.FrameSamples)
		f[0] = float32(i)
		m.push(f)
	}
	first, _ := m.ReadFrame()
	if first[0] != 3 {
		t.Fatalf("after overflow the oldest frame sent is %v, want 3", first[0])
	}

	m.Close()
	if _, err := m.ReadFrame(); err == nil {
		t.Fatal("a closed source kept giving frames")
	}
	m.push(make([]float32, meowcaller.FrameSamples)) // no panic after close
}

func TestServeRequests_runsInlineRequestsInOrderWithoutReplies(t *testing.T) {
	var lines []string
	for i := 0; i < 50; i++ {
		lines = append(lines, `{"type":"voice_mic","payload":{"call_id":"c","pcm":"`+string(rune('a'+i%26))+`"}}`)
	}
	lines = append(lines, `{"id":"1","type":"ping"}`)
	var order []string
	replies := make(chan Envelope, 1)
	err := serveRequests(context.Background(), strings.NewReader(strings.Join(lines, "\n")),
		func(m Envelope) bool {
			if m.Type != "voice_mic" {
				return false
			}
			order = append(order, string(m.Payload))
			return true
		},
		func(_ context.Context, m Envelope) Envelope { return Envelope{ID: m.ID, Type: "pong"} },
		func(m Envelope) { replies <- m }, func(error) {})
	if err != nil {
		t.Fatal(err)
	}
	if r := <-replies; r.ID != "1" {
		t.Fatalf("reply %+v", r)
	}
	if len(order) != 50 {
		t.Fatalf("%d inline requests handled, want 50", len(order))
	}
	for i, p := range order {
		if want := string(rune('a' + i%26)); !strings.Contains(p, `"pcm":"`+want+`"`) {
			t.Fatalf("inline request %d out of order: %s", i, p)
		}
	}
}

func TestVoiceRequests_failCleanlyForUnknownCalls(t *testing.T) {
	b := newClientBridge(t)
	b.setupVoice()
	for _, typ := range []string{"voice_answer", "voice_reject", "voice_hangup"} {
		if _, err := b.handleVoiceRequest(context.Background(), typ, []byte(`{"call_id":"NOPE"}`)); err == nil {
			t.Errorf("%s of an unknown call succeeded", typ)
		}
	}
	if _, err := b.handleVoiceRequest(context.Background(), "voice_call", []byte(`{"jid":"123@g.us"}`)); err == nil {
		t.Error("calling a group succeeded")
	}
	// Mic audio for a call that's gone is dropped quietly.
	if !b.handleInline(Envelope{Type: "voice_mic", Payload: []byte(`{"call_id":"NOPE","pcm":""}`)}) {
		t.Error("voice_mic wasn't handled inline")
	}
}

func TestSetupVoice_hooksAnUnconnectedClient(t *testing.T) {
	b := newClientBridge(t)
	b.setupVoice()
	if b.voice == nil || b.voice.caller == nil {
		t.Fatal("meowcaller wasn't installed")
	}
}

func TestVoiceRequests_withoutMeowcaller(t *testing.T) {
	b := newClientBridge(t) // setupVoice never ran
	if _, err := b.handleVoiceRequest(context.Background(), "voice_answer", []byte(`{"call_id":"C"}`)); err == nil {
		t.Fatal("a call was answered with no calling stack")
	}
	if !b.handleInline(Envelope{Type: "voice_mic", Payload: []byte(`{}`)}) {
		t.Fatal("voice_mic wasn't taken inline")
	}
	if b.handleInline(Envelope{Type: "send_message"}) {
		t.Fatal("an ordinary request was taken inline")
	}
}

func TestPhaseName(t *testing.T) {
	for phase, want := range map[meowcaller.CallPhase]string{
		meowcaller.CallPhaseCalling:    "calling",
		meowcaller.CallPhaseRinging:    "ringing",
		meowcaller.CallPhaseConnecting: "connecting",
		meowcaller.CallPhaseActive:     "active",
		meowcaller.CallPhaseEnded:      "ended",
		meowcaller.CallPhaseIdle:       "idle",
	} {
		if got := phaseName(phase); got != want {
			t.Errorf("phaseName(%v) = %q, want %q", phase, got, want)
		}
	}
}
