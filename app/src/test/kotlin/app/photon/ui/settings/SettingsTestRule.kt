package app.photon.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.ext.junit.rules.ActivityScenarioRule
import app.photon.ui.theme.PhotonTheme

internal typealias SettingsRule = AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>

internal fun SettingsRule.show(content: @Composable () -> Unit) = setContent { PhotonTheme(content = content) }

internal fun SettingsRule.shown(text: String): Boolean = onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

/** The system's Back, once the page on screen has composed. */
internal fun SettingsRule.systemBack() {
    waitForIdle()
    runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
    waitForIdle()
}
