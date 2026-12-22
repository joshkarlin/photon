package app.photon.data.model

import app.photon.data.model.TextStyleKind.BOLD
import app.photon.data.model.TextStyleKind.SPOILER
import org.junit.Test
import kotlin.test.assertEquals

class TextStylesTest {
    @Test
    fun aStoredStyleReadsBack() {
        val styles = listOf(TextStyleRange(BOLD, 0, 4), TextStyleRange(SPOILER, 6, 9))
        assertEquals(styles, decodeTextStyles(encodeTextStyles(styles)))
        assertEquals(null, encodeTextStyles(emptyList()))
        assertEquals(emptyList(), decodeTextStyles(null))
        assertEquals(listOf(TextStyleRange(BOLD, 0, 4)), decodeTextStyles("BOLD:0:4,WAVY:1:2,BOLD:5,BOLD:3:3,BOLD:x:1"))
    }

    /** Dropping a spoiler would show what it hid, so the whole text is covered. */
    @Test
    fun tooManyStylesNeverUncoverASpoiler() {
        fun many(kind: TextStyleKind) = List(MAX_TEXT_STYLES + 1) { TextStyleRange(kind, it * 2, it * 2 + 1) }
        assertEquals(many(BOLD).dropLast(1), limitTextStyles(many(BOLD), 600))
        assertEquals(listOf(TextStyleRange(SPOILER, 0, 600)), limitTextStyles(many(SPOILER), 600))
        val last = many(BOLD) + TextStyleRange(SPOILER, 550, 560)
        assertEquals(many(BOLD).dropLast(1) + TextStyleRange(SPOILER, 0, 600), limitTextStyles(last, 600))
    }

    @Test
    fun spoilersAreHidden() {
        fun hidden(text: String, vararg at: IntRange) = hideSpoilers(text, at.map { TextStyleRange(SPOILER, it.first, it.last + 1) })
        assertEquals("He $HIDDEN_SPOILER!", hidden("He dies!", 3..6))
        assertEquals("$HIDDEN_SPOILER b $HIDDEN_SPOILER", hidden("a b c", 0..0, 4..4))
        assertEquals(HIDDEN_SPOILER, hidden("abcd", 0..1, 2..3))
        assertEquals("a$HIDDEN_SPOILER", hidden("abcd", 1..2, 2..9))
        assertEquals("a b", hideSpoilers("a b", listOf(TextStyleRange(BOLD, 0, 1))))
    }
}
