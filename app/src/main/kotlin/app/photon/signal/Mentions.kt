package app.photon.signal

import app.photon.data.model.TextStyleKind
import app.photon.data.model.TextStyleRange
import org.whispersystems.signalservice.internal.push.BodyRange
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
    var styles = data.bodyRanges.filter { it.style != null }
    // From the end, so the ranges still to come keep their place. Ranges are
    // in UTF-16 units, as Kotlin's strings are. One that doesn't fit the body
    // or overlaps another is left alone.
    var limit = body.length
    for (range in data.bodyRanges.sortedByDescending { it.start ?: 0 }) {
        val person = serviceIdString(range.mentionAci, range.mentionAciBinary) ?: continue
        val start = range.start ?: 0
        val length = range.length ?: 0
        if (start < 0 || length <= 0 || start > limit || length > limit - start) continue
        val name = "@${nameOf(person)}"
        named.replace(start, start + length, name)
        styles = styles.map { it.afterReplacing(start, start + length, name.length) }
        limit = start
    }
    if (limit == body.length) return data
    return data.copy(body = named.toString(), bodyRanges = styles)
}

/** A style's range once the text from [from] up to [to] has become [newLength] long; one touching it covers all of it. */
private fun BodyRange.afterReplacing(from: Int, to: Int, newLength: Int): BodyRange {
    val styleStart = start ?: 0
    // Long, as a sender can claim any length.
    val styleEnd = styleStart.toLong() + (length ?: 0)
    val grown = newLength - (to - from)
    val newStart = when {
        styleStart >= to -> styleStart + grown
        styleStart > from -> from
        else -> styleStart
    }
    val newEnd = when {
        styleEnd >= to -> styleEnd + grown
        styleEnd > from -> from.toLong() + newLength
        else -> styleEnd
    }
    return copy(start = newStart, length = (newEnd - newStart).coerceIn(0, Int.MAX_VALUE.toLong()).toInt())
}

/** The styles in a message's body ranges that fit its [DataMessage.body]. */
internal fun textStyles(data: DataMessage): List<TextStyleRange> {
    val size = data.body?.length ?: return emptyList()
    return data.bodyRanges.mapNotNull { range ->
        val kind = when (range.style) {
            BodyRange.Style.BOLD -> TextStyleKind.BOLD
            BodyRange.Style.ITALIC -> TextStyleKind.ITALIC
            BodyRange.Style.STRIKETHROUGH -> TextStyleKind.STRIKETHROUGH
            BodyRange.Style.MONOSPACE -> TextStyleKind.MONOSPACE
            BodyRange.Style.SPOILER -> TextStyleKind.SPOILER
            else -> return@mapNotNull null
        }
        val start = range.start ?: 0
        val length = range.length ?: 0
        // A style running past the end stops there, as a spoiler must still cover what it can.
        if (start !in 0..<size || length <= 0) null
        else TextStyleRange(kind, start, (start.toLong() + length).coerceAtMost(size.toLong()).toInt())
    }
}

/** [styles] as Signal carries them, for a quote of a styled message. */
internal fun bodyRanges(styles: List<TextStyleRange>): List<BodyRange> = styles.mapNotNull { range ->
    val style = when (range.kind) {
        TextStyleKind.BOLD -> BodyRange.Style.BOLD
        TextStyleKind.ITALIC -> BodyRange.Style.ITALIC
        TextStyleKind.STRIKETHROUGH -> BodyRange.Style.STRIKETHROUGH
        TextStyleKind.MONOSPACE -> BodyRange.Style.MONOSPACE
        TextStyleKind.SPOILER -> BodyRange.Style.SPOILER
        TextStyleKind.QUOTE -> return@mapNotNull null
    }
    BodyRange(start = range.start, length = range.end - range.start, style = style)
}
