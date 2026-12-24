package app.photon.ui.shared

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextRange
import app.photon.data.ComposeStyle
import app.photon.data.KeyboardStyle
import app.photon.data.model.Platform
import app.photon.ui.RegisterComposeHostActivity
import app.photon.ui.preview.PreviewSamples
import app.photon.ui.shared.components.CLEAR_DRAFT
import app.photon.ui.shared.components.CopiedMedia
import app.photon.ui.shared.components.HIDE_KEYBOARD
import app.photon.ui.shared.components.PASTE
import app.photon.ui.shared.components.PASTED_PHOTO
import app.photon.ui.shared.components.SEND_PASTED
import app.photon.ui.shared.components.UNDO
import app.photon.ui.shared.components.copyText
import app.photon.ui.shared.components.pasteText
import app.photon.ui.theme.PhotonTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Copying a message and pasting into a chat, with each keyboard. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi")
class PasteTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    private val sentMedia = mutableListOf<Pair<String, String>>()
    private val clipboard get() = rule.activity.getSystemService(ClipboardManager::class.java)
    private val photo = byteArrayOf(1, 2, 3, 4)

    @Before
    fun setUp() {
        PickedDocumentProvider.install()
        PickedDocumentProvider.mime = "image/jpeg"
        PickedDocumentProvider.file = File.createTempFile("photo", ".jpg").apply { writeBytes(photo) }
    }

    @After
    fun tearDown() = PickedDocumentProvider.reset()

    private fun staged() = rule.activity.filesDir.listFiles().orEmpty().filter { it.name.startsWith("send_media_") }

    private fun copyPhoto(uri: Uri = PickedDocumentProvider.DOCUMENT) = rule.runOnUiThread {
        clipboard.setPrimaryClip(ClipData(ClipDescription("", arrayOf("image/jpeg")), ClipData.Item(uri)))
    }

    private fun show(
        style: ComposeStyle = ComposeStyle.INLINE,
        keyboard: KeyboardStyle = KeyboardStyle.LIGHT,
        canSendMedia: Boolean = true,
    ) {
        rule.setContent {
            PhotonTheme {
                ChatThread(
                    title = "Sam", platform = Platform.WHATSAPP, messages = PreviewSamples.dmMessages, isGroup = false,
                    participantNames = emptyMap(), onSendText = { _, _ -> }, onSendAudio = null,
                    onSendMedia = if (canSendMedia) { path, mime, _, _ -> sentMedia += path to mime } else null,
                    onBack = {}, onMediaTap = null, onMessagesLoaded = null, onReact = null, onRetry = null, onDelete = null,
                    onTitleClick = null, supportsReply = true, headerContent = null,
                    composeStyle = style, keyboardStyle = keyboard,
                )
            }
        }
    }

    private fun described(what: String) = rule.onNodeWithContentDescription(what)
    private fun count(what: String) = rule.onAllNodesWithContentDescription(what).fetchSemanticsNodes().size
    private fun awaitShown(what: String) = rule.waitUntil(5_000) { count(what) > 0 }

    private fun openKeyboard() {
        rule.onNode(hasSetTextAction()).performClick()
        rule.waitForIdle()
    }

    @Test
    fun pasteShowsUnderTheLightKeyboardOnceThereIsSomethingToPaste() {
        show()
        openKeyboard()
        assertEquals(0, count(PASTE))
        rule.runOnUiThread { copyText(rule.activity, "see you at 8") }
        described(PASTE).performClick()
        rule.onNodeWithText("see you at 8").assertIsDisplayed()
    }

    @Test
    fun afterAClearTheBarHasBothUndoAndPaste() {
        rule.runOnUiThread { copyText(rule.activity, "hello") }
        show()
        openKeyboard()
        described(PASTE).performClick()
        described(CLEAR_DRAFT).performClick()
        described(PASTE).assertIsDisplayed()
        rule.onNodeWithText(UNDO).performClick()
        rule.onNodeWithText("hello").assertIsDisplayed()
    }

    @Test
    fun textGoesInAtTheCursorOverTheSelection() {
        val draft = TextFieldState("meet at seven", TextRange(8, 13))
        draft.pasteText("8")
        assertEquals("meet at 8", draft.text.toString())
        assertEquals(TextRange(9), draft.selection)
        draft.edit { selection = TextRange(0) }
        draft.pasteText("Let's ")
        assertEquals("Let's meet at 8", draft.text.toString())
    }

    @Test
    fun aPastedPhotoIsShownAndGoesOnlyOnSend() {
        copyPhoto()
        show()
        openKeyboard()
        described(PASTE).performClick()
        awaitShown(PASTED_PHOTO)
        assertTrue(sentMedia.isEmpty(), "nothing sent before Send")

        rule.onAllNodesWithContentDescription("Back").onLast().performClick()
        assertEquals(0, count(PASTED_PHOTO))
        assertTrue(sentMedia.isEmpty() && staged().isEmpty(), "Back drops it")

        openKeyboard()
        described(PASTE).performClick()
        awaitShown(PASTED_PHOTO)
        described(SEND_PASTED).performClick()
        val (path, mime) = sentMedia.single()
        assertEquals("image/jpeg", mime)
        assertContentEquals(photo, File(path).readBytes())
        assertEquals(0, count(PASTED_PHOTO))
    }

    @Test
    fun theAttachSheetOffersPasteOnlyForAPhoto() {
        rule.runOnUiThread { copyText(rule.activity, "words") }
        show(keyboard = KeyboardStyle.SYSTEM)
        described("Attach").performClick()
        assertEquals(0, count(PASTE))
        copyPhoto()
        described(PASTE).performClick()
        awaitShown(PASTED_PHOTO)
        assertEquals(0, count("Close"))
    }

    @Test
    fun aPhotoIsNotOfferedWhereItCantBeSent() {
        copyPhoto()
        show(canSendMedia = false)
        openKeyboard()
        described(HIDE_KEYBOARD).assertExists()
        assertEquals(0, count(PASTE))
    }

    /** Opened as Photon, a file: link from another app could name Photon's own files. */
    @Test
    fun aFileLinkIsNeverPasted() {
        val secret = File(rule.activity.filesDir, "messages.db").apply { writeText("private") }
        copyPhoto(Uri.fromFile(secret))
        show()
        openKeyboard()
        described(PASTE).performClick()
        rule.waitForIdle()
        assertTrue(staged().isEmpty() && count(PASTED_PHOTO) == 0)
    }

    @Test
    fun theFullScreenEditorPastesIntoAnEmptyDraftAndBesideOneWithItsKeyboardHidden() {
        rule.runOnUiThread { copyText(rule.activity, "one") }
        show(style = ComposeStyle.FULL_SCREEN)
        described("Compose").performClick()
        described(PASTE).performClick()
        rule.onNodeWithText("one").assertExists()
        rule.onAllNodesWithContentDescription(PASTE).assertCountEquals(0)
        described(HIDE_KEYBOARD).performClick()
        described(PASTE).performClick()
        rule.onNodeWithText("oneone").assertExists()
        described(HIDE_KEYBOARD).assertExists()
    }

    @Test
    fun aCopiedPhotoIsPhotonsOwnCopyAndOnlyTheLastIsKept() = runBlocking {
        val source = File.createTempFile("photo", ".jpg").apply { writeBytes(photo) }
        val kept = { File(rule.activity.cacheDir, "copied").listFiles().orEmpty().toList() }
        CopiedMedia.copy(rule.activity, source, "image/jpeg")
        CopiedMedia.copy(rule.activity, source, "image/jpeg")
        assertEquals(1, kept().size)
        val clip = assertNotNull(clipboard.primaryClip)
        assertTrue(clip.description.hasMimeType("image/jpeg"))
        assertEquals("content", clip.getItemAt(0).uri.scheme)

        CopiedMedia.prune(rule.activity)
        assertEquals(1, kept().size)
        kept().single().setLastModified(System.currentTimeMillis() - 25L * 60 * 60 * 1000)
        CopiedMedia.prune(rule.activity)
        assertTrue(kept().isEmpty())

        CopiedMedia.copy(rule.activity, source, "image/jpeg")
        copyText(rule.activity, "words")
        assertFalse(kept().isNotEmpty(), "a new copy replaces it")
    }
}
