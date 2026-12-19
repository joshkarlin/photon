package app.photon.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.photon.dictation.DictationInstall
import app.photon.dictation.DictationModel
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi")
class DictationSettingsTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    @Test
    fun englishShowsItsDownloadThenItsProgressThenOn() {
        var state by mutableStateOf<DictationInstall>(DictationInstall.Absent)
        val taps = mutableListOf<String>()
        rule.setContent {
            PhotonTheme {
                DictationSettingsContent(state, onBack = {}, onEnglish = { taps += "english" }, onOff = { taps += "off" })
            }
        }
        rule.onNodeWithText("${DictationModel.downloadMegabytes} MB download").assertExists()
        rule.onNodeWithText("English").performClick()
        // Off has nothing to delete yet.
        rule.onNodeWithText("Off").performClick()
        assertEquals(listOf("english"), taps)

        state = DictationInstall.Downloading(0.42f)
        rule.onNodeWithText("downloading… 42%").assertExists()
        state = DictationInstall.Failed("couldn't download")
        rule.onNodeWithText("couldn't download · tap to retry").assertExists()
        state = DictationInstall.Installed
        rule.onNodeWithText("On").assertExists()
        rule.onNodeWithText("Off").performClick()
        assertEquals(listOf("english", "off"), taps)
    }

    @Test
    fun nothingShowsUntilTheStateIsRead() {
        rule.setContent { PhotonTheme { DictationSettingsContent(null, onBack = {}, onEnglish = {}, onOff = {}) } }
        rule.onNodeWithText("English").assertDoesNotExist()
    }
}
