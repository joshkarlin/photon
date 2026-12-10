package main

import (
	"testing"

	"go.mau.fi/whatsmeow/types"
)

func TestGroupMembersOf(t *testing.T) {
	phone := func(u string) types.JID { return types.NewJID(u, types.DefaultUserServer) }
	lid := func(u string) types.JID { return types.NewJID(u, types.HiddenUserServer) }
	info := &types.GroupInfo{Participants: []types.GroupParticipant{
		// A LID-addressed member with their number given.
		{JID: lid("111"), LID: lid("111"), PhoneNumber: phone("447700900001"), IsAdmin: true},
		// A LID-only member Photon has mapped to a number.
		{JID: lid("222"), LID: lid("222"), DisplayName: "Bea"},
		// A LID-only member nobody can map.
		{JID: lid("333"), LID: lid("333")},
		// The user.
		{JID: lid("999"), LID: lid("999"), PhoneNumber: phone("447700900999"), IsSuperAdmin: true},
	}}
	resolve := func(j types.JID) types.JID {
		if j.User == "222" {
			return phone("447700900002")
		}
		return j
	}
	names := map[string]string{"447700900001": "Ann"}
	got := groupMembersOf(info, []string{"447700900999", "999"}, resolve, func(j types.JID) string { return names[j.User] })
	want := []GroupMember{
		{JID: "447700900001@s.whatsapp.net", Name: "Ann", Admin: true},
		{JID: "447700900002@s.whatsapp.net", Name: "Bea"},
		{JID: "333@lid"},
		{JID: "447700900999@s.whatsapp.net", Admin: true, Me: true},
	}
	if len(got) != len(want) {
		t.Fatalf("got %d members, want %d: %+v", len(got), len(want), got)
	}
	for i := range want {
		if got[i] != want[i] {
			t.Errorf("member %d: got %+v, want %+v", i, got[i], want[i])
		}
	}
}
