package app.photon.signal

import org.junit.Test
import java.io.File
import kotlin.test.assertEquals

class PrivateLogTest {
    @Test
    fun idsAndNumbersAreCut() {
        assertEquals("Sent message to …a11c", withoutIds("Sent message to 00000000-0000-4000-8000-00000000a11c"))
        assertEquals("row …a11c_1700000000000_7f gone", withoutIds("row 00000000-0000-4000-8000-00000000a11c_1700000000000_7f gone"))
        assertEquals("group …AAcd: fetched", withoutIds("group ${"A".repeat(41)}cd=: fetched"))
        assertEquals("number …0123", withoutIds("number +447700900123"))
        assertEquals("device 3, 1700000000000, HTTP 403", withoutIds("device 3, 1700000000000, HTTP 403"))
    }

    /** Everything Signal logs through it. */
    @Test
    fun nothingInSignalUsesAndroidsLogDirectly() {
        val offenders = File("src/main/kotlin/app/photon/signal").walk()
            .filter { it.name.endsWith(".kt") && it.name != "PrivateLog.kt" }
            .filter { "android.util.Log" in it.readText() }
        assertEquals(emptyList(), offenders.map { it.name }.toList())
    }
}
