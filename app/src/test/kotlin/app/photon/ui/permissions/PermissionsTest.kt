package app.photon.ui.permissions

import org.junit.Test
import kotlin.test.assertEquals

/** Permissions are asked for where they're first needed, once. */
class PermissionsTest {
    private fun first(
        asked: Boolean? = false,
        whatsappState: String? = "connected",
        signalLinked: Boolean = false,
        smsAllowed: Boolean = false,
        missing: Boolean = true,
    ) = shouldAskFirstPermissions(asked, whatsappState, signalLinked, smsAllowed, missing)

    @Test
    fun notificationsAndContactsAreAskedOnceAPlatformIsLinked() {
        assertEquals(true, first())
        assertEquals(true, first(whatsappState = "logged_out", signalLinked = true))
        assertEquals(true, first(whatsappState = null, signalLinked = true))
    }

    /** Someone using only SMS wants names too. */
    @Test
    fun theyAreAskedOnceSmsIsAllowed() {
        assertEquals(true, first(whatsappState = "logged_out", smsAllowed = true))
    }

    @Test
    fun nothingIsAskedBeforeAPlatformIsLinked() {
        assertEquals(false, first(whatsappState = "logged_out"))
        assertEquals(false, first(whatsappState = null))
        // An unpaired bridge reports these too, before it says "logged_out".
        assertEquals(false, first(whatsappState = "disconnected"))
        assertEquals(false, first(whatsappState = "connecting"))
    }

    @Test
    fun theyAreAskedOnlyOnceAndOnlyWhileMissing() {
        assertEquals(false, first(asked = true))
        assertEquals(false, first(missing = false))
        // Not before the stored answer is read.
        assertEquals(false, first(asked = null))
    }

    @Test
    fun smsIsAskedOnceWhileMissing() {
        assertEquals(true, shouldAskSms(asked = false, granted = false))
        assertEquals(false, shouldAskSms(asked = true, granted = false))
        assertEquals(false, shouldAskSms(asked = false, granted = true))
        assertEquals(false, shouldAskSms(asked = null, granted = false))
    }
}
