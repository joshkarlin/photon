package app.photon.signal.receiver

import app.photon.data.model.MessageStatus
import app.photon.data.model.OWN_VOTER
import app.photon.data.model.PollVote
import app.photon.data.model.TextStyleKind
import app.photon.data.model.TextStyleRange
import app.photon.signal.LONG_TEXT_MIME
import app.photon.signal.db.getConversation
import app.photon.signal.db.getMessages
import app.photon.signal.db.getPolls
import app.photon.signal.db.insertMessage
import app.photon.signal.db.markDeletedByPrefix
import app.photon.signal.db.pendingLongTexts
import app.photon.signal.db.updateContactProfileName
import app.photon.signal.longTextOf
import app.photon.signal.withMentionNames
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.signal.core.models.ServiceId
import org.whispersystems.signalservice.internal.push.AttachmentPointer
import org.whispersystems.signalservice.internal.push.BodyRange
import org.whispersystems.signalservice.internal.push.Content
import org.whispersystems.signalservice.internal.push.DataMessage
import org.whispersystems.signalservice.internal.push.EditMessage
import org.whispersystems.signalservice.internal.push.ReceiptMessage
import org.whispersystems.signalservice.internal.push.SyncMessage
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** Polls and their votes, and messages too long to come whole. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class PollsAndLongTextsTest {

    private val local = "00000000-0000-4000-8000-00000000000a"
    private val alice = "00000000-0000-4000-8000-00000000a11c"
    private val bob = "00000000-0000-4000-8000-000000000b0b"
    private var now = System.currentTimeMillis() - 60_000

    private lateinit var fx: ReceiverFixture
    private lateinit var h: Handlers

    @Before
    fun setUp() {
        fx = ReceiverFixture(local)
        h = Handlers(fx) { now }
        fx.db.updateContactProfileName(bob, "Bob")
    }

    @After
    fun tearDown() = fx.close()

    /** [content] as the envelope processor hands it on, at a fresh timestamp. */
    private fun receive(data: DataMessage, from: String = alice): Long {
        val content = Content(dataMessage = data.copy(timestamp = ++now))
        h.data.processDataMessage(withMentionNames(content, fx.names::mention).dataMessage!!, h.from(from), longText = longTextOf(content))
        return now
    }

    private fun only(jid: String = alice) = fx.db.getMessages(jid).single()
    private fun poll() = only().let { fx.db.getPolls(listOf(it.id))[it.id] }

    // ── Polls ──

    private fun sendPoll(multiple: Boolean = false) = receive(
        DataMessage(pollCreate = DataMessage.PollCreate(question = "Where?", allowMultiple = multiple, options = listOf("Pizza", "Thai"))),
    )

    private fun vote(poll: Long, count: Int, vararg options: Int) = DataMessage(
        timestamp = ++now,
        pollVote = DataMessage.PollVote(
            targetAuthorAciBinary = ServiceId.ACI.parseOrNull(alice)!!.toByteString(), targetSentTimestamp = poll,
            optionIndexes = options.toList(), voteCount = count,
        ),
    )

    @Test
    fun aPollCollectsVotesByWhoeverVotedLast() {
        val ts = sendPoll()
        assertEquals("Poll: Where?\n• Pizza\n• Thai", only().textBody)
        assertEquals(1, poll()?.maxChoices)

        receive(vote(ts, 1, 0))
        receive(vote(ts, 2, 1))
        receive(vote(ts, 1, 0)) // redelivered

        assertEquals(listOf(PollVote(alice, listOf(1))), poll()?.votes)
        assertEquals(1, fx.db.getConversation(alice)?.unreadCount, "a vote isn't a message")
    }

    /** From the phone: the user's own vote, which marks nothing read. */
    @Test
    fun aVoteMadeOnThePhoneIsTheUsers() {
        val ts = sendPoll()

        h.sync.processSyncMessage(
            SyncMessage(sent = SyncMessage.Sent(destinationServiceId = alice, message = vote(ts, 1, 0))), h.from(local),
        )

        assertEquals(listOf(PollVote(OWN_VOTER, listOf(0))), poll()?.votes)
        assertEquals(MessageStatus.UNREAD, only().status)
    }

    @Test
    fun votesThePollDoesntTakeAreIgnored() {
        val ts = sendPoll()
        receive(vote(ts, 1, 0, 1)) // two of one
        receive(vote(ts, 1, 7)) // no such option
        receive(vote(ts, 1, 0), from = bob) // not in this chat
        assertEquals(emptyList(), poll()?.votes)

        receive(DataMessage(pollTerminate = DataMessage.PollTerminate(targetSentTimestamp = ts)))
        receive(vote(ts, 1, 0))
        assertEquals(emptyList(), poll()?.votes)
        assertEquals(true, poll()?.hasEnded())
    }

    @Test
    fun aDeletedPollTakesItsVotesWithIt() {
        val ts = sendPoll()
        receive(vote(ts, 1, 0))
        fx.db.markDeletedByPrefix("${alice}_$ts")
        for (table in listOf("polls", "poll_votes")) {
            assertEquals(0, fx.db.readableDatabase.rawQuery("SELECT COUNT(*) FROM $table", null).use { it.moveToFirst(); it.getInt(0) })
        }
    }

    // ── Long messages ──

    private fun long(body: String, ranges: List<BodyRange> = emptyList()) = DataMessage(
        body = body, bodyRanges = ranges,
        attachments = listOf(AttachmentPointer(cdnKey = "k", contentType = LONG_TEXT_MIME, key = ByteArray(64).toByteString(), size = 10)),
    )

    @Test
    fun aLongMessageShowsItsStartThenTheWholeOfIt() {
        // The whole text has a mention past where the body stops.
        val whole = "Once upon a time \uFFFC lived happily"
        val ranges = listOf(
            BodyRange(start = 17, length = 1, mentionAci = bob),
            BodyRange(start = 0, length = 4, style = BodyRange.Style.BOLD),
        )
        receive(long("Once upon", ranges))
        assertEquals("Once upon", only().textBody)
        assertEquals(1, fx.db.pendingLongTexts().size)

        fx.longText = LongTexts.Download.Done(whole.encodeToByteArray())
        fx.longTexts.fetch() // as after the next connect

        assertEquals("Once upon a time @Bob lived happily", only().textBody)
        assertEquals(listOf(TextStyleRange(TextStyleKind.BOLD, 0, 4)), only().textStyles)
        assertEquals(emptyList(), fx.db.pendingLongTexts())
        assertEquals(1, fx.db.getConversation(alice)?.unreadCount)
    }

    @Test
    fun aLongMessageThatsGoneSaysItsCutShort() {
        fx.longText = LongTexts.Download.Gone
        receive(long("Once upon"))
        assertEquals("Once upon…", only().textBody)
        assertEquals(emptyList(), fx.db.pendingLongTexts())
    }

    @Test
    fun aLongEditIsFetchedAndAShortOneStopsTheFetch() {
        val ts = receive(DataMessage(body = "short"))
        fun edit(data: DataMessage) {
            val content = Content(editMessage = EditMessage(targetSentTimestamp = ts, dataMessage = data.copy(timestamp = ++now)))
            h.data.processEditMessage(content.editMessage!!, h.from(alice), longTextOf(content))
        }
        edit(long("Once upon"))
        assertEquals(1, fx.db.pendingLongTexts().size)

        fx.longText = LongTexts.Download.Done("Once upon a time".encodeToByteArray())
        edit(long("Once upon"))
        assertEquals("Once upon a time", only().textBody)

        fx.longText = LongTexts.Download.Failed
        edit(long("Once upon"))
        edit(DataMessage(body = "never mind"))
        assertEquals("never mind", only().textBody)
        assertEquals(emptyList(), fx.db.pendingLongTexts())
    }

    // ── Receipts for an edited message ──

    @Test
    fun aReceiptForAnEditCountsForItsMessage() {
        fx.db.insertMessage(
            id = "${local}_1000_r", conversationJid = alice, senderJid = local, timestamp = 1, contentType = "text",
            textBody = "typo", isFromMe = true, status = "sent",
        )
        assertEquals(true, h.remoteEdits.applyEdit(local, 1000, DataMessage(body = "fixed", timestamp = 2000), alice, notify = false))

        Receipts(fx.credentials, fx.db).processReceipt(
            ReceiptMessage(type = ReceiptMessage.Type.READ, timestamp = listOf(2000)), h.from(alice),
        )

        assertNotNull(only().takeIf { it.textBody == "fixed" })
        assertEquals(MessageStatus.READ, only().status)
    }
}
