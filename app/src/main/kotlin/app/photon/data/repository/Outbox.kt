package app.photon.data.repository

import app.photon.data.model.BridgeEvent
import app.photon.data.model.Message
import app.photon.data.model.MessageStatus
import app.photon.data.model.string
import app.photon.service.BridgeStoppedException
import java.security.SecureRandom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * WhatsApp messages on their way to the bridge. The bridge stores a message
 * before it sends it, so from then on the chat has it, failed or not. One
 * sent while the bridge is restarting has no row yet: it's kept here, shows
 * as sending, and goes to the bridge once there is one. If none comes it
 * shows as failed, to be retried or deleted.
 *
 * Each message has its id from the start, which the bridge stores and sends
 * it under. So after a bridge that stopped mid-request, [stored] says
 * whether it had got as far as the message, and asking the next one can't
 * send it twice.
 *
 * In memory only: these go if Photon itself is stopped.
 *
 * @param running whether there's a bridge to ask
 * @param stored whether the bridge's database has a message
 * @param onChange something here changed
 */
internal class Outbox(
    private val running: StateFlow<Boolean>,
    private val stored: (id: String) -> Boolean,
    private val onChange: () -> Unit,
    private val waitMs: Long = WAIT_MS,
) {
    private class Entry(var message: Message, val request: suspend (id: String) -> BridgeEvent)

    // Oldest first. Guarded by itself.
    private val entries = LinkedHashMap<String, Entry>()

    /** Send [message] with [request], which asks the bridge to send it under its id. */
    suspend fun send(message: Message, request: suspend (id: String) -> BridgeEvent): BridgeEvent {
        val entry = Entry(message, request)
        synchronized(entries) { entries[message.id] = entry }
        onChange()
        return deliver(entry)
    }

    /** Send [id] again if it failed here; null when it isn't one of these. */
    suspend fun retry(id: String): BridgeEvent? {
        val entry = synchronized(entries) {
            entries[id]?.takeIf { it.message.status == MessageStatus.FAILED }
                ?.also { it.message = it.message.copy(status = MessageStatus.SENDING) }
        } ?: return null
        onChange()
        return deliver(entry)
    }

    /** Forget [id]; false when it isn't one of these. */
    fun delete(id: String): Boolean = remove(id).also { if (it) onChange() }

    fun clear() {
        synchronized(entries) { entries.clear() }
        onChange()
    }

    /** What's here for a chat and not in the database, newest first. */
    fun messages(conversationJid: String): List<Message> =
        synchronized(entries) { entries.values.map { it.message }.filter { it.conversationJid == conversationJid } }
            .filterNot { stored(it.id) }
            .asReversed()

    private suspend fun deliver(entry: Entry): BridgeEvent {
        val id = entry.message.id
        var finished = false
        try {
            val response = attempts(entry)
            // An error can come before the bridge stored it (a file it refused).
            finished = response.string("error") == null || stored(id)
            return response
        } catch (e: Exception) {
            finished = stored(id)
            throw e
        } finally {
            synchronized(entries) {
                if (finished) entries.remove(id) else entry.message = entry.message.copy(status = MessageStatus.FAILED)
            }
            onChange()
        }
    }

    // Asks again only when the bridge stopped without storing the message.
    // It then waits for the next one, waitMs in all.
    private suspend fun attempts(entry: Entry): BridgeEvent {
        val id = entry.message.id
        val giveUpAt = System.nanoTime() + waitMs * 1_000_000
        while (true) {
            val left = (giveUpAt - System.nanoTime()) / 1_000_000
            withTimeoutOrNull(left) { running.first { it } } ?: throw BridgeStoppedException("WhatsApp bridge not running")
            if (synchronized(entries) { id !in entries }) throw CancellationException("deleted before it was sent")
            try {
                return entry.request(id)
            } catch (e: BridgeStoppedException) {
                if (stored(id)) throw e
                // Its stdin can close a moment before it counts as stopped.
                delay(RETRY_MS)
            }
        }
    }

    private fun remove(id: String): Boolean = synchronized(entries) { entries.remove(id) != null }

    companion object {
        /** How long a message waits for a bridge: a restart takes a second or two, unless it keeps failing. */
        const val WAIT_MS = 30_000L
        private const val RETRY_MS = 200L

        private val random = SecureRandom()

        /** A new message's id, shaped as WhatsApp Web's (the bridge's `appMessageID`). */
        fun newMessageId(): String =
            "3EB0" + ByteArray(9).also(random::nextBytes).joinToString("") { "%02X".format(it) }
    }
}
