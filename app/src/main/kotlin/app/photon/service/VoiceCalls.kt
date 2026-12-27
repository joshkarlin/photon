package app.photon.service

import kotlinx.coroutines.flow.StateFlow

/**
 * One platform's voice calls, as the call page, the banner, the
 * notifications and the service use them: [WhatsAppVoice], and Signal's
 * SignalVoice. [Sessions.voice] picks the one a chat belongs to.
 */
interface VoiceCalls {
    /** The call Photon is on, or one just ended (it lingers to say why). */
    val call: StateFlow<VoiceCall?>

    /** Calls ringing here that can be answered: call id to conversation. */
    val ringing: StateFlow<Map<String, String>>

    /** Run [block] in the session's scope, not a page's, so leaving the page can't stop it. */
    fun launch(block: suspend VoiceCalls.() -> Unit)
    suspend fun answer(callId: String, conversationJid: String): Boolean
    suspend fun decline(callId: String, conversationJid: String)
    fun stopRinging(callId: String)
    suspend fun place(jid: String): Boolean
    fun hangUp()
    fun setMuted(muted: Boolean)
    fun setSpeaker(on: Boolean)
}

/** Whether the call is still going, rather than lingering after its end. */
val VoiceCall.isLive: Boolean get() = phase != CallPhase.ENDED

private val ACI = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")

/** Whether [jid] is a person on Signal (an account id), rather than a group or anyone on another platform. */
fun isSignalPerson(jid: String): Boolean = ACI.matches(jid)
