package app.photon.ui.call

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.photon.service.CallPhase
import app.photon.service.Sessions
import app.photon.service.VoiceCall
import app.photon.ui.shared.CallLine
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The line at the top of the chat list while a WhatsApp call rings or is
 * under way, null otherwise. LightOS shows no notifications, so this is the
 * way back to a call page left with the home button (ringing) or Back (a
 * call under way). Tapping it opens the call page.
 */
@Composable
fun rememberCallLine(): CallLine? {
    val context = LocalContext.current
    val session = Sessions.whatsapp ?: return null
    val voice = session.voice
    val call by (voice?.call ?: remember { MutableStateFlow(null) }).collectAsState()
    val ringing by (voice?.ringing ?: remember { MutableStateFlow(emptyMap<String, String>()) }).collectAsState()

    val c = call?.takeIf { it.phase != CallPhase.ENDED }
    val (callId, jid) = when {
        c != null -> c.callId to c.conversationJid
        else -> ringing.entries.firstOrNull()?.toPair() ?: return null
    }
    val name = remember(session, jid) {
        session.repository.names.title(jid, isGroup = false, storedName = session.repository.storedConversation(jid)?.name)
    }
    val length = if (c?.phase == CallPhase.ACTIVE) elapsed(c.activeSince ?: SystemClock.elapsedRealtime()) else null
    val text = callLineText(c, name, length)
    val request = if (c == null) CallRequest.Ring(callId) else CallRequest.Show
    return CallLine(text) { context.startActivity(CallActivity.intent(context, jid, request)) }
}

/**
 * The call line's words, lower case as LightOS writes states: a call ringing
 * here ([call] null), one being placed or connecting, or one under way with
 * its [length].
 */
internal fun callLineText(call: VoiceCall?, name: String, length: String?): String = when {
    call == null -> "incoming call · $name"
    call.outgoing && call.phase != CallPhase.ACTIVE -> "calling $name…"
    call.phase == CallPhase.ACTIVE && length != null -> "on a call · $name · $length"
    else -> "on a call · $name"
}
