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
import app.photon.ui.shared.components.rememberDraftClear
import app.photon.ui.shared.components.DRAFT_TAG
import app.photon.ui.shared.components.SHOW_KEYBOARD
import app.photon.ui.shared.components.UNDO
import app.photon.ui.shared.components.CLEAR_DRAFT
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import app.photon.ui.shared.components.HIDE_KEYBOARD
import app.photon.ui.shared.components.KeyboardBar
import androidx.compose.ui.test.performClick
import kotlin.test.assertEquals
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

    private fun show(keyboard: KeyboardStyle, draft: TextFieldState = TextFieldState()) {
        rule.setContent {
            PhotonTheme {
                ComposeEditor(title = "Sam", draft = draft, keyboard = keyboard, replyLabel = null, onSend = {}, onBack = {})
            }
        }
    }

    @Test
    fun theKeyboardBarHidesTheKeyboardFromTheLeftAndHasNoMicrophoneWithoutTheModel() {
        var hidden = 0
        val draft = TextFieldState("hello")
        rule.setContent { PhotonTheme { KeyboardBar(control = null, clear = rememberDraftClear(draft), onHideKeyboard = { hidden++ }) } }
        rule.onNodeWithContentDescription(HIDE_KEYBOARD).performClick()
        assertEquals(1, hidden)
        rule.onNodeWithContentDescription(DICTATE).assertDoesNotExist()
    }

    @Test
    fun clearEmptiesTheDraftAndUndoBringsItBackUntilSomethingIsTyped() {
        val draft = TextFieldState("a long dictated draft")
        show(KeyboardStyle.SYSTEM, draft)
        rule.onNodeWithContentDescription(CLEAR_DRAFT).performClick()
        assertEquals("", draft.text.toString())
        rule.onNodeWithText(UNDO).performClick()
        assertEquals("a long dictated draft", draft.text.toString())
        rule.onNodeWithContentDescription(CLEAR_DRAFT).performClick()
        rule.runOnIdle { draft.edit { append("n") } }
        rule.onNodeWithText(UNDO).assertDoesNotExist()
    }

    @Test
    fun theLightEditorCanHideItsKeyboardAndATapOnTheDraftBringsItBack() {
        show(KeyboardStyle.LIGHT, TextFieldState("hello"))
        rule.onNodeWithContentDescription(HIDE_KEYBOARD).performClick()
        rule.onNodeWithContentDescription(SHOW_KEYBOARD).assertExists()
        rule.onNodeWithContentDescription("Send").assertExists()
        rule.onNodeWithTag(DRAFT_TAG).performClick()
        rule.onNodeWithContentDescription(HIDE_KEYBOARD).assertExists()
    }

    @Test
    fun withoutTheModelTheEditorHasNoMicrophone() {
        show(KeyboardStyle.SYSTEM)
        rule.onNodeWithContentDescription(DICTATE).assertDoesNotExist()
    }

    @Test
    fun withTheModelTheMicrophoneSitsRightOfSendInTheBottomBar() {
        val dir = DictationModel.dir(rule.activity).apply { mkdirs() }
        (DictationModel.ARCHIVE_FILES + DictationModel.VAD).forEach { File(dir, it).writeText("x") }
        show(KeyboardStyle.SYSTEM)
        val mic = rule.onNodeWithContentDescription(DICTATE).getBoundsInRoot()
        val send = rule.onNodeWithContentDescription("Send").getBoundsInRoot()
        assertTrue(mic.left > send.right, "mic $mic should be right of send $send")
        assertTrue(mic.top.value > 300f, "mic $mic should be in the bottom bar")
    }
}
