package app.photon.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import app.photon.data.HistoryPolicy
import app.photon.data.PhotonPreferences
import app.photon.ui.shared.components.MenuRow
import app.photon.ui.theme.PhotonGrid
import app.photon.ui.theme.PhotonTheme
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import kotlinx.coroutines.launch

/**
 * A new install's one question, asked before anything else: how much
 * history to keep. WhatsApp's history arrives only at pairing, so the
 * choice is stored before a platform can be linked. Storing it is what
 * moves the app on (`PhotonPreferences.historyChosen`).
 */
@Composable
fun FirstRunScreen() {
    val context = LocalContext.current
    val prefs = remember { PhotonPreferences(context) }
    FirstRunContent(onChoose = { policy -> settingsWork.launch { applyHistory(prefs, policy) } })
}

/** What a launch shows: nothing until the stored choice is read, so an install that has chosen is never asked. */
enum class Launch {
    WAIT, FIRST_RUN, APP;

    companion object {
        /** @param historyChosen `PhotonPreferences.historyChosen`, null until read */
        fun of(historyChosen: Boolean?): Launch = when (historyChosen) {
            null -> WAIT
            false -> FIRST_RUN
            true -> APP
        }
    }
}

internal const val FIRST_RUN_INTRO = "Photon can keep all your messages, or only recent ones."
internal const val FIRST_RUN_HINT = "Change it in Settings › History."

/** The History question: no Back, on screen or the system's, since it needs an answer. */
@Composable
internal fun FirstRunContent(onChoose: (HistoryPolicy) -> Unit) {
    BackHandler {}
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LightThemeTokens.colors.background),
    ) {
        LightTopBar(center = LightTopBarCenter.Text("History"))
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = PhotonGrid.MARGIN.gridUnitsAsDp()),
        ) {
            LightText(
                text = FIRST_RUN_INTRO,
                variant = LightTextVariant.Copy,
                modifier = Modifier.padding(bottom = 1f.gridUnitsAsDp()),
            )
            MenuRow("Keep Everything", "All messages stay on this phone") { onChoose(HistoryPolicy.EVERYTHING) }
            MenuRow("Keep One Week", "Older messages are deleted here") { onChoose(HistoryPolicy.ONE_WEEK) }
            Spacer(Modifier.weight(1f))
            LightText(
                text = FIRST_RUN_HINT,
                variant = LightTextVariant.Detail,
                lighten = true,
                modifier = Modifier.padding(bottom = 1f.gridUnitsAsDp()),
            )
        }
    }
}

@Preview(name = "First run", widthDp = 360, heightDp = 413, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun FirstRunPreview() = PhotonTheme { FirstRunContent(onChoose = {}) }
