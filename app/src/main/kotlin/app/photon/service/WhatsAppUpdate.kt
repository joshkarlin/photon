package app.photon.service

/**
 * WhatsApp refusing this Photon's WhatsApp version (the bridge's whatsmeow).
 * The bridge first retries as WhatsApp Web's current version; these are
 * what's left when that fails too, and only a newer Photon fixes it.
 */
object WhatsAppUpdate {
    /** The bridge's connection state for a paired session WhatsApp refuses. */
    const val OUTDATED_STATE = "outdated"

    /** The bridge's pair_error when WhatsApp refuses to pair this version. */
    const val PAIR_ERROR_OUTDATED = "client_outdated"

    /** The bridge's pair_error when QR codes ran out unscanned. */
    const val PAIR_ERROR_QR_TIMEOUT = "qr_timeout"

    /** A connection state's setting value. */
    const val UPDATE_NEEDED = "Update needed"

    const val NOTIFICATION_TITLE = "WhatsApp disconnected"
    const val EXPLANATION = "WhatsApp no longer accepts this version of Photon. Update Photon, then try again."

    /**
     * What the pairing page shows for a pair_error, or null for one to
     * ignore ("already connected" only means pairing is under way).
     */
    fun pairErrorText(error: String): String? = when {
        error == PAIR_ERROR_OUTDATED -> EXPLANATION
        error == PAIR_ERROR_QR_TIMEOUT -> "The QR code expired. Go back and try again."
        error.contains("already connected", ignoreCase = true) -> null
        else -> error
    }
}
