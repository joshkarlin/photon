package main

import (
	"context"
	"encoding/base64"
	"encoding/binary"
	"encoding/json"
	"errors"
	"fmt"
	"math"
	"os"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"github.com/purpshell/meowcaller"
	"github.com/purpshell/meowcaller/signaling"
	"github.com/rs/zerolog"
	"go.mau.fi/whatsmeow/types"
)

// WhatsApp voice calls in Photon, through meowcaller: answering a ringing 1:1
// audio call, placing one, and carrying its audio. Kotlin owns the mic and
// speaker; audio crosses stdin/stdout as 60 ms frames of 16 kHz mono s16le
// PCM, base64 in voice_mic requests (handled in order, unanswered) and
// voice_audio events. Call notifications stay with handleCallEvent.
//
// meowcaller is pinned at the last commit built on upstream whatsmeow; later
// ones import the hypermeow fork. It installs a raw <call>/<ack> hook into
// whatsmeow by reflection, so it must be set up before the client connects,
// and a whatsmeow update must keep its tests passing.

// micBufferFrames caps the mic audio waiting to be sent (360 ms): a stall in
// the app's mic feed must not turn into lasting delay, so older frames go.
const micBufferFrames = 6

// voiceCalls holds the calls meowcaller knows of, by call id.
type voiceCalls struct {
	caller *meowcaller.Client
	b      *Bridge

	mu    sync.Mutex
	calls map[string]*voiceCall
}

type voiceCall struct {
	call *meowcaller.Call
	chat string // the conversation the call belongs to
	mic  *micSource

	// meowcaller sends an incoming call's <accept> on the caller's first
	// <mute_v2>, and only if Answer came first. A person answers seconds
	// in, so that mute_v2 may already have passed: then answer sends the
	// accept itself.
	answering atomic.Bool
	earlyMute atomic.Bool
}

// setupVoice installs meowcaller on the bridge's client. Call before connecting.
func (b *Bridge) setupVoice() {
	v := &voiceCalls{b: b, calls: map[string]*voiceCall{}}
	// Its logs join the bridge's on stderr (logcat GoBridge), at Info: a
	// failed whatsmeow hook or call key is only reported there.
	logger := zerolog.New(zerolog.ConsoleWriter{Out: os.Stderr, NoColor: true, TimeFormat: "15:04:05.000"}).
		Level(zerolog.InfoLevel).With().Timestamp().Str("module", "Voice").Logger()
	v.caller = meowcaller.NewClient(b.client, meowcaller.WithLogger(logger))
	v.caller.OnIncomingCall(v.onIncoming)
	b.voice = v
}

func (v *voiceCalls) onIncoming(call *meowcaller.Call) {
	chat := v.b.resolveLIDJID(call.Peer().ToNonAD()).String()
	v.track(call, chat, time.Time{})
	if _, group := call.GroupState(); group || call.IsVideo() {
		// Photon can't answer it; it only rings (handleCallEvent).
		v.b.log.Infof("Voice: call %s from %s isn't answerable here (video or group)", call.ID(), redact(chat))
		return
	}
	v.b.log.Infof("Voice: call %s from %s is ringing here", call.ID(), redact(chat))
	// A call is offered already ringing, with no phase change to report it.
	v.emitState(call.ID(), chat, meowcaller.CallPhaseRinging, "")
}

// track follows a call's phases to Kotlin until it ends. placedAt is when the
// user placed it, zero for an incoming call.
func (v *voiceCalls) track(call *meowcaller.Call, chat string, placedAt time.Time) *voiceCall {
	vc := &voiceCall{call: call, chat: chat, mic: newMicSource()}
	v.mu.Lock()
	v.calls[call.ID()] = vc
	v.mu.Unlock()

	call.OnMuteState(func(bool) {
		if !vc.answering.Load() {
			vc.earlyMute.Store(true)
		}
	})
	call.OnStateChange(func(phase meowcaller.CallPhase) {
		if phase != meowcaller.CallPhaseEnded {
			v.emitState(call.ID(), chat, phase, "")
		}
	})
	call.OnEnd(func(reason string) {
		v.forget(call.ID())
		v.b.log.Infof("Voice: call %s ended (%s)", call.ID(), reason)
		if !placedAt.IsZero() {
			// Answered, it has its row already, which this leaves alone.
			v.b.recordPlacedCall(call.ID(), chat, placedAt, unansweredOutcome(reason))
		}
		v.emitState(call.ID(), chat, meowcaller.CallPhaseEnded, reason)
	})
	return vc
}

// forget drops a call and stops its mic feed; false if it was already gone.
func (v *voiceCalls) forget(callID string) bool {
	v.mu.Lock()
	vc := v.calls[callID]
	delete(v.calls, callID)
	v.mu.Unlock()
	if vc == nil {
		return false
	}
	vc.mic.Close()
	return true
}

// answeredElsewhere ends a ringing call here once the user's phone has
// picked it up: meowcaller would otherwise keep it answerable until it ends.
func (v *voiceCalls) answeredElsewhere(callID string) {
	v.mu.Lock()
	vc := v.calls[callID]
	v.mu.Unlock()
	if vc == nil || vc.answering.Load() || !v.forget(callID) {
		return
	}
	v.emitState(callID, vc.chat, meowcaller.CallPhaseEnded, "accepted_elsewhere")
}

func (v *voiceCalls) get(callID string) (*voiceCall, error) {
	v.mu.Lock()
	defer v.mu.Unlock()
	vc := v.calls[callID]
	if vc == nil {
		return nil, errors.New("that call has ended")
	}
	return vc, nil
}

// attachAudio connects a call to the app's mic feed and speaker.
func (v *voiceCalls) attachAudio(vc *voiceCall) {
	id := vc.call.ID()
	vc.call.Play(vc.mic)
	vc.call.Receive(meowcaller.SinkFunc(func(frame []float32) {
		v.b.BroadcastEvent("voice_audio", VoiceAudio{CallID: id, PCM: encodePCM(frame)})
	}))
}

func (v *voiceCalls) answer(callID string) error {
	vc, err := v.get(callID)
	if err != nil {
		if c := v.b.calls.get(callID); c != nil && !c.answered {
			// It still rings, but meowcaller couldn't take the offer (its
			// key didn't decrypt, say).
			v.b.log.Warnf("Voice: call %s rings but can't be answered here", callID)
			return errors.New("this call can only be answered on your phone")
		}
		return err
	}
	if vc.call.IsVideo() {
		return errors.New("video calls can't be answered in Photon")
	}
	if _, group := vc.call.GroupState(); group {
		return errors.New("group calls can't be answered in Photon")
	}
	if c := v.b.calls.get(callID); c != nil && c.answered {
		return errors.New("answered on another device")
	}
	vc.answering.Store(true)
	v.attachAudio(vc)
	if err := vc.call.Answer(); err != nil {
		return err
	}
	if vc.earlyMute.Load() {
		v.sendAccept(vc)
	}
	v.b.callAnsweredHere(callID)
	return nil
}

// sendAccept sends a 1:1 call's <accept> as meowcaller would on mute_v2.
func (v *voiceCalls) sendAccept(vc *voiceCall) {
	id := vc.call.ID()
	c := v.b.calls.get(id)
	if c == nil || c.from.IsEmpty() {
		v.b.log.Warnf("Voice: can't accept call %s: its offer wasn't seen", id)
		return
	}
	creator := c.creator
	if creator.IsEmpty() {
		creator = vc.call.Peer()
	}
	accept := signaling.BuildAccept(&signaling.AcceptParams{
		CallID: id, To: c.from, CallCreator: creator,
		AudioRates: []string{"16000"},
		Metadata:   map[string]any{"peer_abtest_bucket_id_list": "125208,94276"},
	})
	accept.Attrs["id"] = v.b.client.DangerousInternals().GenerateRequestID()
	if err := v.b.client.DangerousInternals().SendNode(context.Background(), accept); err != nil {
		v.b.log.Errorf("Voice: accept for call %s failed: %v", id, err)
		return
	}
	v.b.log.Infof("Voice: accepted call %s (its mute_v2 came before Answer)", id)
}

func (v *voiceCalls) reject(callID string) error {
	vc, err := v.get(callID)
	if err != nil {
		return err
	}
	// meowcaller ends the call before sending the reject, so it's declined
	// here even if the send fails.
	err = vc.call.Reject()
	v.b.callDeclinedHere(callID)
	return err
}

func (v *voiceCalls) hangup(callID string) error {
	vc, err := v.get(callID)
	if err != nil {
		return err
	}
	return vc.call.Hangup()
}

// place calls a person's phone JID and returns the call's id.
func (v *voiceCalls) place(ctx context.Context, jid string) (string, error) {
	target, err := types.ParseJID(jid)
	if err != nil {
		return "", err
	}
	if target.Server != types.DefaultUserServer && target.Server != types.HiddenUserServer {
		return "", errors.New("only a person can be called")
	}
	if !v.b.client.IsLoggedIn() {
		return "", errors.New("WhatsApp is not connected")
	}
	placedAt := time.Now()
	call, err := v.caller.Call(ctx, target.String())
	if err != nil {
		return "", err
	}
	chat := v.b.resolveLIDJID(target).String()
	// The row goes in as the call is answered, else as it ends.
	call.OnPeerAccept(func() { v.b.recordPlacedCall(call.ID(), chat, placedAt, callAnswered) })
	vc := v.track(call, chat, placedAt)
	if call.State() == meowcaller.CallPhaseEnded {
		// It ended before track could hear it.
		v.forget(call.ID())
		v.b.recordPlacedCall(call.ID(), chat, placedAt, callFailed)
		return "", errors.New("the call couldn't be connected")
	}
	v.attachAudio(vc)
	v.emitState(call.ID(), chat, call.State(), "")
	return call.ID(), nil
}

// unansweredOutcome is how a placed call that nobody picked up ended:
// refused by WhatsApp's server, or rung out, declined or hung up.
func unansweredOutcome(reason string) callOutcome {
	if strings.HasPrefix(reason, "server:") {
		return callFailed
	}
	return callUnanswered
}

// mic queues a frame of the app's mic audio for a call. Unknown calls (one
// that just ended) are ignored: the app stops sending when it hears.
func (v *voiceCalls) mic(callID, pcm string) {
	vc, err := v.get(callID)
	if err != nil {
		return
	}
	frame, err := decodePCM(pcm)
	if err != nil {
		v.b.log.Warnf("Voice: dropping a malformed mic frame: %v", err)
		return
	}
	vc.mic.push(frame)
}

func (v *voiceCalls) emitState(callID, chat string, phase meowcaller.CallPhase, reason string) {
	v.b.BroadcastEvent("voice_state", VoiceState{
		CallID: callID, ConversationJID: chat, State: phaseName(phase), Reason: reason,
	})
}

// phaseName is a call phase as the app reads it.
func phaseName(p meowcaller.CallPhase) string {
	switch p {
	case meowcaller.CallPhaseCalling:
		return "calling"
	case meowcaller.CallPhaseRinging:
		return "ringing"
	case meowcaller.CallPhaseConnecting:
		return "connecting"
	case meowcaller.CallPhaseActive:
		return "active"
	case meowcaller.CallPhaseEnded:
		return "ended"
	default:
		return "idle"
	}
}

// micSource is a call's outgoing audio: frames the app pushes, read by
// meowcaller's 60 ms send ticker. It never blocks the ticker: with nothing
// queued it gives silence, and only Close ends it.
type micSource struct {
	mu     sync.Mutex
	frames [][]float32
	closed bool
}

func newMicSource() *micSource { return &micSource{} }

func (m *micSource) push(frame []float32) {
	m.mu.Lock()
	defer m.mu.Unlock()
	if m.closed {
		return
	}
	m.frames = append(m.frames, frame)
	if over := len(m.frames) - micBufferFrames; over > 0 {
		m.frames = m.frames[over:]
	}
}

func (m *micSource) ReadFrame() ([]float32, error) {
	m.mu.Lock()
	defer m.mu.Unlock()
	if m.closed {
		return nil, errors.New("call ended")
	}
	if len(m.frames) == 0 {
		return make([]float32, meowcaller.FrameSamples), nil
	}
	frame := m.frames[0]
	m.frames = m.frames[1:]
	return frame, nil
}

func (m *micSource) Close() error {
	m.mu.Lock()
	m.closed = true
	m.frames = nil
	m.mu.Unlock()
	return nil
}

// encodePCM packs float samples as base64 s16le.
func encodePCM(frame []float32) string {
	buf := make([]byte, 2*len(frame))
	for i, s := range frame {
		v := math.Round(float64(s) * 32767)
		v = math.Max(-32768, math.Min(32767, v))
		binary.LittleEndian.PutUint16(buf[2*i:], uint16(int16(v)))
	}
	return base64.StdEncoding.EncodeToString(buf)
}

// decodePCM unpacks one base64 s16le frame of exactly FrameSamples samples.
func decodePCM(s string) ([]float32, error) {
	buf, err := base64.StdEncoding.DecodeString(s)
	if err != nil {
		return nil, err
	}
	if len(buf) != 2*meowcaller.FrameSamples {
		return nil, fmt.Errorf("frame is %d bytes, want %d", len(buf), 2*meowcaller.FrameSamples)
	}
	frame := make([]float32, meowcaller.FrameSamples)
	for i := range frame {
		frame[i] = float32(int16(binary.LittleEndian.Uint16(buf[2*i:]))) / 32768
	}
	return frame, nil
}

// ---- requests ----

func (b *Bridge) handleVoiceRequest(ctx context.Context, typ string, raw json.RawMessage) (json.RawMessage, error) {
	if b.voice == nil {
		return nil, errors.New("calls are unavailable")
	}
	var p VoiceRequest
	if err := json.Unmarshal(raw, &p); err != nil {
		return nil, err
	}
	switch typ {
	case "voice_answer":
		return mustMarshal(struct{}{}), b.voice.answer(p.CallID)
	case "voice_reject":
		return mustMarshal(struct{}{}), b.voice.reject(p.CallID)
	case "voice_hangup":
		return mustMarshal(struct{}{}), b.voice.hangup(p.CallID)
	case "voice_call":
		id, err := b.voice.place(ctx, p.JID)
		return mustMarshal(VoiceCallResponse{CallID: id}), err
	}
	return nil, fmt.Errorf("unknown request type: %s", typ)
}

// handleInline runs the requests that must keep their order and need no
// answer — mic audio — straight from the read loop. Reports whether it did.
func (b *Bridge) handleInline(msg Envelope) bool {
	if msg.Type != "voice_mic" {
		return false
	}
	if b.voice != nil {
		var p VoiceMic
		if err := json.Unmarshal(msg.Payload, &p); err == nil {
			b.voice.mic(p.CallID, p.PCM)
		}
	}
	return true
}
