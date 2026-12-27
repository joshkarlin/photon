package main

import (
	"testing"
	"time"

	waE2E "go.mau.fi/whatsmeow/proto/waE2E"
	"google.golang.org/protobuf/proto"
)

func TestEditMessage_keepsTheReply(t *testing.T) {
	b := newFKClientBridge(t)
	fake := &timedWhatsApp{}
	fake.attach(b)
	b.InsertMessage(&MessageRow{
		ID: "mine", ConversationJID: dmJID, SenderJID: ownJID.String(), Timestamp: time.Now().Unix(),
		ContentType: "text", TextBody: nullString("helo"), ReplyToID: nullString("m0"), IsFromMe: true, Status: "read",
	})

	if resp := request(t, b, "edit_message", EditMessagePayload{JID: dmJID, MessageID: "mine", NewText: "hello"}); failed(resp) {
		t.Fatalf("edit_message: %s", resp.Payload)
	}

	pm := fake.sent[0].GetEditedMessage().GetMessage().GetProtocolMessage()
	if pm.GetKey().GetID() != "mine" || pm.GetEditedMessage().GetExtendedTextMessage().GetContextInfo().GetStanzaID() != "m0" {
		t.Errorf("sent %v", pm)
	}
	if got := textBody(t, b, "mine"); got != "hello" {
		t.Errorf("text = %q", got)
	}
	if n := rowCount(t, b, `SELECT edit_version FROM messages WHERE id = 'mine'`); n != 1 {
		t.Errorf("edit_version = %d", n)
	}
	if got := messageStatus(t, b, "mine"); got != "read" {
		t.Errorf("status = %q, an edit leaves it", got)
	}
}

func TestEditMessage_refusals(t *testing.T) {
	b := newFKClientBridge(t)
	fake := &timedWhatsApp{}
	fake.attach(b)
	now := time.Now().Unix()
	event, _ := proto.Marshal(&waE2E.Message{EventMessage: &waE2E.EventMessage{Name: s("Party")}})
	own := func(id string, change func(*MessageRow)) {
		row := &MessageRow{ID: id, ConversationJID: dmJID, SenderJID: ownJID.String(), Timestamp: now,
			ContentType: "text", TextBody: nullString("hi"), IsFromMe: true, Status: "sent"}
		change(row)
		if _, err := b.InsertMessage(row); err != nil {
			t.Fatal(err)
		}
	}
	own("theirs", func(m *MessageRow) { m.IsFromMe, m.SenderJID = false, dmJID })
	own("photo", func(m *MessageRow) { m.ContentType = "image" })
	own("failed", func(m *MessageRow) { m.Status = "failed" })
	own("deleted", func(m *MessageRow) { m.Status = "deleted" })
	own("old", func(m *MessageRow) { m.Timestamp = now - 21*60 })
	own("poll", func(m *MessageRow) { m.Poll = &poll{Question: "?", Options: []string{"a"}} })
	own("event", func(m *MessageRow) { m.RawProto = event })
	own("blank", func(*MessageRow) {})

	for _, id := range []string{"theirs", "photo", "failed", "deleted", "old", "poll", "event", "missing"} {
		if resp := request(t, b, "edit_message", EditMessagePayload{JID: dmJID, MessageID: id, NewText: "hello"}); !failed(resp) {
			t.Errorf("%s: edited", id)
		}
	}
	if resp := request(t, b, "edit_message", EditMessagePayload{JID: dmJID, MessageID: "blank"}); !failed(resp) {
		t.Error("edited to nothing")
	}
	if len(fake.sent) != 0 {
		t.Errorf("sent %d edits", len(fake.sent))
	}
}
