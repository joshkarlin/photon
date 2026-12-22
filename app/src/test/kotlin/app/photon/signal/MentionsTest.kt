package app.photon.signal

import okio.ByteString.Companion.toByteString
import org.junit.Test
import org.signal.core.models.ServiceId
import org.whispersystems.signalservice.internal.push.BodyRange
import org.whispersystems.signalservice.internal.push.Content
import org.whispersystems.signalservice.internal.push.DataMessage
import org.whispersystems.signalservice.internal.push.EditMessage
import org.whispersystems.signalservice.internal.push.SyncMessage
import kotlin.test.assertEquals

/** Signal's @-mentions read as names, never as the placeholder character. */
class MentionsTest {

    private val mum = "11111111-1111-4111-8111-111111111111"
    private val bob = "22222222-2222-4222-8222-222222222222"
    private val names = mapOf(mum to "Mum", bob to "Bob Smith")

    private fun mention(start: Int, aci: String, length: Int = 1) = BodyRange(start = start, length = length, mentionAci = aci)

    private fun message(body: String?, vararg ranges: BodyRange) = DataMessage(body = body, bodyRanges = ranges.toList())

    private fun named(content: Content) = withMentionNames(content) { names.getValue(it) }

    private fun body(body: String?, vararg ranges: BodyRange) = named(Content(dataMessage = message(body, *ranges))).dataMessage!!.body

    @Test
    fun everyMentionIsNamedWhateverOrderTheyComeIn() {
        assertEquals("@Mum and @Bob Smith, lunch?", body("\uFFFC and \uFFFC, lunch?", mention(0, mum), mention(6, bob)))
        assertEquals("@Mum and @Bob Smith, lunch?", body("\uFFFC and \uFFFC, lunch?", mention(6, bob), mention(0, mum)))
    }

    /** Ranges count UTF-16 units, so an emoji before a mention is two. */
    @Test
    fun anEmojiBeforeAMentionDoesntShiftIt() {
        assertEquals("🎉 @Mum!", body("🎉 \uFFFC!", mention(3, mum)))
    }

    /** Current clients send the id in binary, and a start of 0 may be left out. */
    @Test
    fun aBinaryIdIsNamed() {
        val binary = ServiceId.ACI.parseOrNull(mum)!!.toByteArray().toByteString()
        assertEquals("@Mum hi", body("\uFFFC hi", BodyRange(length = 1, mentionAciBinary = binary)))
    }

    @Test
    fun stylesAndRangesThatDontFitLeaveTheTextAlone() {
        val bold = BodyRange(start = 0, length = 2, style = BodyRange.Style.BOLD)
        assertEquals("hi", body("hi", bold))
        assertEquals("hi", body("hi", mention(5, mum), mention(1, mum, length = 9), mention(-1, mum), mention(0, mum, length = 0)))
        assertEquals("hi", body("hi", mention(1, mum, length = Int.MAX_VALUE)))
        assertEquals("@Mum", body("\uFFFC", mention(0, mum), mention(0, mum)))
        assertEquals(null, body(null, mention(0, mum)))
    }

    /** A name is longer than its placeholder, so styles after it move and ones around it grow. */
    @Test
    fun stylesKeepTheirTextWhenANameGoesIn() {
        fun bold(start: Int, length: Int) = BodyRange(start = start, length = length, style = BodyRange.Style.BOLD)
        val data = named(
            Content(dataMessage = message("a \uFFFC bc", bold(0, 1), mention(2, mum), bold(4, 2), bold(0, 6), bold(2, 1))),
        ).dataMessage!!
        assertEquals("a @Mum bc", data.body)
        assertEquals(listOf("a", "bc", "a @Mum bc", "@Mum"), textStyles(data).map { data.body!!.substring(it.start, it.end) })
    }

    @Test
    fun editsAndMessagesFromTheUsersOtherDevicesAreNamedToo() {
        val data = message("\uFFFC", mention(0, mum))
        val edit = EditMessage(targetSentTimestamp = 5, dataMessage = data)

        assertEquals("@Mum", named(Content(editMessage = edit)).editMessage!!.dataMessage!!.body)
        val sent = named(Content(syncMessage = SyncMessage(sent = SyncMessage.Sent(message = data)))).syncMessage!!.sent!!
        assertEquals("@Mum", sent.message!!.body)
        val sentEdit = named(Content(syncMessage = SyncMessage(sent = SyncMessage.Sent(editMessage = edit)))).syncMessage!!.sent!!
        assertEquals("@Mum", sentEdit.editMessage!!.dataMessage!!.body)
        assertEquals(5L, sentEdit.editMessage!!.targetSentTimestamp)
    }
}
