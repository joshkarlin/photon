package app.photon.data.repository

import app.photon.data.model.Message
import app.photon.data.model.MessageStatus
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MessagesFlowTest {

    private fun message(id: String, text: String, replyTo: String? = null) = Message(
        id = id, conversationJid = "chat", senderJid = "them", timestamp = 1, contentType = "text", textBody = text,
        mediaUrl = null, mediaMime = null, mediaSize = null, thumbnailPath = null, stickerPackId = null,
        replyToId = replyTo, editVersion = 0, isFromMe = false, status = MessageStatus.READ,
    )

    /** Collects [messagesFlow] into a channel, so each refresh can be awaited in turn. */
    private fun collecting(
        load: () -> List<Message>,
        lookupReply: (String) -> Message?,
        test: suspend (changes: MutableSharedFlow<Unit>, next: suspend () -> List<Message>) -> Unit,
    ) = runBlocking {
        val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
        val seen = Channel<List<Message>>(Channel.UNLIMITED)
        val job = launch { messagesFlow(changes, load, { emptyMap() }, lookupReply).collect { seen.send(it) } }
        try {
            test(changes) { withTimeout(5_000) { seen.receive() } }
        } finally {
            job.cancel()
        }
    }

    /** A disappeared or deleted message's text used to stay in the quotes that showed it. */
    @Test
    fun aQuoteFollowsTheQuotedMessageAsItChangesAndGoes() {
        var quoted: Message? = message("q", "the original")
        collecting(load = { listOf(message("r", "a reply", replyTo = "q")) }, lookupReply = { quoted }) { changes, next ->
            assertEquals("the original", next().single().replyToPreview?.textBody)

            quoted = message("q", "edited")
            changes.emit(Unit)
            assertEquals("edited", next().single().replyToPreview?.textBody)

            quoted = null
            changes.emit(Unit)
            assertNull(next().single().replyToPreview)
        }
    }

    @Test
    fun aReadErrorKeepsTheFlowAliveForTheNextChange() {
        var fail = false
        var text = "hello"
        collecting(load = { if (fail) error("database is locked") else listOf(message("a", text)) }, lookupReply = { null }) { changes, next ->
            assertEquals("hello", next().single().textBody)

            fail = true
            changes.emit(Unit)
            fail = false
            text = "hello again"
            changes.emit(Unit)
            assertEquals("hello again", next().single().textBody)
        }
    }
}
