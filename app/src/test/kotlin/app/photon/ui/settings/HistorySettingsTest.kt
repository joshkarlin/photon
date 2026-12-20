package app.photon.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.photon.ui.RegisterComposeHostActivity
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.photon.data.HistoryPolicy

/**
 * Settings › History. A limit opens a page of its values and one that
 * keeps less asks first, since the next prune deletes what it no longer
 * keeps.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi")
class HistorySettingsTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    private var policy by mutableStateOf(HistoryPolicy(days = 7, perChat = 50))

    private fun show() = rule.show { HistorySettingsContent(policy, onBack = {}, onSet = { policy = it }) }

    @Test
    fun keepingMoreAppliesAtOnce() {
        show()
        rule.onNodeWithText(HISTORY_INTRO).assertExists()
        rule.onNodeWithText("1 week").assertExists()
        rule.onNodeWithText("Keep").performClick()
        rule.onNodeWithText("1 Week").assertExists()
        rule.onNodeWithText("Current").assertExists()
        rule.onNodeWithText("1 Month").performClick()

        assertEquals(HistoryPolicy(30, 50), policy)
        rule.onNodeWithText("History").assertExists()
        rule.onNodeWithText("1 month").assertExists()
    }

    @Test
    fun keepingLessAsksFirstAndBackKeepsTheHistory() {
        show()
        rule.onNodeWithText("Keep").performClick()
        rule.onNodeWithText("1 Day").performClick()

        assertEquals(7, policy.days)
        rule.onNodeWithText("Keep 1 Day").assertExists()
        rule.onNodeWithText(
            "Photon will delete WhatsApp and Signal messages older than 1 day from this phone. " +
                "Your other phone keeps them.",
        ).assertExists()

        // Back cancels, and returns to the values.
        rule.onNodeWithContentDescription("Back").performClick()
        assertEquals(7, policy.days)
        rule.onNodeWithText("1 Day").performClick()
        rule.onNodeWithText("DELETE").performClick()

        assertEquals(HistoryPolicy(1, 50), policy)
        rule.onNodeWithText("History").assertExists()
    }

    @Test
    fun fewerMessagesPerChatAsksFirstToo() {
        show()
        rule.onNodeWithText("50 messages").assertExists()
        rule.onNodeWithText("Per Chat").performClick()
        rule.onNodeWithText("No Limit").assertExists()
        rule.onNodeWithText("25 Messages").performClick()

        assertEquals(50, policy.perChat)
        rule.onNodeWithText("25 per Chat").assertExists()
        rule.onNodeWithText(
            "Photon will keep only the newest 25 messages in each WhatsApp and Signal chat and delete the rest " +
                "from this phone. Your other phone keeps them.",
        ).assertExists()
        rule.onNodeWithText("DELETE").performClick()
        assertEquals(HistoryPolicy(7, 25), policy)
    }

    @Test
    fun noPerChatLimitAppliesAtOnce() {
        show()
        rule.onNodeWithText("Per Chat").performClick()
        rule.onNodeWithText("No Limit").performClick()
        assertEquals(HistoryPolicy(7, 0), policy)
        rule.onNodeWithText("No limit").assertExists()
    }

    /** Keeping everything has no per-chat limit, so there's nothing to pick; the stored one is left alone. */
    @Test
    fun everythingDisablesPerChat() {
        show()
        rule.onNodeWithText("Keep").performClick()
        rule.onNodeWithText("Everything").performClick()

        assertEquals(HistoryPolicy(0, 50), policy)
        rule.onNodeWithText("No limit").assertExists()
        rule.onAllNodesWithText("50 messages").assertCountEquals(0)
        rule.onNodeWithText("Per Chat").performClick()
        rule.onNodeWithText("History").assertExists()
        rule.onAllNodesWithText("No Limit").assertCountEquals(0)
    }

    @Test
    fun shrinkingFromEverythingToOneWeekAsks() {
        policy = HistoryPolicy.EVERYTHING
        show()
        rule.onNodeWithText("Everything").assertExists()
        rule.onNodeWithText("Keep").performClick()
        rule.onNodeWithText("1 Week").performClick()

        assertEquals(HistoryPolicy.EVERYTHING, policy)
        rule.onNodeWithText("Keep 1 Week").assertExists()
        rule.onNodeWithText(
            "Photon will delete WhatsApp and Signal messages older than 1 week from this phone. " +
                "Your other phone keeps them.",
        ).assertExists()
        rule.onNodeWithText("DELETE").performClick()
        assertEquals(HistoryPolicy.ONE_WEEK, policy)
    }

    /** A per-chat limit that keeping everything set aside comes back with a shorter Keep, which says so. */
    @Test
    fun leavingEverythingNamesThePerChatLimitItBringsBack() {
        assertEquals(
            "Photon will delete WhatsApp and Signal messages older than 1 week from this phone, and keep only " +
                "the newest 50 in each chat. Your other phone keeps them.",
            shrinkWarning(HistoryLimit.KEEP, HistoryPolicy(0, 50), HistoryPolicy(7, 50)),
        )
    }

    /** 3 and 14 days were offered once: they still read properly, and no value is marked. */
    @Test
    fun aValueNoLongerOfferedShowsButIsNotMarked() {
        policy = HistoryPolicy(days = 14, perChat = 50)
        show()
        rule.onNodeWithText("2 weeks").assertExists()
        rule.onNodeWithText("Keep").performClick()
        rule.onAllNodesWithText("Current").assertCountEquals(0)

        assertEquals("3 days", keepValue(3))
        assertEquals("2 weeks", keepValue(14))
    }

    @Test
    fun photosAndFilesOnlySaysWhatHappens() {
        show()
        rule.onNodeWithText("Deleted after viewing").assertExists()
        rule.onNodeWithText("Photos and Files").performClick()
        rule.onNodeWithText("History").assertExists()
    }
}
