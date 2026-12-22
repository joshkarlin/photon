package app.photon.ui.call

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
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
import app.photon.ui.shared.CHAT_LIST_TAG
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
class CallBannerTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    private fun call(phase: CallPhase, outgoing: Boolean = false) =
        VoiceCall(callId = "c1", conversationJid = "447700900001@s.whatsapp.net", outgoing = outgoing, phase = phase)

    @Test
    fun theBannerSaysWhatTheCallIsDoing() {
        assertEquals("incoming call", callBannerState(null, null))
        assertEquals("calling…", callBannerState(call(CallPhase.CALLING, outgoing = true), null))
        assertEquals("calling…", callBannerState(call(CallPhase.CONNECTING, outgoing = true), null))
        assertEquals("on a call", callBannerState(call(CallPhase.CONNECTING), null))
        assertEquals("on a call · 2:14", callBannerState(call(CallPhase.ACTIVE, outgoing = true), "2:14"))
    }

    /** The banner takes the list's empty top-bar height's place, fits a long name, and opens the call. */
    @Test
    fun theBannerSitsAboveTheListAndOpensTheCall() {
        var opened = false
        rule.setContent {
            PhotonTheme {
                Column {
                    CallBannerLayout("Alexandra Featherstonehaugh-Cholmondeley", "incoming call", ringing = true) { opened = true }
                    ChatListLayout(
                        frame = ChatListFrame.Main("All Chats", callBanner = true),
                        conversations = PreviewSamples.conversations,
                        platformOf = PreviewSamples::platformOf,
                        onChat = {},
                    )
                }
            }
        }
        val list = rule.onNodeWithTag(CHAT_LIST_TAG).getBoundsInRoot()
        val banner = rule.onNodeWithTag(CALL_BANNER_TAG).getBoundsInRoot()
        assertEquals(banner.bottom, list.top)
        assertEquals(160f / 3, banner.bottom.value, 0.5f) // 4 units of 40px at 3x
        val state = rule.onNodeWithText("incoming call", useUnmergedTree = true).getBoundsInRoot()
        assertTrue(state.bottom <= banner.bottom)
        rule.onNodeWithTag(CALL_BANNER_TAG).performClick()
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
