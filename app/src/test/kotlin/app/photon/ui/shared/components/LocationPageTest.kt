package app.photon.ui.shared.components

import android.Manifest
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import app.photon.data.model.GeoPoint
import app.photon.ui.RegisterComposeHostActivity
import app.photon.ui.theme.PhotonTheme
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi")
class LocationPageTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    /** Send is there only once there's somewhere to send. */
    @Test
    fun everyStateButFoundHasNothingToSend() {
        var state by mutableStateOf<LocationState?>(null)
        val sent = mutableListOf<GeoPoint>()
        rule.setContent { PhotonTheme { LocationContent("Mum", state, onSend = { sent += it }, onBack = {}) } }
        fun noSend() = rule.onAllNodesWithContentDescription(SEND_LOCATION).assertCountEquals(0)

        noSend()
        mapOf(
            LocationState.NotAllowed to LOCATION_NOT_ALLOWED,
            LocationState.Off to LOCATION_OFF,
            LocationState.Finding to FINDING_LOCATION,
        ).forEach { (now, text) ->
            state = now
            rule.waitForIdle()
            rule.onNodeWithText(text).assertExists()
            noSend()
        }

        val here = GeoPoint(51.5007, -0.1246)
        state = LocationState.Found(here, 850f)
        rule.waitForIdle()
        rule.onNodeWithText("within 850 m").assertExists()
        rule.onNodeWithContentDescription(SEND_LOCATION).performClick()
        assertEquals(listOf(here), sent)
    }

    @Test
    fun aSlowFixSaysWhy() {
        rule.setContent { PhotonTheme { LocationContent("Mum", LocationState.Finding, onSend = {}, onBack = {}) } }
        rule.onAllNodesWithText(FINDING_IS_SLOW).assertCountEquals(0)
        rule.mainClock.advanceTimeBy(SLOW_FIX_MS + 100)
        rule.waitForIdle()
        rule.onNodeWithText(FINDING_IS_SLOW).assertExists()
    }

    @Test
    fun accuracyIsRoundedUp() {
        assertEquals("within 1 m", accuracyText(0.3f))
        assertEquals("within 13 m", accuracyText(12.4f))
        assertEquals("within 2 km", accuracyText(1_100f))
        assertEquals("found, accuracy unknown", accuracyText(null))
    }

    @Test
    fun theCloserFixIsKeptUntilItGetsOld() {
        fun fix(accuracy: Float?, seconds: Long) = Location("gps").apply {
            accuracy?.let { this.accuracy = it }
            elapsedRealtimeNanos = seconds * 1_000_000_000
        }
        val good = fix(10f, 100)
        val rough = fix(500f, 105)
        val later = fix(30f, 111)
        assertSame(rough, betterFix(null, rough))
        assertSame(good, betterFix(rough, good))
        assertSame(good, betterFix(good, rough))
        assertSame(good, betterFix(good, fix(null, 105)))
        assertSame(later, betterFix(good, later))
    }

    /** In a car, the closest fix is soon somewhere else. */
    @Test
    fun aPhoneThatHasMovedOnTakesTheNewFix() {
        fun fix(latitude: Double, accuracy: Float, seconds: Long) = Location("gps").apply {
            this.latitude = latitude
            longitude = -0.1246
            this.accuracy = accuracy
            elapsedRealtimeNanos = seconds * 1_000_000_000
        }
        val before = fix(51.5000, 5f, 100)
        val wobble = fix(51.50005, 6f, 101) // about 6 m away
        val moved = fix(51.5003, 6f, 101) // about 33 m away
        assertSame(before, betterFix(before, wobble))
        assertSame(moved, betterFix(before, moved))
    }

    private val manager get() = shadowOf(rule.activity.getSystemService(LocationManager::class.java))

    private fun allow(vararg permissions: String) = shadowOf(rule.activity.application).grantPermissions(*permissions)

    /** The page itself, with Android's permission dialog answered at once. */
    private fun showPage(onAsk: () -> Unit = {}) {
        val registry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                onAsk()
                dispatchResult(requestCode, emptyMap<String, Boolean>())
            }
        }
        val owner = object : ActivityResultRegistryOwner {
            override val activityResultRegistry = registry
        }
        rule.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                PhotonTheme { LocationPage("Mum", onSend = {}, onClose = {}) }
            }
        }
        rule.waitForIdle()
    }

    private fun leaveAndReturn(meanwhile: () -> Unit = {}) {
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        meanwhile()
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
    }

    @Test
    fun aRefusalSaysSoUntilItsAllowedInAndroidsSettings() {
        manager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        var asked = 0
        showPage { asked++ }
        assertEquals(1, asked)
        rule.onNodeWithText(LOCATION_NOT_ALLOWED).assertExists()
        assertEquals(0, manager.locationUpdateListeners.size)

        leaveAndReturn()
        rule.onNodeWithText(LOCATION_NOT_ALLOWED).assertExists()

        leaveAndReturn { allow(Manifest.permission.ACCESS_FINE_LOCATION) }
        rule.onNodeWithText(FINDING_LOCATION).assertExists()
        assertEquals(1, asked)
    }

    @Test
    fun anApproximateLocationWillDo() {
        manager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        showPage { allow(Manifest.permission.ACCESS_COARSE_LOCATION) }
        rule.onNodeWithText(FINDING_LOCATION).assertExists()
    }

    @Test
    fun locationTurnedOnWhileThePageIsOpenIsNoticed() {
        allow(Manifest.permission.ACCESS_FINE_LOCATION)
        manager.setProviderEnabled(LocationManager.GPS_PROVIDER, false)
        manager.setLocationEnabled(false)
        showPage()
        rule.onNodeWithText(LOCATION_OFF).assertExists()

        rule.runOnUiThread {
            manager.setLocationEnabled(true)
            manager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        }
        rule.waitForIdle()
        rule.onNodeWithText(FINDING_LOCATION).assertExists()
    }

    /** Photon reads where the phone is only while the page is on screen, and afresh each time. */
    @Test
    fun leavingThePageStopsFindingThePhone() {
        allow(Manifest.permission.ACCESS_FINE_LOCATION)
        manager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        showPage()
        assertTrue(manager.locationUpdateListeners.isNotEmpty())
        rule.runOnUiThread {
            manager.simulateLocation(
                Location(LocationManager.GPS_PROVIDER).apply {
                    latitude = 51.5007
                    longitude = -0.1246
                    accuracy = 8f
                    time = System.currentTimeMillis()
                    elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                },
            )
        }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("within 8 m").fetchSemanticsNodes().isNotEmpty() }

        leaveAndReturn { assertEquals(0, manager.locationUpdateListeners.size) }
        assertTrue(manager.locationUpdateListeners.isNotEmpty())
        rule.onNodeWithText(FINDING_LOCATION).assertExists()
    }
}
