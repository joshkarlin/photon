package app.photon.ui.shared

import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import app.photon.data.KeyboardStyle
import app.photon.dictation.DictationInstaller
import app.photon.dictation.DictationModel
import app.photon.ui.RegisterComposeHostActivity
import app.photon.ui.shared.components.ComposeEditor
import app.photon.ui.shared.components.DICTATE
import app.photon.ui.theme.PhotonTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi")
class DictationEditorTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    @After
    fun forget() {
        DictationModel.dir(rule.activity).parentFile?.deleteRecursively()
        DictationInstaller.refresh(rule.activity)
    }

    private fun show(keyboard: KeyboardStyle) {
        rule.setContent {
            PhotonTheme {
                ComposeEditor(title = "Sam", draft = TextFieldState(), keyboard = keyboard, replyLabel = null, onSend = {}, onBack = {})
            }
        }
    }

    @Test
    fun withoutTheModelTheEditorHasNoMicrophone() {
        show(KeyboardStyle.SYSTEM)
        rule.onNodeWithContentDescription(DICTATE).assertDoesNotExist()
    }

    @Test
    fun withTheModelTheMicrophoneSitsLeftOfSendInTheBottomBar() {
        val dir = DictationModel.dir(rule.activity).apply { mkdirs() }
        (DictationModel.ARCHIVE_FILES + DictationModel.VAD).forEach { File(dir, it).writeText("x") }
        show(KeyboardStyle.SYSTEM)
        val mic = rule.onNodeWithContentDescription(DICTATE).getBoundsInRoot()
        val send = rule.onNodeWithContentDescription("Send").getBoundsInRoot()
        assertTrue(mic.right < send.left, "mic $mic should be left of send $send")
        assertTrue(mic.top.value > 300f, "mic $mic should be in the bottom bar")
    }
}
