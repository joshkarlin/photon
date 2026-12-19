package main

import (
	"fmt"
	"strings"
)

// redact shortens a JID or phone number for the log to the last four
// characters of its user part and its server ("…0001@s.whatsapp.net"),
// enough to tell chats apart without naming anyone.
func redact(jid any) string {
	user, server, hasServer := strings.Cut(fmt.Sprint(jid), "@")
	// Drop the agent and device ("user.agent:device").
	if i := strings.IndexAny(user, ":."); i >= 0 {
		user = user[:i]
	}
	if len(user) > 4 {
		user = "…" + user[len(user)-4:]
	}
	if hasServer {
		return user + "@" + server
	}
	return user
}
