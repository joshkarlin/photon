package app.photon.service

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** A call notification's Decline and Hang up buttons, which act without opening Photon. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_DECLINE -> {
                val callId = intent.getStringExtra(EXTRA_CALL_ID) ?: return
                val jid = intent.getStringExtra(EXTRA_JID) ?: return
                val voice = Sessions.voice(jid) ?: return
                val pending = goAsync()
                scope.launch {
                    try {
                        voice.decline(callId, jid)
                    } finally {
                        pending.finish()
                    }
                }
            }
            ACTION_HANG_UP -> Sessions.voices.forEach { it.hangUp() }
        }
    }

    companion object {
        private const val ACTION_DECLINE = "app.photon.action.DECLINE_CALL"
        private const val ACTION_HANG_UP = "app.photon.action.HANG_UP"
        private const val EXTRA_CALL_ID = "call_id"
        private const val EXTRA_JID = "jid"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun declineIntent(context: Context, callId: String, jid: String): PendingIntent = PendingIntent.getBroadcast(
            context, "decline:$callId".hashCode(),
            Intent(context, CallActionReceiver::class.java).setAction(ACTION_DECLINE)
                .putExtra(EXTRA_CALL_ID, callId).putExtra(EXTRA_JID, jid),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        fun hangUpIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
            context, ACTION_HANG_UP.hashCode(),
            Intent(context, CallActionReceiver::class.java).setAction(ACTION_HANG_UP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
