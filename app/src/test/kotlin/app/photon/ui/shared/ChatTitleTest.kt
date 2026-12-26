package app.photon.ui.shared

import com.thelightphone.sdk.ui.LightTopBarCenter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals

/** The thread's title, and the timer line under it while messages disappear. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatTitleTest {

    @Test
    fun aTimerPutsALineUnderTheTitle() {
        val onClick = {}
        assertEquals(
            LightTopBarCenter.TwoLineDetail("Sam", "disappearing · 1 week", onClick = onClick),
            chatTitle("Sam", 7 * 24 * 3600L, onClick),
        )
        assertEquals(LightTopBarCenter.Text("Sam", onClick = null), chatTitle("Sam", 0, null))
    }

    @Test
    fun aLostConnectionComesBeforeTheTimer() {
        assertEquals(
            LightTopBarCenter.TwoLineDetail("Sam", "connecting", onClick = null),
            chatTitle("Sam", 7 * 24 * 3600L, null, connection = "connecting"),
        )
    }

    @Test
    fun onlyAConnectionLostForAWhileIsMentioned() = runTest {
        val states = MutableStateFlow("connected")
        val lines = mutableListOf<String?>()
        backgroundScope.launch { connectionLines(states).collect { lines += it } }
        runCurrent()

        states.value = "connecting"
        advanceTimeBy(CONNECTION_LINE_DELAY_MS - 1)
        states.value = "connected"
        advanceTimeBy(60_000)
        assertEquals(setOf<String?>(null), lines.toSet())

        states.value = "disconnected"
        advanceTimeBy(CONNECTION_LINE_DELAY_MS + 1)
        assertEquals("disconnected", lines.last())
        states.value = "connected"
        runCurrent()
        assertEquals(null, lines.last())
    }
}
