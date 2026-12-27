package app.photon.ui.shared

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import app.photon.data.ComposeStyle
import app.photon.data.KeyboardStyle
import app.photon.data.model.Message
import app.photon.data.model.OWN_VOTER
import app.photon.data.model.Platform
import app.photon.data.model.Poll
import app.photon.data.model.PollVote
import app.photon.ui.RegisterComposeHostActivity
import app.photon.ui.preview.PreviewSamples
import app.photon.ui.shared.components.optionDetail
import app.photon.ui.theme.PhotonTheme
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals

/** Editing a sent message, and a poll's page, in the thread at the LP3's size. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi")
class EditAndPollTest {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule val rules: RuleChain = RuleChain.outerRule(RegisterComposeHostActivity()).around(rule)

    private val sent = mutableListOf<String>()
    private val edited = mutableListOf<Pair<String, String>>()
    private val votes = mutableListOf<Pair<String, Set<Int>>>()

    private val own = PreviewSamples.dmMessages.first { it.id == "d9" }
    private var messages by mutableStateOf<List<Message>>(PreviewSamples.dmMessages)

    private fun show(style: ComposeStyle = ComposeStyle.INLINE) {
        rule.setContent {
            PhotonTheme {
                ChatThread(
                    title = "Alexandra",
                    platform = Platform.WHATSAPP,
                    messages = messages,
                    isGroup = false,
                    participantNames = emptyMap(),
                    onSendText = { text, _ -> sent += text },
                    onSendAudio = null,
                    onSendMedia = null,
                    onBack = {},
                    onMediaTap = null,
                    onMessagesLoaded = null,
                    onReact = null,
                    onEdit = { id, text -> edited += id to text },
                    editWithinSeconds = 15 * 60,
                    onVote = { id, choices -> votes += id to choices },
                    onRetry = {},
                    onDelete = { _, _ -> },
                    canDeleteForEveryone = true,
                    onTitleClick = null,
                    supportsReply = true,
                    headerContent = null,
                    composeStyle = style,
                    keyboardStyle = KeyboardStyle.SYSTEM,
                )
            }
        }
    }

    private fun field() = rule.onNode(hasSetTextAction())
    private fun fieldText() = field().fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private fun startEditing() {
        rule.onNodeWithText(own.textBody!!).performTouchInput { longClick() }
        rule.onNodeWithText("Edit").performClick()
        rule.waitForIdle()
    }

    // ── Editing ──

    @Test
    fun editingBorrowsTheDraftAndGivesItBack() {
        show()
        field().performTextInput("half a thought")

        startEditing()
        assertEquals(own.textBody, fieldText())
        field().performTextReplacement("No rush, I'm outside")
        rule.onNodeWithContentDescription("Send").performClick()
        rule.waitForIdle()

        assertEquals(listOf(own.id to "No rush, I'm outside"), edited)
        assertEquals(emptyList(), sent)
        assertEquals("half a thought", fieldText())
        rule.onNodeWithContentDescription("Send").performClick()
        assertEquals(listOf("half a thought"), sent, "the next send is a message again")
    }

    @Test
    fun anUnchangedEditSendsNothingAndCancelRestoresTheDraft() {
        show()
        startEditing()
        rule.onNodeWithContentDescription("Send").performClick()
        rule.waitForIdle()
        assertEquals("", fieldText())

        startEditing()
        rule.onNodeWithContentDescription("Cancel edit").performClick()
        rule.waitForIdle()
        assertEquals("", fieldText())
        assertEquals(emptyList(), edited)
        assertEquals(emptyList(), sent)
    }

    @Test
    fun whatWasTypedWithItsMarkersIsWhatsEdited() {
        messages = messages.map { if (it.id == own.id) it.copy(typedText = "No *rush*, I'm at the bar already") else it }
        show()
        startEditing()
        assertEquals("No *rush*, I'm at the bar already", fieldText())
    }

    @Test
    fun fullScreenComposeOpensTheEditorOnTheMessage() {
        show(ComposeStyle.FULL_SCREEN)
        startEditing()
        assertEquals(own.textBody, fieldText())
        field().performTextReplacement("changed")
        rule.onNodeWithContentDescription("Send").performClick()
        rule.waitForIdle()
        assertEquals(listOf(own.id to "changed"), edited)
        assertEquals(emptyList(), sent)
    }

    // ── Polls ──

    private val question = "Where shall we eat?"

    private fun showPoll(poll: Poll) {
        messages = listOf(PreviewSamples.dmMessages.first { it.id == "d8" }.copy(textBody = "Poll: $question", poll = poll))
        show()
    }

    private fun openPoll() {
        rule.onNodeWithText(question).performClick()
        rule.waitForIdle()
    }

    @Test
    fun aPollIsVotedOnFromItsPage() {
        showPoll(Poll(question, listOf("Pizza", "Thai"), maxChoices = 1))
        openPoll()
        rule.onAllNodesWithText("VOTE").assertCountEquals(0)

        rule.onNodeWithContentDescription("Pizza, not picked", useUnmergedTree = true).performClick()
        rule.onNodeWithContentDescription("Thai, not picked", useUnmergedTree = true).performClick()
        rule.onNodeWithText("VOTE").performClick()
        rule.waitForIdle()

        assertEquals(listOf("d8" to setOf(1)), votes)
        rule.onAllNodesWithText("pick one").assertCountEquals(0)
    }

    @Test
    fun unpickingTheVoteRemovesIt() {
        showPoll(Poll(question, listOf("Pizza", "Thai"), maxChoices = 0, votes = listOf(PollVote(OWN_VOTER, listOf(0)))))
        openPoll()
        rule.onNodeWithContentDescription("Pizza, picked", useUnmergedTree = true).performClick()
        rule.onNodeWithText("REMOVE VOTE").performClick()
        assertEquals(listOf("d8" to emptySet<Int>()), votes)
    }

    @Test
    fun anEndedPollTakesNoVotes() {
        showPoll(Poll(question, listOf("Pizza", "Thai"), maxChoices = 1, endsAt = 1))
        openPoll()
        rule.onNodeWithContentDescription("Pizza, not picked", useUnmergedTree = true).performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("VOTE").assertCountEquals(0)
    }

    @Test
    fun votersAreNamedUnlessThePollHidesThem() {
        val votes = listOf(PollVote("alice", listOf(0)), PollVote(OWN_VOTER, listOf(0)))
        val poll = Poll(question, listOf("Pizza", "Thai"), maxChoices = 1, votes = votes)
        assertEquals("2 votes · You, Alice", optionDetail(poll, 0) { "Alice" })
        assertEquals("2 votes · You", optionDetail(poll.copy(hideVoters = true), 0) { "Alice" })
    }
}
