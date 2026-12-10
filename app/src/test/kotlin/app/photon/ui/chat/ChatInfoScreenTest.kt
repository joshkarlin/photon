package app.photon.ui.chat

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.photon.chat.FakeChatBackend
import app.photon.chat.GroupMember
import app.photon.data.model.Conversation
import app.photon.data.model.Platform
import app.photon.ui.RegisterComposeHostActivity
import app.photon.ui.theme.PhotonTheme
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A chat's info page: a person's actions, a group's members. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi")
class ChatInfoScreenTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    private val dm = "447700900123@s.whatsapp.net"
    private val group = "120363000000000000@g.us"
    private val calls = mutableListOf<String>()
    private val messaged = mutableListOf<String>()
    private val opened = mutableListOf<Pair<String, String>>()

    private fun show(backend: FakeChatBackend, jid: String, name: String? = null, member: Boolean = false) {
        rule.setContent {
            PhotonTheme {
                ChatInfoScreen(
                    backend, jid, name, member,
                    onMessage = { _, j -> messaged += j },
                    onCall = { calls += it },
                    onMember = { j, n -> opened += j to n },
                    onContact = { _, _ -> },
                    onBack = {},
                )
            }
        }
    }

    @Test
    fun aWhatsAppDmOffersACallAndACallByPhone() {
        val backend = FakeChatBackend(Platform.WHATSAPP, FakeChatBackend.FULL.copy(voiceCalls = true), phone = "+447700900123")
        backend.conversations.value = listOf(FakeChatBackend.conversation(dm, "Mum", lastTimestamp = 1))
        show(backend, dm)
        rule.onNodeWithText("Mum").assertExists()
        rule.onNodeWithText("Call by Phone").assertExists()
        rule.onNodeWithText("Call").performClick()
        assertEquals(listOf(dm), calls)
        // In the chat already: no Message.
        rule.onAllNodesWithText("Message").assertCountEquals(0)
    }

    @Test
    fun aSignalDmCallsOnlyByPhone() {
        val backend = FakeChatBackend(Platform.SIGNAL, FakeChatBackend.FULL, phone = "+447700900123")
        show(backend, "aci-1", name = "Ann")
        rule.onNodeWithText("Call by Phone").assertExists()
        rule.onAllNodesWithText("Call").assertCountEquals(0)
    }

    @Test
    fun aGroupListsItsMembersAndOpensOne() {
        val backend = FakeChatBackend(Platform.WHATSAPP, FakeChatBackend.FULL.copy(voiceCalls = true))
        backend.conversations.value = listOf(
            Conversation(group, "Climbing", isGroup = true, null, 1, 0, true, null, 1, disappearingSeconds = 604_800),
        )
        backend.members = listOf(
            GroupMember("447700900999@s.whatsapp.net", "You", admin = true, isMe = true),
            GroupMember("447700900002@s.whatsapp.net", "bea"),
            GroupMember("447700900001@s.whatsapp.net", "Ann", admin = true),
        )
        show(backend, group)
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Ann").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("3 members · muted · disappearing 1 week").assertExists()
        rule.onAllNodesWithText("admin").assertCountEquals(2)
        // The user can't be opened.
        rule.onNodeWithText("You").performClick()
        assertEquals(emptyList(), opened)
        rule.onNodeWithText("bea").performClick()
        assertEquals(listOf("447700900002@s.whatsapp.net" to "bea"), opened)
    }

    @Test
    fun aMembersPageOffersMessage() {
        val backend = FakeChatBackend(Platform.WHATSAPP, FakeChatBackend.FULL.copy(voiceCalls = true), phone = "+447700900002")
        show(backend, "447700900002@s.whatsapp.net", name = "Bea", member = true)
        rule.onNodeWithText("Bea").assertExists()
        rule.onNodeWithText("Message").performClick()
        assertEquals(listOf("447700900002@s.whatsapp.net"), messaged)
    }

    @Test
    fun aGroupWhoseMembersCantBeFoundSaysSo() {
        val backend = FakeChatBackend(Platform.SIGNAL, FakeChatBackend.FULL)
        show(backend, group)
        rule.waitUntil(5_000) { rule.onAllNodesWithText("no members found").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun theInfoLineSaysOnlyWhatsTrue() {
        assertNull(infoLine(null, members = null))
        assertEquals("1 member", infoLine(null, members = 1))
    }
}
