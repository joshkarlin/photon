package app.photon.ui.call

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import app.photon.service.CallPhase
import app.photon.service.Sessions
import app.photon.service.VoiceCall
import app.photon.ui.theme.PhotonGrid
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.flow.MutableStateFlow

internal const val CALL_BANNER_TAG = "callBanner"

/** The WhatsApp call a banner is for: the one Photon is on ([call]), else one ringing here (null). */
private data class BannerCall(val call: VoiceCall?, val callId: String, val jid: String)

@Composable
private fun currentCall(): BannerCall? {
    val voice = Sessions.whatsapp?.voice
    val call by (voice?.call ?: remember { MutableStateFlow(null) }).collectAsState()
    val ringing by (voice?.ringing ?: remember { MutableStateFlow(emptyMap<String, String>()) }).collectAsState()
    call?.takeIf { it.phase != CallPhase.ENDED }?.let { return BannerCall(it, it.callId, it.conversationJid) }
    return ringing.entries.firstOrNull()?.let { (id, jid) -> BannerCall(null, id, jid) }
}

/** Whether [CallBanner] is showing. */
@Composable
fun hasCallBanner(): Boolean = currentCall() != null

/**
 * Atop every Photon page while a WhatsApp call rings or is under way, and
 * nothing otherwise. LightOS shows no notifications, so this is the way back
 * to the call page, which a tap opens.
 */
@Composable
fun CallBanner() {
    val context = LocalContext.current
    val (call, callId, jid) = currentCall() ?: return
    val repository = Sessions.whatsapp?.repository ?: return
    val name = remember(repository, jid) {
        repository.names.title(jid, isGroup = false, storedName = repository.storedConversation(jid)?.name)
    }
    val length = if (call?.phase == CallPhase.ACTIVE) elapsed(call.activeSince ?: SystemClock.elapsedRealtime()) else null
    CallBannerLayout(name, callBannerState(call, length), ringing = call == null) {
        val request = if (call == null) CallRequest.Ring(callId) else CallRequest.Show
        context.startActivity(CallActivity.intent(context, jid, request))
    }
}

/** A ringing call's banner is inverted, black on white, so it can't be missed. */
@Composable
internal fun CallBannerLayout(name: String, state: String, ringing: Boolean, onClick: () -> Unit) {
    val colors = LightThemeTokens.colors
    val text = if (ringing) colors.background else colors.content
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(PhotonGrid.CALL_BANNER_HEIGHT.gridUnitsAsDp())
            .testTag(CALL_BANNER_TAG)
            .background(if (ringing) colors.content else colors.background)
            .lightClickable(onClick = onClick)
            .padding(horizontal = PhotonGrid.MARGIN.gridUnitsAsDp()),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LightText(
            name, variant = LightTextVariant.Copy, align = TextAlign.Center,
            maxLines = 1, overflow = TextOverflow.Ellipsis, color = text,
        )
        LightText(state, variant = LightTextVariant.Detail, align = TextAlign.Center, maxLines = 1, color = text)
    }
}

/**
 * The banner's second line, lower case as LightOS writes states: a call
 * ringing here ([call] null), one being placed or connecting, or one under
 * way with its [length].
 */
internal fun callBannerState(call: VoiceCall?, length: String?): String = when {
    call == null -> "incoming call"
    call.outgoing && call.phase != CallPhase.ACTIVE -> "calling…"
    call.phase == CallPhase.ACTIVE && length != null -> "on a call · $length"
    else -> "on a call"
}
