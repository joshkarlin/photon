package app.photon.data

import org.junit.Test
import kotlin.test.assertEquals

class CallSoundsTest {
    @Test
    fun unsetOrUnknownIsAnalog() {
        assertEquals(CallSounds.ANALOG, CallSounds.resolve(null))
        assertEquals(CallSounds.ANALOG, CallSounds.resolve("PIPS"))
        assertEquals(CallSounds.CAT, CallSounds.resolve("CAT"))
    }

    @Test
    fun cyclingVisitsEverySet() {
        val seen = generateSequence(CallSounds.ANALOG) { it.next() }.take(CallSounds.entries.size + 1).toList()
        assertEquals(CallSounds.entries + CallSounds.ANALOG, seen)
    }
}
