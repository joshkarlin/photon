package main

import (
	"bytes"
	"errors"
	"fmt"
	"io"
	"math"

	"github.com/pion/opus"
	"github.com/pion/opus/pkg/oggreader"
)

const (
	// waveformBars is how many bars WhatsApp draws a voice note with, each
	// 0 to waveformMax.
	waveformBars = 64
	waveformMax  = 100

	voiceNoteRate = 16000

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

// readVoiceNote reads an Ogg Opus recording's length and waveform. Audio
// that can't be read gives an error, and is still worth sending.
func readVoiceNote(data []byte) (info voiceNoteInfo, err error) {
	// The decoder is given only Photon's own recordings, but a panic in it
	// mustn't take the bridge down.
	defer func() {
		if r := recover(); r != nil {
			info, err = voiceNoteInfo{}, fmt.Errorf("decoding panicked: %v", r)
		}
	}()

	ogg, header, err := oggreader.NewWith(bytes.NewReader(data))
	if err != nil {
		return voiceNoteInfo{}, err
	}
	decoder, err := opus.NewDecoderWithOutput(voiceNoteRate, 1)
	if err != nil {
		return voiceNoteInfo{}, err
	}

	skip := int(header.PreSkip) * voiceNoteRate / 48000
	samples := 0
	var levels []float64 // the mean level of each packet
	out := make([]float32, maxOpusPacket)
	for {
		packet, _, err := ogg.ParseNextPacket()
		if errors.Is(err, io.EOF) {
			break
		}
		if err != nil {
			return voiceNoteInfo{}, err
		}
		if len(packet) == 0 || bytes.HasPrefix(packet, []byte("OpusTags")) {
			continue
		}
		n, err := decoder.DecodeToFloat32(packet, out)
		if err != nil {
			return voiceNoteInfo{}, err
		}
		heard := out[min(skip, n):n]
		skip -= n - len(heard)
		if len(heard) == 0 {
			continue
		}
		var sum float64
		for _, s := range heard {
			sum += math.Abs(float64(s))
		}
		levels = append(levels, sum/float64(len(heard)))
		samples += len(heard)
	}
	if samples == 0 {
		return voiceNoteInfo{}, errors.New("no audio in the recording")
	}
	return voiceNoteInfo{
		// A note under half a second still has a length.
		seconds:  max(1, uint32(math.Round(float64(samples)/voiceNoteRate))),
		waveform: waveformOf(levels),
	}, nil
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
