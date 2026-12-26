package app.photon.ui.shared.components

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import app.photon.chat.ChatBackendException
import app.photon.data.model.Message
import app.photon.ui.RegisterComposeHostActivity
import app.photon.ui.preview.PreviewSamples
import app.photon.ui.theme.PhotonTheme
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Stickers in the thread: drawn in place, or "[ sticker ]" when they can't be. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi")
class StickersTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    @get:Rule val folder = TemporaryFolder()

    private val label = "[ sticker ]"
    private val asked = mutableListOf<String>()
    private var opened = 0

    private fun image(name: String = "s.webp"): File = folder.newFile(name).also { file ->
        file.outputStream().use {
            Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, it)
        }
    }

    private fun sticker(file: File? = null, mime: String? = "image/webp"): Message =
        PreviewSamples.newRowMessages.first().copy(
            id = "s", contentType = "sticker", textBody = null, mediaUrl = file?.path, mediaMime = mime,
        )

    private fun stickers(answer: () -> String?) = Stickers { id ->
        asked += id
        answer()
    }

    private var msg by mutableStateOf(sticker())

    private fun show(message: Message, stickers: Stickers?) {
        msg = message
        rule.setContent {
            PhotonTheme { MessageRow(msg, startsBurst = true, onMediaTap = { opened++ }, stickers = stickers) }
        }
        rule.waitForIdle()
    }

    private fun images() = rule.onAllNodesWithContentDescription("Sticker").fetchSemanticsNodes().size
    private fun labels() = rule.onAllNodesWithText(label).fetchSemanticsNodes().size

    @Test
    fun oneThatIsHereIsDrawnAndOpensWhenTapped() {
        show(sticker(image()), stickers { error("asked for it") })
        assertEquals(1 to 0, images() to labels())
        rule.onNodeWithContentDescription("Sticker").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun oneThatIsNotHereIsFetched() {
        val file = image()
        show(sticker(), stickers { file.path })
        rule.waitUntil(5_000) { images() == 1 }
        assertEquals(listOf("s"), asked)
    }

    @Test
    fun oneThatCannotBeFetchedReadsStickerUntilARetry() {
        var file: File? = null
        val stickers = stickers { file?.path ?: throw ChatBackendException("offline") }
        show(sticker(), stickers)
        rule.waitUntil(5_000) { labels() == 1 }
        rule.onNodeWithText(label).performClick()
        assertEquals(listOf("s") to 1, asked to opened)

        file = image()
        stickers.retry()
        rule.waitUntil(5_000) { images() == 1 }
        assertEquals(0, labels())
    }

    /** Opening one that failed downloads it, so it shows on the way back. */
    @Test
    fun openingOneShowsItInTheChat() {
        var file: File? = null
        val stickers = stickers { file?.path }
        show(sticker(), stickers)
        rule.waitUntil(5_000) { labels() == 1 }
        file = image()
        stickers.retry("another")
        rule.waitForIdle()
        assertEquals(1, labels())
        stickers.retry("s")
        rule.waitUntil(5_000) { images() == 1 }
    }

    /** The bridge or receiver finished its own download after the chat's failed. */
    @Test
    fun aFileTurningUpReplacesTheLabel() {
        show(sticker(), stickers { null })
        rule.waitUntil(5_000) { labels() == 1 }
        msg = sticker(image())
        rule.waitUntil(5_000) { images() == 1 }
        assertEquals(listOf("s"), asked)
    }

    @Test
    fun aBrokenImageReadsSticker() {
        val broken = folder.newFile("broken.webp").apply { writeText("not an image") }
        show(sticker(broken), stickers { error("asked for it") })
        rule.waitUntil(5_000) { labels() == 1 }
        assertEquals(0, images())
    }

    @Test
    fun anAnimationIsNeverFetched() {
        show(sticker(mime = "application/was"), stickers { error("asked for it") })
        assertEquals(1, labels())
        assertEquals(emptyList(), asked)
    }

    @Test
    fun withoutStickersItIsTheLabel() {
        show(sticker(image()), null)
        assertEquals(0 to 1, images() to labels())
    }

    /** Two in a row are still two messages. */
    @Test
    fun aPairKeepsEachStickerItsOwn() {
        val file = image()
        val (a, b) = listOf("a", "b").map { sticker(file).copy(id = it) }
        val events = mutableListOf<String>()
        rule.setContent {
            PhotonTheme {
                StickerPairRow(
                    a, b, startsBurst = true, stickers = stickers { null }, senderName = "Mum",
                    canReply = { true }, onReply = { events += "reply ${it.id}" }, onMediaTap = { events += "open ${it.id}" },
                    onLongPress = { { events += "menu ${it.id}" } },
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Mum").assertExists()
        val drawn = rule.onAllNodesWithContentDescription("Sticker")
        val (left, right) = drawn.fetchSemanticsNodes().map { it.boundsInRoot }
        assertEquals(left.top, right.top)
        assertTrue(left.right < right.left)
        drawn[0].performClick()
        drawn[1].performClick()
        drawn[1].performTouchInput { longClick() }
        drawn[1].performTouchInput { swipeRight(startX = 5f, endX = width - 1f) }
        rule.waitForIdle()
        assertEquals(listOf("open a", "open b", "menu b", "reply b"), events)
    }
}
