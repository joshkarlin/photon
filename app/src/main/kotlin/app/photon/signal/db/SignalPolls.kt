package app.photon.signal.db

import android.database.sqlite.SQLiteDatabase
import app.photon.data.db.readPolls
import app.photon.data.model.OWN_VOTER
import app.photon.data.model.Poll
import app.photon.signal.MessageKeys
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

// Polls and their votes, beside the text row that shows the poll and keyed,
// like reactions, by its "{author}_{timestampMs}" prefix. The same tables as
// the WhatsApp bridge's (PollRows.kt), plus vote_count: a voter numbers their
// votes on a poll, and the highest is their vote.

internal fun createPollTables(db: SQLiteDatabase) {
    db.execSQL("""
        CREATE TABLE IF NOT EXISTS polls (
            message_id  TEXT PRIMARY KEY,
            question    TEXT NOT NULL,
            options     TEXT NOT NULL,
            max_choices INTEGER NOT NULL,
            hide_voters INTEGER NOT NULL DEFAULT 0,
            ends_at     INTEGER NOT NULL DEFAULT 0
        )
    """)
    db.execSQL("""
        CREATE TABLE IF NOT EXISTS poll_votes (
            message_id TEXT NOT NULL,
            voter_jid  TEXT NOT NULL,
            choices    TEXT NOT NULL,
            voted_at   INTEGER NOT NULL,
            vote_count INTEGER NOT NULL,
            PRIMARY KEY (message_id, voter_jid)
        )
    """)
}

/** Keep the [poll] sent as the message keyed [prefix], in the transaction that stores its row. */
internal fun insertPoll(db: SQLiteDatabase, prefix: String, poll: Poll) {
    db.execSQL(
        "INSERT OR IGNORE INTO polls (message_id, question, options, max_choices, hide_voters, ends_at) VALUES (?, ?, ?, ?, ?, ?)",
        arrayOf<Any?>(
            prefix, poll.question, Json.encodeToString(poll.options), poll.maxChoices,
            if (poll.hideVoters) 1 else 0, poll.endsAt,
        ),
    )
}

/** The polls among [messageIds], by message id. */
fun SignalMessageDatabase.getPolls(messageIds: List<String>): Map<String, Poll> =
    MessageKeys.remapByPrefix(messageIds, readPolls(readableDatabase, messageIds.map { MessageKeys.prefixOf(it) }.distinct()))

/** The number of the user's last vote on the poll keyed [prefix], or 0. */
fun SignalMessageDatabase.ownVoteCount(prefix: String): Int =
    readableDatabase.rawQuery("SELECT vote_count FROM poll_votes WHERE message_id = ? AND voter_jid = ?", arrayOf(prefix, OWN_VOTER))
        .use { if (it.moveToFirst()) it.getInt(0) else 0 }

/**
 * Whether the poll keyed [prefix] is in [conversationJid] (null: whichever
 * chat, for what the user's own devices say).
 */
private fun pollIn(db: SQLiteDatabase, prefix: String, conversationJid: String?): Boolean =
    db.rawQuery(
        "SELECT conversation_jid FROM messages WHERE id >= ? AND id < ? LIMIT 1", arrayOf("${prefix}_", "${prefix}_\uFFFF"),
    ).use { it.moveToFirst() && (conversationJid == null || it.getString(0) == conversationJid) }

/**
 * [voter]'s vote number [count] on the poll keyed [prefix], for the options
 * at [choices] (none withdraws it). Ignored, returning false, when the poll
 * isn't in [conversationJid], has ended or doesn't take that vote, or when a
 * vote as late is stored.
 */
fun SignalMessageDatabase.recordPollVote(
    prefix: String,
    conversationJid: String?,
    voter: String,
    choices: Collection<Int>,
    count: Int,
    votedAtMs: Long,
): Boolean {
    val db = writableDatabase
    val poll = readPolls(db, listOf(prefix))[prefix] ?: return false
    val picked = choices.distinct().sorted()
    if (!pollIn(db, prefix, conversationJid) || poll.hasEnded() || picked.any { it !in poll.options.indices }) return false
    if (poll.maxChoices > 0 && picked.size > poll.maxChoices) return false
    db.beginTransaction()
    try {
        val stored = db.rawQuery("SELECT vote_count FROM poll_votes WHERE message_id = ? AND voter_jid = ?", arrayOf(prefix, voter))
            .use { if (it.moveToFirst()) it.getInt(0) else -1 }
        if (count <= stored) return false
        db.execSQL(
            "INSERT OR REPLACE INTO poll_votes (message_id, voter_jid, choices, voted_at, vote_count) VALUES (?, ?, ?, ?, ?)",
            arrayOf<Any?>(prefix, voter, Json.encodeToString(picked), votedAtMs, count),
        )
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
    }
    notifyChanged()
    return true
}

/** The person who sent the poll keyed [prefix] ended it at [endedAtSeconds]. */
fun SignalMessageDatabase.endPoll(prefix: String, conversationJid: String?, endedAtSeconds: Long) {
    val db = writableDatabase
    if (!pollIn(db, prefix, conversationJid)) return
    db.execSQL("UPDATE polls SET ends_at = ? WHERE message_id = ? AND ends_at = 0", arrayOf<Any?>(endedAtSeconds, prefix))
    notifyChanged()
}

/** What's kept beside messages, by their prefix. */
private val ATTACHED_TABLES = listOf("reactions", "polls", "poll_votes")

/** Delete what's kept beside the messages keyed [prefixes], which are gone. */
internal fun dropAttached(db: SQLiteDatabase, prefixes: Collection<String>) {
    for (chunk in prefixes.chunked(500)) {
        val wanted = chunk.joinToString(",") { "?" }
        for (table in ATTACHED_TABLES) db.execSQL("DELETE FROM $table WHERE message_id IN ($wanted)", chunk.toTypedArray())
    }
}

internal fun dropAttached(db: SQLiteDatabase, prefix: String) = dropAttached(db, listOf(prefix))
