package app.photon.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import app.photon.data.ComposeStyle
import app.photon.data.KeyboardStyle
import app.photon.data.PhotonPreferences
import app.photon.data.ScrollDial
import app.photon.dictation.DictationInstall
import app.photon.dictation.DictationInstaller
import app.photon.dictation.DictationModel
import app.photon.ui.shared.components.MenuRow
import app.photon.ui.shared.components.MenuScreen
import app.photon.ui.theme.PhotonTheme
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.gridUnitsAsDp
import kotlinx.coroutines.launch

@Composable
internal fun TypingPage(onBack: () -> Unit, onDictation: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val prefs = remember { PhotonPreferences(context) }

    // Null until read, so no default flashes before the stored value.
    val scrollDial = prefs.scrollDial.collectAsState(initial = null).value
    val composeStyle = prefs.composeStyle.collectAsState(initial = null).value
    val keyboardStyle = prefs.keyboardStyle.collectAsState(initial = null).value
    LaunchedEffect(Unit) { DictationInstaller.refresh(context) }
    val dictation = DictationInstaller.state.collectAsState().value

    BackHandler { onBack() }
    if (scrollDial == null || composeStyle == null || keyboardStyle == null || dictation == null) {
        MenuScreen("Typing", onBack) {}
        return
    }
    TypingSettingsContent(
        composeStyle = composeStyle,
        keyboardStyle = keyboardStyle,
        dictation = dictation,
        scrollDial = scrollDial,
        onBack = onBack,
        onDictation = onDictation,
        onCycleComposeStyle = { scope.launch { prefs.setComposeStyle(composeStyle.next()) } },
        onCycleKeyboardStyle = { scope.launch { prefs.setKeyboardStyle(keyboardStyle.next()) } },
        onCycleScrollDial = { scope.launch { prefs.setScrollDial(scrollDial.next()) } },
    )
}

/** Settings › Typing: how messages are written, and what the scroll dial does. */
@Composable
internal fun TypingSettingsContent(
    composeStyle: ComposeStyle,
    keyboardStyle: KeyboardStyle,
    scrollDial: ScrollDial,
    dictation: DictationInstall = DictationInstall.Absent,
    onBack: () -> Unit,
    onDictation: () -> Unit = {},
    onCycleComposeStyle: () -> Unit,
    onCycleKeyboardStyle: () -> Unit,
    onCycleScrollDial: () -> Unit,
) {
    MenuScreen("Typing", onBack) {
        MenuRow("Compose", sentenceCase(composeStyle.label), onClick = onCycleComposeStyle)
        MenuRow("Keyboard", sentenceCase(keyboardStyle.label), onClick = onCycleKeyboardStyle)
        MenuRow("Dictation", dictationValue(dictation, composeStyle, keyboardStyle), onClick = onDictation)
        MenuRow("Scroll Dial", sentenceCase(scrollDial.label), onClick = onCycleScrollDial)
    }
}

// ─── Dictation ──────────────────────────────────────────────────

@Composable
internal fun DictationSettingsPage(onBack: () -> Unit) {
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
 * Settings › Typing › Dictation: what it is, then Off and English. Picking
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

/** Installed dictation has no microphone with the system keyboard inline, which the row then says. */
internal const val DICTATION_NOT_INLINE = "Not with the system keyboard inline"

internal fun dictationValue(state: DictationInstall, compose: ComposeStyle, keyboard: KeyboardStyle): String = when (state) {
    DictationInstall.Installed ->
        if (compose == ComposeStyle.INLINE && keyboard == KeyboardStyle.SYSTEM) DICTATION_NOT_INLINE else "English"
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

@Preview(name = "Settings – typing", widthDp = 360, heightDp = 413, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun TypingSettingsPreview() = PhotonTheme {
    TypingSettingsContent(
        composeStyle = ComposeStyle.INLINE,
        keyboardStyle = KeyboardStyle.SYSTEM,
        scrollDial = ScrollDial.MEDIUM,
        onBack = {},
        onCycleComposeStyle = {},
        onCycleKeyboardStyle = {},
        onCycleScrollDial = {},
    )
}
