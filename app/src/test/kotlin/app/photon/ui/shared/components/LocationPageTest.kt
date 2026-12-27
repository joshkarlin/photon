package app.photon.ui.shared.components

import android.location.Location
import androidx.activity.ComponentActivity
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
import app.photon.data.model.GeoPoint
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
import kotlin.test.assertSame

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
}
