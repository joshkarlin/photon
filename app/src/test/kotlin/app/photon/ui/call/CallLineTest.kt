package app.photon.ui.call

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.photon.service.CallPhase
import app.photon.service.VoiceCall
import app.photon.ui.RegisterComposeHostActivity
import app.photon.ui.preview.PreviewSamples
import app.photon.ui.shared.CALL_LINE_TAG
import app.photon.ui.shared.CHAT_LIST_TAG
import app.photon.ui.shared.CallLine
import app.photon.ui.shared.ChatListFrame
import app.photon.ui.shared.ChatListLayout
import app.photon.ui.theme.PhotonTheme
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi")
class CallLineTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    private fun call(phase: CallPhase, outgoing: Boolean = false) =
        VoiceCall(callId = "c1", conversationJid = "447700900001@s.whatsapp.net", outgoing = outgoing, phase = phase)

    @Test
    fun theLineSaysWhatTheCallIsDoing() {
        assertEquals("incoming call · Alice", callLineText(null, "Alice", null))
        assertEquals("calling Alice…", callLineText(call(CallPhase.CALLING, outgoing = true), "Alice", null))
        assertEquals("calling Alice…", callLineText(call(CallPhase.CONNECTING, outgoing = true), "Alice", null))
        assertEquals("on a call · Alice", callLineText(call(CallPhase.CONNECTING), "Alice", null))
        assertEquals("on a call · Alice · 2:14", callLineText(call(CallPhase.ACTIVE, outgoing = true), "Alice", "2:14"))
    }

    /** The line takes the empty top-bar height, so the list doesn't move, and a tap opens the call. */
    @Test
    fun theCallLineSitsAboveTheListAndOpensTheCall() {
        var opened = false
        val call = CallLine("on a call · Alice · 2:14") { opened = true }
        rule.setContent {
            PhotonTheme {
                ChatListLayout(
                    frame = ChatListFrame.Main("All Chats", call = call),
                    conversations = PreviewSamples.conversations,
                    platformOf = PreviewSamples::platformOf,
                    onChat = {},
                )
            }
        }
        val list = rule.onNodeWithTag(CHAT_LIST_TAG).getBoundsInRoot()
        val line = rule.onNodeWithTag(CALL_LINE_TAG).getBoundsInRoot()
        assertEquals(line.bottom, list.top)
        assertEquals(120f / 3, line.bottom.value, 0.5f) // 3 units of 40px at 3x
        rule.onNodeWithText("on a call · Alice · 2:14").performClick()
        assertTrue(opened)
    }

    /** A ringing page has no Back, and the back key leaves it up: hidden, it would ring on unseen. */
    @Test
    fun aRingingPageCantBeLeftWithBack() {
        var left = false
        rule.setContent {
            PhotonTheme { CallScreen(jid = "447700900001@s.whatsapp.net", request = CallRequest.Ring("c1"), onBack = { left = true }) }
        }
        rule.onAllNodesWithContentDescription("Back").assertCountEquals(0)
        rule.onNodeWithText("ANSWER").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertFalse(left)
        assertFalse(rule.activity.isFinishing)
    }

    /** A page for a call under way keeps Back, which leaves the call running. */
    @Test
    fun aCallPageKeepsBack() {
        rule.setContent {
            PhotonTheme { CallScreen(jid = "447700900001@s.whatsapp.net", request = CallRequest.Place, onBack = {}) }
        }
        rule.onAllNodesWithContentDescription("Back").assertCountEquals(1)
    }
}
