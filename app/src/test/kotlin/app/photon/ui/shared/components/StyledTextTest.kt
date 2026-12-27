package app.photon.ui.shared.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import app.photon.data.model.HIDDEN_SPOILER
import app.photon.data.model.Message
import app.photon.data.model.MessageStatus
import app.photon.data.model.TextStyleKind
import app.photon.data.model.TextStyleRange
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

/** Styled text in the thread, and spoilers that wait for a tap. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(manifest = Config.NONE, sdk = [34], qualifiers = "w360dp-h413dp-480dpi")
class StyledTextTest {

    private val rule = createComposeRule()

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    private fun message(body: String, vararg styles: TextStyleRange, type: String = "text") = Message(
        id = "m1", conversationJid = "c", senderJid = "alice", timestamp = 1_700_000_000, contentType = type, textBody = body,
        mediaUrl = null, mediaMime = null, mediaSize = null, thumbnailPath = null, stickerPackId = null, replyToId = null,
        editVersion = 0, isFromMe = false, status = MessageStatus.READ, textStyles = styles.toList(),
    )

    private val ending = message("He 🎉 dies", TextStyleRange(TextStyleKind.SPOILER, 3, 10))

    @Test
    fun aTapUncoversASpoilerBeforeItOpensMedia() {
        var opened = 0
        val photo = ending.copy(contentType = "image")
        rule.setContent { PhotonTheme { MessageRow(photo, startsBurst = true, onMediaTap = { opened++ }) } }

        rule.onAllNodesWithText("dies", substring = true).assertCountEquals(0)
        rule.onAllNodesWithText("🎉", substring = true).assertCountEquals(0)
        rule.onNodeWithText("[ image ] He", substring = true).performClick()
        rule.onNodeWithText("[ image ] He 🎉 dies").assertExists()
        assertEquals(0, opened)
        rule.onNodeWithText("[ image ] He 🎉 dies").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun quotesKeepSpoilersCovered() {
        assertEquals("↳ Alice: He $HIDDEN_SPOILER", quoteLabel(ending, "Alice"))
    }

    @Test
    fun theLongPressPageKeepsSpoilersCovered() {
        rule.setContent {
            PhotonTheme {
                MessageActions(
                    ending, listOf(MessageAction.REPLY), onReply = {}, onReact = {}, onEdit = {}, onRetry = {}, onOpenMap = {}, onCopyText = {}, onCopyMedia = {}, onDelete = {}, onDismiss = {},
                )
            }
        }
        rule.onNodeWithText("He $HIDDEN_SPOILER").assertExists()
        rule.onAllNodesWithText("dies", substring = true).assertCountEquals(0)
    }

    /** The first tap showed one ending; an edit's new one waits for its own tap. */
    @Test
    fun anEditCoversTheSpoilerAgain() {
        var shown by mutableStateOf(ending)
        rule.setContent { PhotonTheme { MessageRow(shown, startsBurst = true, onMediaTap = {}) } }
        rule.onNodeWithText("He", substring = true).performClick()
        rule.onNodeWithText("He 🎉 dies").assertExists()

        shown = ending.copy(textBody = "He 🎉 runs")
        rule.waitForIdle()
        rule.onAllNodesWithText("runs", substring = true).assertCountEquals(0)
    }

    /** A caption's styles start after its "[ image ] " label. */
    @Test
    fun stylesLandOnTheirText() {
        val spans = styledText(
            "[ image ] ab", 10,
            listOf(TextStyleRange(TextStyleKind.ITALIC, 0, 2), TextStyleRange(TextStyleKind.STRIKETHROUGH, 1, 9), TextStyleRange(TextStyleKind.BOLD, 0, 1)),
            spoilersShown = false, quoteColor = Color.Gray,
        ).spanStyles

        assertEquals(listOf(10 to 12, 11 to 12, 10 to 11), spans.map { it.start to it.end })
        assertEquals(FontStyle.Italic, spans[0].item.fontStyle)
        assertEquals(TextDecoration.LineThrough, spans[1].item.textDecoration)
        assertEquals(FontWeight.Bold, spans[2].item.fontWeight)
    }
}
