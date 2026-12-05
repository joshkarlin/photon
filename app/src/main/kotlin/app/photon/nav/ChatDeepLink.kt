package app.photon.nav

import android.content.Intent
import app.photon.data.model.Platform
import app.photon.service.NotificationHelper

/**
 * A request to open one conversation, e.g. from tapping its notification,
 * and with [answerCallId] or [openCall] the WhatsApp call page over it.
 */
data class ChatDeepLink(
    val platform: Platform,
    val conversationJid: String,
    val answerCallId: String? = null,
    val openCall: Boolean = false,
    val ringCallId: String? = null,
) {
    val route: String get() = Routes.chat(platform, conversationJid)

    /** The call page to open over the chat, if any. */
    val callRoute: String?
        get() = when {
            answerCallId != null -> Routes.call(conversationJid, answer = answerCallId)
            ringCallId != null -> Routes.call(conversationJid, ring = ringCallId)
            openCall -> Routes.call(conversationJid)
            else -> null
        }

    companion object {
        fun from(intent: Intent?): ChatDeepLink? {
            val platform = Routes.platformOf(intent?.getStringExtra(NotificationHelper.EXTRA_PLATFORM)) ?: return null
            val jid = intent?.getStringExtra(NotificationHelper.EXTRA_CONVERSATION)
                ?.takeIf { it.isNotBlank() }
                ?: return null
            return ChatDeepLink(
                platform, jid,
                answerCallId = intent.getStringExtra(NotificationHelper.EXTRA_ANSWER_CALL)?.takeIf { it.isNotBlank() },
                openCall = intent.getBooleanExtra(NotificationHelper.EXTRA_OPEN_CALL, false),
                ringCallId = intent.getStringExtra(NotificationHelper.EXTRA_RING_CALL)?.takeIf { it.isNotBlank() },
            )
        }
    }
}
