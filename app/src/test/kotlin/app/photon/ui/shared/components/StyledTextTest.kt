package app.photon.ui.shared.components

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
    fun quotesAndMenuTitlesKeepSpoilersCovered() {
        assertEquals("↳ Alice: He $HIDDEN_SPOILER", quoteLabel(ending, "Alice"))
        assertEquals("He $HIDDEN_SPOILER", formatContent(withoutSpoilers(ending)))
    }

    @Test
    fun italicIsUnderlinedWithoutARealFace() {
        fun spans(faces: MessageFaces) = styledText(
            "[ image ] ab", 10,
            listOf(TextStyleRange(TextStyleKind.ITALIC, 0, 2), TextStyleRange(TextStyleKind.STRIKETHROUGH, 1, 9), TextStyleRange(TextStyleKind.BOLD, 0, 1)),
            spoilersShown = false, quoteColor = Color.Gray, faces = faces,
        ).spanStyles

        val real = spans(MessageFaces(heavier = true, italic = true))
        assertEquals(FontStyle.Italic, real[0].item.fontStyle)
        assertEquals(10 to 12, real[0].start to real[0].end)
        assertEquals(11 to 12, real[1].start to real[1].end)
        assertEquals(FontWeight.Bold, real[2].item.fontWeight)

        val plain = spans(MessageFaces(heavier = true, italic = false))
        assertEquals(TextDecoration.Underline, plain[0].item.textDecoration)
        assertEquals(TextDecoration.Underline + TextDecoration.LineThrough, plain.last().item.textDecoration)
        assertEquals(11 to 12, plain.last().start to plain.last().end)
    }
}
