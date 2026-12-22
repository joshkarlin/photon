package app.photon.data.repository

import app.photon.data.model.MAX_TEXT_STYLES
import app.photon.data.model.TextStyleKind.BOLD
import app.photon.data.model.TextStyleKind.ITALIC
import app.photon.data.model.TextStyleKind.MONOSPACE
import app.photon.data.model.TextStyleKind.QUOTE
import app.photon.data.model.TextStyleKind.STRIKETHROUGH
import org.junit.Test
import kotlin.system.measureTimeMillis
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** WhatsApp's markers become styles, and everything else stays as written. */
class WhatsAppMarkupTest {

    /** Each style with the text it covers. */
    private fun styled(raw: String) = parseWhatsAppMarkup(raw).let { m -> m.styles.map { it.kind to m.text.substring(it.start, it.end) } }
    private fun text(raw: String) = parseWhatsAppMarkup(raw).text

    private fun untouched(raw: String) {
        assertEquals(MarkedText(raw, emptyList()), parseWhatsAppMarkup(raw))
    }

    @Test
    fun eachMarkerIsAStyle() {
        assertEquals("a bold b italic c gone d code", text("a *bold* b _italic_ c ~gone~ d `code`"))
        assertEquals(
            listOf(BOLD to "bold", ITALIC to "italic", STRIKETHROUGH to "gone", MONOSPACE to "code"),
            styled("a *bold* b _italic_ c ~gone~ d `code`"),
        )
    }

    @Test
    fun stylesNestButNothingIsReadInsideCode() {
        assertEquals("very big", text("*very _big_*"))
        assertEquals(setOf(BOLD to "very big", ITALIC to "big"), styled("*very _big_*").toSet())
        assertEquals(setOf(BOLD to "all", ITALIC to "all", STRIKETHROUGH to "all"), styled("*_~all~_*").toSet())
        assertEquals(listOf(MONOSPACE to "*x*"), styled("`*x*`"))
        assertEquals(listOf(MONOSPACE to "a *b*\n> c"), styled("```a *b*\n> c```"))
        assertEquals("run this\nls -l\nok", text("run this\n```\nls -l\n```\nok"))
    }

    @Test
    fun markersInsideWordsSumsAndLinksStay() {
        listOf(
            "5*3*2", "2 * 3 * 4", "snake_case_name", "* ", "**", "___", "*open", "a * spaced *", "a_b_ c", "``````", "-5 degrees",
            "https://x.com/_a_/b_c_d", "www.x.com/*a*", "~5 min", "*two\nlines*", "", ">no space",
        ).forEach(::untouched)
        assertEquals(listOf(BOLD to "https://x.com/a_b"), styled("*https://x.com/a_b*"))
        assertEquals("(https://x.com) www.x.com.", text("(*https://x.com*) *www.x.com*."))
        assertEquals(listOf(BOLD to "https://x.com", BOLD to "b"), styled("*https://x.com*, then *b*"))
        untouched("(https://x.com/_a_)")
    }

    @Test
    fun punctuationMayTouchAMarker() {
        assertEquals("(yes), really!", text("(*yes*), _really_!"))
        assertEquals(listOf(BOLD to "🎉 party"), styled("*🎉 party*"))
    }

    @Test
    fun quotesAndBulletsStartLines() {
        assertEquals("she said no\nwhy", text("> she said *no*\nwhy"))
        assertEquals(setOf(QUOTE to "she said no", BOLD to "no"), styled("> she said *no*\nwhy").toSet())
        assertEquals("• milk\n• eggs\n1. first\nx - y", text("- milk\n* *eggs*\n1. first\nx - y"))
        assertEquals(listOf(BOLD to "eggs"), styled("- milk\n* *eggs*"))
    }

    /** Drawing thousands of styled pieces froze the chat: the markers still go, but only so many are drawn. */
    @Test
    fun onlySoManyStylesAreDrawn() {
        val marked = parseWhatsAppMarkup("*a* ".repeat(16_000))
        assertEquals("a ".repeat(16_000), marked.text)
        assertEquals(MAX_TEXT_STYLES, marked.styles.size)
        assertEquals(0, marked.styles.first().start)
    }

    /** Text a sender could use to stall the thread is read in linear-ish time. */
    @Test
    fun longHostileTextIsQuick() {
        val ms = measureTimeMillis {
            listOf("*a ", "_a *b ~c `d ", "*_~", "`", "> ", "*a* ").forEach { parseWhatsAppMarkup(it.repeat(65_000 / it.length)) }
        }
        assertTrue(ms < 3_000, "took $ms ms")
    }
}
