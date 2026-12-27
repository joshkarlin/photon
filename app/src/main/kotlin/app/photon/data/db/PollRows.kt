package app.photon.data.db

import android.database.sqlite.SQLiteDatabase
import app.photon.data.model.Poll
import app.photon.data.model.PollVote
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

// Polls and their votes, kept beside their messages. The Go bridge (WhatsApp)
// and SignalMessageDatabase use the same two tables: options is a JSON array
// of names, choices one of option indexes.

/** The polls of [messageIds], as the tables key them, with their votes. */
internal fun readPolls(db: SQLiteDatabase, messageIds: List<String>): Map<String, Poll> {
    if (messageIds.isEmpty()) return emptyMap()
    val ids = messageIds.toTypedArray()
    val wanted = ids.joinToString(",") { "?" }
    val polls = db.rawQuery(
        "SELECT message_id, question, options, max_choices, hide_voters, ends_at FROM polls WHERE message_id IN ($wanted)", ids,
    ).use { c ->
        buildMap {
            while (c.moveToNext()) {
                val options = decodeList<String>(c.getString(2)) ?: continue
                // Only a hostile client sends more; laying them out would freeze the thread.
                if (options.size > MAX_OPTIONS) continue
                put(c.getString(0), Poll(c.getString(1), options, c.getInt(3), c.getInt(4) == 1, c.getLong(5)))
            }
        }
    }
    if (polls.isEmpty()) return polls
    val votes = db.rawQuery(
        "SELECT message_id, voter_jid, choices FROM poll_votes WHERE message_id IN ($wanted) ORDER BY voted_at, voter_jid", ids,
    ).use { c ->
        buildList {
            while (c.moveToNext()) {
                add(c.getString(0) to PollVote(c.getString(1), decodeList<Int>(c.getString(2)) ?: continue))
            }
        }
    }.groupBy({ it.first }, { it.second })
    return polls.mapValues { (id, poll) -> poll.copy(votes = votes[id].orEmpty()) }
}

/** The apps allow 12 options (WhatsApp) or 10 (Signal). */
private const val MAX_OPTIONS = 100

private inline fun <reified T> decodeList(json: String): List<T>? = try {
    Json.decodeFromString<List<T>>(json)
} catch (_: SerializationException) {
    null
}
