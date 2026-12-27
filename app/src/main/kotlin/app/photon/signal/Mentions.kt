package app.photon.signal

import app.photon.data.model.TextStyleKind
import app.photon.data.model.TextStyleRange
import app.photon.data.model.limitTextStyles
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

/**
 * The most mentions one message has written out. A name is far longer than
 * its placeholder, so a message made only of mentions could grow past what
 * SQLite can read back, which made its whole chat unreadable.
 */
internal const val MAX_MENTIONS = 250

/** The text from [from] up to [to] replaced by one [length] long. */
private class Replacement(val from: Int, val to: Int, val length: Int)

internal fun withMentionNames(data: DataMessage, nameOf: (String) -> String): DataMessage {
    val body = data.body ?: return data
    val mentions = data.bodyRanges.mapNotNull { range ->
        serviceIdString(range.mentionAci, range.mentionAciBinary)?.let { range to it }
    }.sortedBy { (range, _) -> range.start ?: 0 }.take(MAX_MENTIONS)
    val named = StringBuilder(body)
    val replaced = mutableListOf<Replacement>()
    // From the end, so the ranges still to come keep their place. Ranges are
    // in UTF-16 units, as Kotlin's strings are. One that doesn't fit the body
    // or overlaps another is left alone.
    var limit = body.length
    for ((range, person) in mentions.asReversed()) {
        val start = range.start ?: 0
        val length = range.length ?: 0
        if (start < 0 || length <= 0 || start > limit || length > limit - start) continue
        val name = "@${nameOf(person)}"
        named.replace(start, start + length, name)
        replaced += Replacement(start, start + length, name.length)
        limit = start
    }
    if (replaced.isEmpty()) return data
    val styles = data.bodyRanges.filter { it.style != null }.map { it.after(replaced) }
    return data.copy(body = named.toString(), bodyRanges = styles)
}

/** A style's range once each of [replaced], last first, is in; one touching a name covers all of it. */
private fun BodyRange.after(replaced: List<Replacement>): BodyRange {
    // Long, as a sender can claim any start and length.
    var from = (start ?: 0).toLong()
    var to = from + (length ?: 0)
    for (r in replaced) {
        val grown = r.length - (r.to - r.from)
        if (from >= r.to) from += grown else if (from > r.from) from = r.from.toLong()
        if (to >= r.to) to += grown else if (to > r.from) to = r.from.toLong() + r.length
    }
    fun Long.toRange() = coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
    return copy(start = from.toRange(), length = (to - from).toRange())
}

/** Signal's name for each kind of style; a quoted line isn't one of its own. */
private val SIGNAL_STYLES = mapOf(
    TextStyleKind.BOLD to BodyRange.Style.BOLD,
    TextStyleKind.ITALIC to BodyRange.Style.ITALIC,
    TextStyleKind.STRIKETHROUGH to BodyRange.Style.STRIKETHROUGH,
    TextStyleKind.MONOSPACE to BodyRange.Style.MONOSPACE,
    TextStyleKind.SPOILER to BodyRange.Style.SPOILER,
)
private val STYLE_KINDS = SIGNAL_STYLES.entries.associate { (kind, style) -> style to kind }

/** The styles in a message's body ranges that fit its [DataMessage.body]. */
internal fun textStyles(data: DataMessage): List<TextStyleRange> {
    val size = data.body?.takeIf { it.isNotBlank() }?.length ?: return emptyList()
    val styles = data.bodyRanges.mapNotNull { range ->
        val kind = STYLE_KINDS[range.style] ?: return@mapNotNull null
        val start = range.start ?: 0
        val length = range.length ?: 0
        // A style running past the end stops there, as a spoiler must still cover what it can.
        if (start !in 0..<size || length <= 0) null
        else TextStyleRange(kind, start, (start.toLong() + length).coerceAtMost(size.toLong()).toInt())
    }
    return limitTextStyles(styles, size)
}

/** [styles] as Signal carries them, for a quote of a styled message. */
internal fun bodyRanges(styles: List<TextStyleRange>): List<BodyRange> = styles.mapNotNull { range ->
    SIGNAL_STYLES[range.kind]?.let { BodyRange(start = range.start, length = range.end - range.start, style = it) }
}
