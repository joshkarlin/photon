package app.photon.nav

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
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

/** A linking page picked from the chat list goes back to it: Back did nothing there, and the page was a dead end. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi")
class PairingRouteTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    private lateinit var nav: NavHostController

    private fun stack() = nav.currentBackStack.value.mapNotNull { it.destination.route }

    private fun picksThenGoesBack(platform: String, route: String) {
        rule.setContent {
            PhotonTheme {
                nav = rememberNavController()
                PhotonNavGraph(nav)
            }
        }
        rule.waitForIdle()
        rule.runOnIdle { nav.navigate(Routes.PLATFORMS) }
        rule.waitForIdle()
        // Nothing is linked: the service isn't running here.
        rule.runOnIdle { nav.openPicked(route) }
        rule.waitForIdle()
        assertEquals(listOf(Routes.CHATS, route), stack(), platform)
        rule.runOnIdle { nav.popBackStack() }
        assertEquals(listOf(Routes.CHATS), stack(), platform)
    }

    @Test
    fun backFromLinkingWhatsAppReturnsToTheList() = picksThenGoesBack("WhatsApp", Routes.WHATSAPP_PAIRING)

    @Test
    fun backFromLinkingSignalReturnsToTheList() = picksThenGoesBack("Signal", Routes.SIGNAL_PAIRING)

    /** Once linked, that platform's list is the only page. */
    @Test
    fun aLinkedPlatformsListReplacesEverything() {
        picksThenGoesBack("Signal", Routes.SIGNAL_PAIRING)
        rule.runOnIdle {
            nav.openPicked(Routes.SIGNAL_PAIRING)
            nav.openPicked(Routes.chats(app.photon.data.model.Platform.SIGNAL))
        }
        rule.waitForIdle()
        assertEquals(listOf(Routes.CHATS), stack())
    }
}
