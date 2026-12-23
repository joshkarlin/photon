package app.photon.ui.whatsapp

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import app.photon.data.model.BridgeEvent
import app.photon.ui.RegisterComposeHostActivity
import app.photon.ui.shared.QR_EXPIRED
import app.photon.ui.shared.QR_RENEWALS
import app.photon.ui.theme.PhotonTheme
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi")
class PairingScreenTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    private val events = MutableSharedFlow<BridgeEvent>(extraBufferCapacity = 8)
    private var qrRequests = 0
    private var answer = event("", """{"code":"ABCD1234"}""")

    private fun event(type: String, payload: String) = BridgeEvent(type = type, payload = Json.parseToJsonElement(payload).jsonObject)

    private fun show() {
        rule.setContent {
            PhotonTheme {
                PairingScreen(
                    events = events, running = true,
                    requestQr = { qrRequests++ }, requestCode = { answer },
                    onPaired = {}, onBack = {},
                )
            }
        }
        rule.waitForIdle()
    }

    private fun happens(type: String, payload: String) {
        runBlocking { events.emit(event(type, payload)) }
        rule.waitForIdle()
    }

    private fun getCode() {
        rule.onNodeWithText("USE PAIRING CODE").performClick()
        rule.onNode(hasSetTextAction()).performTextInput("+447700900123")
        rule.onNodeWithText("Get Code").performClick()
        rule.waitForIdle()
    }

    @Test
    fun codesThatRanOutAreAskedForAgainThenItSaysSo() {
        show()
        repeat(QR_RENEWALS) {
            happens("qr_code", """{"codes":["$it"]}""")
            rule.onNodeWithContentDescription("QR Code").assertExists()
            happens("pair_error", """{"error":"qr_timeout"}""")
        }
        assertEquals(1 + QR_RENEWALS, qrRequests)
        happens("pair_error", """{"error":"qr_timeout"}""")
        rule.onNodeWithText(QR_EXPIRED).assertExists()
        rule.onAllNodesWithContentDescription("QR Code").assertCountEquals(0)
        rule.onNodeWithText("TRY AGAIN").performClick()
        rule.waitForIdle()
        assertEquals(2 + QR_RENEWALS, qrRequests)
        rule.onAllNodesWithText(QR_EXPIRED).assertCountEquals(0)
    }

    @Test
    fun aFailureAfterAScanReplacesTheCode() {
        show()
        happens("qr_code", """{"codes":["one"]}""")
        happens("pair_error", """{"error":"passkey"}""")
        rule.onNodeWithText("passkey", substring = true).assertExists()
        rule.onAllNodesWithContentDescription("QR Code").assertCountEquals(0)
    }

    /** A dead pairing code used to stay up under a line about QR codes. */
    @Test
    fun anExpiredPairingCodeGoes() {
        show()
        getCode()
        rule.onNodeWithText("ABCD-1234").assertExists()
        happens("pair_error", """{"error":"qr_timeout"}""")
        rule.onAllNodesWithText("ABCD-1234").assertCountEquals(0)
        rule.onNodeWithText("The code expired. Tap Get Code for a new one.").assertExists()
    }

    @Test
    fun aRefusedNumberSaysWhatToEnter() {
        answer = event("", """{"error":"phone_number"}""")
        show()
        getCode()
        rule.onNodeWithText("country code.", substring = true).assertExists()
    }
}
