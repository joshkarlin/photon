package app.photon.ui.call

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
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
import androidx.compose.runtime.rememberCoroutineScope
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
import app.photon.ui.shared.components.backButton
import app.photon.ui.theme.PhotonGrid
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the call page was opened to do. */
sealed interface CallRequest {
    /** Answer [callId], ringing from [jid]. */
    data class Answer(val callId: String) : CallRequest

    /** Call [jid]. */
    data object Place : CallRequest

    /** Show the call already under way. */
    data object Show : CallRequest
}

/**
 * A WhatsApp voice call, LightOS style: Back and the person in the top bar,
 * the call's state or length in the middle, and MUTE, END and SPEAKER in the
 * bottom bar. It asks for the microphone before answering or calling. Back
 * leaves the call running (its notification returns here); the page closes
 * itself once the call has ended.
 */
@Composable
fun CallScreen(
    jid: String,
    request: CallRequest,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val session = Sessions.whatsapp
    val voice = session?.voice
    val call by (voice?.call ?: remember { kotlinx.coroutines.flow.MutableStateFlow(null) }).collectAsState()
    val scope = rememberCoroutineScope()
    val title = remember(session, jid) {
        session?.repository?.names?.title(jid, isGroup = false, storedName = session.repository.storedConversation(jid)?.name)
            ?: "WhatsApp"
    }

    // Answer or call once, after the microphone is allowed.
    var started by rememberSaveable { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun begin() {
        if (voice == null) {
            problem = "WhatsApp isn't running"
            return
        }
        scope.launch {
            when (request) {
                is CallRequest.Answer -> voice.answer(request.callId, jid)
                CallRequest.Place -> voice.place(jid)
                CallRequest.Show -> Unit
            }
        }
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) begin() else problem = "Photon needs the microphone for calls"
    }
    LaunchedEffect(Unit) {
        if (started || request == CallRequest.Show) return@LaunchedEffect
        started = true
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            begin()
        } else {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Close once the call this page showed is over and gone.
    var seenCall by remember { mutableStateOf(false) }
    LaunchedEffect(call) {
        if (call != null) seenCall = true else if (seenCall || request == CallRequest.Show) onBack()
    }

    val current = call?.takeIf { it.conversationJid == jid }
    val live = current != null && current.phase != CallPhase.ENDED

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LightThemeTokens.colors.background),
    ) {
        LightTopBar(leftButton = backButton(onBack), center = LightTopBarCenter.Text(title))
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
                    text = problem ?: callStatus(current, request),
                    variant = LightTextVariant.Copy,
                    align = TextAlign.Center,
                )
                if (live && current!!.muted) {
                    LightText("muted", variant = LightTextVariant.Detail, lighten = true, align = TextAlign.Center)
                }
            }
        }
        if (live) {
            LightBottomBar(
                items = listOf(
                    LightBarButton.Text(text = if (current!!.muted) "UNMUTE" else "MUTE", onClick = { voice?.setMuted(!current.muted) }),
                    LightBarButton.Text(text = "END", onClick = { voice?.hangUp() }),
                    LightBarButton.Text(text = if (current.speaker) "EARPIECE" else "SPEAKER", onClick = { voice?.setSpeaker(!current.speaker) }),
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
            CallRequest.Place -> "calling…"
            CallRequest.Show -> ""
        }
    }
    return when (call.phase) {
        CallPhase.CALLING -> "calling…"
        CallPhase.CONNECTING -> "connecting…"
        CallPhase.ACTIVE -> elapsed(call.activeSince ?: SystemClock.elapsedRealtime())
        CallPhase.ENDED -> call.endReason ?: "Call ended"
    }
}

/** m:ss since [since] ([SystemClock.elapsedRealtime]), ticking each second. */
@Composable
private fun elapsed(since: Long): String {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(since) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(1_000 - (now - since) % 1_000)
        }
    }
    return formatCallLength((now - since).coerceAtLeast(0))
}

/** A call's length as m:ss, or h:mm:ss from an hour. */
internal fun formatCallLength(millis: Long): String {
    val total = millis / 1_000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
