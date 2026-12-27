package app.photon.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View.MeasureSpec
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.photon.chat.KnownChat
import app.photon.chat.Reach
import app.photon.chat.RecipientIndex
import app.photon.data.ComposeStyle
import app.photon.data.KeyboardStyle
import app.photon.data.NotificationLevel
import app.photon.data.model.Conversation
import app.photon.data.model.Message
import app.photon.data.model.MessageStatus
import app.photon.data.model.Platform
import app.photon.data.names.DisplayNames
import app.photon.data.names.LocalContact
import app.photon.ui.chat.platformIcon
import app.photon.ui.newmessage.NewMessageContent
import app.photon.ui.preview.ChatThreadSample
import app.photon.ui.settings.Connection
import app.photon.ui.settings.SettingsHomeContent
import app.photon.ui.settings.keepValue
import app.photon.ui.settings.notificationsSummary
import app.photon.ui.settings.typingSummary
import app.photon.ui.shared.ChatListFrame
import app.photon.ui.shared.ChatListLayout
import app.photon.ui.shared.components.MessageActionSupport
import app.photon.ui.shared.components.MessageActions
import app.photon.ui.shared.components.messageActions
import app.photon.ui.theme.PhotonTheme
import com.thelightphone.sdk.ui.LightThemeTokens
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Calendar
import java.util.TimeZone
import kotlin.test.assertEquals

/**
 * Renders the app's own screens at the LP3's size (1080x1240) over made-up
 * chats and writes them to `docs/screenshots/`, for the app's catalogue
 * listing. Not a test: it's skipped unless asked for. To regenerate, from
 * the repo root:
 *
 * ```sh
 * ./gradlew testReleaseUnitTest -Pscreenshots --tests '*StoreScreenshots*'
 * ```
 *
 * `-Pscreenshots` passes the output folder as the `photon.screenshots`
 * system property (`app/build.gradle.kts`).
 *
 * The typeface is whatever the SDK's `lightFontFamily()` finds: Akkurat on
 * an LP3, but on a machine without the Akkurat files it's Robolectric's
 * default (Roboto), so these differ from the phone in letterforms and
 * slightly in text widths. No reactions are shown: the emoji would be
 * the host's, in colour. Times are fixed to an evening today, so only
 * weekday names and dates change between runs.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h413dp-xxhdpi")
class StoreScreenshots {
    private val rule = createAndroidComposeRule<ComponentActivity>()

    /** Skips unless asked for, before the activity starts. */
    private val onlyWhenAsked = object : ExternalResource() {
        override fun before() {
            assumeTrue("pass -Pscreenshots to render the store screenshots", outputDir != null)
        }
    }

    @get:Rule val rules: RuleChain =
        RuleChain.outerRule(onlyWhenAsked).around(RegisterComposeHostActivity()).around(rule)

    private var savedCountry = ""
    private var savedZone: TimeZone = TimeZone.getDefault()

    @Before
    fun setUp() {
        savedCountry = DisplayNames.defaultCountry
        DisplayNames.defaultCountry = "GB"
        savedZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/London"))
    }

    @After
    fun tearDown() {
        DisplayNames.defaultCountry = savedCountry
        TimeZone.setDefault(savedZone)
    }

    private val outputDir: String? get() = System.getProperty("photon.screenshots")?.takeIf { it.isNotBlank() }

    private fun shoot(name: String, content: @Composable () -> Unit) {
        rule.setContent {
            PhotonTheme {
                Box(Modifier.fillMaxSize().background(LightThemeTokens.colors.background)) { content() }
            }
        }
        rule.waitForIdle()
        // Drawn straight from the view: the compose rule's captureToImage
        // waits on a frame that never comes under Robolectric.
        val view = rule.activity.window.decorView
        // The window is 413dp, 1239px, and qualifiers are whole dp: lay the
        // view out at the LP3's 1240px.
        rule.runOnUiThread {
            view.measure(
                MeasureSpec.makeMeasureSpec(LP3_WIDTH_PX, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(LP3_HEIGHT_PX, MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, LP3_WIDTH_PX, LP3_HEIGHT_PX)
        }
        rule.waitForIdle()
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bitmap)) }
        assertEquals(LP3_WIDTH_PX to LP3_HEIGHT_PX, bitmap.width to bitmap.height, "$name isn't LP3-sized")
        val file = File(checkNotNull(outputDir), "$name.png")
        file.parentFile.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun chats() = shoot("1-chats") {
        ChatListLayout(
            frame = ChatListFrame.Main("All Chats", onFilter = {}, onSettings = {}, onNewMessage = {}),
            conversations = Sample.conversations,
            platformOf = Sample::platformOf,
            onChat = {},
            icon = { conv -> platformIcon(Sample.platformOf(conv)) },
        )
    }

    @Test
    fun thread() = shoot("2-thread") {
        ChatThreadSample(title = "Ada", messages = Sample.dm, isGroup = false)
    }

    @Test
    fun group() = shoot("3-group") {
        ChatThreadSample(
            title = "Climbing Club",
            messages = Sample.group,
            isGroup = true,
            participantNames = Sample.groupNames,
        )
    }

    @Test
    fun settings() = shoot("4-settings") {
        SettingsHomeContent(
            whatsapp = Connection.CONNECTED,
            signal = Connection.CONNECTED,
            notifications = notificationsSummary(NotificationLevel.SOUND, NotificationLevel.VIBRATE),
            typing = typingSummary(ComposeStyle.INLINE, KeyboardStyle.SYSTEM),
            history = keepValue(0),
            version = "0.7.0",
            onBack = {},
            onNav = {},
        )
    }

    @Test
    fun newMessage() = shoot("5-new-message") {
        NewMessageContent(
            index = Sample.recipients(),
            keyboard = KeyboardStyle.SYSTEM,
            reach = { _, _ -> Reach.Unreachable("") },
            onOpenChat = { _, _ -> },
            onBack = {},
            initialQuery = "to",
        )
    }

    @Test
    fun messageActions() = shoot("6-message-actions") {
        val message = Sample.dm.first { it.id == "d3" }
        MessageActions(
            message = message,
            actions = messageActions(message, MessageActionSupport(reply = true, react = true, delete = true, deleteForEveryone = true)),
            onReply = {},
            onReact = {},
            onEdit = {}, onRetry = {}, onOpenMap = {},
            onCopyText = {}, onCopyMedia = {}, onDelete = {},
            onDismiss = {},
        )
    }
}

private const val LP3_WIDTH_PX = 1080
private const val LP3_HEIGHT_PX = 1240

/** Made-up people and chats: first names, and numbers from Ofcom's reserved 07700 900xxx range. */
private object Sample {
    private const val MIN = 60L
    private const val HOUR = 60 * MIN
    private const val DAY = 24 * HOUR

    /** 19:42 today, in seconds: the moment the screens are "taken". */
    private val now: Long = Calendar.getInstance(TimeZone.getTimeZone("Europe/London")).apply {
        set(Calendar.HOUR_OF_DAY, 19)
        set(Calendar.MINUTE, 42)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis / 1000

    private fun conversation(
        jid: String,
        name: String,
        platform: Platform,
        ago: Long,
        unread: Int = 0,
        isGroup: Boolean = false,
        muted: Boolean = false,
    ) = Conversation(
        jid = jid, name = name, isGroup = isGroup, lastMessageId = null,
        lastTimestamp = now - ago, unreadCount = unread, isMuted = muted,
        avatarUrl = null, updatedAt = now - ago, isArchived = false,
    ) to platform

    private val tagged = listOf(
        conversation("447700900101@s.whatsapp.net", "Ada", Platform.WHATSAPP, 4 * MIN, unread = 2),
        conversation("120363000000000001@g.us", "Climbing Club", Platform.WHATSAPP, 27 * MIN, unread = 5, isGroup = true, muted = true),
        conversation("+447700900102", "Mum", Platform.SMS, 2 * HOUR + 10 * MIN),
        conversation("sig-tomas", "Tomás", Platform.SIGNAL, 5 * HOUR),
        conversation("sig-book", "Book Club", Platform.SIGNAL, DAY, isGroup = true),
        conversation("447700900104@s.whatsapp.net", "Ines", Platform.WHATSAPP, 9 * DAY),
        conversation("+447700900105", "Grandad", Platform.SMS, 12 * DAY),
    )

    val conversations: List<Conversation> = tagged.map { it.first }

    fun platformOf(conversation: Conversation): Platform = tagged.first { it.first.jid == conversation.jid }.second

    private const val ADA = "ada@s.whatsapp.net"
    private const val TOMAS = "tomas@s.whatsapp.net"
    private const val INES = "ines@s.whatsapp.net"

    private fun message(
        id: String,
        ago: Long,
        body: String,
        fromMe: Boolean = false,
        sender: String = ADA,
        replyTo: Message? = null,
    ) = Message(
        id = id, conversationJid = "chat", senderJid = if (fromMe) "me@s.whatsapp.net" else sender,
        timestamp = now - ago, contentType = "text", textBody = body, mediaUrl = null,
        mediaMime = null, mediaSize = null, thumbnailPath = null, stickerPackId = null,
        replyToId = replyTo?.id, editVersion = 0, isFromMe = fromMe,
        status = MessageStatus.READ,
        reactions = emptyList(),
        replyToPreview = replyTo,
    )

    /** A DM with Ada, newest first. */
    val dm: List<Message> = run {
        val plan = message("d1", 62 * MIN, "Are we still on for the wall on Saturday?")
        listOf(
            message("d4", 4 * MIN, "See you there", fromMe = true),
            message("d3", 6 * MIN, "Perfect. Ten at the usual place?"),
            message("d2", 30 * MIN, "Yes! I'll bring the rope", fromMe = true, replyTo = plan),
            plan,
        )
    }

    val groupNames = mapOf(ADA to "Ada", TOMAS to "Tomás", INES to "Ines")

    /** The Climbing Club thread, newest first. */
    val group: List<Message> = run {
        val question = message("g1", 75 * MIN, "Who's driving on Saturday?", sender = INES)
        listOf(
            message("g6", 27 * MIN, "I'll bring flapjacks", sender = ADA),
            message("g5", 28 * MIN, "Me too, if there's space", sender = ADA),
            message("g4", 50 * MIN, "Count me in", fromMe = true, replyTo = question),
            message("g3", 68 * MIN, "Leaving at nine from the station", sender = TOMAS),
            message("g2", 69 * MIN, "I can take three in the van", sender = TOMAS),
            question,
        )
    }

    private fun chat(platform: Platform, jid: String, name: String, ago: Long, phone: String?, group: Boolean = false) =
        KnownChat(platform, Conversation(jid, name, group, null, now - ago, 0, false, null, now - ago), phone)

    /** New message's people: contacts, their chats, and a group. */
    fun recipients() = RecipientIndex(
        contacts = listOf(
            LocalContact("Tomás", listOf("+44 7700 900103")),
            LocalContact("Antonia", listOf("+44 7700 900106")),
            LocalContact("Ada", listOf("+44 7700 900101")),
            LocalContact("Mum", listOf("+44 7700 900102")),
        ),
        chats = listOf(
            chat(Platform.SIGNAL, "00000000-0000-4000-8000-0000000000a1", "Tomás", 5 * HOUR, "+447700900103"),
            chat(Platform.WHATSAPP, "447700900103@s.whatsapp.net", "Tomás", 3 * DAY, "+447700900103"),
            chat(Platform.WHATSAPP, "120363000000000002@g.us", "Tour of the Peaks", 2 * DAY, null, group = true),
        ),
    )
}
