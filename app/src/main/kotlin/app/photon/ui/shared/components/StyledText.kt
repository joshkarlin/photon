package app.photon.ui.shared.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.em
import app.photon.data.model.Message
import app.photon.data.model.TextStyleKind
import app.photon.data.model.TextStyleRange
import app.photon.data.model.hideSpoilers
import app.photon.ui.theme.PhotonColors
import com.thelightphone.sdk.ui.LightThemeTokens

/** The message types whose text can be styled: a text, or a photo or video's caption. */
private val STYLED_TYPES = setOf("text", "image", "video")

/** [msg] with its spoilers replaced, for a quote or a menu's title. */
internal fun withoutSpoilers(msg: Message): Message =
    if (hasSpoiler(msg)) msg.copy(textBody = hideSpoilers(msg.textBody.orEmpty(), msg.textStyles), textStyles = emptyList()) else msg

internal fun hasSpoiler(msg: Message): Boolean =
    msg.contentType in STYLED_TYPES && msg.textStyles.any { it.kind == TextStyleKind.SPOILER }

/** [formatContent] with the message's styles; its spoilers are covered unless [spoilersShown]. */
@Composable
internal fun styledContent(msg: Message, spoilersShown: Boolean): AnnotatedString {
    val quoteColor = LightThemeTokens.colors.contentSecondary
    return remember(msg, spoilersShown, quoteColor) {
        val content = formatContent(msg)
        val body = msg.textBody
        if (body.isNullOrBlank() || msg.contentType !in STYLED_TYPES) {
            AnnotatedString(content)
        } else {
            // A caption follows its "[ image ] " label.
            styledText(content, content.length - body.length, msg.textStyles, spoilersShown, quoteColor)
        }
    }
}

internal fun styledText(
    text: String,
    bodyStart: Int,
    styles: List<TextStyleRange>,
    spoilersShown: Boolean,
    quoteColor: Color,
): AnnotatedString {
    val ranges = styles.mapNotNull {
        val start = bodyStart + it.start
        val end = (bodyStart + it.end).coerceAtMost(text.length)
        if (start < end) it.copy(start = start, end = end) else null
    }
    val covered = if (spoilersShown) emptyList() else ranges.filter { it.kind == TextStyleKind.SPOILER }
    // The covered letters are replaced, not only painted over: an emoji keeps
    // its colours whatever the text colour. One for one, so ranges still fit.
    val shown = if (covered.isEmpty()) text else StringBuilder(text).apply {
        for (spoiler in covered) for (i in spoiler.start..<spoiler.end) if (!this[i].isWhitespace()) setCharAt(i, 'x')
    }.toString()
    return buildAnnotatedString {
        append(shown)
        for (range in ranges) spanStyle(range.kind, quoteColor)?.let { addStyle(it, range.start, range.end) }
        // Last, so nothing beneath shows through.
        for (spoiler in covered) addStyle(
            SpanStyle(color = PhotonColors.Faint, background = PhotonColors.Faint, textDecoration = TextDecoration.None),
            spoiler.start, spoiler.end,
        )
    }
}

private fun spanStyle(kind: TextStyleKind, quoteColor: Color): SpanStyle? = when (kind) {
    TextStyleKind.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
    TextStyleKind.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
    TextStyleKind.STRIKETHROUGH -> SpanStyle(textDecoration = TextDecoration.LineThrough)
    // The monospace face is wider than Akkurat at the same size.
    TextStyleKind.MONOSPACE -> SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 0.9.em)
    TextStyleKind.QUOTE -> SpanStyle(color = quoteColor)
    TextStyleKind.SPOILER -> null
}
