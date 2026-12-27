package app.photon.signal

import app.photon.data.model.TextStyleRange
import okio.ByteString
import okio.utf8Size
import org.whispersystems.signalservice.internal.push.AttachmentPointer
import org.whispersystems.signalservice.internal.push.Content
import org.whispersystems.signalservice.internal.push.DataMessage

// A Signal message holds at most 2,048 bytes of text. A longer one carries
// the start of it, and the whole as an attachment.

/** The most text a message carries itself, in bytes of UTF-8. The library refuses to send more. */
internal const val MAX_BODY_BYTES = 2048

/** The most of a long text that's read, as Signal-Android's own limit. */
internal const val MAX_LONG_TEXT_BYTES = 64 * 1024

/**
 * What it takes to fetch the whole text of the message in [received], or null
 * when its body is all there is: its attachment, and the body ranges as they
 * came, since those count along the whole text. It's kept with the row until
 * the text is in. Read before the mentions' names are written in, which
 * changes the ranges.
 */
internal fun longTextOf(received: Content): ByteString? {
    val sent = received.syncMessage?.sent
    val data = received.dataMessage ?: received.editMessage?.dataMessage ?: sent?.message ?: sent?.editMessage?.dataMessage ?: return null
    if (data.isViewOnce == true || data.body.isNullOrBlank()) return null
    val attachment = data.attachments.firstOrNull { it.contentType == LONG_TEXT_MIME } ?: return null
    return DataMessage(attachments = listOf(attachment), bodyRanges = data.bodyRanges).encodeByteString()
}

/** A long text still to fetch ([longTextOf]), read back. */
internal class PendingLongText(stored: ByteArray) {
    private val data = DataMessage.ADAPTER.decode(stored)
    val attachment: AttachmentPointer? = data.attachments.firstOrNull()

    /** The whole text as Photon shows it: mentions named, with its styles. */
    fun read(text: String, nameOf: (String) -> String): Pair<String, List<TextStyleRange>> {
        val whole = withMentionNames(data.copy(body = text, attachments = emptyList()), nameOf)
        return whole.body.orEmpty() to textStyles(whole)
    }
}

/** The start of [text] that fits in a message ([MAX_BODY_BYTES]), never splitting a character. */
internal fun bodyOf(text: String): String {
    if (text.utf8Size() <= MAX_BODY_BYTES) return text
    var end = 0
    var bytes = 0
    while (end < text.length) {
        val codePoint = text.codePointAt(end)
        val size = when {
            codePoint < 0x80 -> 1
            codePoint < 0x800 -> 2
            codePoint < 0x10000 -> 3
            else -> 4
        }
        if (bytes + size > MAX_BODY_BYTES) break
        bytes += size
        end += Character.charCount(codePoint)
    }
    return text.substring(0, end)
}
