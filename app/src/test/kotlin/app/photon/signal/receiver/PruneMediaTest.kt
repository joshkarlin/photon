package app.photon.signal.receiver

import app.photon.signal.PlannedRow
import app.photon.signal.db.deleteMessage
import app.photon.signal.db.getMessage
import app.photon.signal.db.insertIncomingRows
import app.photon.signal.db.updateMediaUrl
import app.photon.signal.db.upsertConversation
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Downloaded media goes after a few minutes, but a sticker stays with its message. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class PruneMediaTest {
    private val alice = "00000000-0000-4000-8000-00000000a11c"
    private lateinit var fx: ReceiverFixture

    @Before
    fun setUp() {
        fx = ReceiverFixture("00000000-0000-4000-8000-00000000000a")
        fx.db.upsertConversation(jid = alice, name = null, isGroup = false)
    }

    @After
    fun tearDown() = fx.close()

    private fun downloaded(id: String, contentType: String, ageMinutes: Long = 60): File {
        fx.db.insertIncomingRows(id, listOf(PlannedRow(contentType, null)), alice, alice, timestamp = 1)
        val file = File(File(fx.context.filesDir, "signal_media").apply { mkdirs() }, "$id.webp")
        file.writeText("x")
        file.setLastModified(System.currentTimeMillis() - ageMinutes * 60_000)
        fx.db.updateMediaUrl(id, file.absolutePath)
        return file
    }

    @Test
    fun stickersStayUntilTheirMessageGoes() {
        val attachments = Attachments(fx.context, fx.db) { null }
        val sticker = downloaded("${alice}_1_aa", "sticker")
        val photo = downloaded("${alice}_2_bb", "image")
        val fresh = downloaded("${alice}_3_cc", "image", ageMinutes = 1)

        attachments.pruneMedia()

        assertTrue(sticker.exists())
        assertEquals(sticker.absolutePath, fx.db.getMessage("${alice}_1_aa")?.mediaUrl)
        assertFalse(photo.exists())
        assertNull(fx.db.getMessage("${alice}_2_bb")?.mediaUrl)
        assertTrue(fresh.exists())

        fx.db.deleteMessage("${alice}_1_aa")
        attachments.pruneMedia()
        assertFalse(sticker.exists())
    }
}
