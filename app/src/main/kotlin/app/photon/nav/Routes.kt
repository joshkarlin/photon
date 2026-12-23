package app.photon.nav

import android.net.Uri
import androidx.navigation.NavController
import app.photon.data.model.Platform

object Routes {
    /** The chat list: every platform's chats, or one platform's ([chats]). */
    const val CHATS = "chats?platform={platform}"

    /** One conversation, on any platform. */
    const val CHAT = "chat/{platform}/{jid}"

    /**
     * A chat's info page ([info]); a person's from a group has their [name]
     * and `member=true`, which adds Message.
     */
    const val INFO = "info/{platform}/{jid}?name={name}&member={member}"

    const val PLATFORMS = "platforms"

    /** Chats archived on the user's phone, every platform's ([openArchived]). */
    const val ARCHIVED = "archived"
    const val WHATSAPP_PAIRING = "whatsapp/pairing"
    const val SIGNAL_PAIRING = "signal/pairing"
    const val CONTACT = "contact/{phone}/{name}"
    const val SETTINGS = "settings"

    /** Find someone and start (or open) a chat with them ([openNewMessage]). */
    const val NEW_MESSAGE = "new-message"

    fun chats(filter: Platform?) = if (filter == null) "chats" else "chats?platform=${filter.name}"

    fun chat(platform: Platform, jid: String) = "chat/${platform.name}/${Uri.encode(jid)}"

    fun info(platform: Platform, jid: String, name: String? = null, member: Boolean = false): String =
        "info/${platform.name}/${Uri.encode(jid)}?member=$member" + (name?.let { "&name=${Uri.encode(it)}" } ?: "")

    fun contact(phone: String, name: String) = "contact/$phone/$name"

    /** The platform a route names, or null for none or one it doesn't know. */
    fun platformOf(arg: String?): Platform? = Platform.entries.firstOrNull { it.name == arg }
}

/**
 * Open what was picked in the platform picker ([pickedRoute]). A chat list
 * replaces every page, so there's only ever one. A linking page opens over
 * the list, in the picker's place, so Back returns to the list.
 */
internal fun NavController.openPicked(route: String) = navigate(route) {
    if (route == Routes.WHATSAPP_PAIRING || route == Routes.SIGNAL_PAIRING) {
        popUpTo(Routes.PLATFORMS) { inclusive = true }
    } else {
        popUpTo(Routes.CHATS) { inclusive = true }
    }
    launchSingleTop = true
}

/** Open New message over the current screen, e.g. from the chat list's bottom bar. */
fun NavController.openNewMessage() = navigate(Routes.NEW_MESSAGE) { launchSingleTop = true }

/**
 * Open a chat picked in New message in its place, so Back from the chat
 * returns to the chat list rather than to the search.
 */
internal fun NavController.openChatFromNewMessage(platform: Platform, jid: String) =
    navigate(Routes.chat(platform, jid)) { popUpTo(Routes.NEW_MESSAGE) { inclusive = true } }

/**
 * Open the archived chats in the platform picker's place, so Back returns
 * to the chat list the picker was opened from.
 */
fun NavController.openArchived() = navigate(Routes.ARCHIVED) {
    popUpTo(Routes.PLATFORMS) { inclusive = true }
    launchSingleTop = true
}

/**
 * Where picking [filter] in the platform picker goes: its chats, unless it
 * has to be linked first. WhatsApp pairs only once the bridge reports no
 * session ("logged_out"): a paired account that is connecting,
 * reconnecting or not yet reported on belongs in its chats, which show the
 * connection state. Signal pairs when the device isn't linked.
 */
internal fun pickedRoute(filter: Platform?, whatsappState: String?, signalLinked: Boolean): String = when {
    filter == Platform.WHATSAPP && whatsappState == "logged_out" -> Routes.WHATSAPP_PAIRING
    filter == Platform.SIGNAL && !signalLinked -> Routes.SIGNAL_PAIRING
    else -> Routes.chats(filter)
}
