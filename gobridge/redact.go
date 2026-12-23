package main

import (
	"fmt"
	"regexp"
	"strings"

	waLog "go.mau.fi/whatsmeow/util/log"
)

var (
	// A JID, with any agent and device.
	jidInText = regexp.MustCompile(`[0-9][0-9-]{4,}(?:[._:][0-9]+)*@[a-z.]+`)
	// A bare number long enough to be a phone's or a LID's.
	numberInText = regexp.MustCompile(`\b[0-9]{10,}`)
)

// redactingLogger shortens every JID and phone number in what's logged
// through it. whatsmeow's own lines name whole ones, and a log can end up
// in a public bug report.
type redactingLogger struct{ waLog.Logger }

func redactText(text string) string {
	text = jidInText.ReplaceAllStringFunc(text, func(jid string) string { return redact(jid) })
	return numberInText.ReplaceAllStringFunc(text, func(number string) string { return redact(number) })
}

func (l redactingLogger) line(msg string, args []any) string {
	return redactText(fmt.Sprintf(msg, args...))
}

func (l redactingLogger) Errorf(msg string, args ...any) { l.Logger.Errorf("%s", l.line(msg, args)) }
func (l redactingLogger) Warnf(msg string, args ...any)  { l.Logger.Warnf("%s", l.line(msg, args)) }
func (l redactingLogger) Infof(msg string, args ...any)  { l.Logger.Infof("%s", l.line(msg, args)) }
func (l redactingLogger) Debugf(msg string, args ...any) { l.Logger.Debugf("%s", l.line(msg, args)) }
func (l redactingLogger) Sub(module string) waLog.Logger {
	return redactingLogger{l.Logger.Sub(module)}
}

// newLogger is a logger for one of the bridge's parts.
func newLogger(module, level string) waLog.Logger {
	return redactingLogger{waLog.Stdout(module, level, false)}
}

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
