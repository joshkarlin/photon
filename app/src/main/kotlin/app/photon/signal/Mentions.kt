package app.photon.signal

import org.whispersystems.signalservice.internal.push.Content
import org.whispersystems.signalservice.internal.push.DataMessage

/**
 * [content] with every @-mention written out as "@Name", in a message, an
 * edit, or either sent from the user's other devices.
 *
 * Signal puts a placeholder character (U+FFFC) in the body for each mention
 * and names the person beside it, in the body ranges. The name is written in
 * as the message arrives, as the WhatsApp bridge does, so the thread, quotes
 * and notifications all read the same text.
 *
 * @param nameOf what to call the person with a service id
 */
internal fun withMentionNames(content: Content, nameOf: (String) -> String): Content {
    fun named(data: DataMessage?) = data?.let { withMentionNames(it, nameOf) }
    val sync = content.syncMessage
    val sent = sync?.sent
    return content.copy(
        dataMessage = named(content.dataMessage),
        editMessage = content.editMessage?.let { it.copy(dataMessage = named(it.dataMessage)) },
        syncMessage = if (sent == null) sync else sync.copy(
            sent = sent.copy(
                message = named(sent.message),
                editMessage = sent.editMessage?.let { it.copy(dataMessage = named(it.dataMessage)) },
            ),
        ),
    )
}

private fun withMentionNames(data: DataMessage, nameOf: (String) -> String): DataMessage {
    val body = data.body ?: return data
    val named = StringBuilder(body)
    // From the end, so the ranges still to come keep their place. Ranges are
    // in UTF-16 units, as Kotlin's strings are. One that doesn't fit the body
    // or overlaps another is left alone.
    var limit = body.length
    for (range in data.bodyRanges.sortedByDescending { it.start ?: 0 }) {
        val person = serviceIdString(range.mentionAci, range.mentionAciBinary) ?: continue
        val start = range.start ?: 0
        val length = range.length ?: 0
        if (start < 0 || length <= 0 || start > limit || length > limit - start) continue
        named.replace(start, start + length, "@${nameOf(person)}")
        limit = start
    }
    if (limit == body.length) return data
    // The ranges point into the old text, so they go with it.
    return data.copy(body = named.toString(), bodyRanges = emptyList())
}
