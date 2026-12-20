package app.photon.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.photon.data.CallSounds
import app.photon.data.NotificationLevel
import app.photon.data.PhotonPreferences
import app.photon.service.CallSoundsPreview
import app.photon.ui.call.CallScreenAccess
import app.photon.ui.shared.components.MenuRow
import app.photon.ui.shared.components.MenuScreen
import app.photon.ui.theme.PhotonTheme
import kotlinx.coroutines.launch

@Composable
internal fun NotificationsPage(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val prefs = remember { PhotonPreferences(context) }

    // Null until read, so no default flashes before the stored value.
    val messageLevel = prefs.messageLevel.collectAsState(initial = null).value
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
    if (messageLevel == null || callLevel == null || callSounds == null) {
        MenuScreen("Notifications", onBack) {}
        return
    }
    NotificationSettingsContent(
        messageLevel = messageLevel,
        callLevel = callLevel,
        callSounds = callSounds,
        callScreen = callScreen,
        onBack = onBack,
        onCycleMessages = { scope.launch { prefs.setMessageLevel(messageLevel.next()) } },
        onCycleCalls = { scope.launch { prefs.setCallLevel(callLevel.next()) } },
        onCycleCallTones = {
            val next = callSounds.next()
            CallSoundsPreview.play(context, next)
            scope.launch { prefs.setCallSounds(next) }
        },
        onCallScreen = { callScreen.settingsIntent(context)?.let { context.startActivity(it) } },
    )
}

/**
 * Settings › Notifications. Messages and Calls are how each kind's
 * notifications alert (Sound / Vibrate / Silent / Off), set apart so calls
 * can still come through with messages off. Call Tones are heard while
 * calling and as a call ends; picking a set plays it.
 */
@Composable
internal fun NotificationSettingsContent(
    messageLevel: NotificationLevel,
    callLevel: NotificationLevel,
    callSounds: CallSounds,
    callScreen: CallScreenAccess,
    onBack: () -> Unit,
    onCycleMessages: () -> Unit,
    onCycleCalls: () -> Unit,
    onCycleCallTones: () -> Unit,
    onCallScreen: () -> Unit,
) {
    MenuScreen("Notifications", onBack) {
        MenuRow("Messages", sentenceCase(messageLevel.label), onClick = onCycleMessages)
        MenuRow("Calls", sentenceCase(callLevel.label), onClick = onCycleCalls)
        MenuRow("Call Tones", callSounds.label, onClick = onCycleCallTones)
        // LightOS shows no other app's notifications, so a ringing call has to open its own page.
        MenuRow("Call Screen", callScreen.value, onClick = onCallScreen.takeIf { callScreen != CallScreenAccess.ON })
    }
}

@Preview(name = "Settings – notifications", widthDp = 360, heightDp = 413, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun NotificationSettingsPreview() = PhotonTheme {
    NotificationSettingsContent(
        messageLevel = NotificationLevel.OFF,
        callLevel = NotificationLevel.VIBRATE,
        callSounds = CallSounds.ANALOG,
        callScreen = CallScreenAccess.NEEDS_OVERLAY,
        onBack = {},
        onCycleMessages = {},
        onCycleCalls = {},
        onCycleCallTones = {},
        onCallScreen = {},
    )
}
