package app.photon.data.repository

import app.photon.data.model.Message
import app.photon.data.model.TextStyleKind
import app.photon.data.model.TextStyleRange
import app.photon.data.model.limitTextStyles

/** Text without its markers, and the styles they stood for. */
data class MarkedText(val text: String, val styles: List<TextStyleRange>)

private val MARKED_TYPES = setOf("text", "image", "video")

/**
 * A stored WhatsApp message with its formatting markers read. The bridge
 * stores text as WhatsApp sends it, markers and all, so older messages are
 * formatted too. Only what a person wrote is read: a document's text is its
 * file name.
 */
internal fun Message.withWhatsAppMarkup(): Message {
    val body = textBody ?: return this
    if (contentType !in MARKED_TYPES) return this
    val marked = parseWhatsAppMarkup(body)
    if (marked.text == body && marked.styles.isEmpty()) return this
    return copy(textBody = marked.text, textStyles = marked.styles, typedText = body)
}

/** [text] of a message of [contentType] without its markers, as a notification shows it. */
internal fun whatsAppPlainText(text: String?, contentType: String?): String? =
    if (text == null || contentType !in MARKED_TYPES) text else parseWhatsAppMarkup(text).text

/**
 * WhatsApp's formatting:
 *
 *  - `*bold*`, `_italic_`, `~strikethrough~`, `` `code` ``, which can nest
 *    (nothing is read inside code) but not cross a line;
 *  - ` ``` ` around monospace, over any number of lines;
 *  - "> " starting a quoted line, and "- " or "* " a bulleted one, which
 *    becomes "• ". Numbered lists are already written as they read.
 *
 * A marker only counts at the edge of a word, so "5*3*2", "snake_case" and
 * the underscores in a link stay as they are.
 */
internal fun parseWhatsAppMarkup(raw: String): MarkedText {
    if (raw.none { it in "*_~`" } && !BLOCK_START.containsMatchIn(raw)) return MarkedText(raw, emptyList())
    return MarkupParser(raw).parse()
}

private val BLOCK_START = Regex("^(> |- )", RegexOption.MULTILINE)
private val LINK = Regex("""(?:https?://|www\.)\S+""", RegexOption.IGNORE_CASE)
private val AFTER_LINK = "*_~`.,;:!?)".toCharArray()
private const val FENCE = "```"

private val INLINE_KINDS = mapOf(
    '*' to TextStyleKind.BOLD,
    '_' to TextStyleKind.ITALIC,
    '~' to TextStyleKind.STRIKETHROUGH,
    '`' to TextStyleKind.MONOSPACE,
)

private class MarkupParser(private val raw: String) {
    private val out = StringBuilder(raw.length)
    private val styles = mutableListOf<TextStyleRange>()

    /** Characters inside a link, whose markers are part of the address. */
    private val inLink = BooleanArray(raw.length).also { flags ->
        for (link in LINK.findAll(raw)) {
            // Markers ending it, and punctuation after them, belong to the
            // text around the link: "(*https://a.b*)".
            val length = link.value.trimEnd(*AFTER_LINK).length
            flags.fill(true, link.range.first, link.range.first + length)
        }
    }

    fun parse(): MarkedText {
        var at = 0
        while (at < raw.length) {
            val open = raw.indexOf(FENCE, at)
            val close = if (open < 0) -1 else raw.indexOf(FENCE, open + FENCE.length)
            if (close < 0) break
            val code = raw.substring(open + FENCE.length, close)
            if (code.isBlank()) {
                lines(at, close + FENCE.length)
            } else {
                lines(at, open)
                styled(TextStyleKind.MONOSPACE) { out.append(code.trim('\n')) }
            }
            at = close + FENCE.length
        }
        lines(at, raw.length)
        return MarkedText(out.toString(), limitTextStyles(styles.sortedBy { it.start }, out.length))
    }

    private inline fun styled(kind: TextStyleKind, write: () -> Unit) {
        val start = out.length
        write()
        if (out.length > start) styles += TextStyleRange(kind, start, out.length)
    }

    private fun lines(from: Int, to: Int) {
        var start = from
        while (start < to) {
            val newline = raw.indexOf('\n', start).takeIf { it in start..<to } ?: to
            line(start, newline)
            if (newline < to) out.append('\n')
            start = newline + 1
        }
    }

    private fun line(start: Int, end: Int) {
        val startsLine = start == 0 || raw[start - 1] == '\n'
        val hasText = end - start > 2 && raw[start + 1] == ' ' && !raw.substring(start + 2, end).isBlank()
        when {
            startsLine && hasText && raw[start] == '>' ->
                styled(TextStyleKind.QUOTE) { inline(start + 2, end, "") }
            startsLine && hasText && (raw[start] == '-' || raw[start] == '*') -> {
                out.append("• ")
                inline(start + 2, end, "")
            }
            else -> inline(start, end, "")
        }
    }

    /** [open]: the markers this text is already inside, which can't open again. */
    private fun inline(start: Int, end: Int, open: String) {
        // A marker with no closer here has none for any later opener either.
        var unclosed = open
        var at = start
        while (at < end) {
            val marker = raw[at]
            val kind = INLINE_KINDS[marker]
            if (kind != null && marker !in unclosed && opens(at, end)) {
                val close = closerOf(at, end)
                if (close > 0) {
                    styled(kind) {
                        if (marker == '`') out.append(raw, at + 1, close) else inline(at + 1, close, open + marker)
                    }
                    at = close + 1
                    continue
                }
                unclosed += marker
            }
            out.append(marker)
            at++
        }
    }

    private fun opens(at: Int, end: Int): Boolean =
        !inLink[at] &&
            (at == 0 || !raw[at - 1].isLetterOrDigit()) &&
            at + 1 < end && !raw[at + 1].isWhitespace() && raw[at + 1] != raw[at]

    private fun closerOf(open: Int, end: Int): Int {
        for (at in open + 2..<end) {
            if (raw[at] == raw[open] && !inLink[at] && !raw[at - 1].isWhitespace() &&
                (at + 1 == raw.length || !raw[at + 1].isLetterOrDigit())
            ) return at
        }
        return -1
    }
}
