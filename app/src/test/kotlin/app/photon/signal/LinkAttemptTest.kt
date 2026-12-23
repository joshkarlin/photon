package app.photon.signal

import org.junit.Test
import org.whispersystems.signalservice.api.push.exceptions.NonSuccessfulResponseCodeException
import org.whispersystems.signalservice.internal.push.DeviceLimit
import org.whispersystems.signalservice.internal.push.DeviceLimitExceededException
import java.io.IOException
import java.util.concurrent.CancellationException
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LinkAttemptTest {
    private var now = 0L
    private val events = mutableListOf<LinkEvent>()
    private val attempt = LinkAttempt(lifespanMs = 90_000, now = { now }, onEvent = { events += it })

    /** The library closes the socket after 90 s, and reports it twice. */
    @Test
    fun aCodeNobodyScannedExpires() {
        attempt.code("sgnl://one")
        now = 90_000
        attempt.socketClosed(CancellationException("scope closed"))
        attempt.socketClosed(IOException("Did not complete a registration within 90 seconds"))
        assertEquals(listOf(LinkEvent.Code("sgnl://one"), LinkEvent.Expired), events)
    }

    @Test
    fun aSocketLostEarlierFailed() {
        now = 3_000
        attempt.socketClosed(IOException("Unable to resolve host"))
        assertEquals(listOf<LinkEvent>(LinkEvent.Failed("Couldn't reach Signal. Check your connection, then try again.")), events)
    }

    /** Once scanned, only the registration's own result counts. */
    @Test
    fun theSocketClosingAfterAScanIsNotAnEnd() {
        attempt.scanned()
        now = 90_000
        attempt.socketClosed(IOException("closed"))
        attempt.linked()
        assertEquals(listOf(LinkEvent.Scanned, LinkEvent.Linked), events)
    }

    @Test
    fun aRefusedRegistrationSaysWhy() {
        attempt.scanned()
        attempt.registrationFailed(DeviceLimitExceededException(DeviceLimit()))
        assertTrue("linked devices" in (events.last() as LinkEvent.Failed).reason)
        assertEquals("Signal didn't accept the link. Try again.", linkFailureText(NonSuccessfulResponseCodeException(403)))
        assertEquals("Linking didn't work. Try again.", linkFailureText(IllegalStateException("No ACI in provision message")))
    }

    @Test
    fun aPageThatWasLeftHearsNothing() {
        attempt.abandon()
        attempt.code("sgnl://one")
        attempt.socketClosed(CancellationException())
        attempt.linked()
        assertEquals(emptyList(), events)
    }
}
