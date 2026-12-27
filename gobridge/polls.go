package main

import (
	"context"
	"crypto/sha256"
	"encoding/json"
	"errors"
	"fmt"
	"slices"
	"time"

	waE2E "go.mau.fi/whatsmeow/proto/waE2E"
	"go.mau.fi/whatsmeow/proto/waWeb"
	"go.mau.fi/whatsmeow/types"
	"go.mau.fi/whatsmeow/types/events"
)

// Polls. A poll's message is stored as text ("Poll: Lunch?\n- Pizza"), which
// is what quotes and notifications show; what it asks and how people voted
// are kept beside it, for the thread to show and the user to vote on.
//
// A vote is a message of its own, encrypted with a secret that came with the
// poll, and holds the SHA-256 of each option picked. A new vote replaces the
// voter's last one, and an empty one withdraws it.

// ownVoter is the voter_jid of the user's own vote, from any device.
const ownVoter = "me"

var pollTables = []string{
	// options is a JSON array of names. max_choices: how many may be picked,
	// 0 = any number. ends_at: unix seconds, 0 = never.
	`CREATE TABLE IF NOT EXISTS polls (
		message_id  TEXT PRIMARY KEY,
		question    TEXT NOT NULL,
		options     TEXT NOT NULL,
		max_choices INTEGER NOT NULL,
		hide_voters INTEGER NOT NULL,
		ends_at     INTEGER NOT NULL
	)`,
	// choices is a JSON array of option indexes, empty for a withdrawn vote
	// (kept, so an older one arriving late can't bring it back). voted_at is
	// unix ms.
	`CREATE TABLE IF NOT EXISTS poll_votes (
		message_id TEXT NOT NULL,
		voter_jid  TEXT NOT NULL,
		choices    TEXT NOT NULL,
		voted_at   INTEGER NOT NULL,
		PRIMARY KEY (message_id, voter_jid)
	)`,
}

type poll struct {
	Question   string
	Options    []string
	MaxChoices int
	HideVoters bool
	EndsAt     int64
}

// pollOf is the poll a message creates, if any.
func pollOf(msg *waE2E.Message) *poll {
	p := pollCreation(msg)
	if p == nil {
		return nil
	}
	out := &poll{
		Question:   p.GetName(),
		MaxChoices: int(p.GetSelectableOptionsCount()),
		HideVoters: p.GetHideParticipantName(),
		EndsAt:     unixSeconds(uint64(max(p.GetEndTime(), 0))),
	}
	for _, opt := range p.GetOptions() {
		out.Options = append(out.Options, opt.GetOptionName())
	}
	if len(out.Options) == 0 {
		return nil
	}
	return out
}

// choicesOf turns a vote's option hashes into indexes. A hash of no option
// (one added to the poll since) is left out.
func (p *poll) choicesOf(hashes [][]byte) []int {
	choices := []int{}
	for i, name := range p.Options {
		sum := sha256.Sum256([]byte(name))
		if slices.ContainsFunc(hashes, func(h []byte) bool { return string(h) == string(sum[:]) }) {
			choices = append(choices, i)
		}
	}
	return choices
}

// savePoll stores the poll of a stored message. It does nothing if the poll
// is there already or the message isn't (any more).
func savePoll(ex execer, id string, p *poll) error {
	options, err := json.Marshal(p.Options)
	if err != nil {
		return err
	}
	_, err = ex.Exec(`INSERT OR IGNORE INTO polls (message_id, question, options, max_choices, hide_voters, ends_at)
		SELECT ?, ?, ?, ?, ?, ? WHERE EXISTS (SELECT 1 FROM messages WHERE id = ? AND status <> 'deleted')`,
		id, p.Question, string(options), p.MaxChoices, p.HideVoters, p.EndsAt, id)
	return err
}

// loadPoll reads the poll of a message in chatJID (under either of a DM's
// JIDs), with the chat it's stored in, or nil when there's none.
func (b *Bridge) loadPoll(id, chatJID string) (*poll, string) {
	storedChat, ok := b.storedChatOf(id, chatJID)
	if !ok {
		return nil, ""
	}
	var p poll
	var options string
	if b.msgDB.QueryRow(`SELECT question, options, max_choices, hide_voters, ends_at FROM polls WHERE message_id = ?`, id).
		Scan(&p.Question, &options, &p.MaxChoices, &p.HideVoters, &p.EndsAt) != nil {
		return nil, ""
	}
	if json.Unmarshal([]byte(options), &p.Options) != nil {
		return nil, ""
	}
	return &p, storedChat
}

// recordVote stores someone's vote unless a later one of theirs is already
// stored, and has the chat refresh.
func (b *Bridge) recordVote(chatJID, pollID, voter string, choices []int, votedAt int64) error {
	encoded, err := json.Marshal(choices)
	if err != nil {
		return err
	}
	if _, err := b.msgDB.Exec(`INSERT INTO poll_votes (message_id, voter_jid, choices, voted_at) VALUES (?, ?, ?, ?)
		ON CONFLICT(message_id, voter_jid) DO UPDATE SET choices = excluded.choices, voted_at = excluded.voted_at
		WHERE excluded.voted_at >= poll_votes.voted_at`, pollID, voter, string(encoded), votedAt); err != nil {
		return err
	}
	b.BroadcastEvent("message_updated", MessageUpdatedEvent{ConversationJID: chatJID, MessageID: pollID})
	return nil
}

// applyPollVote records a vote that arrived as a message, live or in a
// history payload. Votes on a poll Photon doesn't have are dropped.
func (b *Bridge) applyPollVote(chatJID string, evt *events.Message) {
	update := evt.Message.GetPollUpdateMessage()
	pollID := update.GetPollCreationMessageKey().GetID()
	p, storedChat := b.loadPoll(pollID, chatJID)
	if p == nil {
		b.log.Debugf("Ignoring a vote on %s in %s: no such poll", pollID, chatJID)
		return
	}
	vote, err := b.client.DecryptPollVote(context.Background(), evt)
	if err != nil {
		b.log.Warnf("Couldn't read a vote on %s in %s: %v", pollID, redact(chatJID), err)
		return
	}
	votedAt := update.GetSenderTimestampMS()
	if votedAt <= 0 {
		votedAt = evt.Info.Timestamp.UnixMilli()
	}
	voter := ownVoter
	if !evt.Info.IsFromMe {
		voter = b.canonicalSenderJID(evt.Info.Sender)
	}
	if err := b.recordVote(storedChat, pollID, voter, p.choicesOf(vote.GetSelectedOptions()), votedAt); err != nil {
		b.log.Errorf("Failed to store a vote on %s: %v", pollID, err)
	}
}

// applyHistoryVotes records the votes a history payload lists with a poll.
func (b *Bridge) applyHistoryVotes(chatJID string, wm *waWeb.WebMessageInfo) {
	pollID := wm.GetKey().GetID()
	if len(wm.GetPollUpdates()) == 0 {
		return
	}
	p, storedChat := b.loadPoll(pollID, chatJID)
	if p == nil {
		return
	}
	for _, u := range wm.GetPollUpdates() {
		key := u.GetPollUpdateMessageKey()
		voter := firstNonEmpty(key.GetParticipant(), key.GetRemoteJID())
		if u.GetVote() == nil || (voter == "" && !key.GetFromMe()) {
			continue
		}
		voter = b.canonicalSenderString(voter)
		if key.GetFromMe() {
			voter = ownVoter
		}
		votedAt := max(u.GetSenderTimestampMS(), u.GetServerTimestampMS())
		if err := b.recordVote(storedChat, pollID, voter, p.choicesOf(u.GetVote().GetSelectedOptions()), votedAt); err != nil {
			b.log.Errorf("Failed to store a vote on %s: %v", pollID, err)
		}
	}
}

// VotePoll sends the user's vote: the options at choices, or none to
// withdraw it. It replaces their last vote.
func (b *Bridge) VotePoll(ctx context.Context, jid, pollID string, choices []int) error {
	p, storedChat := b.loadPoll(pollID, jid)
	if p == nil {
		return errors.New("no such poll")
	}
	if p.EndsAt > 0 && p.EndsAt <= time.Now().Unix() {
		return errors.New("this poll has ended")
	}
	slices.Sort(choices)
	choices = slices.Compact(choices)
	if p.MaxChoices > 0 && len(choices) > p.MaxChoices {
		return fmt.Errorf("only %d options can be picked", p.MaxChoices)
	}
	names := make([]string, len(choices))
	for i, c := range choices {
		if c < 0 || c >= len(p.Options) {
			return errors.New("no such option")
		}
		names[i] = p.Options[c]
	}
	info, err := b.pollInfo(ctx, storedChat, pollID)
	if err != nil {
		return err
	}
	vote, err := b.client.BuildPollVote(ctx, info, names)
	if err != nil {
		return err
	}
	if _, err := b.sendMessage(ctx, info.Chat, vote); err != nil {
		return err
	}
	if choices == nil {
		choices = []int{}
	}
	return b.recordVote(storedChat, pollID, ownVoter, choices, vote.GetPollUpdateMessage().GetSenderTimestampMS())
}

// pollInfo is a stored poll as WhatsApp first sent it, for BuildPollVote. A
// vote is encrypted with the poll sender's JID and the user's own in the same
// form (phone number or LID), so it must be the form the poll came with, which
// whatsmeow keeps with the poll's secret; Photon's rows only have the phone
// number.
func (b *Bridge) pollInfo(ctx context.Context, storedChat, pollID string) (*types.MessageInfo, error) {
	var senderJID string
	var fromMe bool
	if err := b.msgDB.QueryRowContext(ctx, `SELECT sender_jid, is_from_me FROM messages WHERE id = ?`, pollID).Scan(&senderJID, &fromMe); err != nil {
		return nil, err
	}
	chat, err := types.ParseJID(storedChat)
	if err != nil {
		return nil, err
	}
	sender, err := types.ParseJID(senderJID)
	if err != nil {
		return nil, err
	}
	secret, original, err := b.client.Store.MsgSecrets.GetMessageSecret(ctx, chat, sender, pollID)
	if err != nil {
		return nil, err
	}
	if len(secret) == 0 {
		return nil, errors.New("this poll can only be voted on from the phone")
	}
	isGroup := chat.Server == types.GroupServer
	if !isGroup {
		if original.Server == types.HiddenUserServer && chat.Server == types.DefaultUserServer {
			if lid, err := b.client.Store.LIDs.GetLIDForPN(ctx, chat); err == nil && !lid.IsEmpty() {
				chat = lid
			}
		} else if original.Server == types.DefaultUserServer {
			chat = b.resolveLIDJID(chat)
		}
	}
	return &types.MessageInfo{
		MessageSource: types.MessageSource{Chat: chat, Sender: original, IsFromMe: fromMe, IsGroup: isGroup},
		ID:            pollID,
	}, nil
}

func (b *Bridge) handleVotePoll(ctx context.Context, raw json.RawMessage) (json.RawMessage, error) {
	var p VotePollPayload
	if err := json.Unmarshal(raw, &p); err != nil {
		return nil, err
	}
	if err := b.VotePoll(ctx, p.JID, p.MessageID, p.Choices); err != nil {
		return nil, err
	}
	return mustMarshal(struct{}{}), nil
}

// attachedTables hold what's kept beside a message, by message_id.
var attachedTables = []string{"reactions", "polls", "poll_votes"}

// dropAttached deletes what's kept beside a message.
func dropAttached(ex execer, id string) error {
	for _, table := range attachedTables {
		if _, err := ex.Exec(`DELETE FROM `+table+` WHERE message_id = ?`, id); err != nil {
			return err
		}
	}
	return nil
}
