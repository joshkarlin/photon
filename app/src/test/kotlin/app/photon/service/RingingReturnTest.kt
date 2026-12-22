package app.photon.service

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Unlocking brings back a ringing call's page. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], application = Application::class)
class RingingReturnTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val scope = CoroutineScope(Dispatchers.Main)
    private val ringing = MutableStateFlow(emptyMap<String, String>())
    private val opened = mutableListOf<String>()
    private var inFront = false

    private fun start() {
        scope.launch {
            returnToRingingCall(app, ringing, { inFront }) { callId, jid ->
                opened += "$callId $jid"
                inFront = true
            }
        }
        settle()
    }

    private fun settle(ms: Long = 0) = ShadowLooper.idleMainLooper(ms, java.util.concurrent.TimeUnit.MILLISECONDS)

    private fun listening() = shadowOf(app).registeredReceivers.any { it.intentFilter.hasAction(Intent.ACTION_USER_PRESENT) }

    private fun unlock() {
        app.sendBroadcast(Intent(Intent.ACTION_USER_PRESENT))
        settle()
    }

    @After
    fun tearDown() = scope.cancel()

    @Test
    fun unlockingBringsTheRingingPageBackOnce() {
        start()
        ringing.value = mapOf("C1" to "alice")
        settle()
        unlock()
        settle(3_000)
        assertEquals(listOf("C1 alice"), opened)
    }

    @Test
    fun aPageStillInFrontIsLeftAlone() {
        start()
        ringing.value = mapOf("C1" to "alice")
        inFront = true
        settle()
        unlock()
        settle(3_000)
        assertTrue(opened.isEmpty())
    }

    /** The home screen may cover the page after the first look. */
    @Test
    fun aPageCoveredLateIsBroughtBack() {
        start()
        ringing.value = mapOf("C1" to "alice")
        inFront = true
        settle()
        unlock()
        settle(1_000)
        inFront = false
        settle(2_000)
        assertEquals(listOf("C1 alice"), opened)
    }

    @Test
    fun itListensOnlyWhileACallRings() {
        start()
        assertFalse(listening())
        ringing.value = mapOf("C1" to "alice")
        settle()
        assertTrue(listening())
        unlock()
        ringing.value = emptyMap()
        settle(3_000)
        assertFalse(listening())
        assertTrue(opened.isEmpty())
    }
}
