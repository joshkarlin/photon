package main

import (
	"bytes"
	"encoding/binary"
	"errors"
	"math"

	"github.com/pion/opus"
)

const (
	// waveformBars is how many bars WhatsApp draws a voice note with, each
	// 0 to waveformMax.
	waveformBars = 64
	waveformMax  = 100

	voiceNoteRate = 16000 // what it's decoded at
	opusClock     = 48000 // what Opus counts time in, whatever the rate

	// maxOpusPacket is the most samples one Opus packet holds: 120 ms.
	maxOpusPacket = voiceNoteRate * 120 / 1000
)

// voiceNoteInfo is what WhatsApp shows of a voice note before it's played.
// It's the sender who works these out: a note sent without them shows no
// length and a flat line.
type voiceNoteInfo struct {
	seconds  uint32
	waveform []byte
}

// readVoiceNote reads an Ogg Opus recording's length and waveform. The
// length comes from the packets' own headers, so it's right even where the
// decoder can't read the sound. Audio that isn't Ogg Opus gives an error,
// and is still worth sending.
func readVoiceNote(data []byte) (voiceNoteInfo, error) {
	packets := oggPackets(data)
	if len(packets) == 0 || len(packets[0]) < 12 || !bytes.HasPrefix(packets[0], []byte("OpusHead")) {
		return voiceNoteInfo{}, errors.New("not an Ogg Opus recording")
	}
	samples := -int(binary.LittleEndian.Uint16(packets[0][10:])) // the start, which players skip
	decoder, err := opus.NewDecoderWithOutput(voiceNoteRate, 1)
	if err != nil {
		return voiceNoteInfo{}, err
	}

	var levels []float64 // the mean level of each packet
	for _, packet := range packets[1:] {
		if len(packet) == 0 || bytes.HasPrefix(packet, []byte("OpusTags")) {
			continue
		}
		samples += opusSamples(packet)
		levels = append(levels, packetLevel(&decoder, packet))
	}
	if samples <= 0 {
		return voiceNoteInfo{}, errors.New("no audio in the recording")
	}
	return voiceNoteInfo{
		// A note under half a second still has a length.
		seconds:  max(1, uint32(math.Round(float64(samples)/opusClock))),
		waveform: waveformOf(levels),
	}, nil
}

// oggPackets splits an Ogg file into its packets. It's lenient where
// pion's reader isn't (that refuses a header longer than usual), and stops
// at anything that isn't a page.
func oggPackets(data []byte) [][]byte {
	const pageHeader = 27 // its last byte is how many segment sizes follow
	var packets [][]byte
	var packet []byte
	for len(data) >= pageHeader && bytes.HasPrefix(data, []byte("OggS")) {
		body := pageHeader + int(data[pageHeader-1])
		if len(data) < body {
			break
		}
		sizes := data[pageHeader:body]
		data = data[body:]
		for _, size := range sizes {
			if len(data) < int(size) {
				return packets
			}
			packet = append(packet, data[:size]...)
			data = data[size:]
			if size < 255 { // a full segment carries on into the next
				packets = append(packets, packet)
				packet = nil
			}
		}
	}
	return packets
}

// opusSamples is how much sound a packet holds, in samples of opusClock,
// from its first byte or two (RFC 6716, section 3.1).
func opusSamples(packet []byte) int {
	var frame int
	switch config := packet[0] >> 3; {
	case config < 12: // SILK: 10, 20, 40 or 60 ms
		frame = []int{480, 960, 1920, 2880}[config%4]
	case config < 16: // hybrid: 10 or 20 ms
		frame = []int{480, 960}[config%2]
	default: // CELT: 2.5, 5, 10 or 20 ms
		frame = []int{120, 240, 480, 960}[config%4]
	}
	switch packet[0] & 3 {
	case 0:
		return frame
	case 1, 2:
		return 2 * frame
	}
	if len(packet) < 2 {
		return 0
	}
	return int(packet[1]&0x3f) * frame
}

// packetLevel is a packet's mean level, or 0 if it can't be decoded.
func packetLevel(decoder *opus.Decoder, packet []byte) (level float64) {
	// The decoder is given only Photon's own recordings, but a panic in it
	// mustn't take the bridge down.
	defer func() {
		if recover() != nil {
			level = 0
		}
	}()
	out := make([]float32, maxOpusPacket)
	n, err := decoder.DecodeToFloat32(packet, out)
	if err != nil || n == 0 {
		return 0
	}
	for _, s := range out[:n] {
		level += math.Abs(float64(s))
	}
	return level / float64(n)
}

// waveformOf draws levels as waveformBars bars, the loudest at waveformMax.
func waveformOf(levels []float64) []byte {
	bars := make([]float64, waveformBars)
	var loudest float64
	for i := range bars {
		from := i * len(levels) / waveformBars
		to := max(from+1, (i+1)*len(levels)/waveformBars)
		for _, level := range levels[from:to] {
			bars[i] += level / float64(to-from)
		}
		loudest = max(loudest, bars[i])
	}
	waveform := make([]byte, waveformBars)
	if loudest > 0 {
		for i, bar := range bars {
			waveform[i] = byte(math.Round(waveformMax * bar / loudest))
		}
	}
	return waveform
}
