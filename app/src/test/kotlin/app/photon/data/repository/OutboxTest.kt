package app.photon.data.repository

import app.photon.data.model.BridgeEvent
import app.photon.data.model.Message
import app.photon.data.model.MessageStatus
import app.photon.service.BridgeStoppedException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A WhatsApp message sent while the bridge restarts: it waits, and is never lost or sent twice. */
class OutboxTest {

    private val chat = "a@s.whatsapp.net"
    private val running = MutableStateFlow(true)
    private val stored = mutableSetOf<String>()
    private val asked = mutableListOf<String>()
    private val ok = BridgeEvent(type = "send_message_response")

    private fun outbox(waitMs: Long = 10_000) = Outbox(running, stored::contains, onChange = {}, waitMs)

    private fun message(text: String = "hi") = Message(
        id = Outbox.newMessageId(), conversationJid = chat, senderJid = "me", timestamp = 1, contentType = "text",
        textBody = text, mediaUrl = null, mediaMime = null, mediaSize = null, thumbnailPath = null, stickerPackId = null,
        replyToId = null, editVersion = 0, isFromMe = true, status = MessageStatus.SENDING,
    )

    private fun shown(outbox: Outbox): List<Pair<String?, MessageStatus>> =
        outbox.messages(chat).map { it.textBody to it.status }

    private fun one(text: String, status: MessageStatus): List<Pair<String?, MessageStatus>> = listOf(text to status)

    @Test
    fun aMessageShowsUntilTheBridgeStoresIt() = runBlocking {
        val outbox = outbox()
        val hi = message()
        outbox.send(hi) { id ->
            assertEquals(one("hi", MessageStatus.SENDING), shown(outbox))
            assertEquals(emptyList(), outbox.messages("b@s.whatsapp.net"))
            stored += id
            assertEquals(emptyList(), shown(outbox))
            ok
        }
        assertEquals(setOf(hi.id), stored)
        stored.clear()
        assertEquals(emptyList(), shown(outbox))
    }

    @Test
    fun oneSentWhileTheBridgeIsDownGoesWhenItsBack() = runBlocking {
        val outbox = outbox()
        running.value = false
        val sending = async { outbox.send(message()) { asked += it; ok } }
        yield()
        assertEquals(one("hi", MessageStatus.SENDING), shown(outbox))
        assertEquals(emptyList(), asked)

        running.value = true
        withTimeout(5_000) { sending.await() }

        assertEquals(1, asked.size)
        assertEquals(emptyList(), shown(outbox))
    }

    /** The bridge stopped before it read the request: the next one gets it, under the same id. */
    @Test
    fun oneTheBridgeNeverStoredIsAskedForAgain() = runBlocking {
        outbox().send(message()) {
            asked += it
            if (asked.size == 1) throw BridgeStoppedException("WhatsApp bridge stopped")
            ok
        }
        assertEquals(2, asked.size)
        assertEquals(1, asked.toSet().size)
    }

    /** The bridge stopped mid-send: its own row, marked failed, is the one to retry. */
    @Test
    fun oneTheBridgeStoredIsntAskedForAgain() = runBlocking {
        val outbox = outbox()
        assertFailsWith<BridgeStoppedException> {
            outbox.send(message()) {
                asked += it
                stored += it
                throw BridgeStoppedException("WhatsApp bridge stopped")
            }
        }
        assertEquals(1, asked.size)
        stored.clear()
        assertEquals(emptyList(), shown(outbox))
    }

    @Test
    fun oneThatWaitedInVainFailsAndCanBeRetried() = runBlocking {
        val outbox = outbox(waitMs = 50)
        running.value = false
        val hi = message()
        assertFailsWith<BridgeStoppedException> { outbox.send(hi) { asked += it; ok } }
        assertEquals(one("hi", MessageStatus.FAILED), shown(outbox))

        running.value = true
        assertEquals(ok, outbox.retry(hi.id))

        assertEquals(listOf(hi.id), asked)
        assertEquals(emptyList(), shown(outbox))
        assertNull(outbox.retry(hi.id))
    }

    /** A refusal before the bridge stored anything keeps the message; one it stored is the bridge's to show. */
    @Test
    fun anErrorKeepsOnlyWhatTheBridgeDidntStore() = runBlocking {
        val outbox = outbox()
        val error = BridgeEvent(type = "send_media_response", payload = JsonObject(mapOf("error" to JsonPrimitive("refused"))))
        outbox.send(message("refused")) { error }
        outbox.send(message("offline")) { stored += it; error }
        stored.clear()
        assertEquals(one("refused", MessageStatus.FAILED), shown(outbox))
    }

    @Test
    fun oneDeletedWhileItWaitsIsNeverSent() = runBlocking {
        val outbox = outbox()
        running.value = false
        val hi = message()
        val sending = async { runCatching { outbox.send(hi) { asked += it; ok } } }
        yield()
        assertTrue(outbox.delete(hi.id))
        assertFalse(outbox.delete(hi.id))
        running.value = true
        withTimeout(5_000) { sending.await() }
        assertEquals(emptyList(), asked)
        assertEquals(emptyList(), shown(outbox))
    }

    /** An unlink: a waiting message mustn't go out from the next account. */
    @Test
    fun clearingDropsWhatWaits() = runBlocking {
        val outbox = outbox()
        running.value = false
        val sending = async { runCatching { outbox.send(message()) { asked += it; ok } } }
        yield()
        outbox.clear()
        running.value = true
        withTimeout(5_000) { sending.await() }
        assertEquals(emptyList(), asked)
    }

    @Test
    fun idsAreShapedAsTheBridgeTakesThem() {
        val ids = List(20) { Outbox.newMessageId() }
        assertTrue(ids.all { Regex("3EB0[0-9A-F]{18}").matches(it) }, ids.toString())
        assertNotEquals(ids[0], ids[1])
    }
}
