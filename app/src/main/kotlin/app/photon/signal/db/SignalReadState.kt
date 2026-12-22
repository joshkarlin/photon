package app.photon.signal.db

import android.content.ContentValues
import app.photon.data.db.toMessage
import app.photon.data.model.ContentTypes
import app.photon.data.model.Message
import app.photon.signal.MessageKeys
import app.photon.signal.db.SignalMessageDatabase.Companion.CONTENT_CALL
import app.photon.signal.db.SignalMessageDatabase.Companion.STATUS_DELETED
import app.photon.signal.db.SignalMessageDatabase.Companion.STATUS_READ
import app.photon.signal.db.SignalMessageDatabase.Companion.STATUS_SEEN
import app.photon.signal.db.SignalMessageDatabase.Companion.STATUS_UNREAD
import app.photon.signal.db.SignalMessageDatabase.ReadSyncResult
import app.photon.signal.db.SignalMessageDatabase.RemoteDeleteChange

// Read state of incoming rows (received → seen → read, or deleted) and the unread counts it drives.

/**
 * The user opened the conversation in Photon: clear its unread count and
 * move unread incoming rows to 'seen' (viewed here, read sync pending).
 * Call rows never sync, so they go straight to 'read'. One transaction,
 * so a message inserted concurrently is either counted and marked seen,
 * or arrives afterwards and stays unread.
 */
fun SignalMessageDatabase.markConversationSeen(jid: String, nowMs: Long = System.currentTimeMillis()) {
    val db = writableDatabase
    var changed = 0
    var started = 0
    db.beginTransaction()
    try {
        changed += db.update(
            "messages",
            ContentValues().apply { put("status", STATUS_READ) },
            "conversation_jid = ? AND is_from_me = 0 AND content_type = ? AND status IN (?, ?)",
            arrayOf(jid, CONTENT_CALL, STATUS_UNREAD, STATUS_SEEN),
        )
        changed += db.update(
            "messages",
            ContentValues().apply { put("status", STATUS_SEEN) },
            "conversation_jid = ? AND is_from_me = 0 AND status = ?",
            arrayOf(jid, STATUS_UNREAD),
        )
        changed += db.update(
            "conversations",
            ContentValues().apply { put("unread_count", 0) },
            "jid = ? AND unread_count != 0",
            arrayOf(jid),
        )
        // Seen here: disappearing messages start counting down.
        started = startIncomingClocks(db, nowMs, "conversation_jid = ?", jid)
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
    }
    // Only emit when something changed: this runs on every chat-screen
    // load, and an unconditional emission just causes a requery.
    if (changed > 0) notifyChanged()
    if (started > 0) notifyExpiryScheduled()
}

/**
 * Mark the conversation's incoming messages read up to [upToSeconds]
 * (inclusive; all of them by default), counting them off its unread count,
 * and start their disappearing clocks. A sent transcript from the primary
 * is evidence the user has seen the conversation up to the message they
 * sent, even when the corresponding sync.read arrives late or never
 * reaches this linked device; a message that arrived after it is still
 * unread. (Signal-Android's send path marks the thread read and starts its
 * timers.)
 *
 * Outgoing rows are intentionally untouched: their status is used for
 * delivery/read state and they are not part of the unread calculation.
 * Returns how many incoming rows changed.
 */
fun SignalMessageDatabase.markConversationRead(
    jid: String,
    upToSeconds: Long = Long.MAX_VALUE,
    nowMs: Long = System.currentTimeMillis(),
): Int {
    val db = writableDatabase
    val upTo = upToSeconds.toString()
    var incomingChanged = 0
    var unreadMarked = 0
    var started = 0

    db.beginTransaction()
    try {
        db.rawQuery(
            "SELECT COUNT(*), TOTAL(status = ?) FROM messages " +
                "WHERE conversation_jid = ? AND is_from_me = 0 AND status IN (?, ?) AND timestamp <= ?",
            arrayOf(STATUS_UNREAD, jid, STATUS_UNREAD, STATUS_SEEN, upTo),
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                incomingChanged = cursor.getInt(0)
                unreadMarked = cursor.getInt(1)
            }
        }
        if (incomingChanged > 0) {
            db.execSQL(
                "UPDATE messages SET status = ? " +
                    "WHERE conversation_jid = ? AND is_from_me = 0 AND status IN (?, ?) AND timestamp <= ?",
                arrayOf(STATUS_READ, jid, STATUS_UNREAD, STATUS_SEEN, upTo),
            )
        }
        val stillUnread = db.rawQuery(
            "SELECT 1 FROM messages WHERE conversation_jid = ? AND is_from_me = 0 AND status = ? LIMIT 1",
            arrayOf(jid, STATUS_UNREAD),
        ).use { it.moveToFirst() }
        if (stillUnread) {
            decrementUnread(db, mapOf(jid to unreadMarked))
        } else {
            db.execSQL("UPDATE conversations SET unread_count = 0 WHERE jid = ? AND unread_count != 0", arrayOf(jid))
        }
        started = startIncomingClocks(db, nowMs, "conversation_jid = ? AND timestamp <= ?", jid, upTo)
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
    }

    notifyChanged()
    if (started > 0) notifyExpiryScheduled()
    return incomingChanged
}

/**
 * Incoming messages the user has seen in Photon whose read state hasn't
 * been synced to our other devices yet. The status column doubles as the
 * tracker: rows move "seen" → "read" once a SyncMessage.read covering
 * them has gone out, so each message is synced at most once. Call rows
 * are excluded: their ids aren't (author, timestamp) keys, so they could
 * never be synced and would be retried on every chat open.
 */
fun SignalMessageDatabase.getUnsyncedIncomingReads(jid: String): List<String> {
    readableDatabase.rawQuery(
        "SELECT id FROM messages WHERE conversation_jid = ? AND is_from_me = 0 " +
            "AND status = ? AND content_type NOT IN (?, ?)",
        arrayOf(jid, STATUS_SEEN, CONTENT_CALL, ContentTypes.SYSTEM),
    ).use { c ->
        val ids = mutableListOf<String>()
        while (c.moveToNext()) ids.add(c.getString(0))
        return ids
    }
}

/** Mark seen rows read-synced. Rows deleted meanwhile keep their 'deleted' status. */
fun SignalMessageDatabase.markMessagesRead(ids: List<String>) {
    if (ids.isEmpty()) return
    val placeholders = ids.joinToString(",") { "?" }
    writableDatabase.execSQL(
        "UPDATE messages SET status = ? WHERE status = ? AND id IN ($placeholders)",
        arrayOf<Any?>(STATUS_READ, STATUS_SEEN, *ids.toTypedArray()),
    )
    // No notifyChanged(): incoming status isn't rendered anywhere, and
    // this runs from the chat-open markRead path — a change emission
    // here would just cause a redundant requery.
}

/**
 * Mark a message deleted-for-everyone by its "{author}_{timestampMs}"
 * prefix. Incoming remote-deletes only know author + timestamp, not the
 * "_{rand}" suffix on the stored id, so an exact-id match never hit. Blanks
 * the body/media so the shared UI renders it as "[ deleted ]", matching the
 * WhatsApp revoke behaviour. A message stored as several rows (one per
 * attachment) leaves one placeholder: its later rows go. Returns a change
 * for each conversation that lost an unread message.
 */
fun SignalMessageDatabase.markDeletedByPrefix(prefix: String): List<RemoteDeleteChange> {
    val lowerBound = "${prefix}_"
    val upperBound = "${prefix}_\uFFFF"
    val unreadRemoved = linkedMapOf<String, Int>()
    val newestRemoved = mutableMapOf<String, Long>()
    val db = writableDatabase
    val changes: List<RemoteDeleteChange>
    db.beginTransaction()
    try {
        // A deleted message that was still unread must stop counting,
        // or the badge (and its notification) outlive the message.
        db.rawQuery(
            "SELECT conversation_jid, COUNT(*), MAX(rowid) FROM messages " +
                "WHERE id >= ? AND id < ? AND is_from_me = 0 AND status = ? GROUP BY conversation_jid",
            arrayOf(lowerBound, upperBound, STATUS_UNREAD),
        ).use { c ->
            while (c.moveToNext()) {
                unreadRemoved[c.getString(0)] = c.getInt(1)
                newestRemoved[c.getString(0)] = c.getLong(2)
            }
        }
        val parts = db.rawQuery("SELECT id, conversation_jid FROM messages WHERE id >= ? AND id < ?", arrayOf(lowerBound, upperBound))
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) } }
        parts.filter { MessageKeys.isExtraPart(it.first) }.forEach { db.execSQL("DELETE FROM messages WHERE id = ?", arrayOf(it.first)) }
        db.execSQL(
            "UPDATE messages SET text_body = '', text_styles = NULL, content_type = 'text', media_url = NULL, raw_proto = NULL, status = ? " +
                "WHERE id >= ? AND id < ?",
            arrayOf(STATUS_DELETED, lowerBound, upperBound),
        )
        db.execSQL("DELETE FROM reactions WHERE message_id = ?", arrayOf(prefix))
        parts.map { it.second }.distinct().forEach { repairLastMessageId(db, it) }
        decrementUnread(db, unreadRemoved)
        changes = unreadRemoved.keys.map { jid ->
            val newer = db.rawQuery(
                "SELECT 1 FROM messages WHERE conversation_jid = ? AND is_from_me = 0 AND status = ? " +
                    "AND content_type != ? AND rowid > ? LIMIT 1",
                arrayOf(jid, STATUS_UNREAD, CONTENT_CALL, newestRemoved.getValue(jid).toString()),
            ).use { it.moveToFirst() }
            RemoteDeleteChange(jid, unreadCountOf(db, jid), newer)
        }
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
    }
    notifyChanged()
    return changes
}

/**
 * The newest unread incoming message in a conversation, the one its message
 * notification shows. Call rows are left out: missed calls have their own
 * notification.
 */
fun SignalMessageDatabase.newestUnreadMessage(conversationJid: String): Message? =
    readableDatabase.rawQuery(
        "SELECT * FROM messages WHERE conversation_jid = ? AND is_from_me = 0 AND status = ? " +
            "AND content_type != ? ORDER BY rowid DESC LIMIT 1",
        arrayOf(conversationJid, STATUS_UNREAD, CONTENT_CALL),
    ).use { if (it.moveToFirst()) it.toMessage(::signalStatus) else null }

/**
 * Apply a read sync from another linked device to the matching incoming
 * message. SyncMessage.read carries the author + timestamp, while local
 * message ids add a random suffix.
 *
 * Only rows that were actually unread decrement unread_count. Rows the
 * user already saw in Photon ('seen') just become 'read': their unread
 * was cleared when the chat was opened, so subtracting them again would
 * eat the count (and cancel the notification) of newer messages.
 */
fun SignalMessageDatabase.markIncomingReadByPrefix(
    prefix: String,
    nowMs: Long = System.currentTimeMillis(),
): ReadSyncResult {
    val lowerBound = "${prefix}_"
    val upperBound = "${prefix}_\uFFFF"
    val unreadByConversation = linkedMapOf<String, Int>()
    var matched = false
    var changed = 0
    var started = 0
    val cleared: List<String>
    val db = writableDatabase

    db.beginTransaction()
    try {
        db.rawQuery(
            """
            SELECT conversation_jid, status
              FROM messages
             WHERE id >= ? AND id < ?
               AND is_from_me = 0
            """,
            arrayOf(lowerBound, upperBound),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                matched = true
                if (cursor.getString(1) == STATUS_UNREAD) {
                    val jid = cursor.getString(0)
                    unreadByConversation[jid] = (unreadByConversation[jid] ?: 0) + 1
                }
            }
        }

        if (matched) {
            changed = db.update(
                "messages",
                ContentValues().apply { put("status", STATUS_READ) },
                "id >= ? AND id < ? AND is_from_me = 0 AND status IN (?, ?)",
                arrayOf(lowerBound, upperBound, STATUS_UNREAD, STATUS_SEEN),
            )
        }
        cleared = decrementUnread(db, unreadByConversation)
        // Read on another device: disappearing messages start counting down.
        started = startIncomingClocks(db, nowMs, "id >= ? AND id < ?", lowerBound, upperBound)
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
    }

    if (changed > 0) notifyChanged()
    if (started > 0) notifyExpiryScheduled()
    return ReadSyncResult(matched, cleared)
}
