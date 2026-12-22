package app.photon.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

// LightOS goes to its home screen on unlock, over the ringing page, at no
// fixed moment: look soon after, then once more.
private val RETURN_CHECKS_MS = listOf(500L, 1_500L)

/**
 * Brings a ringing call's page back when the phone is unlocked or its screen
 * turns on. Unlocking replaces the page with the home screen, and LightOS
 * shows no notification to get back from. Listens only while a call rings.
 *
 * @param open opens the page of a call id ringing from a conversation
 */
internal suspend fun returnToRingingCall(
    context: Context,
    ringing: StateFlow<Map<String, String>>,
    inFront: () -> Boolean,
    checksMs: List<Long> = RETURN_CHECKS_MS,
    open: (callId: String, jid: String) -> Unit,
) {
    ringing.map { it.isNotEmpty() }.distinctUntilChanged().collectLatest { rings ->
        if (!rings) return@collectLatest
        val unlocks = Channel<Unit>(Channel.CONFLATED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                unlocks.trySend(Unit)
            }
        }
        val filter = IntentFilter(Intent.ACTION_USER_PRESENT).apply { addAction(Intent.ACTION_SCREEN_ON) }
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        try {
            unlocks.consumeAsFlow().collectLatest {
                for (wait in checksMs) {
                    delay(wait)
                    val (callId, jid) = ringing.value.entries.firstOrNull() ?: break
                    if (inFront()) continue
                    Log.i("PhotonService", "Bringing back the ringing call's page")
                    open(callId, jid)
                }
            }
        } finally {
            context.unregisterReceiver(receiver)
        }
    }
}
