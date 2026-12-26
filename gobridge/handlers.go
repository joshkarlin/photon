package main

import (
	"context"
	"fmt"
	"sync"
	"time"

	"go.mau.fi/whatsmeow/appstate"
	"go.mau.fi/whatsmeow/types/events"
)

// HandleEvent is the master event handler for whatsmeow events.
func (b *Bridge) HandleEvent(evt interface{}) {
	switch v := evt.(type) {
	case *events.Message:
		b.handleMessage(v)
	case *events.UndecryptableMessage:
		b.handleUndecryptable(v)
	case *events.Receipt:
		b.handleReceipt(v)
	case *events.ChatPresence:
		b.handleChatPresence(v)
	case *events.HistorySync:
		b.handleHistorySync(v)
	case *events.Connected:
		b.log.Infof("Connected to WhatsApp")
		b.markConnectionConnected()
		b.sendPresence(context.Background())
		// Reconcile once the connection has settled: LID mappings learned
		// since the last run, and names that changed while the bridge was
		// down. A session already synced gets no AppStateSyncComplete.
		b.scheduleReconcile()
		go b.catchUpFavourites()
	case *events.AppStateSyncComplete:
		// Only a full sync (pairing, or recovery from a broken app state)
		// ends with this, and it stores contacts without an event for each,
		// so reconcile to pick them up. Incremental changes arrive one by one
		// as events.Contact.
		b.log.Infof("App state sync complete: %s", v.Name)
		go b.reconcile()
		switch v.Name {
		case appstate.WAPatchRegularLow:
			// Where archive states live; stored without events too.
			go b.syncArchivedFromStore()
			// And favourite stickers, which nothing else reports then.
			go b.readFavourites()
		case appstate.WAPatchRegularHigh:
			// Where mutes live: chats muted before pairing.
			go b.syncMutesFromStore(nil)
		}
	case *events.Disconnected:
		b.log.Infof("Disconnected from WhatsApp")
		b.connectionEnded()
		state, _ := b.currentConnectionState()
		if state != "logged_out" {
			b.setConnectionState("connecting", "WhatsApp socket disconnected; reconnecting")
		}
	case *events.LoggedOut:
		reason := v.PermanentDisconnectDescription()
		b.log.Infof("Logged out: %s", reason)
		b.stopReconnecting(reason)
		b.setConnectionState("logged_out", reason)
	case *events.KeepAliveTimeout:
		b.log.Warnf("WhatsApp keepalive timeout (errors=%d)", v.ErrorCount)
		b.setConnectionState("connecting", fmt.Sprintf("WhatsApp keepalive timeout (%d)", v.ErrorCount))
		b.keepAliveTimedOut(v.ErrorCount)
	case *events.KeepAliveRestored:
		b.log.Infof("WhatsApp keepalive restored")
		b.markConnectionConnected()
	case *events.ClientOutdated:
		b.handleClientOutdated()
	case events.PermanentDisconnect:
		reason := v.PermanentDisconnectDescription()
		b.log.Errorf("WhatsApp ended the connection: %s", reason)
		b.pauseReconnect(reason, pauseFor(v))
		b.setConnectionState("disconnected", reason)
	case *events.PairSuccess:
		b.log.Infof("Pair success on %s", v.Platform)
		b.log.Debugf("Paired as %s", v.ID)
		b.BroadcastEvent("pair_success", PairSuccessEvent{
			JID:      v.ID.String(),
			Platform: v.Platform,
		})
	case *events.PushName:
		b.handlePushName(v)
	case *events.Contact:
		b.handleContact(v)
	case *events.CallOffer, *events.CallOfferNotice, *events.CallPreAccept, *events.CallAccept,
		*events.CallTerminate, *events.CallReject, *events.UnknownCallEvent:
		b.handleCallEvent(v)
	case *events.GroupInfo:
		b.handleGroupInfo(v)
	case *events.JoinedGroup:
		b.handleJoinedGroup(v)
	case *events.Mute:
		b.handleMute(v)
	case *events.AppState:
		b.handleAppState(v)
	case *events.Archive:
		b.handleArchive(v)
	case *events.UnarchiveChatsSetting:
		b.handleUnarchiveChatsSetting(v)
	case *events.MarkChatAsRead:
		b.handleMarkChatAsRead(v)
	case *events.BusinessName:
		b.handleBusinessName(v)
	}
}

// reconcileDelay is how long after a connect the reconcile runs.
const reconcileDelay = 60 * time.Second

// scheduleReconcile runs reconcile reconcileDelay from now, on one timer:
// a reconnect before it fires pushes it back.
func (b *Bridge) scheduleReconcile() {
	b.reconcileTimerMu.Lock()
	defer b.reconcileTimerMu.Unlock()
	if b.reconcileTimer == nil {
		b.reconcileTimer = time.AfterFunc(reconcileDelay, b.reconcile)
	} else {
		b.reconcileTimer.Reset(reconcileDelay)
	}
}

// stopScheduledReconcile cancels a reconcile that hasn't started, as the
// bridge shuts down.
func (b *Bridge) stopScheduledReconcile() {
	b.reconcileTimerMu.Lock()
	defer b.reconcileTimerMu.Unlock()
	if b.reconcileTimer != nil {
		b.reconcileTimer.Stop()
	}
}

// reconcile runs the LID merge and name repair passes. A sync burst fires
// one request per app-state patch; the coalescer keeps runs from overlapping
// (two concurrent merges of one row used to add its unread count twice) and
// folds requests that arrive mid-run into a single follow-up run.
func (b *Bridge) reconcile() {
	b.reconciler.run(func() {
		b.MergeLIDConversations()
		b.CanonicalizeSenderJIDs()
		changed := append(b.BackfillContactNames(), b.BackfillParticipantNames()...)
		if len(changed) > 0 {
			b.namesChanged(changed)
			b.BroadcastEvent("conversation_updated", struct{}{})
		}
	})
}

// coalescer runs a function without overlap: calls made while it runs
// return at once and collapse into one more run afterwards.
type coalescer struct {
	mu      sync.Mutex
	running bool
	again   bool
}

func (c *coalescer) run(fn func()) {
	c.mu.Lock()
	if c.running {
		c.again = true
		c.mu.Unlock()
		return
	}
	c.running = true
	c.mu.Unlock()
	for {
		fn()
		c.mu.Lock()
		if !c.again {
			c.running = false
			c.mu.Unlock()
			return
		}
		c.again = false
		c.mu.Unlock()
	}
}
