package app.photon.data

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HistoryPolicyTest {

    @Test
    fun keepingEverythingHasNoPerChatLimitWhateverIsStored() {
        assertEquals(0, HistoryPolicy(days = 0, perChat = 50).maxMessages)
        assertEquals(50, HistoryPolicy(days = 7, perChat = 50).maxMessages)
        assertEquals(0, HistoryPolicy(days = 7, perChat = 0).maxMessages)
    }

    /** Choosing a policy that keeps less deletes history, so it's asked about first. */
    @Test
    fun aPolicyKeepsLessWhenEitherLimitIsTighterAndUnlimitedIsTheLoosest() {
        val week = HistoryPolicy(7, 0)
        assertTrue(week.keepsLessThan(HistoryPolicy.EVERYTHING))
        assertFalse(HistoryPolicy.EVERYTHING.keepsLessThan(week))
        assertTrue(HistoryPolicy(1, 0).keepsLessThan(week))
        assertFalse(HistoryPolicy(30, 0).keepsLessThan(week))
        assertTrue(HistoryPolicy(7, 50).keepsLessThan(week))
        assertFalse(week.keepsLessThan(HistoryPolicy(7, 50)))
        assertFalse(week.keepsLessThan(week))
    }
}
