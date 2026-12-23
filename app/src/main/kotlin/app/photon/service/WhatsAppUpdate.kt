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

    /** What the pairing page shows for a pair_error (the reasons in the bridge's pairing.go). */
    fun pairErrorText(error: String): String = when (error) {
        PAIR_ERROR_OUTDATED -> EXPLANATION
        "connection", "qr_timeout" -> "Couldn't reach WhatsApp. Check your connection, then try again."
        "passkey" -> "Your WhatsApp account asks for a passkey to link a device, which Photon can't do."
        "phone_outdated" -> "Update WhatsApp on your phone, then try again."
        "phone_number" -> "Enter your whole number, starting with + and the country code."
        "rate_limited" -> "WhatsApp is limiting how often you can try. Wait a while, then try again."
        else -> "Linking didn't work. Try again."
    }
}
