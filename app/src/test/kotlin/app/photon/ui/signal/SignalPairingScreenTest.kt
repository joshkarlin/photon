package app.photon.ui.signal

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.photon.signal.LinkEvent
import app.photon.ui.RegisterComposeHostActivity
import app.photon.ui.shared.QR_EXPIRED
import app.photon.ui.shared.QR_RENEWALS
import app.photon.ui.theme.PhotonTheme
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
class SignalPairingScreenTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    private var starts = 0
    private var cancelled = 0
    private var paired = 0
    private lateinit var tell: (LinkEvent) -> Unit

    private fun show() {
        rule.setContent {
            PhotonTheme {
                SignalPairingScreen(
                    start = { onEvent -> starts++; tell = onEvent },
                    cancel = { cancelled++ },
                    onPaired = { paired++ },
                    onBack = {},
                )
            }
        }
        rule.waitForIdle()
    }

    private fun happens(event: LinkEvent) {
        tell(event)
        rule.waitForIdle()
    }

    private fun qrShown() = rule.onNodeWithContentDescription("QR Code").assertExists()
    private fun noQr() = rule.onAllNodesWithContentDescription("QR Code").assertCountEquals(0)

    /** The code used to die after 90 seconds with nothing said. */
    @Test
    fun anExpiredCodeIsReplacedThenSaysSo() {
        show()
        repeat(QR_RENEWALS) {
            happens(LinkEvent.Code("sgnl://$it"))
            qrShown()
            happens(LinkEvent.Expired)
            rule.onAllNodesWithText(QR_EXPIRED).assertCountEquals(0)
        }
        assertEquals(1 + QR_RENEWALS, starts)

        happens(LinkEvent.Code("sgnl://last"))
        happens(LinkEvent.Expired)
        rule.onNodeWithText(QR_EXPIRED).assertExists()
        noQr()
        assertEquals(1 + QR_RENEWALS, starts)

        rule.onNodeWithText("TRY AGAIN").performClick()
        rule.waitForIdle()
        assertEquals(2 + QR_RENEWALS, starts)
        happens(LinkEvent.Code("sgnl://again"))
        qrShown()
    }

    @Test
    fun aFailureReplacesTheCode() {
        show()
        happens(LinkEvent.Code("sgnl://one"))
        happens(LinkEvent.Scanned)
        rule.onNodeWithText("linking…").assertExists()
        noQr()
        happens(LinkEvent.Failed("Signal didn't accept the link. Try again."))
        rule.onNodeWithText("Signal didn't accept the link. Try again.").assertExists()
        rule.onNodeWithText("TRY AGAIN").assertExists()
    }

    @Test
    fun linkingFinishesOnce() {
        show()
        happens(LinkEvent.Code("sgnl://one"))
        happens(LinkEvent.Scanned)
        happens(LinkEvent.Linked)
        assertEquals(1, paired)
    }
}
