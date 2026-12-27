package main

import (
	"bytes"
	"context"
	"testing"
	"time"

	"go.mau.fi/whatsmeow"
	"go.mau.fi/whatsmeow/proto/waCommon"
	waE2E "go.mau.fi/whatsmeow/proto/waE2E"
	"go.mau.fi/whatsmeow/proto/waHistorySync"
	"go.mau.fi/whatsmeow/proto/waWeb"
	"go.mau.fi/whatsmeow/types"
	"go.mau.fi/whatsmeow/types/events"
	"google.golang.org/protobuf/proto"
)

var (
	pollGroup  = types.NewJID("120363041234567890", types.GroupServer)
	pollAuthor = types.NewJID("447700900001", types.DefaultUserServer)
	pollVoter  = types.NewJID("447700900002", types.DefaultUserServer)
	pollSecret = bytes.Repeat([]byte{7}, 32)
)

func lunchPoll(maxChoices uint32) *waE2E.Message {
	return &waE2E.Message{PollCreationMessageV3: &waE2E.PollCreationMessage{
		Name:                   s("Lunch?"),
		Options:                []*waE2E.PollCreationMessage_Option{{OptionName: s("Pizza")}, {OptionName: s("Sushi")}, {OptionName: s("Soup")}},
		SelectableOptionsCount: proto.Uint32(maxChoices),
	}}
}

// knowSecret stores a poll's secret as whatsmeow does when the poll arrives.
func knowSecret(t *testing.T, client *whatsmeow.Client, chat, sender types.JID, id string) {
	t.Helper()
	if err := client.Store.MsgSecrets.PutMessageSecret(context.Background(), chat, sender, id, pollSecret); err != nil {
		t.Fatal(err)
	}
}

// pollBridge is a bridge whose group has pollAuthor's poll "p1".
func pollBridge(t *testing.T, maxChoices uint32) (*Bridge, *timedWhatsApp) {
	t.Helper()
	b := newFKClientBridge(t)
	fake := &timedWhatsApp{}
	fake.attach(b)
	knowSecret(t, b.client, pollGroup, pollAuthor, "p1")
	b.handleMessage(messageEvent(pollGroup, pollAuthor, "p1", 1_900_000_000, lunchPoll(maxChoices)))
	return b, fake
}

// voteEvent is a vote on p1 as WhatsApp delivers it: encrypted by the voter's
// own client.
func voteEvent(t *testing.T, voter types.JID, id string, at int64, options ...string) *events.Message {
	t.Helper()
	client := newTestClient(t)
	client.Store.ID = &voter
	knowSecret(t, client, pollGroup, pollAuthor, "p1")
	vote, err := client.BuildPollVote(context.Background(), &types.MessageInfo{
		MessageSource: types.MessageSource{Chat: pollGroup, Sender: pollAuthor, IsGroup: true, IsFromMe: voter == pollAuthor},
		ID:            "p1",
	}, options)
	if err != nil {
		t.Fatal(err)
	}
	vote.PollUpdateMessage.SenderTimestampMS = proto.Int64(at)
	return messageEvent(pollGroup, voter, id, at/1000, vote)
}

func choicesOf(t *testing.T, b *Bridge, voter string) string {
	t.Helper()
	var c string
	b.msgDB.QueryRow(`SELECT choices FROM poll_votes WHERE message_id = 'p1' AND voter_jid = ?`, voter).Scan(&c)
	return c
}

func TestPoll_isStoredBesideItsText(t *testing.T) {
	b, _ := pollBridge(t, 1)

	if got := textBody(t, b, "p1"); got != "Poll: Lunch?\n- Pizza\n- Sushi\n- Soup" {
		t.Errorf("text = %q", got)
	}
	p, chat := b.loadPoll("p1", pollGroup.String())
	if p == nil || p.Question != "Lunch?" || len(p.Options) != 3 || p.MaxChoices != 1 || chat != pollGroup.String() {
		t.Fatalf("poll = %+v in %q", p, chat)
	}
}

func TestPollVotes_theLatestOfEachVoterStands(t *testing.T) {
	b, _ := pollBridge(t, 0)
	events := captureEvents(b)
	const now = 1_900_000_100_000

	b.handleMessage(voteEvent(t, pollVoter, "v1", now, "Pizza", "Soup"))
	b.handleMessage(voteEvent(t, pollAuthor, "v2", now, "Soup"))
	if got := choicesOf(t, b, pollVoter.String()); got != "[0,2]" {
		t.Errorf("first vote = %s, want [0,2]", got)
	}
	b.handleMessage(voteEvent(t, pollVoter, "v3", now+2000, "Sushi"))
	b.handleMessage(voteEvent(t, pollVoter, "v4", now+1000, "Pizza")) // delivered late
	if got := choicesOf(t, b, pollVoter.String()); got != "[1]" {
		t.Errorf("after a change = %s, want [1]", got)
	}
	b.handleMessage(voteEvent(t, pollAuthor, "v5", now+3000)) // withdrawn
	if got := choicesOf(t, b, pollAuthor.String()); got != "[]" {
		t.Errorf("after withdrawing = %s, want []", got)
	}

	if n := rowCount(t, b, `SELECT COUNT(*) FROM messages`); n != 1 {
		t.Errorf("messages = %d, a vote isn't one", n)
	}
	if n := unreadCount(t, b, pollGroup.String()); n != 1 {
		t.Errorf("unread = %d, want the poll alone", n)
	}
	if len(events.ofType("message_updated")) == 0 || len(events.ofType("new_message")) != 0 {
		t.Error("a vote should refresh the chat without announcing a message")
	}
}

func TestPollVotes_fromTheUsersOtherDevices(t *testing.T) {
	b, _ := pollBridge(t, 1)
	b.handleMessage(voteEvent(t, ownJID, "v1", 1_900_000_100_000, "Sushi"))
	if got := choicesOf(t, b, ownVoter); got != "[1]" {
		t.Errorf("own vote = %q, want [1]", got)
	}
}

// Whoever is in another chat can't vote here, and votes on a poll Photon
// never had are dropped.
func TestPollVotes_onlyOnAPollInTheChat(t *testing.T) {
	b, _ := pollBridge(t, 1)
	vote := voteEvent(t, pollVoter, "v1", 1_900_000_100_000, "Sushi")
	vote.Info.Chat = types.NewJID("120363049999999999", types.GroupServer)
	b.handleMessage(vote)

	b.DeleteMessageRow("p1")
	b.handleMessage(voteEvent(t, pollVoter, "v2", 1_900_000_100_000, "Sushi"))
	if n := rowCount(t, b, `SELECT (SELECT COUNT(*) FROM poll_votes) + (SELECT COUNT(*) FROM polls)`); n != 0 {
		t.Errorf("%d votes or polls stored, want none", n)
	}
}

func TestVotePoll_sendsAVoteOthersCanRead(t *testing.T) {
	b, fake := pollBridge(t, 1)

	if resp := request(t, b, "vote_poll", VotePollPayload{JID: pollGroup.String(), MessageID: "p1", Choices: []int{2}}); failed(resp) {
		t.Fatalf("vote_poll: %s", resp.Payload)
	}
	if got := choicesOf(t, b, ownVoter); got != "[2]" {
		t.Errorf("own vote = %q, want [2]", got)
	}
	if len(fake.sent) != 1 || !within(fake.sendLimit, sendTimeout) {
		t.Fatalf("sent %d messages within %s, want one within %s", len(fake.sent), fake.sendLimit, sendTimeout)
	}
	key := fake.sent[0].GetPollUpdateMessage().GetPollCreationMessageKey()
	if key.GetID() != "p1" || key.GetParticipant() != pollAuthor.String() || key.GetRemoteJID() != pollGroup.String() {
		t.Errorf("the vote names %v", key)
	}

	author := newTestClient(t)
	knowSecret(t, author, pollGroup, pollAuthor, "p1")
	vote, err := author.DecryptPollVote(context.Background(), messageEvent(pollGroup, ownJID, "v", 1, fake.sent[0]))
	if err != nil {
		t.Fatal(err)
	}
	if got := whatsmeow.HashPollOptions([]string{"Soup"}); len(vote.GetSelectedOptions()) != 1 || !bytes.Equal(vote.GetSelectedOptions()[0], got[0]) {
		t.Error("the vote isn't for Soup")
	}

	// Withdrawn.
	if resp := request(t, b, "vote_poll", VotePollPayload{JID: pollGroup.String(), MessageID: "p1"}); failed(resp) {
		t.Fatalf("withdrawing: %s", resp.Payload)
	}
	if got := choicesOf(t, b, ownVoter); got != "[]" {
		t.Errorf("own vote = %q, want []", got)
	}
}

// A poll from someone WhatsApp addresses by LID is voted on in that form,
// though Photon's rows have their number.
func TestVotePoll_inTheFormThePollCameWith(t *testing.T) {
	b := newFKClientBridge(t)
	fake := &timedWhatsApp{}
	fake.attach(b)
	ctx := context.Background()
	lid := types.NewJID("111222333", types.HiddenUserServer)
	b.client.Store.LID = types.NewJID("999888777", types.HiddenUserServer)
	if err := b.client.Store.LIDs.PutLIDMapping(ctx, lid, pollAuthor); err != nil {
		t.Fatal(err)
	}
	knowSecret(t, b.client, lid, lid, "p1")
	b.handleMessage(messageEvent(lid, lid, "p1", 1_900_000_000, lunchPoll(1)))
	if chat, _ := storedIn(t, b, "p1"); chat != pollAuthor.String() {
		t.Fatalf("poll stored in %s", chat)
	}

	if resp := request(t, b, "vote_poll", VotePollPayload{JID: pollAuthor.String(), MessageID: "p1", Choices: []int{0}}); failed(resp) {
		t.Fatalf("vote_poll: %s", resp.Payload)
	}
	if got := fake.sent[0].GetPollUpdateMessage().GetPollCreationMessageKey().GetRemoteJID(); got != lid.String() {
		t.Errorf("voted in %s, want %s", got, lid)
	}
}

func TestVotePoll_refusals(t *testing.T) {
	b, fake := pollBridge(t, 1)
	b.handleMessage(textEvent(pollGroup, pollAuthor, "m1", "hello", 1_900_000_001))
	ended := lunchPoll(1)
	ended.PollCreationMessageV3.EndTime = proto.Int64(time.Now().Add(-time.Hour).Unix())
	b.handleMessage(messageEvent(pollGroup, pollAuthor, "p2", 1_900_000_002, ended))
	b.handleMessage(messageEvent(pollGroup, pollAuthor, "p3", 1_900_000_003, lunchPoll(1))) // no secret

	for name, p := range map[string]VotePollPayload{
		"two of one":      {MessageID: "p1", Choices: []int{0, 1}},
		"no such option":  {MessageID: "p1", Choices: []int{3}},
		"not a poll":      {MessageID: "m1", Choices: []int{0}},
		"ended":           {MessageID: "p2", Choices: []int{0}},
		"without its key": {MessageID: "p3", Choices: []int{0}},
	} {
		p.JID = pollGroup.String()
		if resp := request(t, b, "vote_poll", p); !failed(resp) {
			t.Errorf("%s: voted", name)
		}
	}
	fake.offline = true
	request(t, b, "vote_poll", VotePollPayload{JID: pollGroup.String(), MessageID: "p1", Choices: []int{0}})
	if len(fake.sent) != 0 || rowCount(t, b, `SELECT COUNT(*) FROM poll_votes`) != 0 {
		t.Error("a refused or failed vote was sent or stored")
	}
}

func TestPoll_goesWithItsMessage(t *testing.T) {
	for name, remove := range map[string]func(b *Bridge){
		"deleted here": func(b *Bridge) { b.DeleteMessageRow("p1") },
		"revoked":      func(b *Bridge) { b.handleMessage(revokeEvent(pollGroup, pollAuthor, "r1", "p1", 1_900_000_200)) },
		"expired":      func(b *Bridge) { b.removeMessages([]string{"p1"}, "expired", 0) },
	} {
		t.Run(name, func(t *testing.T) {
			b, _ := pollBridge(t, 1)
			b.dataDir = t.TempDir()
			b.handleMessage(voteEvent(t, pollVoter, "v1", 1_900_000_100_000, "Sushi"))
			remove(b)
			if n := rowCount(t, b, `SELECT (SELECT COUNT(*) FROM poll_votes) + (SELECT COUNT(*) FROM polls)`); n != 0 {
				t.Errorf("%d poll rows left", n)
			}
		})
	}
}

func TestPoll_inHistoryWithItsVotes(t *testing.T) {
	b := newFKClientBridge(t)
	b.retention = RetentionConfig{}
	knowSecret(t, b.client, pollGroup, pollAuthor, "p1")
	created := historyMsg(pollGroup, "p1", false, pollAuthor.String(), 1_900_000_000, lunchPoll(1))
	created.Message.PollUpdates = []*waWeb.PollUpdate{
		{
			PollUpdateMessageKey: &waCommon.MessageKey{RemoteJID: s(pollGroup.String()), Participant: s(pollVoter.String()), FromMe: proto.Bool(false)},
			Vote:                 &waE2E.PollVoteMessage{SelectedOptions: whatsmeow.HashPollOptions([]string{"Pizza"})},
			SenderTimestampMS:    proto.Int64(1_900_000_010_000),
		},
		{
			PollUpdateMessageKey: &waCommon.MessageKey{RemoteJID: s(pollGroup.String()), FromMe: proto.Bool(true)},
			Vote:                 &waE2E.PollVoteMessage{SelectedOptions: whatsmeow.HashPollOptions([]string{"Soup"})},
			SenderTimestampMS:    proto.Int64(1_900_000_011_000),
		},
	}
	// Newer first, as history is: the vote comes before its poll.
	vote := voteEvent(t, pollVoter, "v1", 1_900_000_020_000, "Sushi")

	b.handleHistorySync(&events.HistorySync{Data: &waHistorySync.HistorySync{Conversations: []*waHistorySync.Conversation{{
		ID: s(pollGroup.String()),
		Messages: []*waHistorySync.HistorySyncMsg{
			historyMsg(pollGroup, "v1", false, pollVoter.String(), 1_900_000_020, vote.Message),
			created,
		},
	}}}})

	if got := choicesOf(t, b, pollVoter.String()); got != "[1]" {
		t.Errorf("voter's choice = %q, want the later vote [1]", got)
	}
	if got := choicesOf(t, b, ownVoter); got != "[2]" {
		t.Errorf("own choice = %q, want [2]", got)
	}
}
