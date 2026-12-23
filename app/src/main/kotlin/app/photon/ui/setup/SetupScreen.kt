package app.photon.ui.setup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.photon.data.PhotonPreferences
import app.photon.data.model.Platform
import app.photon.service.Sessions
import app.photon.ui.call.CallScreenAccess
import app.photon.ui.permissions.hasSmsPermissions
import app.photon.ui.permissions.rememberSmsPermissionsRequest
import app.photon.ui.settings.notRunning
import app.photon.ui.settings.settingsWork
import app.photon.ui.shared.components.MenuRow
import app.photon.ui.shared.components.MenuScreen
import app.photon.ui.signal.SignalPairingScreen
import app.photon.ui.theme.PhotonTheme
import app.photon.ui.whatsapp.PairingScreen
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.gridUnitsAsDp
import kotlinx.coroutines.launch

/** What a launch shows: nothing until it's known, so an install that's set up never sees setup. */
enum class Launch {
    WAIT, SETUP, APP;

    companion object {
        /** @param setupDone `PhotonPreferences.setupDone`, null until read */
        fun of(setupDone: Boolean?): Launch = when (setupDone) {
            null -> WAIT
            false -> SETUP
            true -> APP
        }
    }
}

/**
 * A new install's first page: what to use Photon for. Each platform opens
 * its linking page and comes back here linked; the first one asks how long
 * to keep messages on the way ([KeepMessagesFirst]).
 */
@Composable
fun SetupScreen() {
    val context = LocalContext.current
    val prefs = remember { PhotonPreferences(context) }
    var linking by rememberSaveable { mutableStateOf<Platform?>(null) }
    // The bridge reconnects just after pairing, so its state lags behind.
    var whatsappPaired by rememberSaveable { mutableStateOf(false) }
    val whatsappState by (Sessions.whatsapp?.bridge?.whatsappState ?: notRunning).collectAsState()
    var smsAllowed by remember { mutableStateOf(context.hasSmsPermissions()) }
    val askSms = rememberSmsPermissionsRequest { smsAllowed = context.hasSmsPermissions() }

    // Read again on every return from Android's page for it.
    var callScreen by remember { mutableStateOf(CallScreenAccess.of(context)) }
    LifecycleResumeEffect(Unit) {
        callScreen = CallScreenAccess.of(context)
        onPauseOrDispose {}
    }

    val back = { linking = null }
    BackHandler(enabled = linking != null, onBack = back)
    when (linking) {
        Platform.WHATSAPP -> KeepMessagesFirst(onBack = back) {
            PairingScreen(onPaired = { whatsappPaired = true; back() }, onBack = back)
        }
        Platform.SIGNAL -> KeepMessagesFirst(onBack = back) { SignalPairingScreen(onPaired = back, onBack = back) }
        else -> SetupContent(
            whatsappLinked = whatsappPaired || whatsappState == "connected",
            signalLinked = Sessions.signal?.credentials?.isRegistered() == true,
            smsAllowed = smsAllowed,
            callScreen = callScreen,
            onWhatsApp = { linking = Platform.WHATSAPP },
            onSignal = { linking = Platform.SIGNAL },
            onSms = askSms,
            onCallScreen = { callScreen.settingsIntent(context)?.let { context.startActivity(it) } },
            onDone = { settingsWork.launch { prefs.setSetupDone() } },
        )
    }
}

internal const val WHATSAPP_RISK = "WhatsApp doesn't allow apps like Photon, so linking it could put your account at risk."

@Composable
internal fun SetupContent(
    whatsappLinked: Boolean,
    signalLinked: Boolean,
    smsAllowed: Boolean,
    callScreen: CallScreenAccess,
    onWhatsApp: () -> Unit,
    onSignal: () -> Unit,
    onSms: () -> Unit,
    onCallScreen: () -> Unit,
    onDone: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(LightThemeTokens.colors.background)) {
        Box(Modifier.weight(1f)) {
            MenuScreen("Set Up Photon", onBack = null) {
                MenuRow("WhatsApp", linkValue(whatsappLinked), onClick = onWhatsApp.takeIf { !whatsappLinked })
                MenuRow("Signal", linkValue(signalLinked), onClick = onSignal.takeIf { !signalLinked })
                MenuRow("SMS", if (smsAllowed) "On" else "Off", onClick = onSms.takeIf { !smsAllowed })
                if (!whatsappLinked) {
                    LightText(
                        WHATSAPP_RISK,
                        variant = LightTextVariant.Detail,
                        lighten = true,
                        modifier = Modifier.padding(top = 1f.gridUnitsAsDp()),
                    )
                } else if (callScreen != CallScreenAccess.ON) {
                    // Without it, a WhatsApp call can't ring on LightOS.
                    MenuRow("Call Screen", callScreen.value, onClick = onCallScreen)
                }
            }
        }
        val anything = whatsappLinked || signalLinked || smsAllowed
        LightBottomBar(items = listOf(LightBarButton.Text(text = if (anything) "DONE" else "SKIP", onClick = onDone)))
    }
}

private fun linkValue(linked: Boolean) = if (linked) "Linked" else "Not linked"

@Preview(name = "Setup", widthDp = 360, heightDp = 413, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun SetupPreview() = PhotonTheme {
    SetupContent(false, false, false, CallScreenAccess.NEEDS_OVERLAY, {}, {}, {}, {}, {})
}
