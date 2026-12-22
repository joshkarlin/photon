package app.photon.data.model

/** How part of a message's text is drawn. */
enum class TextStyleKind { BOLD, ITALIC, STRIKETHROUGH, MONOSPACE, SPOILER, QUOTE }

/** [kind] over the text from [start] up to [end], in UTF-16 units, as Kotlin's strings are indexed. */
data class TextStyleRange(val kind: TextStyleKind, val start: Int, val end: Int)

/** What a covered spoiler reads as wherever a tap can't uncover it. */
const val HIDDEN_SPOILER = "■■■■"

/** [text] with each spoiler replaced by [HIDDEN_SPOILER], for notifications, quotes and titles. */
fun hideSpoilers(text: String, styles: List<TextStyleRange>): String {
    val spoilers = styles.filter { it.kind == TextStyleKind.SPOILER }.sortedBy { it.start }
    if (spoilers.isEmpty()) return text
    return buildString {
        var at = 0
        for (spoiler in spoilers) {
            val end = spoiler.end.coerceAtMost(text.length)
            if (end <= at) continue
            // Spoilers that touch or overlap are one block.
            if (spoiler.start > at || at == 0) {
                append(text, at, spoiler.start.coerceIn(at, text.length))
                append(HIDDEN_SPOILER)
            }
            at = end
        }
        append(text, at, text.length)
    }
}

/** Ranges as a database column keeps them ("BOLD:0:5,SPOILER:6:9"), or null for none. */
fun encodeTextStyles(styles: List<TextStyleRange>): String? =
    styles.takeIf { it.isNotEmpty() }?.joinToString(",") { "${it.kind.name}:${it.start}:${it.end}" }

/** What [encodeTextStyles] stored; a range that can't be read is left out. */
fun decodeTextStyles(stored: String?): List<TextStyleRange> {
    if (stored.isNullOrEmpty()) return emptyList()
    return stored.split(',').mapNotNull { entry ->
        val parts = entry.split(':')
        if (parts.size != 3) return@mapNotNull null
        val kind = TextStyleKind.entries.firstOrNull { it.name == parts[0] } ?: return@mapNotNull null
        val start = parts[1].toIntOrNull() ?: return@mapNotNull null
        val end = parts[2].toIntOrNull() ?: return@mapNotNull null
        TextStyleRange(kind, start, end).takeIf { start in 0..<end }
    }
}
