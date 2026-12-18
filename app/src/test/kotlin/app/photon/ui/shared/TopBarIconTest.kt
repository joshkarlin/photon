package app.photon.ui.shared

import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import app.photon.ui.shared.components.backButton
import app.photon.ui.shared.components.topBarIcon
import app.photon.ui.theme.PhotonTheme
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import app.photon.ui.RegisterComposeHostActivity
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

/**
 * A top bar's right-hand icon is drawn at 1.5 units, so a glyph that fills
 * its box (Call, Save) stands as tall as the Back chevron, which fills 73%
 * of a 2-unit box: 60px against 58px on the LP3, not 80px.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi")
class TopBarIconTest {
    private val rule = createComposeRule()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    @Test
    fun theCallIconMatchesBacksHeightOnTheSameLine() {
        rule.setContent {
            PhotonTheme {
                LightTopBar(
                    leftButton = backButton {},
                    center = LightTopBarCenter.Text("wife"),
                    rightButton = topBarIcon(LightIcons.CALL, "Call") {},
                )
            }
        }
        val back = rule.onNodeWithContentDescription("Back").getBoundsInRoot()
        val call = rule.onNodeWithContentDescription("Call").getBoundsInRoot()
        val unit = 40f / 3 // dp at 480dpi
        assertEquals(2 * unit, (back.bottom - back.top).value, 0.5f)
        assertEquals(1.5f * unit, (call.bottom - call.top).value, 0.5f)
        // Back's glyph is 22 of its 30 viewport units tall; Call's 39 of 40.
        val backGlyph = (back.bottom - back.top).value * 22f / 30f
        val callGlyph = (call.bottom - call.top).value * 39f / 40f
        assertEquals(backGlyph, callGlyph, 1f)
        assertEquals(((back.top + back.bottom) / 2).value, ((call.top + call.bottom) / 2).value, 0.5f)
    }
}
