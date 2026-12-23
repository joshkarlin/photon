package app.photon.ui.settings

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.photon.data.PhotonPreferences
import app.photon.data.names.DisplayNames
import app.photon.service.Sessions
import app.photon.ui.shared.components.ConfirmPage
import app.photon.ui.shared.components.MenuRow
import app.photon.ui.shared.components.MenuScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch

/** What the Reconnect row says under its label: nothing, that it's running, or why it failed. */
internal sealed interface Reconnect {
    data object Idle : Reconnect
    data object Running : Reconnect
    data class Failed(val reason: String) : Reconnect

    val value: String?
        get() = when (this) {
            Idle -> null
            Running -> RECONNECTING
            is Failed -> reason
        }
}

internal const val RECONNECTING = "Reconnecting…"
internal const val UNLINKING = "unlinking…"

// Both unlinks log out first (WhatsAppSession.reset, SignalSession.reset), so
// the other phone drops Photon from its linked devices.
internal const val UNLINK_WHATSAPP_WARNING =
    "Photon will leave your WhatsApp account's linked devices and delete its WhatsApp messages from this phone. " +
        "Your other phone keeps them."

internal const val UNLINK_SIGNAL_WARNING =
    "Photon will leave your Signal account's linked devices and delete its Signal messages from this phone. " +
        "Your other phone keeps them."

/** After an unlink Photon is back where a new install starts: the setup page, with what's still linked. */
internal suspend fun unlinkThenSetUp(prefs: PhotonPreferences, unlink: suspend () -> Unit) {
    unlink()
    prefs.setSetupDone(false)
}

/** @param onLink opens pairing */
@Composable
internal fun WhatsAppPage(onBack: () -> Unit, onLink: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val session = Sessions.whatsapp
    val bridge = session?.bridge
    val waState by (bridge?.whatsappState ?: notRunning).collectAsState()
    val context = LocalContext.current
    val prefs = remember { PhotonPreferences(context) }
    var unlinking by remember { mutableStateOf(false) }
    var reconnect by remember { mutableStateOf<Reconnect>(Reconnect.Idle) }

    PlatformSettingsContent(
        platform = "WhatsApp",
        connection = Connection.of(waState),
        unlinkWarning = UNLINK_WHATSAPP_WARNING,
        reconnect = reconnect,
        unlinking = unlinking,
        onBack = onBack,
        onLink = onLink,
        onReconnect = {
            if (reconnect == Reconnect.Running) return@PlatformSettingsContent
            reconnect = Reconnect.Running
            scope.launch {
                reconnect = try {
                    if (bridge == null) throw IllegalStateException(NOT_RUNNING)
                    bridge.reconnectWhatsApp()
                    Reconnect.Idle
                } catch (e: TimeoutCancellationException) {
                    Reconnect.Failed(NO_ANSWER)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "WhatsApp reconnect failed: ${e.message}")
                    Reconnect.Failed(reconnectFailure(e.message))
                }
            }
        },
        onUnlink = {
            unlinking = true
            settingsWork.launch { unlinkThenSetUp(prefs) { session?.reset() } }
        },
    )
}

/** @param onLink opens pairing */
@Composable
internal fun SignalPage(onBack: () -> Unit, onLink: () -> Unit = {}) {
    val session = Sessions.signal
    val sigState by (session?.receiver?.state ?: notRunning).collectAsState()
    val context = LocalContext.current
    val prefs = remember { PhotonPreferences(context) }
    var unlinking by remember { mutableStateOf(false) }
    var reconnect by remember { mutableStateOf<Reconnect>(Reconnect.Idle) }
    val registered = session?.credentials?.isRegistered() == true

    PlatformSettingsContent(
        platform = "Signal",
        connection = Connection.of(sigState, linked = registered),
        phone = session?.credentials?.phoneNumber,
        unlinkWarning = UNLINK_SIGNAL_WARNING,
        linked = registered,
        reconnect = reconnect,
        unlinking = unlinking,
        onBack = onBack,
        onLink = onLink,
        onReconnect = {
            // It only restarts the receiver, which then reports its own state above.
            reconnect = if (session == null) Reconnect.Failed(NOT_RUNNING) else Reconnect.Idle
            session?.refresh()
        },
        onUnlink = {
            unlinking = true
            settingsWork.launch { unlinkThenSetUp(prefs) { session?.reset() } }
        },
    )
}

/**
 * A platform's page: its name over its connection ("connected · +44 7700
 * 900123"), then Reconnect and Unlink while it's linked, or Link Device.
 * Unlink wipes the platform from Photon, so it asks first ([ConfirmPage]);
 * [onUnlink] runs only once that's confirmed, and while it runs the page
 * says so and offers nothing.
 *
 * @param linked whether there's an account to unlink; by default, whatever [connection] says
 * @param phone the account's number, shown formatted
 */
@Composable
internal fun PlatformSettingsContent(
    platform: String,
    connection: Connection,
    unlinkWarning: String,
    onBack: () -> Unit,
    onLink: () -> Unit,
    onReconnect: () -> Unit,
    onUnlink: () -> Unit,
    phone: String? = null,
    linked: Boolean = connection != Connection.NOT_LINKED,
    reconnect: Reconnect = Reconnect.Idle,
    unlinking: Boolean = false,
) {
    var confirming by remember { mutableStateOf(false) }
    if (confirming) {
        ConfirmPage(
            title = "Unlink $platform",
            text = unlinkWarning,
            action = "UNLINK",
            onConfirm = {
                confirming = false
                onUnlink()
            },
            onBack = { confirming = false },
        )
        return
    }

    BackHandler { onBack() }
    MenuScreen(platform, onBack, subtitle = if (unlinking) UNLINKING else connectionDetail(connection, phone)) {
        when {
            unlinking -> Unit
            linked -> {
                MenuRow("Reconnect", reconnect.value, onClick = onReconnect)
                MenuRow("Unlink") { confirming = true }
            }
            // Not linked: the only useful action is to start the pairing flow.
            else -> MenuRow("Link Device", onClick = onLink)
        }
    }
}

/** The line under a platform's name: its state in lower case, then its number when there is one. */
internal fun connectionDetail(connection: Connection, phone: String?): String =
    listOfNotNull(connection.value.lowercase(), phone?.takeIf { it.isNotBlank() }?.let { DisplayNames.number(it) })
        .joinToString(" · ")

/** A failed reconnect's reason, short enough for a row's value. */
internal fun reconnectFailure(message: String?): String {
    val line = message?.lineSequence()?.firstOrNull()?.trim().orEmpty()
    return when {
        line.isEmpty() -> "Couldn't reconnect"
        line.length > MAX_REASON -> line.take(MAX_REASON - 1).trimEnd() + "…"
        else -> line
    }.replaceFirstChar { it.titlecase() }
}

private const val MAX_REASON = 48
private const val NO_ANSWER = "No answer"
private const val NOT_RUNNING = "Photon's service isn't running"
