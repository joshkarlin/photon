package app.photon.service

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WhatsAppUpdateTest {
    @Test
    fun pairErrorsReadAsSentences() {
        assertEquals(WhatsAppUpdate.EXPLANATION, WhatsAppUpdate.pairErrorText("client_outdated"))
        assertEquals("The QR code expired. Go back and try again.", WhatsAppUpdate.pairErrorText("qr_timeout"))
        assertEquals("websocket not connected", WhatsAppUpdate.pairErrorText("websocket not connected"))
    }

    @Test
    fun alreadyConnectedIsIgnored() {
        assertNull(WhatsAppUpdate.pairErrorText("Already connected"))
    }
}
