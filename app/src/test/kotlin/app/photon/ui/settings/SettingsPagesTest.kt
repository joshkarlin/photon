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
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.photon.data.CallSounds
import app.photon.data.ComposeStyle
import app.photon.data.KeyboardStyle
import app.photon.data.NotificationLevel
import app.photon.data.ScrollDial
import app.photon.dictation.DictationInstall
import app.photon.service.WhatsAppUpdate
import app.photon.ui.call.CallScreenAccess

/** Settings' first page, and its Notifications, Typing and About pages. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi")
class SettingsPagesTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    @Test
    fun homeListsEachPageWithHowItIsSet() {
        val opened = mutableListOf<Page>()
        rule.show {
            SettingsHomeContent(
                whatsapp = Connection.CONNECTED,
                signal = Connection.NOT_LINKED,
                notifications = notificationsSummary(NotificationLevel.SOUND, NotificationLevel.VIBRATE),
                typing = typingSummary(ComposeStyle.INLINE, KeyboardStyle.SYSTEM),
                history = keepValue(0),
                version = "0.7.0",
                onBack = {},
                onNav = { opened += it },
            )
        }
        listOf(
            "Connected", "Not linked", "Messages sound · calls vibrate", "Inline · system keyboard", "Everything",
            "Photon 0.7.0",
        ).forEach { rule.onNodeWithText(it).assertExists() }
        rule.onAllNodesWithText("Connections").assertCountEquals(0)

        listOf("WhatsApp", "Signal", "Notifications", "Typing", "History", "About").forEach {
            rule.onNodeWithText(it).performClick()
        }
        assertEquals(
            listOf(Page.WHATSAPP, Page.SIGNAL, Page.NOTIFICATIONS, Page.TYPING, Page.HISTORY, Page.ABOUT),
            opened,
        )
    }

    @Test
    fun connectionStatesReadTheSameEverywhere() {
        assertEquals(Connection.CONNECTED, Connection.of("connected"))
        assertEquals(Connection.CONNECTING, Connection.of("connecting"))
        assertEquals(Connection.NOT_LINKED, Connection.of("logged_out"))
        assertEquals(Connection.NOT_LINKED, Connection.of("connected", linked = false))
        assertEquals(Connection.UPDATE_NEEDED, Connection.of(WhatsAppUpdate.OUTDATED_STATE))
        assertEquals(Connection.DISCONNECTED, Connection.of("disconnected"))
        assertEquals(
            listOf("Connected", "Connecting", "Not linked", "Update needed", "Disconnected"),
            Connection.entries.map { it.value },
        )
    }

    /** Only a state to act on stands out: a healthy link doesn't, nor one never made. */
    @Test
    fun onlyAProblemIsEmphasised() {
        assertEquals(
            setOf(Connection.DISCONNECTED, Connection.UPDATE_NEEDED),
            Connection.entries.filter { it.isProblem }.toSet(),
        )
    }

    @Test
    fun aPlatformsDetailIsItsStateThenItsNumber() {
        assertEquals("connected", connectionDetail(Connection.CONNECTED, null))
        assertEquals("not linked", connectionDetail(Connection.NOT_LINKED, ""))
        val withNumber = connectionDetail(Connection.DISCONNECTED, "+447700900123")
        assertEquals(true, withNumber.startsWith("disconnected · "))
        assertEquals("447700900123", withNumber.filter(Char::isDigit))
    }

    @Test
    fun aFailedReconnectGivesAShortReason() {
        assertEquals("WhatsApp disconnected", reconnectFailure("WhatsApp disconnected"))
        assertEquals("Couldn't reconnect", reconnectFailure(null))
        assertEquals("First line", reconnectFailure("first line\nsecond"))
        assertEquals(true, reconnectFailure("x".repeat(200)).length <= 48)
    }

    @Test
    fun notificationsHoldMessagesCallsTonesAndTheCallScreen() {
        val tapped = mutableListOf<String>()
        rule.show {
            NotificationSettingsContent(
                messageLevel = NotificationLevel.OFF,
                callLevel = NotificationLevel.VIBRATE,
                callSounds = CallSounds.CAT,
                callScreen = CallScreenAccess.ON,
                onBack = {},
                onCycleMessages = { tapped += "messages" },
                onCycleCalls = { tapped += "calls" },
                onCycleCallTones = { tapped += "tones" },
                onCallScreen = { tapped += "screen" },
            )
        }
        listOf("Off", "Vibrate", "Cat", "On").forEach { rule.onNodeWithText(it).assertExists() }
        rule.onNodeWithText("Messages").performClick()
        rule.onNodeWithText("Calls").performClick()
        rule.onNodeWithText("Call Tones").performClick()
        // Already on: nothing to open.
        rule.onNodeWithText("Call Screen").performClick()
        assertEquals(listOf("messages", "calls", "tones"), tapped)
    }

    @Test
    fun aMissingCallScreenPermissionOpensItsPage() {
        var opened = 0
        rule.show {
            NotificationSettingsContent(
                messageLevel = NotificationLevel.SOUND,
                callLevel = NotificationLevel.SOUND,
                callSounds = CallSounds.ANALOG,
                callScreen = CallScreenAccess.NEEDS_OVERLAY,
                onBack = {}, onCycleMessages = {}, onCycleCalls = {}, onCycleCallTones = {},
                onCallScreen = { opened++ },
            )
        }
        rule.onNodeWithText(CallScreenAccess.NEEDS_OVERLAY.value).assertExists()
        rule.onNodeWithText("Call Screen").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun typingHoldsComposeKeyboardDictationAndTheDial() {
        val tapped = mutableListOf<String>()
        rule.show {
            TypingSettingsContent(
                composeStyle = ComposeStyle.FULL_SCREEN,
                keyboardStyle = KeyboardStyle.LIGHT,
                scrollDial = ScrollDial.MEDIUM,
                onBack = {},
                onDictation = { tapped += "dictation" },
                onCycleComposeStyle = { tapped += "compose" },
                onCycleKeyboardStyle = { tapped += "keyboard" },
                onCycleScrollDial = { tapped += "dial" },
            )
        }
        listOf("Full screen", "Light", "Off", "Medium").forEach { rule.onNodeWithText(it).assertExists() }
        rule.onAllNodesWithText("Messages").assertCountEquals(0)
        listOf("Compose", "Keyboard", "Dictation", "Scroll Dial").forEach { rule.onNodeWithText(it).performClick() }
        assertEquals(listOf("compose", "keyboard", "dictation", "dial"), tapped)
    }

    /** Installed dictation has no microphone with the system keyboard inline, and the row says so. */
    @Test
    fun dictationSaysWhenItHasNoMicrophone() {
        val installed = DictationInstall.Installed
        assertEquals(DICTATION_NOT_INLINE, dictationValue(installed, ComposeStyle.INLINE, KeyboardStyle.SYSTEM))
        assertEquals("English", dictationValue(installed, ComposeStyle.INLINE, KeyboardStyle.LIGHT))
        assertEquals("English", dictationValue(installed, ComposeStyle.FULL_SCREEN, KeyboardStyle.SYSTEM))
        assertEquals("Off", dictationValue(DictationInstall.Absent, ComposeStyle.INLINE, KeyboardStyle.SYSTEM))
    }

    @Test
    fun aboutShowsPermissionsOnlyWhileOneIsMissing() {
        val tapped = mutableListOf<String>()
        rule.show {
            AboutContent(
                version = "0.7.0",
                missingPermissions = listOf("Contacts", "Microphone"),
                onBack = {},
                onPermissions = { tapped += "permissions" },
                onPrivacy = { tapped += "privacy" },
                onLicences = { tapped += "licences" },
            )
        }
        rule.onNodeWithText("Photon 0.7.0").assertExists()
        rule.onNodeWithText("Contacts, microphone").assertExists()
        listOf("Permissions", "Privacy", "Licences").forEach { rule.onNodeWithText(it).performClick() }
        assertEquals(listOf("permissions", "privacy", "licences"), tapped)
    }

    @Test
    fun aboutHasNoPermissionsRowOnceAllAreGranted() {
        rule.show {
            AboutContent(
                version = null, missingPermissions = emptyList(),
                onBack = {}, onPermissions = {}, onPrivacy = {}, onLicences = {},
            )
        }
        rule.onNodeWithText("Photon").assertExists()
        rule.onAllNodesWithText("Permissions").assertCountEquals(0)
    }

    @Test
    fun missingPermissionsAreNamedAsAndroidNamesThem() {
        assertEquals(listOf("Notifications", "Contacts", "SMS", "Microphone", "Location"), missingPermissions { false })
        assertEquals(emptyList(), missingPermissions { true })
        // SMS is missing while either of its two is.
        assertEquals(listOf("SMS"), missingPermissions { it != android.Manifest.permission.SEND_SMS })
        // Saving a contact asks for WRITE_CONTACTS itself.
        assertEquals(emptyList(), missingPermissions { it != android.Manifest.permission.WRITE_CONTACTS })
        assertEquals("Notifications, SMS, microphone", permissionsValue(listOf("Notifications", "SMS", "Microphone")))
    }

    @Test
    fun privacyAndLicencesShowTheirText() {
        rule.show { TextPage("Privacy", PRIVACY_TEXT, onBack = {}) }
        rule.onNodeWithText("Privacy").assertExists()
        rule.onNodeWithText(PRIVACY_TEXT.first()).assertExists()

        assertEquals(true, LICENCES_TEXT.first().contains("GNU Affero General Public License, version 3"))
        assertEquals(true, LICENCES_TEXT[2].lines().containsAll(listOf("whatsmeow · MPL-2.0", "libsignal · AGPL-3.0")))
        assertEquals(true, THIRD_PARTY_LICENCES.all { " · " in it })
    }
}
