package app.photon.ui.call

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.core.content.ContextCompat
import app.photon.service.CallPhase
import app.photon.service.Sessions
import app.photon.service.VoiceCall
import app.photon.service.isLive
import app.photon.service.isSignalPerson
import app.photon.ui.shared.components.backButton
import app.photon.ui.theme.PhotonGrid
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import kotlinx.coroutines.delay

/** What the call page was opened to do. */
sealed interface CallRequest {
    /** Answer [callId], ringing from [jid]. */
    data class Answer(val callId: String) : CallRequest

    /** Offer ANSWER and DECLINE for [callId], ringing from [jid]. */
    data class Ring(val callId: String) : CallRequest

    /** Call [jid]. */
    data object Place : CallRequest

    /** Show the call already under way. */
    data object Show : CallRequest
}

/**
 * A WhatsApp or Signal voice call, LightOS style: Back and the person in the top bar,
 * the call's state or length in the middle, and MUTE, END and SPEAKER in the
 * bottom bar. It asks for the microphone before answering or calling. A
 * ringing page has no Back: LightOS shows no notification to answer from,
 * so it's ANSWER or DECLINE. Back from a call under way leaves it running;
 * the call banner returns here. The page closes itself once the
 * call has ended.
 */
@Composable
fun CallScreen(
    jid: String,
    request: CallRequest,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val voice = Sessions.voice(jid)
    val call by (voice?.call ?: remember { kotlinx.coroutines.flow.MutableStateFlow(null) }).collectAsState()
    val platform = if (isSignalPerson(jid)) "Signal" else "WhatsApp"
    val title = remember(voice, jid) { Sessions.callerName(jid) ?: platform }

    // A ringing page becomes an answering one when ANSWER is pressed.
    var action by remember { mutableStateOf(request) }

    // Answer or call once, after the microphone is allowed.
    var started by rememberSaveable { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun begin() {
        if (voice == null) {
            problem = "$platform isn't running"
            return
        }
        // Each platform refuses a second call of its own; this is for the other's.
        if (Sessions.voices.any { it !== voice && it.call.value?.isLive == true }) {
            problem = "Already on a call"
            return
        }
        when (val a = action) {
            is CallRequest.Answer -> voice.launch { answer(a.callId, jid) }
            CallRequest.Place -> voice.launch { place(jid) }
            is CallRequest.Ring, CallRequest.Show -> Unit
        }
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) begin() else problem = "Photon needs the microphone for calls"
    }
    LaunchedEffect(action) {
        if (started || action is CallRequest.Ring || action == CallRequest.Show) return@LaunchedEffect
        started = true
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            begin()
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // This page's call: in this chat, and the ringing one if it was opened
    // for one. Another call's lingering end doesn't count.
    val ringId = when (val a = action) {
        is CallRequest.Answer -> a.callId
        is CallRequest.Ring -> a.callId
        else -> null
    }
    val current = call?.takeIf { it.conversationJid == jid && (ringId == null || it.callId == ringId) }
    val live = current != null && current.phase != CallPhase.ENDED

    // Close once this page's call is over and gone.
    var seenCall by remember { mutableStateOf(false) }
    LaunchedEffect(live, current == null) {
        if (live) seenCall = true else if (current == null && (seenCall || request == CallRequest.Show)) onBack()
    }

    // A ringing page closes when the call stops ringing (the caller gave up,
    // or it was answered or declined elsewhere), or after a while regardless.
    val ringing by (voice?.ringing ?: remember { kotlinx.coroutines.flow.MutableStateFlow(emptyMap<String, String>()) }).collectAsState()
    val ring = action as? CallRequest.Ring
    var seenRinging by remember { mutableStateOf(false) }
    LaunchedEffect(ring, ringing) {
        if (ring == null) return@LaunchedEffect
        if (ring.callId in ringing) seenRinging = true else if (seenRinging) onBack()
    }
    LaunchedEffect(ring) {
        if (ring == null) return@LaunchedEffect
        delay(RING_PAGE_TIMEOUT_MS)
        onBack()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LightThemeTokens.colors.background),
    ) {
        // A ringing call has no Back, and the back key does nothing: hidden,
        // it would ring on with nothing on screen to answer it.
        BackHandler(enabled = ring != null) {}
        LightTopBar(
            leftButton = if (ring != null) null else backButton(onBack),
            center = LightTopBarCenter.Text(title),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = PhotonGrid.MARGIN.gridUnitsAsDp()),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1f.gridUnitsAsDp()),
            ) {
                LightText(
                    text = problem ?: callStatus(current, action),
                    variant = LightTextVariant.Copy,
                    align = TextAlign.Center,
                )
                if (live) {
                    val notes = listOfNotNull("muted".takeIf { current!!.muted }, "speaker".takeIf { current!!.speaker })
                    if (notes.isNotEmpty()) {
                        LightText(notes.joinToString(" · "), variant = LightTextVariant.Detail, lighten = true, align = TextAlign.Center)
                    }
                }
            }
        }
        val decline = ringId?.let { id ->
            LightBarButton.Text(text = "DECLINE", onClick = {
                voice?.stopRinging(id)
                voice?.launch { decline(id, jid) }
                onBack()
            })
        }
        if (ring != null && problem == null) {
            LightBottomBar(
                items = listOf(
                    decline!!,
                    LightBarButton.Text(text = "ANSWER", onClick = { action = CallRequest.Answer(ring.callId) }),
                ),
            )
        } else if (problem != null && decline != null && current == null) {
            // Couldn't answer (no microphone): it still rings until declined.
            LightBottomBar(items = listOf(decline))
        } else if (live) {
            LightBottomBar(
                items = listOf(
                    // Icons, as three words don't fit the LP3's bar. Each shows
                    // the state it's in; the lines above say so in words.
                    LightBarButton.LightIcon(
                        icon = if (current!!.muted) LightIcons.MUTE else LightIcons.MICROPHONE,
                        contentDescription = if (current.muted) "Unmute" else "Mute",
                        onClick = { voice?.setMuted(!current.muted) },
                    ),
                    LightBarButton.Text(text = "END", onClick = { voice?.hangUp() }),
                    LightBarButton.LightIcon(
                        icon = if (current.speaker) LightIcons.SPEAKER_ON else LightIcons.SPEAKER,
                        contentDescription = if (current.speaker) "Earpiece" else "Speaker",
                        onClick = { voice?.setSpeaker(!current.speaker) },
                    ),
                ),
            )
        }
    }
}

/** The middle of the call page: lower-case states, as LightOS writes them, or the call's length. */
@Composable
private fun callStatus(call: VoiceCall?, request: CallRequest): String {
    if (call == null) {
        return when (request) {
            is CallRequest.Answer -> "answering…"
            is CallRequest.Ring -> "incoming call"
            CallRequest.Place -> "calling…"
            CallRequest.Show -> ""
        }
    }
    return when (call.phase) {
        CallPhase.CALLING -> if (call.farEndRinging) "ringing…" else "calling…"
        // An outgoing call's media can start before it's answered.
        CallPhase.CONNECTING -> if (call.outgoing && call.farEndRinging) "ringing…" else "connecting…"
        CallPhase.ACTIVE -> elapsed(call.activeSince ?: SystemClock.elapsedRealtime())
        CallPhase.ENDED -> call.endReason ?: "Call ended"
    }
}

/** m:ss since [since] ([SystemClock.elapsedRealtime]), ticking each second. */
@Composable
internal fun elapsed(since: Long): String {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(since) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(1_000 - (now - since) % 1_000)
        }
    }
    return formatCallLength((now - since).coerceAtLeast(0))
}

// Longer than the bridge lets a call ring (ringTimeout, 75s), so the page
// closes with its call and this only catches one whose end was never heard.
private const val RING_PAGE_TIMEOUT_MS = 90_000L

/** A call's length as m:ss, or h:mm:ss from an hour. */
internal fun formatCallLength(millis: Long): String {
    val total = millis / 1_000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
