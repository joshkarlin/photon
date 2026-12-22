package app.photon.ui.call

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import app.photon.service.NotificationHelper
import app.photon.ui.theme.PhotonTheme
import com.thelightphone.sdk.ui.LightThemeTokens

/**
 * The call page in its own activity, so it can show over the lock screen and
 * turn the screen on (manifest: showWhenLocked, turnScreenOn): a ringing
 * call's full-screen intent opens it, as do its notification and the chat's
 * call button. It shows only the call; Back, or the call ending, finishes it.
 */
class CallActivity : ComponentActivity() {

    private val target = mutableStateOf<CallTarget?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        target.value = CallTarget.from(intent) ?: run {
            finish()
            return
        }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(Color.BLACK),
        )
        setContent {
            PhotonTheme {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(LightThemeTokens.colors.background)
                        .systemBarsPadding(),
                ) {
                    val t = target.value ?: return@Box
                    key(t) { CallScreen(jid = t.jid, request = t.request, onBack = ::finish) }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        inFront = true
    }

    override fun onPause() {
        inFront = false
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        CallTarget.from(intent)?.let { target.value = it }
    }

    companion object {
        /** Whether a call page is on screen. */
        @Volatile var inFront = false
            private set

        /** Opens the call page for [jid]: answering, ringing, placing, or showing the call under way. */
        fun intent(context: Context, jid: String, request: CallRequest): Intent =
            Intent(context, CallActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(NotificationHelper.EXTRA_CONVERSATION, jid)
                when (request) {
                    is CallRequest.Answer -> putExtra(NotificationHelper.EXTRA_ANSWER_CALL, request.callId)
                    is CallRequest.Ring -> putExtra(NotificationHelper.EXTRA_RING_CALL, request.callId)
                    CallRequest.Place -> putExtra(EXTRA_PLACE_CALL, true)
                    CallRequest.Show -> Unit
                }
            }

        const val EXTRA_PLACE_CALL = "app.photon.extra.PLACE_CALL"

        /**
         * Calls [jid], or, with a call already under way (one at a time),
         * returns to that call's page instead.
         */
        fun callOrReturn(context: Context, jid: String) {
            val live = app.photon.service.Sessions.whatsapp?.voice?.call?.value
                ?.takeIf { it.phase != app.photon.service.CallPhase.ENDED }
            context.startActivity(
                if (live != null) intent(context, live.conversationJid, CallRequest.Show)
                else intent(context, jid, CallRequest.Place),
            )
        }

        /**
         * Opens a ringing call's page from the background. LightOS shows no
         * other app's notifications, so neither the ringing notification nor
         * (with the phone in use) its full-screen intent is seen: the page
         * must open itself, which Android allows from the background only
         * with "display over other apps" (SYSTEM_ALERT_WINDOW; see
         * [CallScreenAccess]).
         */
        fun openRinging(context: Context, jid: String, callId: String) {
            if (!android.provider.Settings.canDrawOverlays(context)) {
                android.util.Log.w("PhotonService", "Can't open the ringing page: display over other apps is off")
                return
            }
            try {
                context.startActivity(intent(context, jid, CallRequest.Ring(callId)))
            } catch (e: RuntimeException) {
                android.util.Log.w("PhotonService", "Couldn't open the ringing page", e)
            }
        }
    }
}

/** What a [CallActivity] intent asks for. */
data class CallTarget(val jid: String, val request: CallRequest) {
    companion object {
        fun from(intent: Intent?): CallTarget? {
            val jid = intent?.getStringExtra(NotificationHelper.EXTRA_CONVERSATION)?.takeIf { it.isNotBlank() } ?: return null
            val answer = intent.getStringExtra(NotificationHelper.EXTRA_ANSWER_CALL)?.takeIf { it.isNotBlank() }
            val ring = intent.getStringExtra(NotificationHelper.EXTRA_RING_CALL)?.takeIf { it.isNotBlank() }
            val request = when {
                answer != null -> CallRequest.Answer(answer)
                ring != null -> CallRequest.Ring(ring)
                intent.getBooleanExtra(CallActivity.EXTRA_PLACE_CALL, false) -> CallRequest.Place
                else -> CallRequest.Show
            }
            return CallTarget(jid, request)
        }
    }
}
