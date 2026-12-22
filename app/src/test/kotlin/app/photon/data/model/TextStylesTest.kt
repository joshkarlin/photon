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
