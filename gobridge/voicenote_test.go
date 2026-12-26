package main

import (
	"bytes"
	"os"
	"slices"
	"testing"

	"go.mau.fi/whatsmeow"
	waE2E "go.mau.fi/whatsmeow/proto/waE2E"
)

// Both recordings are 3 seconds of a tone: quiet, then loud, then silent.
// voice_note_32k.ogg is at Photon's bit rate, where Opus switches between
// its two codecs.
func TestReadVoiceNote_findsItsLengthAndWaveform(t *testing.T) {
	for _, name := range []string{"voice_note.ogg", "voice_note_32k.ogg"} {
		data, err := os.ReadFile("testdata/" + name)
		if err != nil {
			t.Fatal(err)
		}

		info, err := readVoiceNote(data)

		if err != nil {
			t.Fatalf("%s: %v", name, err)
		}
		if info.seconds != 3 {
			t.Errorf("%s: length %ds, want 3", name, info.seconds)
		}
		if len(info.waveform) != waveformBars {
			t.Fatalf("%s: %d bars, want %d", name, len(info.waveform), waveformBars)
		}
		quiet, loud, silent := info.waveform[10], info.waveform[32], info.waveform[55]
		if quiet < 5 || quiet > 25 || loud < 90 || silent > 2 {
			t.Errorf("%s: quiet %d, loud %d, silent %d: %v", name, quiet, loud, silent, info.waveform)
		}
		for i, bar := range info.waveform {
			if bar > waveformMax {
				t.Errorf("%s: bar %d is %d", name, i, bar)
			}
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

// Android's recorder and pion's decoder needn't agree on everything: the
// length must come out right regardless, as WhatsApp shows none without it.
func TestReadVoiceNote_givesTheLengthWhateverTheRecordingIsLike(t *testing.T) {
	data, err := os.ReadFile("testdata/voice_note.ogg")
	if err != nil {
		t.Fatal(err)
	}
	// The first page holds the header alone: 27 bytes, one size, 19 bytes.
	const headerSize, headerEnd = 27, 28 + 19
	longHeader := slices.Insert(slices.Clone(data), headerEnd, make([]byte, 16)...)
	longHeader[headerSize] += 16

	undecodable := slices.Clone(data)
	for _, packet := range packetsIn(undecodable)[2:] {
		for i := 2; i < len(packet); i++ {
			packet[i] = 0xff
		}
	}

	for name, recording := range map[string][]byte{"a longer header": longHeader, "damaged sound": undecodable} {
		info, err := readVoiceNote(recording)
		if err != nil || info.seconds != 3 || len(info.waveform) != waveformBars {
			t.Errorf("%s: %ds, %d bars, %v", name, info.seconds, len(info.waveform), err)
		}
	}
	if info, err := readVoiceNote(data[:len(data)/2]); err != nil || info.seconds == 0 || info.seconds > 3 {
		t.Errorf("cut short: %+v, %v", info, err)
	}
}

// packetsIn is data's packets in place, for a file whose packets are all
// under 255 bytes.
func packetsIn(data []byte) [][]byte {
	var packets [][]byte
	for len(data) > 27 {
		sizes := data[27 : 27+int(data[26])]
		data = data[27+len(sizes):]
		for _, size := range sizes {
			packets = append(packets, data[:size])
			data = data[size:]
		}
	}
	return packets
}

func TestOggPackets_joinsAPacketSplitIntoSegments(t *testing.T) {
	page := func(sizes []byte, body []byte) []byte {
		header := append(make([]byte, 26), byte(len(sizes)))
		copy(header, "OggS")
		return slices.Concat(header, sizes, body)
	}
	long := bytes.Repeat([]byte{7}, 300)
	file := slices.Concat(page([]byte{255}, long[:255]), page([]byte{45, 2}, append(long[255:300:300], 1, 2)))

	packets := oggPackets(file)
	if len(packets) != 2 || !bytes.Equal(packets[0], long) || !bytes.Equal(packets[1], []byte{1, 2}) {
		t.Errorf("read %d packets: %v", len(packets), packets)
	}
}

func TestOpusSamples_readsAPacketsLength(t *testing.T) {
	for _, c := range []struct {
		packet []byte
		ms     int
	}{
		{[]byte{9 << 3}, 20},                  // SILK, one frame
		{[]byte{11<<3 | 1}, 120},              // two of 60 ms
		{[]byte{15 << 3}, 20},                 // hybrid
		{[]byte{16 << 3}, 2},                  // CELT, 2.5 ms
		{[]byte{31<<3 | 3, 0x80 | 5}, 5 * 20}, // CELT, five frames
		{[]byte{31<<3 | 3}, 0},
	} {
		if got := opusSamples(c.packet) * 1000 / opusClock; got != c.ms {
			t.Errorf("%v is %d ms, want %d", c.packet, got, c.ms)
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
