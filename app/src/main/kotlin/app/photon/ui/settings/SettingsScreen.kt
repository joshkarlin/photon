package app.photon.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.photon.ui.call.CallScreenAccess
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import app.photon.data.HistoryPolicy
import app.photon.data.CallSounds
import app.photon.dictation.DictationInstall
import app.photon.dictation.DictationInstaller
import app.photon.dictation.DictationModel
import app.photon.data.ComposeStyle
import app.photon.data.KeyboardStyle
import app.photon.data.NotificationLevel
import app.photon.data.PhotonPreferences
import app.photon.data.ScrollDial
import app.photon.service.BridgeClient
import app.photon.service.CallSoundsPreview
import app.photon.service.GoBridge
import app.photon.service.Sessions
import app.photon.service.WhatsAppUpdate
import app.photon.ui.shared.components.ConfirmPage
import app.photon.ui.shared.components.MenuRow
import app.photon.ui.shared.components.MenuScreen
import app.photon.ui.theme.PhotonTheme
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.gridUnitsAsDp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private enum class Page { HOME, CONNECTIONS, WHATSAPP, SIGNAL, CHAT, DICTATION, CALLS, STORAGE }

@Composable
fun SettingsScreen(onBack: () -> Unit, onResetWhatsApp: () -> Unit = {}, onResetSignal: () -> Unit = {}) {
    // Saved, so returning from one of Android's own pages (Call Screen's) lands back here.
    var page by rememberSaveable { mutableStateOf(Page.HOME) }

    when (page) {
        Page.HOME -> HomePage(onBack, onNav = { page = it })
        Page.CONNECTIONS -> ConnectionsPage(onBack = { page = Page.HOME }, onNav = { page = it })
        Page.WHATSAPP -> WhatsAppPage(onBack = { page = Page.CONNECTIONS }, onReset = onResetWhatsApp)
        Page.SIGNAL -> SignalPage(onBack = { page = Page.CONNECTIONS }, onReset = onResetSignal)
        Page.CHAT -> ChatPage(onBack = { page = Page.HOME }, onDictation = { page = Page.DICTATION })
        Page.DICTATION -> DictationSettingsPage(onBack = { page = Page.CHAT })
        Page.CALLS -> CallsPage(onBack = { page = Page.HOME })
        Page.STORAGE -> StoragePage(onBack = { page = Page.HOME })
    }
}

// ─── Home ───────────────────────────────────────────────────────

@Composable
private fun HomePage(onBack: () -> Unit, onNav: (Page) -> Unit) {
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
    }
    BackHandler { onBack() }
    SettingsHomeContent(version = version, onBack = onBack, onNav = onNav)
}

@Composable
private fun SettingsHomeContent(version: String?, onBack: () -> Unit, onNav: (Page) -> Unit) {
    MenuScreen("Settings", onBack) {
        MenuRow("Connections") { onNav(Page.CONNECTIONS) }
        MenuRow("Chat") { onNav(Page.CHAT) }
        MenuRow("Calls") { onNav(Page.CALLS) }
        MenuRow("Storage") { onNav(Page.STORAGE) }
        if (version != null) {
            LightText(
                text = "Photon $version",
                variant = LightTextVariant.Detail,
                lighten = true,
                modifier = Modifier.padding(vertical = 1f.gridUnitsAsDp()),
            )
        }
    }
}

// ─── Connections Overview ────────────────────────────────────────

@Composable
private fun ConnectionsPage(onBack: () -> Unit, onNav: (Page) -> Unit) {
    val bridge = Sessions.whatsapp?.bridge
    val waState by (bridge?.whatsappState ?: notRunning).collectAsState()
    val sigState by (Sessions.signal?.receiver?.state ?: notRunning).collectAsState()
    val sigRegistered = Sessions.signal?.credentials?.isRegistered() == true

    BackHandler { onBack() }
    MenuScreen("Connections", onBack) {
        MenuRow("WhatsApp", formatState(waState)) { onNav(Page.WHATSAPP) }
        MenuRow("Signal", if (sigRegistered) formatState(sigState) else NOT_LINKED) { onNav(Page.SIGNAL) }
    }
}

// ─── WhatsApp Detail ────────────────────────────────────────────

/** @param onReset opens pairing, after a reset or to link an unpaired phone */
@Composable
private fun WhatsAppPage(onBack: () -> Unit, onReset: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val session = Sessions.whatsapp
    val bridge = session?.bridge
    val waState by (bridge?.whatsappState ?: notRunning).collectAsState()
    var resetting by remember { mutableStateOf(false) }

    WhatsAppSettingsContent(
        state = waState,
        resetting = resetting,
        onBack = onBack,
        onLink = onReset,
        onRefresh = {
            scope.launch {
                try {
                    bridge?.reconnectWhatsApp()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "WhatsApp refresh failed: ${e.message}")
                }
            }
        },
        onReset = {
            resetting = true
            val reset = resets.launch { session?.reset() }
            scope.launch {
                reset.join()
                resetting = false
                onReset()
            }
        },
    )
}

/**
 * WhatsApp's connection: its state, and Refresh Connection and Reset while
 * it's paired, or Link Device. Reset wipes Photon's WhatsApp, so it asks
 * first ([ConfirmPage]); [onReset] runs only once that's confirmed.
 */
@Composable
internal fun WhatsAppSettingsContent(
    state: String,
    onBack: () -> Unit,
    resetting: Boolean = false,
    onLink: () -> Unit,
    onRefresh: () -> Unit,
    onReset: () -> Unit,
) {
    var confirmingReset by remember { mutableStateOf(false) }
    if (confirmingReset) {
        ConfirmResetPage(platform = "WhatsApp", text = RESET_WHATSAPP_WARNING, onReset = onReset) { confirmingReset = false }
        return
    }

    BackHandler { onBack() }
    MenuScreen("WhatsApp", onBack) {
        if (resetting) {
            MenuRow("Status", RESETTING)
            return@MenuScreen
        }
        MenuRow("Status", formatState(state), emphasizeValue = state == "connected")

        if (state == "logged_out") {
            // Not paired: the only useful action is to start the pairing flow.
            MenuRow("Link Device", onClick = onLink)
        } else {
            MenuRow("Refresh Connection", onClick = onRefresh)
            MenuRow("Reset") { confirmingReset = true }
        }
    }
}

// ─── Signal Detail ──────────────────────────────────────────────

/** @param onReset opens pairing, after a reset or to link an unlinked phone */
@Composable
private fun SignalPage(onBack: () -> Unit, onReset: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val session = Sessions.signal
    val sigState by (session?.receiver?.state ?: notRunning).collectAsState()
    var resetting by remember { mutableStateOf(false) }

    SignalSettingsContent(
        registered = session?.credentials?.isRegistered() == true,
        state = sigState,
        phone = session?.credentials?.phoneNumber,
        deviceId = session?.credentials?.storedDeviceId,
        resetting = resetting,
        onBack = onBack,
        onLink = onReset,
        onRefresh = { scope.launch { session?.refresh() } },
        onReset = {
            resetting = true
            val reset = resets.launch { session?.reset() }
            scope.launch {
                reset.join()
                resetting = false
                onReset()
            }
        },
    )
}

/**
 * Signal's link: its state, phone and device, and Refresh Connection and
 * Reset while it's linked, or Link Device. Reset unlinks and wipes Photon's
 * Signal, so it asks first ([ConfirmPage]); [onReset] runs only once that's
 * confirmed.
 */
@Composable
internal fun SignalSettingsContent(
    registered: Boolean,
    state: String,
    phone: String?,
    deviceId: Int?,
    onBack: () -> Unit,
    resetting: Boolean = false,
    onLink: () -> Unit,
    onRefresh: () -> Unit,
    onReset: () -> Unit,
) {
    var confirmingReset by remember { mutableStateOf(false) }
    if (confirmingReset) {
        ConfirmResetPage(platform = "Signal", text = RESET_SIGNAL_WARNING, onReset = onReset) { confirmingReset = false }
        return
    }

    BackHandler { onBack() }
    MenuScreen("Signal", onBack) {
        if (resetting) {
            MenuRow("Status", RESETTING)
            return@MenuScreen
        }
        MenuRow(
            "Status",
            if (registered) formatState(state) else NOT_LINKED,
            emphasizeValue = registered && state == "connected",
        )
        if (phone != null) MenuRow("Phone", phone)
        if (deviceId != null && registered) MenuRow("Device", deviceId.toString())

        if (registered) {
            MenuRow("Refresh Connection", onClick = onRefresh)
            MenuRow("Reset") { confirmingReset = true }
        } else {
            // Not linked: offer the pairing flow directly from settings.
            MenuRow("Link Device", onClick = onLink)
        }
    }
}

/** "Reset WhatsApp": what a reset does, with RESET in the bottom bar. Back returns to the platform's page. */
@Composable
private fun ConfirmResetPage(platform: String, text: String, onReset: () -> Unit, onCancel: () -> Unit) {
    ConfirmPage(
        title = "Reset $platform",
        text = text,
        action = "RESET",
        onConfirm = {
            onCancel()
            onReset()
        },
        onBack = onCancel,
    )
}

internal const val RESETTING = "Resetting…"

// A reset logs out, which waits on the network, then wipes. It runs here, not
// in the page's scope, so leaving Settings can't stop it between the two: the
// phone would have dropped Photon while Photon kept the account's data.
private val resets = CoroutineScope(SupervisorJob() + Dispatchers.IO)

// A session's state while the service hasn't started it.
private val notRunning = MutableStateFlow("disconnected")

// Both resets log out first (WhatsAppSession.reset, SignalSession.reset), so
// the phone drops Photon from its linked devices.
internal const val RESET_WHATSAPP_WARNING =
    "Unlinks Photon from WhatsApp and deletes its WhatsApp messages. WhatsApp on your phone keeps everything."

internal const val RESET_SIGNAL_WARNING =
    "Unlinks Photon from Signal and deletes its Signal messages. Signal on your phone keeps everything."

// ─── Chat Settings ──────────────────────────────────────────────

@Composable
private fun ChatPage(onBack: () -> Unit, onDictation: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val prefs = remember { PhotonPreferences(context) }

    // Null until read, so no default flashes before the stored value.
    val messageLevel = prefs.messageLevel.collectAsState(initial = null).value
    val scrollDial = prefs.scrollDial.collectAsState(initial = null).value
    val composeStyle = prefs.composeStyle.collectAsState(initial = null).value
    val keyboardStyle = prefs.keyboardStyle.collectAsState(initial = null).value
    LaunchedEffect(Unit) { DictationInstaller.refresh(context) }
    val dictation = DictationInstaller.state.collectAsState().value

    BackHandler { onBack() }
    if (messageLevel == null || scrollDial == null || composeStyle == null || keyboardStyle == null || dictation == null) {
        MenuScreen("Chat", onBack) {}
        return
    }
    ChatSettingsContent(
        messageLevel = messageLevel,
        scrollDial = scrollDial,
        composeStyle = composeStyle,
        keyboardStyle = keyboardStyle,
        dictation = dictation,
        onBack = onBack,
        onDictation = onDictation,
        onCycleMessages = { scope.launch { prefs.setMessageLevel(messageLevel.next()) } },
        onCycleScrollDial = { scope.launch { prefs.setScrollDial(scrollDial.next()) } },
        onCycleComposeStyle = { scope.launch { prefs.setComposeStyle(composeStyle.next()) } },
        onCycleKeyboardStyle = { scope.launch { prefs.setKeyboardStyle(keyboardStyle.next()) } },
    )
}

/** Settings › Chat. Messages is how message notifications alert (Sound / Vibrate / Silent / Off). */
@Composable
internal fun ChatSettingsContent(
    messageLevel: NotificationLevel,
    scrollDial: ScrollDial,
    composeStyle: ComposeStyle,
    keyboardStyle: KeyboardStyle,
    dictation: DictationInstall = DictationInstall.Absent,
    onBack: () -> Unit,
    onDictation: () -> Unit = {},
    onCycleMessages: () -> Unit,
    onCycleScrollDial: () -> Unit,
    onCycleComposeStyle: () -> Unit,
    onCycleKeyboardStyle: () -> Unit,
) {
    MenuScreen("Chat", onBack) {
        MenuRow("Messages", sentenceCase(messageLevel.label), onClick = onCycleMessages)
        MenuRow("Scroll Dial", sentenceCase(scrollDial.label), onClick = onCycleScrollDial)
        MenuRow("Compose", sentenceCase(composeStyle.label), onClick = onCycleComposeStyle)
        MenuRow("Keyboard", sentenceCase(keyboardStyle.label), onClick = onCycleKeyboardStyle)
        MenuRow("Dictation", dictationValue(dictation), onClick = onDictation)
    }
}

// ─── Dictation ──────────────────────────────────────────────────

@Composable
private fun DictationSettingsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { DictationInstaller.refresh(context) }
    val state = DictationInstaller.state.collectAsState().value
    BackHandler { onBack() }
    DictationSettingsContent(
        state = state,
        onBack = onBack,
        onEnglish = {
            when (state) {
                DictationInstall.Absent, is DictationInstall.Failed -> DictationInstaller.install(context)
                is DictationInstall.Downloading, is DictationInstall.Unpacking -> DictationInstaller.cancel()
                else -> Unit
            }
        },
        onOff = { DictationInstaller.remove(context) },
    )
}

/**
 * Settings › Chat › Dictation: what it is, then Off and English. Picking
 * English downloads its model (tapping again while it downloads stops it);
 * Off deletes it. Nothing shows until the install state is read.
 */
@Composable
internal fun DictationSettingsContent(
    state: DictationInstall?,
    onBack: () -> Unit,
    onEnglish: () -> Unit,
    onOff: () -> Unit,
) {
    MenuScreen("Dictation", onBack) {
        if (state == null) return@MenuScreen
        LightText(
            text = "Adds a microphone for typing by speaking: under the LP3 keyboard, and in the full-screen " +
                "editor's bottom bar. The microphone beside the message field still records voice notes. " +
                "It all runs on the phone: nothing you say leaves it.",
            variant = LightTextVariant.Copy,
            modifier = Modifier.padding(bottom = 1f.gridUnitsAsDp()),
        )
        // Off can only delete a model that's there; it does nothing otherwise.
        MenuRow("Off", enabled = state == DictationInstall.Installed, onClick = onOff)
        MenuRow("English", englishValue(state), onClick = onEnglish)
    }
}

private fun dictationValue(state: DictationInstall): String = when (state) {
    DictationInstall.Installed -> "English"
    is DictationInstall.Downloading -> "downloading… ${(state.fraction * 100).toInt()}%"
    is DictationInstall.Unpacking -> "unpacking… ${(state.fraction * 100).toInt()}%"
    else -> "Off"
}

private fun englishValue(state: DictationInstall?): String = when (state) {
    DictationInstall.Installed -> "On"
    is DictationInstall.Downloading -> "downloading… ${(state.fraction * 100).toInt()}%"
    is DictationInstall.Unpacking -> "unpacking… ${(state.fraction * 100).toInt()}%"
    is DictationInstall.Failed -> "${state.reason} · tap to retry"
    else -> "${DictationModel.downloadMegabytes} MB download"
}

// ─── Calls Settings ─────────────────────────────────────────────

@Composable
private fun CallsPage(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val prefs = remember { PhotonPreferences(context) }

    // Null until read, so no default flashes before the stored value.
    val callLevel = prefs.callLevel.collectAsState(initial = null).value
    val callSounds = prefs.callSounds.collectAsState(initial = null).value

    // Re-read on every return, as the user may have just switched it in Android's settings.
    var callScreen by remember { mutableStateOf(CallScreenAccess.of(context)) }
    LifecycleResumeEffect(Unit) {
        callScreen = CallScreenAccess.of(context)
        onPauseOrDispose {}
    }

    BackHandler { onBack() }
    DisposableEffect(Unit) { onDispose { CallSoundsPreview.stop() } }
    if (callLevel == null || callSounds == null) {
        MenuScreen("Calls", onBack) {}
        return
    }
    CallsSettingsContent(
        callLevel = callLevel,
        callSounds = callSounds,
        callScreen = callScreen,
        onBack = onBack,
        onCycleCalls = { scope.launch { prefs.setCallLevel(callLevel.next()) } },
        onCycleCallSounds = {
            val next = callSounds.next()
            CallSoundsPreview.play(context, next)
            scope.launch { prefs.setCallSounds(next) }
        },
        onCallScreen = { callScreen.settingsIntent(context)?.let { context.startActivity(it) } },
    )
}

/**
 * Settings › Calls. Notifications is how ringing, missed and group-call
 * notifications alert, apart from messages, so calls can still come
 * through with messages off. Sounds are heard while calling and as a call
 * ends; picking a set plays it.
 */
@Composable
internal fun CallsSettingsContent(
    callLevel: NotificationLevel,
    callSounds: CallSounds,
    callScreen: CallScreenAccess,
    onBack: () -> Unit,
    onCycleCalls: () -> Unit,
    onCycleCallSounds: () -> Unit,
    onCallScreen: () -> Unit,
) {
    MenuScreen("Calls", onBack) {
        MenuRow("Notifications", sentenceCase(callLevel.label), onClick = onCycleCalls)
        MenuRow("Sounds", callSounds.label, onClick = onCycleCallSounds)
        // LightOS shows no other app's notifications, so a ringing call has to open its own page.
        MenuRow("Call Screen", callScreen.value, onClick = onCallScreen.takeIf { callScreen != CallScreenAccess.ON })
    }
}

// ─── Storage Settings ───────────────────────────────────────────

@Composable
private fun StoragePage(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val prefs = remember { PhotonPreferences(context) }
    val bridge = Sessions.whatsapp?.bridge

    // Null until read, so no default flashes before the stored value.
    val maxMessages = prefs.maxMessages.collectAsState(initial = null).value
    val maxDays = prefs.maxDays.collectAsState(initial = null).value

    if (maxMessages == null || maxDays == null) {
        BackHandler { onBack() }
        MenuScreen("Storage", onBack) {}
        return
    }
    StorageSettingsContent(
        maxMessages = maxMessages,
        maxDays = maxDays,
        onBack = onBack,
        onSetMessages = { v -> scope.launch { prefs.setHistory(HistoryPolicy(maxDays, v)); syncRetention(bridge, v, maxDays) } },
        onSetDays = { v -> scope.launch { prefs.setHistory(HistoryPolicy(v, maxMessages)); syncRetention(bridge, maxMessages, v) } },
    )
}

private enum class StorageLimit(val title: String, val options: List<Int>) {
    MESSAGES("Messages per Chat", listOf(25, 50, 100, 200)),
    DAYS("Message History", listOf(1, 3, 7, 14, 30));

    fun label(value: Int): String = when (this) {
        MESSAGES -> "$value messages"
        DAYS -> if (value == 1) "1 day" else "$value days"
    }

    /** What keeping less deletes: it can't be undone, so it's said before it happens. */
    fun shrinkWarning(value: Int): String = when (this) {
        MESSAGES -> "Photon will keep only the newest $value messages in each WhatsApp and Signal chat and delete " +
            "the rest. Your phone keeps them."
        DAYS -> "Photon will delete WhatsApp and Signal messages older than ${label(value)}. Your phone keeps them."
    }
}

/**
 * Settings › Storage: how much WhatsApp and Signal history Photon keeps.
 * Each limit opens a page of its values rather than cycling, because a
 * smaller one deletes messages at the next prune: choosing one asks first
 * ([ConfirmPage]), and a larger one applies at once.
 */
@Composable
internal fun StorageSettingsContent(
    maxMessages: Int,
    maxDays: Int,
    onBack: () -> Unit,
    onSetMessages: (Int) -> Unit,
    onSetDays: (Int) -> Unit,
) {
    var picking by remember { mutableStateOf<StorageLimit?>(null) }
    var shrinkingTo by remember { mutableStateOf<Int?>(null) }
    val limit = picking
    if (limit == null) {
        BackHandler { onBack() }
        MenuScreen("Storage", onBack) {
            MenuRow(StorageLimit.MESSAGES.title, StorageLimit.MESSAGES.label(maxMessages)) { picking = StorageLimit.MESSAGES }
            MenuRow(StorageLimit.DAYS.title, StorageLimit.DAYS.label(maxDays)) { picking = StorageLimit.DAYS }
        }
        return
    }

    val current = if (limit == StorageLimit.MESSAGES) maxMessages else maxDays
    val set = if (limit == StorageLimit.MESSAGES) onSetMessages else onSetDays
    val smaller = shrinkingTo
    if (smaller != null) {
        ConfirmPage(
            title = "Keep ${limit.label(smaller)}",
            text = limit.shrinkWarning(smaller),
            action = "DELETE",
            onConfirm = {
                set(smaller)
                shrinkingTo = null
                picking = null
            },
            onBack = { shrinkingTo = null },
        )
        return
    }

    BackHandler { picking = null }
    MenuScreen(limit.title, onBack = { picking = null }) {
        limit.options.forEach { option ->
            MenuRow(limit.label(option).replaceFirstChar { it.titlecase() }, if (option == current) "Current" else null) {
                when {
                    option == current -> picking = null
                    option < current -> shrinkingTo = option
                    else -> {
                        set(option)
                        picking = null
                    }
                }
            }
        }
    }
}

// ─── Shared Components ──────────────────────────────────────────

private const val NOT_LINKED = "Not linked"

/** A connection state as a setting's value. */
private fun formatState(state: String) = when (state) {
    "logged_out" -> NOT_LINKED
    WhatsAppUpdate.OUTDATED_STATE -> WhatsAppUpdate.UPDATE_NEEDED
    else -> sentenceCase(state.replace('_', ' '))
}

/**
 * A setting's value in sentence case, as LightOS shows values ("Full
 * screen"); the preference enums name theirs in capitals.
 */
internal fun sentenceCase(label: String): String = label.lowercase().replaceFirstChar { it.titlecase() }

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
        Log.w(TAG, "The bridge didn't take the new storage limits: ${e.message}")
    }
}

// ─── Previews (LP3 size) ────────────────────────────────────────

@Preview(name = "Settings", widthDp = 360, heightDp = 413, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun SettingsHomePreview() = PhotonTheme {
    SettingsHomeContent(version = "0.4.0", onBack = {}, onNav = {})
}

@Preview(name = "Settings – chat", widthDp = 360, heightDp = 413, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun ChatSettingsPreview() = PhotonTheme { ChatSettingsSample() }

/** Settings › Chat with messages off. */
@Composable
internal fun ChatSettingsSample() {
    ChatSettingsContent(
        messageLevel = NotificationLevel.OFF,
        scrollDial = ScrollDial.MEDIUM,
        composeStyle = ComposeStyle.INLINE,
        keyboardStyle = KeyboardStyle.SYSTEM,
        onBack = {},
        onCycleMessages = {},
        onCycleScrollDial = {},
        onCycleComposeStyle = {},
        onCycleKeyboardStyle = {},
    )
}

@Preview(name = "Settings – calls", widthDp = 360, heightDp = 413, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun CallsSettingsPreview() = PhotonTheme {
    CallsSettingsContent(
        callLevel = NotificationLevel.VIBRATE,
        callSounds = CallSounds.ANALOG,
        callScreen = CallScreenAccess.NEEDS_OVERLAY,
        onBack = {},
        onCycleCalls = {},
        onCycleCallSounds = {},
        onCallScreen = {},
    )
}

private const val TAG = "Settings"
