package app.photon.service

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class WhatsAppUpdateTest {
    @Test
    fun pairErrorsReadAsSentences() {
        assertEquals(WhatsAppUpdate.EXPLANATION, WhatsAppUpdate.pairErrorText("client_outdated"))
        listOf("phone_outdated", "phone_number", "rate_limited", "failed").forEach {
            assertFalse(it in WhatsAppUpdate.pairErrorText(it).split(" "), it)
        }
    }

    /** An error nobody worded isn't shown raw. */
    @Test
    fun anythingElseIsPlain() {
        assertEquals("Linking didn't work. Try again.", WhatsAppUpdate.pairErrorText("dial tcp 1.2.3.4:443: i/o timeout"))
    }
}
