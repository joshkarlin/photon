package app.photon.ui.settings

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import app.photon.data.ComposeStyle
import app.photon.data.HistoryPolicy
import app.photon.data.KeyboardStyle
import app.photon.data.NotificationLevel
import app.photon.data.PhotonPreferences
import app.photon.service.BridgeClient
import app.photon.service.GoBridge
import app.photon.service.Sessions
import app.photon.service.WhatsAppUpdate
import app.photon.ui.shared.components.MenuRow
import app.photon.ui.shared.components.MenuScreen
import app.photon.ui.theme.PhotonTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal enum class Page { HOME, WHATSAPP, SIGNAL, NOTIFICATIONS, TYPING, DICTATION, HISTORY, ABOUT, PRIVACY, LICENCES }

/**
 * Settings: a platform's link (WhatsApp, Signal), Notifications, Typing,
 * History and About, each a page of its own, and the archived chats.
 *
 * @param onArchived opens the archived chats, which are looked at too rarely for the platform picker
 * @param onLinkWhatsApp opens WhatsApp's pairing
 * @param onLinkSignal opens Signal's pairing
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onArchived: () -> Unit = {},
    onLinkWhatsApp: () -> Unit = {},
    onLinkSignal: () -> Unit = {},
) {
    // Saved, so returning from one of Android's own pages (Call Screen's, Permissions') lands back here.
    var page by rememberSaveable { mutableStateOf(Page.HOME) }
    val home = { page = Page.HOME }

    when (page) {
        Page.HOME -> HomePage(onBack, onArchived, onNav = { page = it })
        Page.WHATSAPP -> WhatsAppPage(onBack = home, onLink = onLinkWhatsApp)
        Page.SIGNAL -> SignalPage(onBack = home, onLink = onLinkSignal)
        Page.NOTIFICATIONS -> NotificationsPage(onBack = home)
        Page.TYPING -> TypingPage(onBack = home, onDictation = { page = Page.DICTATION })
        Page.DICTATION -> DictationSettingsPage(onBack = { page = Page.TYPING })
        Page.HISTORY -> HistoryPage(onBack = home)
        Page.ABOUT -> AboutPage(onBack = home, onNav = { page = it })
        Page.PRIVACY -> TextPage("Privacy", PRIVACY_TEXT, onBack = { page = Page.ABOUT })
        Page.LICENCES -> TextPage("Licences", LICENCES_TEXT, onBack = { page = Page.ABOUT })
    }
}

// ─── Home ───────────────────────────────────────────────────────

@Composable
private fun HomePage(onBack: () -> Unit, onArchived: () -> Unit, onNav: (Page) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { PhotonPreferences(context) }
    val version = remember { appVersion(context) }

    val waState by (Sessions.whatsapp?.bridge?.whatsappState ?: notRunning).collectAsState()
    val sigState by (Sessions.signal?.receiver?.state ?: notRunning).collectAsState()
    val sigRegistered = Sessions.signal?.credentials?.isRegistered() == true

    // Null until read, so no default flashes before the stored value.
    val messageLevel = prefs.messageLevel.collectAsState(initial = null).value
    val callLevel = prefs.callLevel.collectAsState(initial = null).value
    val composeStyle = prefs.composeStyle.collectAsState(initial = null).value
    val keyboardStyle = prefs.keyboardStyle.collectAsState(initial = null).value
    val history = prefs.history.collectAsState(initial = null).value

    BackHandler { onBack() }
    if (messageLevel == null || callLevel == null || composeStyle == null || keyboardStyle == null || history == null) {
        MenuScreen("Settings", onBack) {}
        return
    }
    SettingsHomeContent(
        whatsapp = Connection.of(waState),
        signal = Connection.of(sigState, linked = sigRegistered),
        notifications = notificationsSummary(messageLevel, callLevel),
        typing = typingSummary(composeStyle, keyboardStyle),
        history = keepValue(history.days),
        version = version,
        onBack = onBack,
        onArchived = onArchived,
        onNav = onNav,
    )
}

/** Settings' first page: each row's value says how that page is set. */
@Composable
internal fun SettingsHomeContent(
    whatsapp: Connection,
    signal: Connection,
    notifications: String,
    typing: String,
    history: String,
    version: String?,
    onBack: () -> Unit,
    onArchived: () -> Unit = {},
    onNav: (Page) -> Unit,
) {
    MenuScreen("Settings", onBack) {
        MenuRow("WhatsApp", whatsapp.value, emphasizeValue = whatsapp.isProblem) { onNav(Page.WHATSAPP) }
        MenuRow("Signal", signal.value, emphasizeValue = signal.isProblem) { onNav(Page.SIGNAL) }
        MenuRow("Notifications", notifications) { onNav(Page.NOTIFICATIONS) }
        MenuRow("Typing", typing) { onNav(Page.TYPING) }
        MenuRow("History", history) { onNav(Page.HISTORY) }
        MenuRow("About", aboutValue(version)) { onNav(Page.ABOUT) }
        MenuRow("Archived Chats", onClick = onArchived)
    }
}

/** "Messages sound · calls vibrate". */
internal fun notificationsSummary(messages: NotificationLevel, calls: NotificationLevel): String =
    "Messages ${messages.label.lowercase()} · calls ${calls.label.lowercase()}"

/** "Inline · system keyboard". */
internal fun typingSummary(compose: ComposeStyle, keyboard: KeyboardStyle): String =
    "${sentenceCase(compose.label)} · ${keyboard.label.lowercase()} keyboard"

// ─── Shared ─────────────────────────────────────────────────────

/**
 * A platform's connection as Settings words it. Only a state the user may
 * need to act on [isProblem]; a platform that was never linked isn't one.
 */
internal enum class Connection(val value: String, val isProblem: Boolean = false) {
    CONNECTED("Connected"),
    CONNECTING("Connecting"),
    NOT_LINKED("Not linked"),
    UPDATE_NEEDED(WhatsAppUpdate.UPDATE_NEEDED, isProblem = true),
    DISCONNECTED("Disconnected", isProblem = true);

    companion object {
        /** @param linked false for a platform with no account here, whatever its session reports */
        fun of(state: String, linked: Boolean = true): Connection = when {
            !linked || state == "logged_out" -> NOT_LINKED
            state == "connected" -> CONNECTED
            state == "connecting" -> CONNECTING
            state == WhatsAppUpdate.OUTDATED_STATE -> UPDATE_NEEDED
            else -> DISCONNECTED
        }
    }
}

/**
 * A setting's value in sentence case, as LightOS shows values ("Full
 * screen"); the preference enums name theirs in capitals.
 */
internal fun sentenceCase(label: String): String = label.lowercase().replaceFirstChar { it.titlecase() }

// A session's state while the service hasn't started it.
internal val notRunning = MutableStateFlow("disconnected")

// Work that must finish once begun, so it doesn't run in a page's scope. An
// unlink logs out, which waits on the network, then wipes: stopped between
// the two, the phone would have dropped Photon while Photon kept the
// account's data. A history choice is stored, then sent to the bridge.
internal val settingsWork = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** Store [policy] and have the running bridge prune by it. Signal reads the stored one at its next prune. */
internal suspend fun applyHistory(prefs: PhotonPreferences, policy: HistoryPolicy) {
    prefs.setHistory(policy)
    syncRetention(Sessions.whatsapp?.bridge, policy.maxMessages, policy.maxDays)
}

private suspend fun syncRetention(bridge: BridgeClient?, maxMessages: Int, maxDays: Int) {
    try {
        bridge?.request("set_retention", buildJsonObject {
            put("max_messages", maxMessages)
            put("max_days", maxDays)
            put("media_ttl_mins", GoBridge.MEDIA_TTL_MINS)
        })
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // The bridge takes the stored values when it next starts.
        Log.w(TAG, "The bridge didn't take the new history limits: ${e.message}")
    }
}

internal const val TAG = "Settings"

// ─── Previews (LP3 size) ────────────────────────────────────────

@Preview(name = "Settings", widthDp = 360, heightDp = 413, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun SettingsHomePreview() = PhotonTheme { SettingsHomeSample() }

/** Settings with WhatsApp dropped and Signal never linked. */
@Composable
internal fun SettingsHomeSample() {
    SettingsHomeContent(
        whatsapp = Connection.DISCONNECTED,
        signal = Connection.NOT_LINKED,
        notifications = notificationsSummary(NotificationLevel.SOUND, NotificationLevel.VIBRATE),
        typing = typingSummary(ComposeStyle.INLINE, KeyboardStyle.SYSTEM),
        history = keepValue(7),
        version = "0.7.0",
        onBack = {},
        onNav = {},
    )
}
