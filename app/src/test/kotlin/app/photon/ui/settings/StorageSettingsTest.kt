package app.photon.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.photon.ui.RegisterComposeHostActivity
import app.photon.ui.theme.PhotonTheme
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

/**
 * Settings › Storage. The limits used to cycle on a tap, so one tap too many
 * went from 30 days to 1 and the next prune deleted the history.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi")
class StorageSettingsTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    private var days by mutableIntStateOf(7)
    private var messages by mutableIntStateOf(50)

    private fun show() = rule.setContent {
        PhotonTheme {
            StorageSettingsContent(messages, days, onBack = {}, onSetMessages = { messages = it }, onSetDays = { days = it })
        }
    }

    @Test
    fun keepingMoreAppliesAtOnce() {
        show()
        rule.onNodeWithText("7 days").assertExists()
        rule.onNodeWithText("Message History").performClick()
        rule.onNodeWithText("30 days").performClick()

        assertEquals(30, days)
        rule.onNodeWithText("Storage").assertExists()
    }

    @Test
    fun keepingLessAsksFirstAndBackKeepsTheHistory() {
        show()
        rule.onNodeWithText("Message History").performClick()
        rule.onNodeWithText("1 day").performClick()

        assertEquals(7, days)
        rule.onNodeWithText("Photon will delete WhatsApp and Signal messages older than 1 day. Your phone keeps them.")
            .assertExists()
        rule.onNodeWithText("DELETE").performClick()

        assertEquals(1, days)
        rule.onNodeWithText("Storage").assertExists()
    }

    @Test
    fun fewerMessagesPerChatAsksFirstToo() {
        show()
        rule.onNodeWithText("50 messages").assertExists()
        rule.onNodeWithText("Messages per Chat").performClick()
        rule.onNodeWithText("25 messages").performClick()

        assertEquals(50, messages)
        rule.onNodeWithText("DELETE").performClick()
        assertEquals(25, messages)
    }
}
