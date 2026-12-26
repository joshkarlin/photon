package main

import (
	"os"
	"testing"

	"go.mau.fi/whatsmeow"
	waE2E "go.mau.fi/whatsmeow/proto/waE2E"
)

// testdata/voice_note.ogg is 3 seconds of a tone: quiet, then loud, then silent.
func TestReadVoiceNote_findsItsLengthAndWaveform(t *testing.T) {
	data, err := os.ReadFile("testdata/voice_note.ogg")
	if err != nil {
		t.Fatal(err)
	}

	info, err := readVoiceNote(data)

	if err != nil {
		t.Fatal(err)
	}
	if info.seconds != 3 {
		t.Errorf("length %ds, want 3", info.seconds)
	}
	if len(info.waveform) != waveformBars {
		t.Fatalf("%d bars, want %d", len(info.waveform), waveformBars)
	}
	quiet, loud, silent := info.waveform[10], info.waveform[32], info.waveform[55]
	if quiet < 5 || quiet > 25 || loud < 90 || silent > 2 {
		t.Errorf("quiet %d, loud %d, silent %d: %v", quiet, loud, silent, info.waveform)
	}
	for i, bar := range info.waveform {
		if bar > waveformMax {
			t.Errorf("bar %d is %d", i, bar)
		}
	}
}

func TestReadVoiceNote_refusesWhatItCannotRead(t *testing.T) {
	data, err := os.ReadFile("testdata/voice_note.ogg")
	if err != nil {
		t.Fatal(err)
	}
	for name, bad := range map[string][]byte{
		"nothing": nil, "not a recording": []byte("not a recording"), "headers only": data[:60],
	} {
		if info, err := readVoiceNote(bad); err == nil {
			t.Errorf("%s gave %+v", name, info)
		}
	}
}

func TestWaveformOf_coversShortAndSilentNotes(t *testing.T) {
	short := waveformOf([]float64{0.1, 0.2})
	if len(short) != waveformBars || short[0] != 50 || short[waveformBars-1] != 100 {
		t.Errorf("two levels drew %v", short)
	}
	for _, bar := range waveformOf(make([]float64, 200)) {
		if bar != 0 {
			t.Fatal("silence isn't flat")
		}
	}
}

func TestBuildMediaMessage_voiceNoteCarriesItsLengthAndWaveform(t *testing.T) {
	data, err := os.ReadFile("testdata/voice_note.ogg")
	if err != nil {
		t.Fatal(err)
	}
	build := func(data []byte) *waE2E.AudioMessage {
		return buildMediaMessage(whatsmeow.UploadResponse{}, "audio/ogg", mediaText{}, nil, data).GetAudioMessage()
	}

	note := build(data)
	if !note.GetPTT() || note.GetSeconds() != 3 || len(note.GetWaveform()) != waveformBars || note.GetFileLength() != uint64(len(data)) {
		t.Errorf("sent as %v", note)
	}

	// One that can't be read still goes, without them.
	unread := build([]byte("not a recording"))
	if !unread.GetPTT() || unread.Seconds != nil || unread.Waveform != nil {
		t.Errorf("unreadable note sent as %v", unread)
	}
}
