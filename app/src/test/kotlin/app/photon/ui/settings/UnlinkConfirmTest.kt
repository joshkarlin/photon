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
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick

/** A platform's page. Unlink wipes the platform from Photon, so it says what happens and waits for UNLINK. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi")
class UnlinkConfirmTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    private var unlinks = 0
    private var reconnects = 0
    private var backs = 0

    private fun showWhatsApp() = rule.show {
        PlatformSettingsContent(
            platform = "WhatsApp", connection = Connection.CONNECTED, unlinkWarning = UNLINK_WHATSAPP_WARNING,
            onBack = { backs++ }, onLink = {}, onReconnect = { reconnects++ }, onUnlink = { unlinks++ },
        )
    }

    private fun showSignal() = rule.show {
        PlatformSettingsContent(
            platform = "Signal", connection = Connection.CONNECTED, phone = "+447700900123",
            unlinkWarning = UNLINK_SIGNAL_WARNING,
            onBack = { backs++ }, onLink = {}, onReconnect = { reconnects++ }, onUnlink = { unlinks++ },
        )
    }

    @Test
    fun whatsAppUnlinkSaysWhatHappensAndWaitsForUnlink() {
        showWhatsApp()
        rule.onNodeWithText("connected").assertExists()
        rule.onNodeWithText("Unlink").performClick()

        rule.onNodeWithText("Unlink WhatsApp").assertExists()
        rule.onNodeWithText(UNLINK_WHATSAPP_WARNING).assertExists()
        rule.onNodeWithContentDescription("Back").assertExists()
        assertEquals(0, unlinks, "nothing unlinked before confirming")

        rule.onNodeWithText("UNLINK").performClick()
        assertEquals(1, unlinks)
        assertEquals(0, backs)
    }

    @Test
    fun signalUnlinkSaysWhatHappensAndWaitsForUnlink() {
        showSignal()
        rule.onNodeWithText("Unlink").performClick()

        rule.onNodeWithText("Unlink Signal").assertExists()
        rule.onNodeWithText(UNLINK_SIGNAL_WARNING).assertExists()
        assertEquals(0, unlinks, "nothing unlinked before confirming")

        rule.onNodeWithText("UNLINK").performClick()
        assertEquals(1, unlinks)
    }

    @Test
    fun backCancelsTheUnlinkAndReturnsToThePlatform() {
        showWhatsApp()
        rule.onNodeWithText("Unlink").performClick()
        rule.onNodeWithContentDescription("Back").performClick()
        assertEquals(false, rule.shown(UNLINK_WHATSAPP_WARNING))
        rule.onNodeWithText("Reconnect").assertExists()

        // The system's Back too, without leaving the platform's page.
        rule.onNodeWithText("Unlink").performClick()
        rule.systemBack()
        assertEquals(false, rule.shown(UNLINK_WHATSAPP_WARNING))
        rule.onNodeWithText("Reconnect").assertExists()

        assertEquals(0, unlinks)
        assertEquals(0, backs, "Back left the confirmation, not the platform's page")
    }

    @Test
    fun signalBackCancelsTheUnlink() {
        showSignal()
        rule.onNodeWithText("Unlink").performClick()
        rule.systemBack()
        rule.onNodeWithText("Reconnect").assertExists()
        rule.onAllNodesWithContentDescription("Back").assertCountEquals(1)
        assertEquals(0, unlinks)
        assertEquals(0, backs)
    }

    /** An unlinked platform has nothing to unlink: Link Device opens pairing straight away. */
    @Test
    fun linkDeviceNeedsNoConfirmation() {
        var links = 0
        rule.show {
            PlatformSettingsContent(
                platform = "Signal", connection = Connection.NOT_LINKED, unlinkWarning = UNLINK_SIGNAL_WARNING,
                onBack = {}, onLink = { links++ }, onReconnect = {}, onUnlink = { unlinks++ },
            )
        }
        rule.onNodeWithText("not linked").assertExists()
        rule.onAllNodesWithText("Unlink").assertCountEquals(0)
        rule.onAllNodesWithText("Reconnect").assertCountEquals(0)
        rule.onNodeWithText("Link Device").performClick()
        assertEquals(1, links)
        assertEquals(0, unlinks)
    }

    /** The state and the account's number sit under the name; there are no read-only rows. */
    @Test
    fun theTitleCarriesTheStateAndTheNumber() {
        showSignal()
        rule.onNodeWithText(connectionDetail(Connection.CONNECTED, "+447700900123")).assertExists()
        listOf("Status", "Phone", "Device").forEach { rule.onAllNodesWithText(it).assertCountEquals(0) }
    }

    @Test
    fun reconnectSaysItIsRunningThenWhyItFailed() {
        var reconnect by mutableStateOf<Reconnect>(Reconnect.Idle)
        rule.show {
            PlatformSettingsContent(
                platform = "WhatsApp", connection = Connection.DISCONNECTED, unlinkWarning = UNLINK_WHATSAPP_WARNING,
                reconnect = reconnect,
                onBack = {}, onLink = {}, onReconnect = { reconnects++ }, onUnlink = {},
            )
        }
        rule.onNodeWithText("Reconnect").performClick()
        assertEquals(1, reconnects)

        reconnect = Reconnect.Running
        rule.onNodeWithText(RECONNECTING).assertExists()
        reconnect = Reconnect.Failed("No answer")
        rule.onNodeWithText("No answer").assertExists()
    }

    /** While it unlinks, the page says so and offers nothing. */
    @Test
    fun unlinkingOffersNothing() {
        rule.show {
            PlatformSettingsContent(
                platform = "WhatsApp", connection = Connection.CONNECTED, unlinkWarning = UNLINK_WHATSAPP_WARNING,
                unlinking = true,
                onBack = {}, onLink = {}, onReconnect = {}, onUnlink = {},
            )
        }
        rule.onNodeWithText(UNLINKING).assertExists()
        listOf("Reconnect", "Unlink", "Link Device").forEach { rule.onAllNodesWithText(it).assertCountEquals(0) }
    }
}
