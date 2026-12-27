package app.photon.data.model

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PollTest {
    private fun poll(max: Int, endsAt: Long = 0, votes: List<PollVote> = emptyList()) =
        Poll("Where?", listOf("Pizza", "Thai", "Curry"), max, endsAt = endsAt, votes = votes)

    @Test
    fun aTapPicksAndUnpicksWithinWhatThePollAllows() {
        assertEquals(setOf(1), poll(1).tapped(setOf(0), 1), "one answer: the new pick replaces the last")
        assertEquals(emptySet(), poll(1).tapped(setOf(0), 0))
        assertEquals(setOf(0, 2), poll(0).tapped(setOf(0), 2))
        assertEquals(setOf(0, 1), poll(2).tapped(setOf(0, 1), 2), "a third pick of two changes nothing")
        assertEquals(setOf(1), poll(2).tapped(setOf(0, 1), 0))
    }

    @Test
    fun aWithdrawnVoteIsntCounted() {
        val votes = listOf(PollVote(OWN_VOTER, listOf(1)), PollVote("alice", listOf(0, 1)), PollVote("bob", emptyList()))
        val poll = poll(0, votes = votes)
        assertEquals(setOf(1), poll.ownChoices)
        assertEquals(2, poll.voters)
        assertEquals(listOf(OWN_VOTER, "alice"), poll.votesFor(1).map { it.voterJid })
        assertEquals(emptyList(), poll.votesFor(2))
    }

    @Test
    fun aPollEndsAtItsTimeOrNever() {
        assertFalse(poll(1).hasEnded(nowSeconds = 100))
        assertFalse(poll(1, endsAt = 101).hasEnded(nowSeconds = 100))
        assertTrue(poll(1, endsAt = 100).hasEnded(nowSeconds = 100))
    }
}
