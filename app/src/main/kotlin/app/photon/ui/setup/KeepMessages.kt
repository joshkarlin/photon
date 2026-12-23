package app.photon.ui.setup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import app.photon.data.HistoryPolicy
import app.photon.data.PhotonPreferences
import app.photon.ui.settings.applyHistory
import app.photon.ui.settings.settingsWork
import app.photon.ui.shared.components.MenuRow
import app.photon.ui.shared.components.MenuScreen
import app.photon.ui.theme.PhotonTheme
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.gridUnitsAsDp
import kotlinx.coroutines.launch

/**
 * Around every linking page: the first account linked asks how long to keep
 * messages before it shows [link]. WhatsApp's history arrives as it links,
 * so the answer has to come first, and someone who only uses SMS is never
 * asked.
 */
@Composable
fun KeepMessagesFirst(onBack: () -> Unit, link: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { PhotonPreferences(context) }
    // Null until read, so an install that has chosen never sees the question.
    when (prefs.historyChosen.collectAsState(initial = null).value) {
        null -> {}
        true -> link()
        false -> KeepMessagesContent(
            onChoose = { policy -> settingsWork.launch { applyHistory(prefs, policy) } },
            onBack = onBack,
        )
    }
}

internal const val KEEP_MESSAGES_INTRO =
    "How long should Photon keep messages on this phone? Your main phone keeps its own."
internal const val KEEP_MESSAGES_HINT = "You can change this in Settings › History."

@Composable
internal fun KeepMessagesContent(onChoose: (HistoryPolicy) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    MenuScreen("Keep Messages", onBack) {
        LightText(KEEP_MESSAGES_INTRO, variant = LightTextVariant.Copy, modifier = Modifier.padding(bottom = 1f.gridUnitsAsDp()))
        MenuRow("1 Week") { onChoose(HistoryPolicy.ONE_WEEK) }
        MenuRow("1 Month") { onChoose(HistoryPolicy.ONE_MONTH) }
        MenuRow("Everything") { onChoose(HistoryPolicy.EVERYTHING) }
        LightText(
            KEEP_MESSAGES_HINT,
            variant = LightTextVariant.Detail,
            lighten = true,
            modifier = Modifier.padding(top = 0.5f.gridUnitsAsDp()),
        )
    }
}

@Preview(name = "Keep messages", widthDp = 360, heightDp = 413, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun KeepMessagesPreview() = PhotonTheme { KeepMessagesContent(onChoose = {}, onBack = {}) }
