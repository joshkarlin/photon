package app.photon.signal

import org.whispersystems.signalservice.api.push.exceptions.NonSuccessfulResponseCodeException
import org.whispersystems.signalservice.internal.push.DeviceLimitExceededException
import java.io.IOException

/** What happens while linking to the phone's Signal, in order. */
sealed interface LinkEvent {
    /** The QR code to scan. */
    data class Code(val url: String) : LinkEvent

    /** Scanned and approved: Signal is adding the device. */
    data object Scanned : LinkEvent
    data object Linked : LinkEvent

    /** The code ran out unscanned; start again for another. */
    data object Expired : LinkEvent

    /** Not linked; [reason] is fit to show. */
    data class Failed(val reason: String) : LinkEvent
}

/**
 * One QR code's life, told as [LinkEvent]s. The library reports its socket
 * closing in more than one way, and closes it [lifespanMs] after opening
 * without saying that's why; only the first ending counts, and once the
 * code is scanned the socket has done its job, so its closing isn't one.
 */
internal class LinkAttempt(
    private val lifespanMs: Long,
    private val now: () -> Long,
    private val onEvent: (LinkEvent) -> Unit,
) {
    private val startedAt = now()
    private var scanned = false
    private var over = false

    @Synchronized
    fun code(url: String) {
        if (!over) onEvent(LinkEvent.Code(url))
    }

    @Synchronized
    fun scanned() {
        if (over) return
        scanned = true
        onEvent(LinkEvent.Scanned)
    }

    @Synchronized
    fun linked() = end(LinkEvent.Linked)

    @Synchronized
    fun socketClosed(e: Throwable) {
        if (scanned) return
        end(if (now() - startedAt >= lifespanMs - EXPIRY_MARGIN_MS) LinkEvent.Expired else LinkEvent.Failed(linkFailureText(e)))
    }

    @Synchronized
    fun registrationFailed(e: Throwable) = end(LinkEvent.Failed(linkFailureText(e)))

    /** The page was left: nothing more is told. */
    @Synchronized
    fun abandon() {
        over = true
    }

    private fun end(event: LinkEvent) {
        if (over) return
        over = true
        onEvent(event)
    }

    private companion object {
        const val EXPIRY_MARGIN_MS = 5_000L
    }
}

internal fun linkFailureText(e: Throwable): String = when {
    e is DeviceLimitExceededException ->
        "Your Signal account has as many linked devices as it allows. Unlink one on your phone, then try again."
    e is NonSuccessfulResponseCodeException -> "Signal didn't accept the link. Try again."
    e is IOException || e.cause is IOException -> "Couldn't reach Signal. Check your connection, then try again."
    else -> "Linking didn't work. Try again."
}
