package main

import (
	"context"
	"encoding/json"
	"errors"
	"time"

	"go.mau.fi/whatsmeow/types"
)

// A group's members, for its info page: fetched from WhatsApp each time,
// since the participants table only holds people seen in the chat.

type GroupMembersPayload struct {
	JID string `json:"jid"`
}

// GroupMember is one member. JID is their phone JID when WhatsApp says it
// (what a DM and a call key by), else their LID. Name is the best name
// WhatsApp gives (address book, business, push), empty if none.
type GroupMember struct {
	JID   string `json:"jid"`
	Name  string `json:"name,omitempty"`
	Admin bool   `json:"admin"`
	Me    bool   `json:"me"`
}

type GroupMembersResponse struct {
	Members []GroupMember `json:"members"`
}

func (b *Bridge) handleGroupMembers(ctx context.Context, raw json.RawMessage) (json.RawMessage, error) {
	var p GroupMembersPayload
	if err := json.Unmarshal(raw, &p); err != nil {
		return nil, err
	}
	members, err := b.GroupMembers(ctx, p.JID)
	if err != nil {
		return nil, err
	}
	return mustMarshal(GroupMembersResponse{Members: members}), nil
}

// GroupMembers fetches a group's members from WhatsApp, refreshing its
// cached subject and admins and its timer on the way.
func (b *Bridge) GroupMembers(ctx context.Context, groupJID string) ([]GroupMember, error) {
	jid, err := types.ParseJID(groupJID)
	if err != nil {
		return nil, err
	}
	if jid.Server != types.GroupServer {
		return nil, errors.New("not a group")
	}
	var info *types.GroupInfo
	if b.groupInfoFetcher != nil {
		info, err = b.groupInfoFetcher(ctx, jid)
	} else {
		if !b.client.IsConnected() || !b.client.IsLoggedIn() {
			return nil, errNotConnected
		}
		fetchedAt := time.Now().Unix()
		info, err = b.client.GetGroupInfo(ctx, jid)
		if err == nil {
			b.cacheGroupInfo(jid, info, fetchedAt)
		}
	}
	if err != nil {
		return nil, err
	}
	var self []string
	if b.client != nil && b.client.Store.ID != nil {
		self = append(self, b.client.Store.ID.User)
		if !b.client.Store.LID.IsEmpty() {
			self = append(self, b.client.Store.LID.User)
		}
	}
	return groupMembersOf(info, self, b.resolveLIDJID, func(j types.JID) string {
		return b.memberName(j, "", "").name
	}), nil
}

// groupMembersOf lists [info]'s members: each by their phone JID where
// known ([resolve] maps a LID to it), marked admin and, for any of [self]'s
// users, me.
func groupMembersOf(info *types.GroupInfo, self []string, resolve func(types.JID) types.JID, name func(types.JID) string) []GroupMember {
	isSelf := func(js ...types.JID) bool {
		for _, j := range js {
			for _, s := range self {
				if !j.IsEmpty() && j.User == s {
					return true
				}
			}
		}
		return false
	}
	members := make([]GroupMember, 0, len(info.Participants))
	for _, p := range info.Participants {
		jid := p.PhoneNumber
		if jid.IsEmpty() {
			jid = p.JID
		}
		if jid.Server == types.HiddenUserServer {
			jid = resolve(jid)
		}
		if jid.IsEmpty() && !p.LID.IsEmpty() {
			jid = resolve(p.LID)
		}
		jid = jid.ToNonAD()
		m := GroupMember{
			JID:   jid.String(),
			Admin: p.IsAdmin || p.IsSuperAdmin,
			Me:    isSelf(p.JID, p.PhoneNumber, p.LID),
		}
		if !m.Me && name != nil {
			m.Name = name(jid)
			if m.Name == "" && p.DisplayName != "" {
				m.Name = p.DisplayName
			}
		}
		members = append(members, m)
	}
	return members
}
