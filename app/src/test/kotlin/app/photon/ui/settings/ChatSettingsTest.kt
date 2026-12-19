package app.photon.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.photon.data.CallSounds
import app.photon.data.ComposeStyle
import app.photon.data.KeyboardStyle
import app.photon.data.NotificationLevel
import app.photon.data.ScrollDial
import app.photon.ui.RegisterComposeHostActivity
import app.photon.ui.call.CallScreenAccess
import app.photon.ui.theme.PhotonTheme
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

/** Settings › Chat: Messages and Calls each set how their notifications alert. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi")
class ChatSettingsTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    @Test
    fun chatHasNoCallRows() {
        val cycled = mutableListOf<String>()
        rule.setContent {
            PhotonTheme {
                ChatSettingsContent(
                    messageLevel = NotificationLevel.OFF,
                    showThumbnails = true,
                    scrollDial = ScrollDial.MEDIUM,
                    composeStyle = ComposeStyle.INLINE,
                    keyboardStyle = KeyboardStyle.SYSTEM,
                    onBack = {},
                    onCycleMessages = { cycled += "messages" },
                    onToggleThumbnails = {},
                    onCycleScrollDial = {},
                    onCycleComposeStyle = {},
                    onCycleKeyboardStyle = {},
                )
            }
        }
        // Messages and Dictation are both off.
        rule.onAllNodesWithText("Off").assertCountEquals(2)
        rule.onAllNodesWithText("Calls").assertCountEquals(0)
        rule.onAllNodesWithText("Call Screen").assertCountEquals(0)
        rule.onNodeWithText("Messages").performClick()
        assertEquals(listOf("messages"), cycled)
    }

    @Test
    fun callsHaveTheirOwnPage() {
        val tapped = mutableListOf<String>()
        rule.setContent {
            PhotonTheme {
                CallsSettingsContent(
                    callLevel = NotificationLevel.VIBRATE,
                    callSounds = CallSounds.CAT,
                    callScreen = CallScreenAccess.ON,
                    onBack = {},
                    onCycleCalls = { tapped += "notifications" },
                    onCycleCallSounds = { tapped += "sounds" },
                    onCallScreen = { tapped += "screen" },
                )
            }
        }
        rule.onNodeWithText("Vibrate").assertExists()
        rule.onNodeWithText("Cat").assertExists()
        rule.onNodeWithText("Notifications").performClick()
        rule.onNodeWithText("Sounds").performClick()
        // Already on: nothing to open.
        rule.onNodeWithText("Call Screen").performClick()
        assertEquals(listOf("notifications", "sounds"), tapped)
    }
}
