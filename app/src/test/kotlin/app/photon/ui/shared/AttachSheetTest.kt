package app.photon.ui.shared

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.location.Location
import android.location.LocationManager
import android.media.MediaScannerConnection
import android.os.SystemClock
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.photon.chat.FavouriteSticker
import app.photon.chat.FavouriteStickers
import app.photon.data.ComposeStyle
import app.photon.data.KeyboardStyle
import app.photon.data.model.GeoPoint
import app.photon.data.model.Platform
import app.photon.ui.RegisterComposeHostActivity
import app.photon.ui.preview.PreviewSamples
import app.photon.ui.shared.components.ATTACHABLE_FILE_TYPES
import app.photon.ui.shared.components.FINDING_LOCATION
import app.photon.ui.shared.components.NO_FAVOURITES
import app.photon.ui.shared.components.RESCAN_TIMEOUT_MS
import app.photon.ui.theme.PhotonTheme
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Attach's sheet in the thread: Photos and Files, as the platform allows. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi", shadows = [CameraScans::class])
class AttachSheetTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    /** What was sent: the staged path, mime type and the file's own name. */
    private val sentMedia = mutableListOf<Triple<String, String, String?>>()

    private val sentStickers = mutableListOf<String>()
    private val sentLocations = mutableListOf<GeoPoint>()

    @After
    fun forgetScans() = CameraScans.reset()

    /** Lets an app answer "take a photo", as a camera app would. */
    private fun installCameraApp() {
        val resolve = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = "com.example.camera"
                name = "com.example.camera.Capture"
            }
        }
        shadowOf(rule.activity.packageManager).addResolveInfoForIntent(Intent(MediaStore.ACTION_IMAGE_CAPTURE), resolve)
    }

    private fun showDm(
        canSendMedia: Boolean = true,
        style: ComposeStyle = ComposeStyle.INLINE,
        favourites: Flow<FavouriteStickers>? = null,
        canSendLocation: Boolean = false,
    ) {
        rule.setContent {
            PhotonTheme {
                ChatThread(
                    title = PreviewSamples.LONG_DM_TITLE,
                    platform = Platform.WHATSAPP,
                    messages = PreviewSamples.dmMessages,
                    isGroup = false,
                    participantNames = emptyMap(),
                    onSendText = { _, _ -> },
                    onSendAudio = if (canSendMedia) { _, _ -> } else null,
                    onSendMedia = if (canSendMedia) { path, mime, name, _ -> sentMedia += Triple(path, mime, name) } else null,
                    onBack = {},
                    onMediaTap = null,
                    onMessagesLoaded = null,
                    onReact = null,
                    onRetry = null,
                    onDelete = null,
                    onTitleClick = null,
                    supportsReply = true,
                    headerContent = null,
                    favouriteStickers = favourites,
                    onSendSticker = { id, _ -> sentStickers += id },
                    onSendLocation = if (canSendLocation) { point, _ -> sentLocations += point } else null,
                    composeStyle = style,
                    keyboardStyle = KeyboardStyle.SYSTEM,
                )
            }
        }
    }

    private fun described(description: String) = rule.onNodeWithContentDescription(description)

    private fun count(description: String) =
        rule.onAllNodesWithContentDescription(description).fetchSemanticsNodes().size

    private fun openSheet() {
        described("Attach").performClick()
        rule.waitForIdle()
    }

    private fun sheetOpen() = count("Close") > 0

    private fun lastStarted(): Intent = assertNotNull(shadowOf(rule.activity).nextStartedActivityForResult).intent

    @Test
    fun evenWithACameraAppTheSheetOffersOnlyPhotosAndFiles() {
        installCameraApp()
        showDm()
        openSheet()
        listOf("Photos", "Files", "Close").forEach { described(it).assertExists() }
        rule.onAllNodesWithContentDescription("Camera").assertCountEquals(0)
        // Voice notes stay a top-level control, not part of the sheet.
        rule.onAllNodesWithContentDescription("Voice note").assertCountEquals(1)
    }

    @Test
    fun withoutACameraAppThereIsNoCamera() {
        showDm()
        openSheet()
        rule.onAllNodesWithContentDescription("Camera").assertCountEquals(0)
        described("Photos").assertExists()
        described("Files").assertExists()
    }

    private fun favourites(vararg ids: String, loading: Boolean = false) =
        FavouriteStickers(ids.map { FavouriteSticker(it, "/nowhere/$it.webp") }, loading)

    @Test
    fun stickersAreOfferedOnlyWhereThereAreFavourites() {
        showDm()
        openSheet()
        rule.onAllNodesWithContentDescription("Stickers").assertCountEquals(0)
    }

    @Test
    fun tappingAStickerSendsItAndReturnsToTheThread() {
        showDm(favourites = flowOf(favourites("a", "b", "c", "d")))
        openSheet()
        described("Stickers").performClick()
        rule.waitForIdle()
        assertFalse(sheetOpen())
        rule.onAllNodesWithContentDescription("Send sticker").assertCountEquals(4)[3].performClick()
        rule.waitForIdle()
        assertEquals(listOf("d"), sentStickers)
        assertEquals(0, count("Send sticker"))
    }

    @Test
    fun theStickersPageSaysWhenThereAreNone() {
        val shown = MutableStateFlow(favourites(loading = true))
        showDm(favourites = shown)
        openSheet()
        described("Stickers").performClick()
        rule.onNodeWithText("downloading…").assertExists()
        shown.value = favourites()
        rule.waitForIdle()
        rule.onNodeWithText(NO_FAVOURITES).assertExists()

        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onAllNodesWithText(NO_FAVOURITES).assertCountEquals(0)
        assertEquals(emptyList(), sentStickers)
    }

    private fun fix(latitude: Double, longitude: Double, accuracy: Float) = Location(LocationManager.GPS_PROVIDER).apply {
        this.latitude = latitude
        this.longitude = longitude
        this.accuracy = accuracy
        time = System.currentTimeMillis()
        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
    }

    /** Nothing goes until Send, which only shows once the phone is found. */
    @Test
    fun locationFindsThePhoneAndSendsOnlyOnSend() {
        shadowOf(rule.activity.application).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        val gps = shadowOf(rule.activity.getSystemService(LocationManager::class.java))
        gps.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        showDm(canSendMedia = false, canSendLocation = true)
        openSheet()
        described("Location").performClick()
        rule.waitForIdle()
        assertFalse(sheetOpen())
        rule.onNodeWithText(FINDING_LOCATION).assertExists()
        assertEquals(0, count("Send location"))

        rule.runOnUiThread { gps.simulateLocation(fix(51.50136412, -0.14189034, accuracy = 11.2f)) }
        rule.waitUntil(5_000) { count("Send location") == 1 }
        rule.onNodeWithText("within 12 m").assertExists()
        rule.onNodeWithText("51.5014, -0.1419").assertExists()
        assertEquals(emptyList(), sentLocations)

        described("Send location").performClick()
        rule.waitForIdle()
        assertEquals(listOf(GeoPoint(51.501364, -0.14189)), sentLocations)
        assertEquals(0, count("Send location"))
        assertEquals(0, gps.locationUpdateListeners.size)
    }

    @Test
    fun aPlatformThatCantSendMediaHasNoAttach() {
        installCameraApp()
        showDm(canSendMedia = false)
        rule.onAllNodesWithContentDescription("Attach").assertCountEquals(0)
    }

    @Test
    fun theChevronAndBackCloseTheSheet() {
        showDm()
        openSheet()
        described("Close").performClick()
        assertFalse(sheetOpen())

        openSheet()
        // The sheet's Back, over the thread's.
        assertEquals(2, count("Back"))
        rule.onAllNodesWithContentDescription("Back")[1].performClick()
        assertFalse(sheetOpen())

        openSheet()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertFalse(sheetOpen())
    }

    @Test
    fun fullScreenComposeOpensTheSameSheet() {
        showDm(style = ComposeStyle.FULL_SCREEN)
        openSheet()
        described("Photos").assertExists()
    }

    /** The picker leaves out a photo Android hasn't reread, and doesn't notice it later. */
    @Test
    fun photosHasTheCameraFoldersRereadThenOpensThePhotoPicker() {
        showDm()
        openSheet()
        described("Photos").performClick()
        rule.waitForIdle()
        assertFalse(sheetOpen())
        assertEquals(listOf("Pictures", "Movies", "DCIM"), CameraScans.requested.single().map { File(it).name })
        assertNull(shadowOf(rule.activity).nextStartedActivityForResult)

        CameraScans.finish("Pictures")
        rule.waitForIdle()
        assertNull(shadowOf(rule.activity).nextStartedActivityForResult)

        CameraScans.finish("Movies")
        CameraScans.finish("DCIM")
        rule.waitForIdle()
        assertEquals(MediaStore.ACTION_PICK_IMAGES, lastStarted().action)
    }

    @Test
    fun photosOpensThePickerAnywayWhenTheRereadIsSlow() {
        showDm()
        openSheet()
        described("Photos").performClick()
        rule.mainClock.advanceTimeBy(RESCAN_TIMEOUT_MS + 100)
        rule.waitForIdle()
        assertEquals(MediaStore.ACTION_PICK_IMAGES, lastStarted().action)

        // The rescan finishing late opens nothing more.
        CameraScans.finish("DCIM")
        rule.waitForIdle()
        assertNull(shadowOf(rule.activity).nextStartedActivityForResult)
    }

    @Test
    fun tappingPhotosAgainWhileItOpensOpensOnePicker() {
        showDm()
        repeat(2) {
            openSheet()
            described("Photos").performClick()
            rule.waitForIdle()
        }
        CameraScans.finish("DCIM")
        rule.waitForIdle()
        lastStarted()
        assertNull(shadowOf(rule.activity).nextStartedActivityForResult)
        assertEquals(1, CameraScans.requested.size)
    }

    @Test
    fun filesOpensTheDocumentPickerForPhotosVideosAndDocuments() {
        showDm()
        openSheet()
        described("Files").performClick()
        val intent = lastStarted()
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, intent.action)
        assertContentEquals(ATTACHABLE_FILE_TYPES, intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES))
        assertFalse(sheetOpen())
    }

    /** A document from Files is staged under Photon's name and sent with its own. */
    @Test
    fun aPickedFileIsStagedAndSentWithItsOwnName() {
        PickedDocumentProvider.install()
        PickedDocumentProvider.displayName = "Invoice 03/2026.pdf"
        PickedDocumentProvider.file = File(rule.activity.cacheDir, "picked").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        try {
            showDm()
            openSheet()
            described("Files").performClick()
            shadowOf(rule.activity).receiveResult(
                lastStarted(), Activity.RESULT_OK, Intent().setData(PickedDocumentProvider.DOCUMENT),
            )
            rule.waitUntil(5_000) { sentMedia.isNotEmpty() }

            val (path, mime, name) = sentMedia.single()
            assertEquals("Invoice 03_2026.pdf", name)
            assertEquals("application/pdf", mime)
            val staged = File(path)
            assertEquals(rule.activity.filesDir, staged.parentFile)
            assertTrue(staged.name.matches(Regex("send_media_\\d+\\.pdf")), staged.name)
            assertContentEquals(byteArrayOf(4, 5, 6), staged.readBytes())
        } finally {
            PickedDocumentProvider.reset()
        }
    }
}

/** Android's media scanner, which here answers only when a test says so. */
@Implements(MediaScannerConnection::class)
class CameraScans {
    companion object {
        val requested = mutableListOf<List<String>>()
        private var callback: MediaScannerConnection.OnScanCompletedListener? = null

        @JvmStatic
        @Implementation
        fun scanFile(
            context: Context,
            paths: Array<String>,
            mimeTypes: Array<String>?,
            callback: MediaScannerConnection.OnScanCompletedListener?,
        ) {
            requested += paths.toList()
            this.callback = callback
        }

        /** Answers for one folder, as if it weren't there: a null uri. */
        fun finish(folder: String) {
            callback?.onScanCompleted(requested.last().single { File(it).name == folder }, null)
        }

        fun reset() {
            requested.clear()
            callback = null
        }
    }
}
