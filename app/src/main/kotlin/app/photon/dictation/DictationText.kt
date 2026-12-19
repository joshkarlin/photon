package app.photon.dictation

/** A draft's text and where its cursor ends up. */
internal data class DictatedText(val text: String, val cursor: Int)

/**
 * Puts a dictated [phrase] into [text] in place of the selection
 * [selectionStart]..[selectionEnd] (the cursor, when they're equal), spaced
 * from the words either side, and gives the cursor's new place after it.
 *
 * The model writes each phrase as a sentence, so its case is kept as it is,
 * apart from a capital at the start of the draft or of a new sentence.
 */
internal fun insertDictated(text: String, selectionStart: Int, selectionEnd: Int, phrase: String): DictatedText {
    val words = phrase.trim()
    val start = selectionStart.coerceIn(0, text.length)
    val end = selectionEnd.coerceIn(start, text.length)
    if (words.isEmpty()) return DictatedText(text, end)

    val before = text.substring(0, start)
    val after = text.substring(end)
    val opensSentence = before.isBlank() || before.trimEnd().last() in SENTENCE_ENDS
    val body = if (opensSentence) words.replaceFirstChar { it.uppercaseChar() } else words
    val lead = if (before.isNotEmpty() && !before.last().isWhitespace()) " " else ""
    val trail = if (after.isNotEmpty() && !after.first().isWhitespace() && after.first() !in CLOSING) " " else ""
    val inserted = lead + body + trail
    return DictatedText(before + inserted + after, start + lead.length + body.length)
}

private val SENTENCE_ENDS = setOf('.', '!', '?', '\n')

/** Marks that sit against the word before them, so no space goes ahead of them. */
private val CLOSING = setOf('.', ',', '!', '?', ';', ':', ')', ']', '}', '\'', '"', '’', '”')
