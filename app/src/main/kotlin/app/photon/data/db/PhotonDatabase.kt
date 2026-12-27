package app.photon.data.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import app.photon.data.model.ContentTypes
import app.photon.data.model.Conversation
import app.photon.data.model.Message
import app.photon.data.model.MessageStatus
import app.photon.data.model.Participant
import app.photon.data.model.Poll
import app.photon.data.model.Reaction
import app.photon.data.repository.withWhatsAppMarkup
import java.io.File

/**
 * Read-only SQLite access to the message database written by the Go bridge.
 * The Go bridge owns the schema and writes all data.
 */
class PhotonDatabase(context: Context) {
    private val dbPath = File(context.filesDir, "messages.db").absolutePath

    // Set to true the first time we successfully open the DB. Once set, we know
    // the file is supposed to exist; subsequent "missing" reads should be
    // treated as transient (e.g. file-based-encryption blocking access while
    // the phone is locked) rather than as "DB never created".
    @Volatile private var hasOpenedOnce: Boolean = false

    // One long-lived read-only handle. WAL mode lets this reader coexist with
    // the Go bridge's writer; opening per-query would re-parse the header and
    // start with a cold page cache 2-6 times per second under the polling UI.
    @Volatile private var handle: SQLiteDatabase? = null

    @Synchronized
    private fun open(): SQLiteDatabase? {
        handle?.takeIf { it.isOpen }?.let { return it }
        val file = File(dbPath)
        if (!file.exists()) {
            if (hasOpenedOnce) {
                throw IllegalStateException("messages.db not accessible (FBE-locked?)")
            }
            return null
        }
        return SQLiteDatabase.openDatabase(
            dbPath, null,
            SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING,
        ).also {
            handle = it
            hasOpenedOnce = true
        }
    }

    /**
     * Drop the cached handle. Must be called after the underlying file is
     * replaced (unlinking WhatsApp deletes messages.db) — a handle to the deleted
     * inode would otherwise keep serving the old data forever.
     */
    @Synchronized
    fun invalidate() {
        try { handle?.close() } catch (_: Exception) {}
        handle = null
        expiryColumn = false
        pollTables = false
    }

    // Whether messages has expires_at. A database the bridge hasn't migrated
    // yet (moments after an upgrade) doesn't; once it has, it always will.
    @Volatile private var expiryColumn = false

    private fun hasExpiry(db: SQLiteDatabase): Boolean {
        if (expiryColumn) return true
        return db.rawQuery("SELECT 1 FROM pragma_table_info('messages') WHERE name = 'expires_at'", null)
            .use { it.moveToFirst() }
            .also { expiryColumn = it }
    }

    /**
     * A WHERE condition (on messages aliased [table]) leaving out messages
     * whose disappearing timer has run out but which the bridge, deleting
     * them each minute, hasn't yet. Takes the current second as its argument.
     */
    private fun notExpired(db: SQLiteDatabase, table: String = "messages"): Pair<String, Array<String>> =
        if (hasExpiry(db)) {
            "($table.expires_at = 0 OR $table.expires_at > ?)" to arrayOf((System.currentTimeMillis() / 1000).toString())
        } else {
            "1" to emptyArray()
        }

    private fun <T> query(block: (SQLiteDatabase) -> T): T? {
        val db = open() ?: return null
        return try {
            block(db)
        } catch (e: SQLiteException) {
            // Stale handle (file replaced or FBE-locked) — drop it so the
            // next poll tick reopens, and let the caller's resilience layer
            // absorb this attempt.
            invalidate()
            throw e
        }
    }

    // Explicit column list for the chat hot path: messages.raw_proto holds the
    // full serialized protobuf (inline thumbnails included) and is never read
    // by the UI — SELECT * would drag those blobs through the CursorWindow on
    // every poll tick.
    private val messageColumns = "id, conversation_jid, sender_jid, timestamp, content_type, " +
        "text_body, media_url, media_mime, media_size, thumbnail_path, sticker_pack_id, " +
        "reply_to_id, edit_version, is_from_me, status"

    fun getConversations(): List<Conversation> = query { d ->
        // Only surface conversations that actually have a message. History sync
        // creates a row for every chat in WhatsApp's payload, but messages
        // outside the retention window are never inserted — leaving empty rows
        // with blank (raw-JID) names. Hiding zero-message conversations drops
        // those ghosts (existing and future) without a migration, and chats
        // whose messages have all disappeared.
        val (live, args) = notExpired(d, "m")
        d.rawQuery(
            "SELECT c.* FROM conversations c " +
                "WHERE EXISTS (SELECT 1 FROM messages m WHERE m.conversation_jid = c.jid AND $live) " +
                "ORDER BY c.last_timestamp DESC",
            args,
        ).use { it.toConversations() }
    } ?: emptyList()

    fun getConversation(jid: String): Conversation? = query { d ->
        d.rawQuery("SELECT * FROM conversations WHERE jid = ?", arrayOf(jid)).use {
            if (it.moveToFirst()) it.toConversation() else null
        }
    }

    fun getMessages(conversationJid: String, limit: Int = 50): List<Message> = query { d ->
        // Tiebreak on _rowid_ so messages sharing a wall-clock second
        // (storage is in seconds) still render in insertion order
        // instead of swapping unpredictably between polls.
        val (live, args) = notExpired(d)
        d.rawQuery(
            "SELECT $messageColumns FROM messages WHERE conversation_jid = ? AND $live " +
                "ORDER BY timestamp DESC, _rowid_ DESC LIMIT ?",
            arrayOf(conversationJid, *args, limit.toString()),
        ).use { it.toMessages(::whatsAppStatus).map { msg -> msg.withWhatsAppMarkup() } }
    } ?: emptyList()

    fun getMessage(id: String): Message? = query { d ->
        val (live, args) = notExpired(d)
        d.rawQuery("SELECT $messageColumns FROM messages WHERE id = ? AND $live", arrayOf(id, *args)).use {
            if (it.moveToFirst()) it.toMessage(::whatsAppStatus).withWhatsAppMarkup() else null
        }
    }

    fun getReactions(messageIds: List<String>): Map<String, List<Reaction>> {
        if (messageIds.isEmpty()) return emptyMap()
        return query { d ->
            val placeholders = messageIds.joinToString(",") { "?" }
            d.rawQuery(
                "SELECT * FROM reactions WHERE message_id IN ($placeholders)",
                messageIds.toTypedArray(),
            ).use { c ->
                val result = mutableMapOf<String, MutableList<Reaction>>()
                while (c.moveToNext()) {
                    val r = c.toReaction()
                    result.getOrPut(r.messageId) { mutableListOf() }.add(r)
                }
                result
            }
        } ?: emptyMap()
    }

    // As [expiryColumn], for the polls and poll_votes tables.
    @Volatile private var pollTables = false

    private fun hasPolls(db: SQLiteDatabase): Boolean {
        if (pollTables) return true
        return db.rawQuery("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name IN ('polls', 'poll_votes')", null)
            .use { it.moveToFirst() && it.getInt(0) == 2 }
            .also { pollTables = it }
    }

    /** The polls among [messageIds], with the votes seen on each. */
    fun getPolls(messageIds: List<String>): Map<String, Poll> =
        query { d -> if (hasPolls(d)) readPolls(d, messageIds) else emptyMap() } ?: emptyMap()

    /**
     * Everyone other than the user who has a message stored in the
     * conversation. The chat's own lines (timer changes) have no sender.
     */
    fun getMessageSenders(conversationJid: String): List<String> = query { d ->
        d.rawQuery(
            "SELECT DISTINCT sender_jid FROM messages WHERE conversation_jid = ? AND is_from_me = 0 AND content_type <> ?",
            arrayOf(conversationJid, ContentTypes.SYSTEM),
        ).use { c -> buildList { while (c.moveToNext()) c.getString(0)?.let(::add) } }
    } ?: emptyList()

    fun getParticipants(conversationJid: String): List<Participant> = query { d ->
        d.rawQuery(
            "SELECT * FROM participants WHERE conversation_jid = ?",
            arrayOf(conversationJid),
        ).use { it.toParticipants() }
    } ?: emptyList()
}

/**
 * A WhatsApp row's [MessageStatus]. The bridge stores an incoming message as
 * "sent" until it's read ("read"), and a revoked message, either way, as
 * "deleted".
 */
internal fun whatsAppStatus(stored: String, isFromMe: Boolean): MessageStatus = when {
    isFromMe -> MessageStatus.outgoing(stored)
    stored == "read" -> MessageStatus.READ
    stored == "deleted" -> MessageStatus.DELETED
    else -> MessageStatus.UNREAD
}
