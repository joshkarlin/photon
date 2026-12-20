package app.photon.ui.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.photon.ui.RegisterComposeHostActivity
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import app.photon.data.HistoryPolicy
import app.photon.data.PhotonPreferences
import app.photon.data.dataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before

/** A new install's History question, which stores the answer and has no way round it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi")
class FirstRunTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = PhotonPreferences(context)
    private val chosen = mutableListOf<HistoryPolicy>()

    @Before
    fun newInstall() = runBlocking<Unit> { context.dataStore.edit { it.clear() } }

    @Test
    fun eachRowChoosesItsPolicy() {
        rule.show { FirstRunContent(onChoose = { chosen += it }) }
        rule.onNodeWithText("History").assertExists()
        rule.onNodeWithText(FIRST_RUN_INTRO).assertExists()
        rule.onNodeWithText("All messages stay on this phone").assertExists()
        rule.onNodeWithText("Older messages are deleted here").assertExists()
        rule.onNodeWithText(FIRST_RUN_HINT).assertExists()

        rule.onNodeWithText("Keep Everything").performClick()
        rule.onNodeWithText("Keep One Week").performClick()
        assertEquals(listOf(HistoryPolicy.EVERYTHING, HistoryPolicy.ONE_WEEK), chosen)
    }

    /** It needs an answer: there's no Back, and the system's does nothing. */
    @Test
    fun backDoesNotLeaveIt() {
        rule.show { FirstRunContent(onChoose = { chosen += it }) }
        rule.onAllNodesWithContentDescription("Back").assertCountEquals(0)
        rule.systemBack()
        rule.onNodeWithText("Keep Everything").assertExists()
        assertEquals(emptyList(), chosen)
    }

    @Test
    fun aNewInstallHasNotChosenUntilAPolicyIsStored() = runBlocking {
        assertEquals(false, prefs.historyChosen.first())

        applyHistory(prefs, HistoryPolicy.ONE_WEEK)
        assertEquals(true, prefs.historyChosen.first())
        assertEquals(HistoryPolicy.ONE_WEEK, prefs.history.first())
    }

    /** Keeping everything is a choice too, though it's also what an install that hasn't chosen keeps. */
    @Test
    fun keepingEverythingCountsAsChosen() = runBlocking {
        applyHistory(prefs, HistoryPolicy.EVERYTHING)
        assertEquals(true, prefs.historyChosen.first())
        assertEquals(HistoryPolicy.EVERYTHING, prefs.history.first())
    }

    /** The page is shown only while nothing is chosen, and not before that's been read. */
    @Test
    fun onlyAnInstallThatHasNotChosenIsAsked() {
        assertEquals(Launch.FIRST_RUN, Launch.of(historyChosen = false))
        assertEquals(Launch.APP, Launch.of(historyChosen = true))
        assertEquals(Launch.WAIT, Launch.of(historyChosen = null))
    }
}
