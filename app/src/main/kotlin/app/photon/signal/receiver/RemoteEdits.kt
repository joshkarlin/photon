package app.photon.signal.receiver

import app.photon.signal.Log
import app.photon.signal.IncomingReaction
import app.photon.signal.SignalMessageReceiver
import app.photon.signal.db.SignalMessageDatabase
import app.photon.signal.db.applyEdit
import app.photon.signal.db.endPoll
import app.photon.signal.db.markDeletedByPrefix
import app.photon.signal.db.recordPollVote
import app.photon.signal.db.removeReaction
import app.photon.signal.db.resolveMessagePrefix
import app.photon.signal.db.upsertReaction
import app.photon.signal.incomingReactionFor
import app.photon.signal.serviceIdString
import app.photon.signal.textStyles
import okio.ByteString
import org.whispersystems.signalservice.internal.push.DataMessage

private const val TAG = SignalMessageReceiver.TAG

/**
 * Reactions, deletes-for-everyone, edits and poll votes, from other people or from the
 * user's other devices. Each names its message by "{author}_{timestamp}",
 * which may be an edit's (resolveMessagePrefix).
 */
internal class RemoteEdits(
    private val messageDb: SignalMessageDatabase,
    private val messageNotifications: MessageNotifications,
    private val longTexts: LongTexts,
) {
    fun applyReaction(reaction: DataMessage.Reaction, reactorAci: String, timestamp: Long) {
        when (val update = incomingReactionFor(reaction, fallbackAuthor = reactorAci)) {
            is IncomingReaction.Set ->
                messageDb.upsertReaction(messageDb.resolveMessagePrefix(update.targetPrefix), reactorAci, update.emoji, timestamp)
            is IncomingReaction.Remove ->
                messageDb.removeReaction(messageDb.resolveMessagePrefix(update.targetPrefix), reactorAci)
            null -> Log.d(TAG, "Ignoring reaction without a target or emoji")
        }
    }

    /**
     * Blank a message deleted for everyone. If it was still unread, the
     * delete also takes it off the unread count, and the notification,
     * which may show the deleted text, goes or moves to what is still unread.
     */
    fun applyRemoteDelete(targetPrefix: String) {
        messageDb.markDeletedByPrefix(messageDb.resolveMessagePrefix(targetPrefix))
            .forEach { messageNotifications.afterRemoteDelete(it) }
    }

    /**
     * [authorAci] edited their message sent at [targetTimestamp] in
     * [conversationJid]: [edit] is the new version, sent at its own
     * timestamp. The text changes in place; the message keeps its position,
     * read state and disappearing clock. With [notify], an unread message's
     * notification is corrected without alerting again. Returns whether it
     * applied.
     */
    fun applyEdit(authorAci: String, targetTimestamp: Long, edit: DataMessage, conversationJid: String, notify: Boolean, longText: ByteString? = null): Boolean {
        val editTimestamp = edit.timestamp ?: return false
        val target = messageDb.resolveMessagePrefix("${authorAci}_$targetTimestamp")
        val applied = messageDb.applyEdit(target, "${authorAci}_$editTimestamp", conversationJid, edit.body, textStyles(edit), longText)
        if (applied == null) {
            Log.i(TAG, "Edit of ${authorAci.take(8)}…_$targetTimestamp not applied (not stored, or not editable)")
            return false
        }
        if (longText != null) longTexts.fetch()
        if (notify && applied.unread) messageNotifications.afterEdit(applied.conversationJid, applied.rowId)
        return true
    }

    /** [voter]'s vote on a poll in [conversationJid] (null: from the user's own device, which needn't say). */
    fun applyPollVote(vote: DataMessage.PollVote, voter: String, conversationJid: String?, timestamp: Long) {
        val author = serviceIdString(null, vote.targetAuthorAciBinary)
        val target = vote.targetSentTimestamp
        if (author == null || target == null) return
        val counted = messageDb.recordPollVote(
            "${author}_$target", conversationJid, voter, vote.optionIndexes, vote.voteCount ?: 0, votedAtMs = timestamp,
        )
        if (!counted) Log.i(TAG, "Vote on ${author.take(8)}…_$target not counted (no such poll here, ended, or an older vote)")
    }

    /** [authorAci] ended their poll. */
    fun applyPollEnd(end: DataMessage.PollTerminate, authorAci: String, conversationJid: String?, timestamp: Long) {
        val target = end.targetSentTimestamp ?: return
        val endedAt = minOf(timestamp, System.currentTimeMillis()) / 1000
        messageDb.endPoll("${authorAci}_$target", conversationJid, endedAt)
    }
}
