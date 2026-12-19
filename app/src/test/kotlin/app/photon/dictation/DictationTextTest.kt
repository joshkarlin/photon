package app.photon.dictation

import org.junit.Test
import kotlin.test.assertEquals

class DictationTextTest {
    private fun put(text: String, cursor: Int, phrase: String, end: Int = cursor) = insertDictated(text, cursor, end, phrase)

    @Test
    fun aPhraseStartsAnEmptyDraftWithACapital() {
        assertEquals(DictatedText("Running late.", 13), put("", 0, "running late."))
    }

    @Test
    fun phrasesFollowOneAnotherWithASpace() {
        val first = put("", 0, "Running late.")
        val second = put(first.text, first.cursor, "Save me a seat.")
        assertEquals("Running late. Save me a seat.", second.text)
        assertEquals(second.text.length, second.cursor)
    }

    @Test
    fun midSentenceThePhraseKeepsItsCase() {
        assertEquals("I told Sam", put("I told", 6, "Sam").text)
        assertEquals("ok so then", put("ok so", 5, "then").text)
    }

    @Test
    fun itGoesInAtTheCursorSpacedFromTheWordAfter() {
        val result = put("See you at six", 7, "tomorrow")
        assertEquals("See you tomorrow at six", result.text)
        assertEquals(16, result.cursor)
    }

    @Test
    fun noSpaceGoesBeforePunctuationThatFollows() {
        assertEquals("See you soon!", put("See you!", 7, "soon").text)
    }

    @Test
    fun aSelectionIsReplaced() {
        assertEquals("Meet at the pub", put("Meet at the cafe", 12, "pub", end = 16).text)
    }

    @Test
    fun blankPhrasesChangeNothing() {
        assertEquals(DictatedText("Hi", 2), put("Hi", 2, "   "))
    }

    @Test
    fun anOutOfRangeCursorIsClamped() {
        assertEquals("Hi there", put("Hi", 9, "there").text)
    }
}
