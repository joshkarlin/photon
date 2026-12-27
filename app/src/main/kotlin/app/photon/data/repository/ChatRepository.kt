package app.photon.data.repository

import app.photon.data.db.PhotonDatabase
import app.photon.data.model.ContentTypes
import app.photon.data.model.Conversation
import app.photon.data.model.GeoPoint
import app.photon.data.model.Message
import app.photon.data.model.MessageStatus
import app.photon.data.model.BridgeEvent
import app.photon.data.model.geoUri
import app.photon.data.names.LocalContacts
import app.photon.service.BridgeClient
import app.photon.signal.receiver.contentTypeForMime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext

// Go bridge events that mean rendered data changed. The bridge broadcasts
// after each DB write, so these replace the old 500ms poll.
private val REFRESH_EVENTS = setOf(
    "new_message", "message_updated", "conversation_updated", "receipt", "read_self",
    "messages_removed", "call_ended", "call_missed", "names_changed",
    "history_sync_progress", "history_sync_complete", "connection_state",
)

/**
 * WhatsApp chats and messages, read from the bridge's database. Names are
 * resolved as they're read ([WhatsAppNames]): the LP3 contact over what the
 * bridge stored, so a change on either side shows on the next refresh.
 */
class ChatRepository(
    private val db: PhotonDatabase,
    private val bridge: BridgeClient,
    scope: CoroutineScope,
    localContacts: LocalContacts,
) {
    val names = WhatsAppNames(localContacts::nameFor)

    // Self-nudge after our own request-based mutations (markRead, reactions):
    // not every bridge request handler broadcasts an event, and the request's
    // response doesn't flow through bridge.events.
    private val localChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val outbox = Outbox(bridge.isConnected, stored = { db.getMessage(it) != null }, onChange = ::nudge)

    private val changes: Flow<Unit> = merge(
        bridge.events.filter { it.type in REFRESH_EVENTS }.map { },
        // Events emitted while the bridge was down are gone — re-query
        // on every reconnect.
        bridge.isConnected.drop(1).filter { it }.map { },
        localChanges,
    )

    // What names depend on: the bridge's rows, and the LP3 address book.
    private val nameChanges: Flow<Unit> = merge(changes, localContacts.changes)

    val conversations: StateFlow<List<Conversation>?> =
        conversationsFlow(scope, "ChatRepository", nameChanges) { db.getConversations().map(names::resolve) }

    fun messages(conversationJid: String, limit: Int = 50): Flow<List<Message>> =
        messagesFlow(
            changes = changes,
            load = { outbox.messages(conversationJid) + db.getMessages(conversationJid, limit) },
            loadReactions = { db.getReactions(it) },
            lookupReply = { db.getMessage(it) },
            loadPolls = { db.getPolls(it) },
        )

    /** The conversation, its name resolved. */
    fun getConversation(jid: String): Conversation? = db.getConversation(jid)?.let(names::resolve)

    /** The conversation row as the bridge stored it (name unresolved), for notifications. */
    fun storedConversation(jid: String): Conversation? = db.getConversation(jid)

    // Group sender names, re-read on every refresh signal. Can't ride the
    // conversations StateFlow: participant-name changes don't alter the
    // Conversation rows, so its distinctUntilChanged swallows them. This flow
    // dedupes on the name map itself, so names show as soon as they resolve
    // (e.g. after resolve_participants runs on group open). LocalContacts'
    // changes emit at once, so this reads on subscription too.
    fun participantNames(jid: String): Flow<Map<String, String>> =
        nameChanges
            .map {
                withContext(Dispatchers.IO) {
                    names.participantNames(db.getParticipants(jid), db.getMessageSenders(jid))
                }
            }
            .distinctUntilChanged()

    private fun nudge() {
        localChanges.tryEmit(Unit)
    }

    suspend fun sendMessage(jid: String, text: String, replyToId: String? = null): BridgeEvent {
        val message = outgoing(jid, "text", text, replyToId)
        return outbox.send(message) { id -> bridge.sendMessage(jid, text, replyToId, id) }.also { nudge() }
    }

    suspend fun retryMessage(messageId: String): BridgeEvent {
        return (outbox.retry(messageId) ?: bridge.retryMessage(messageId)).also { nudge() }
    }

    suspend fun deleteMessage(jid: String, messageId: String, forEveryone: Boolean): BridgeEvent {
        // One that never reached the bridge isn't in its database either.
        if (outbox.delete(messageId)) return BridgeEvent(type = "delete_message_response")
        return bridge.deleteMessage(jid, messageId, forEveryone).also { nudge() }
    }

    /** Forget messages still on their way to the bridge: the account was unlinked. */
    fun clearOutbox() = outbox.clear()

    suspend fun sendMedia(
        jid: String,
        filePath: String,
        mimeType: String,
        caption: String?,
        replyToId: String?,
        fileName: String? = null,
    ): BridgeEvent {
        val contentType = contentTypeForMime(mimeType)
        val message = outgoing(jid, contentType, if (contentType == "document") fileName else caption, replyToId)
            .copy(mediaUrl = filePath, mediaMime = mimeType)
        return outbox.send(message) { id ->
            bridge.sendMedia(jid, filePath, mimeType, caption, replyToId, fileName, id)
        }.also { nudge() }
    }

    /** Send the favourite sticker [stickerId], whose image is at [path]. */
    suspend fun sendSticker(jid: String, stickerId: String, path: String?, replyToId: String?): BridgeEvent {
        val message = outgoing(jid, "sticker", null, replyToId).copy(mediaUrl = path, mediaMime = "image/webp")
        return outbox.send(message) { id -> bridge.sendSticker(jid, stickerId, replyToId, id) }.also { nudge() }
    }

    /** Share a point as a pin. */
    suspend fun sendLocation(jid: String, point: GeoPoint, replyToId: String?): BridgeEvent {
        val message = outgoing(jid, ContentTypes.LOCATION, null, replyToId).copy(mediaUrl = geoUri(point))
        return outbox.send(message) { id -> bridge.sendLocation(jid, point, replyToId, id) }.also { nudge() }
    }

    /** A message of the user's as it shows until the bridge stores it. */
    private fun outgoing(jid: String, contentType: String, text: String?, replyToId: String?) = Message(
        id = Outbox.newMessageId(),
        conversationJid = jid,
        senderJid = "me",
        timestamp = System.currentTimeMillis() / 1000,
        contentType = contentType,
        textBody = text?.takeIf { it.isNotBlank() },
        mediaUrl = null,
        mediaMime = null,
        mediaSize = null,
        thumbnailPath = null,
        stickerPackId = null,
        replyToId = replyToId,
        editVersion = 0,
        isFromMe = true,
        status = MessageStatus.SENDING,
    )

    suspend fun sendReaction(jid: String, messageId: String, senderJid: String, emoji: String): BridgeEvent {
        return bridge.sendReaction(jid, messageId, senderJid, emoji).also { nudge() }
    }

    suspend fun editMessage(jid: String, messageId: String, text: String): BridgeEvent {
        return bridge.editMessage(jid, messageId, text).also { nudge() }
    }

    suspend fun votePoll(jid: String, messageId: String, choices: List<Int>): BridgeEvent {
        return bridge.votePoll(jid, messageId, choices).also { nudge() }
    }

    suspend fun markRead(jid: String, messageIds: List<String>): BridgeEvent {
        return bridge.markRead(jid, messageIds).also { nudge() }
    }

    // Backfill group participant display names from the contact store. The
    // bridge broadcasts conversation_updated when anything changes, which
    // refreshes the conversations flow (and thus participant names) on its own.
    suspend fun resolveParticipants(jid: String): BridgeEvent {
        return bridge.resolveParticipants(jid)
    }
}
