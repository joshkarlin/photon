package app.photon.ui.setup

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.test.core.app.ApplicationProvider
import app.photon.data.HistoryPolicy
import app.photon.data.PhotonPreferences
import app.photon.data.dataStore
import app.photon.ui.RegisterComposeHostActivity
import app.photon.ui.call.CallScreenAccess
import app.photon.ui.settings.applyHistory
import app.photon.ui.settings.show
import app.photon.ui.settings.systemBack
import app.photon.ui.settings.unlinkThenSetUp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

/** A new install's setup page, and the question its first link asks. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi")
class SetupTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = PhotonPreferences(context)

    @Before
    fun newInstall() = runBlocking<Unit> { context.dataStore.edit { it.clear() } }

    private var done = 0

    private fun content(whatsapp: Boolean = false, sms: Boolean = false, callScreen: CallScreenAccess = CallScreenAccess.ON) =
        rule.show { SetupContent(whatsapp, false, sms, callScreen, {}, {}, {}, {}, { done++ }) }

    @Test
    fun skippingGoesStraightToTheChats() {
        rule.show { SetupScreen() }
        rule.onNodeWithText("SKIP").performClick()
        rule.waitUntil(5_000) { runBlocking { prefs.setupDone.first() } == true }
        assertEquals(false, runBlocking { prefs.historyChosen.first() }, "nothing was linked, so nothing was asked")
    }

    @Test
    fun whatIsLinkedSaysSoAndLeavesOnlyDone() {
        content(whatsapp = true)
        rule.onNodeWithText("Linked").assertExists()
        rule.onAllNodesWithText(WHATSAPP_RISK).assertCountEquals(0)
        rule.onAllNodesWithText("Call Screen").assertCountEquals(0)
        rule.onNodeWithText("DONE").performClick()
        assertEquals(1, done)
    }

    /** Only WhatsApp calls ring in Photon, and only with Android's permission. */
    @Test
    fun aLinkedWhatsAppOffersTheCallScreenWhileItIsMissing() {
        content(whatsapp = true, callScreen = CallScreenAccess.NEEDS_OVERLAY)
        rule.onNodeWithText("Call Screen").assertExists()
    }

    @Test
    fun withoutWhatsAppTheCallScreenIsNotMentioned() {
        content(sms = true, callScreen = CallScreenAccess.NEEDS_OVERLAY)
        rule.onAllNodesWithText("Call Screen").assertCountEquals(0)
        rule.onNodeWithText(WHATSAPP_RISK).assertExists()
        rule.onNodeWithText("DONE").assertExists()
    }

    @Test
    fun theFirstLinkAsksHowLongToKeepMessages() {
        rule.show { SetupScreen() }
        rule.onNodeWithText("WhatsApp").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText(KEEP_MESSAGES_INTRO).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("WhatsApp").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("1 Month").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("1 Month").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Link WhatsApp").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(HistoryPolicy.ONE_MONTH, runBlocking { prefs.history.first() })

        // Back is to setup, and Signal doesn't ask again.
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Signal").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Link Signal").fetchSemanticsNodes().isNotEmpty() }
        rule.systemBack()
        rule.onNodeWithText("Set Up Photon").assertExists()
    }

    @Test
    fun eachRowKeepsWhatItSays() {
        val chosen = mutableListOf<HistoryPolicy>()
        rule.show { KeepMessagesContent(onChoose = { chosen += it }, onBack = {}) }
        listOf("1 Week", "1 Month", "Everything").forEach { rule.onNodeWithText(it).performClick() }
        assertEquals(listOf(HistoryPolicy(7, 0), HistoryPolicy(30, 0), HistoryPolicy(0, 0)), chosen)
    }

    // ── who sees it ──

    @Test
    fun launchWaitsUntilItIsKnown() {
        assertEquals(Launch.WAIT, Launch.of(null))
        assertEquals(Launch.SETUP, Launch.of(false))
        assertEquals(Launch.APP, Launch.of(true))
    }

    /** It stays unfinished through a link, which chooses the history, and a restart. */
    @Test
    fun aNewInstallIsSetUpUntilItIsDone() = runBlocking {
        prefs.adoptEarlierInstall(existing = false)
        assertEquals(false, prefs.setupDone.first())
        applyHistory(prefs, HistoryPolicy.ONE_WEEK)
        prefs.adoptEarlierInstall(existing = true)
        assertEquals(false, prefs.setupDone.first())
        prefs.setSetupDone()
        assertEquals(true, prefs.setupDone.first())
    }

    @Test
    fun anUnlinkGoesBackToSetup() = runBlocking {
        prefs.setSetupDone()
        var unlinked = false
        unlinkThenSetUp(prefs) {
            assertEquals(true, prefs.setupDone.first(), "not before it's unlinked")
            unlinked = true
        }
        assertEquals(true, unlinked)
        assertEquals(Launch.SETUP, Launch.of(prefs.setupDone.first()))
    }

    /** Updating mustn't send anyone through setup. */
    @Test
    fun installsInUseBeforeSetupSkipIt() = runBlocking {
        // 0.7.0 or 0.8.0, which asked about history first.
        context.dataStore.edit {
            it[booleanPreferencesKey("history_checked")] = true
            it[intPreferencesKey("max_days")] = 7
        }
        prefs.adoptEarlierInstall(existing = true)
        assertEquals(true, prefs.setupDone.first())

        // Before 0.7.0, which stored nothing.
        context.dataStore.edit { it.clear() }
        prefs.adoptEarlierInstall(existing = true)
        assertEquals(true, prefs.setupDone.first())
        assertEquals(HistoryPolicy.BEFORE_CHOICE, prefs.history.first())
    }
}
