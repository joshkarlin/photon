package app.photon.ui.chat

import app.photon.signal.Log
import android.content.Context
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import app.photon.chat.ChatBackend
import app.photon.chat.ChatBackendException
import app.photon.chat.MarkReadGate
import app.photon.data.model.Message
import app.photon.data.model.Platform
import app.photon.data.names.DisplayNames
import app.photon.service.Sessions
import app.photon.ui.shared.COPIED
import app.photon.ui.shared.ChatScreenContent
import app.photon.ui.shared.connectionLines
import app.photon.ui.shared.VisibleConversationEffect
import app.photon.ui.shared.components.CopiedMedia
import app.photon.ui.shared.components.MediaViewer
import app.photon.ui.shared.components.Stickers
import app.photon.ui.shared.components.isPhotoOrVideo
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/** One conversation on any platform; blank until that platform's session is running. */
@Composable
fun ChatScreen(
    platform: Platform,
    jid: String,
    onBack: () -> Unit,
    onCall: () -> Unit = {},
    onInfo: () -> Unit = {},
) {
    val backend = Sessions.backend(platform) ?: return
    ChatScreen(backend, jid, onBack, onCall, onInfo)
}

/**
 * A conversation through its platform's [backend]: the shared thread
 * ([ChatScreenContent]) with what the platform supports, the media viewer,
 * and the chat's info page from its title.
 */
@Composable
internal fun ChatScreen(
    backend: ChatBackend,
    jid: String,
    onBack: () -> Unit,
    onCall: () -> Unit = {},
    onInfo: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val capabilities = backend.capabilities
    // Observe the chat list so the title and sender names follow renames as
    // they happen (a group member's name learned after opening, a contact
    // saved in the editor). Read once until the list has the chat.
    val conversations by backend.conversations.collectAsState()
    val conversation = conversations?.firstOrNull { it.jid == jid } ?: remember(backend, jid) { backend.conversation(jid) }
    val isGroup = conversation?.isGroup ?: jid.endsWith("@g.us")
    // A chat just started from New message has no conversation until its
    // first message; until then the platform names the person.
    val newChatTitle = remember(backend, jid, conversation == null) {
        if (conversation == null && !isGroup) backend.newChatTitle(jid) else null
    }
    val title = newChatTitle ?: DisplayNames.title(jid, conversation?.name, isGroup, backend.platform)
    val connection by remember(backend) { connectionLines(backend.connectionState) }.collectAsState(initial = null)
    var viewingMedia by remember { mutableStateOf<Message?>(null) }

    // Group sender names, resolved again as names are learned or LP3 contacts change.
    val participantNames by remember(backend, jid, isGroup) {
        if (isGroup) backend.participantNames(jid) else flowOf(emptyMap())
    }.collectAsState(initial = emptyMap())

    val markRead = remember(backend, jid) { MarkReadGate(scope) { ids -> backend.markRead(jid, ids) } }
    val stickers = remember(backend, jid) { if (capabilities.media) Stickers(backend::downloadMedia) else null }
    LaunchedEffect(backend, jid) {
        backend.reconnects.collect {
            markRead.retry()
            stickers?.retry()
        }
    }
    LaunchedEffect(backend, jid, isGroup) {
        try {
            backend.onOpen(jid, isGroup)
        } catch (_: ChatBackendException) {
        }
    }
    VisibleConversationEffect(jid)

    val appContext = LocalContext.current.applicationContext
    // What the user asks for. A failure is logged with the platform's reason
    // and said on screen: a failed send usually leaves a failed row to retry,
    // but a reaction, a delete or a retry that fails leaves nothing behind.
    // They run outside the screen's scope, so Back straight after Send
    // can't cancel the send.
    fun act(what: String, action: suspend () -> Unit) {
        chatActions.launch {
            try {
                action()
            } catch (e: ChatBackendException) {
                Log.w(TAG, "$what failed in ${backend.platform.name} chat: ${e.message}", e.cause)
                Toast.makeText(appContext, "$what failed", Toast.LENGTH_SHORT).show()
            }
        }
    }

    ChatScreenContent(
        title = title,
        platform = backend.platform,
        conversationKey = jid,
        messagesFlow = remember(backend, jid) { backend.messages(jid) },
        isGroup = isGroup,
        participantNames = participantNames,
        headerContent = { backend.Header(jid, isGroup, title, participantNames) },
        onSendText = { text, replyToId -> act("Send") { backend.sendText(jid, text, replyToId) } },
        onSendAudio = if (capabilities.audio) {
            { path, replyToId -> act("Voice note") { backend.sendAudio(jid, path, replyToId) } }
        } else null,
        voiceNoteFormat = backend.voiceNoteFormat,
        onSendMedia = if (capabilities.media) {
            { path, mime, fileName, replyToId -> act("Media send") { backend.sendMedia(jid, path, mime, replyToId, fileName) } }
        } else null,
        onBack = onBack,
        onMediaTap = { msg -> viewingMedia = msg },
        onMessagesLoaded = markRead::onMessages,
        onReact = if (capabilities.reactions) {
            { messageId, senderJid, emoji -> act("Reaction") { backend.react(jid, messageId, senderJid, emoji) } }
        } else null,
        onEdit = { messageId, text -> act("Edit") { backend.edit(jid, messageId, text) } },
        editWithinSeconds = capabilities.editWithinSeconds,
        onVote = { messageId, choices -> act("Vote") { backend.vote(jid, messageId, choices) } },
        onRetry = { messageId -> act("Retry") { backend.retry(messageId) } },
        onDelete = if (capabilities.delete) {
            { message, forEveryone -> act("Delete") { backend.delete(jid, message.id, forEveryone) } }
        } else null,
        onCopyMedia = if (capabilities.media) {
            { message -> act("Copy") { copyMedia(appContext, backend, message) } }
        } else null,
        stickers = stickers,
        favouriteStickers = remember(backend) { if (capabilities.favouriteStickers) backend.favouriteStickers() else null },
        onSendSticker = { stickerId, replyToId -> act("Sticker") { backend.sendSticker(jid, stickerId, replyToId) } },
        onSendLocation = { point, replyToId -> act("Location") { backend.sendLocation(jid, point, replyToId) } },
        canDeleteForEveryone = capabilities.deleteForEveryone,
        // The title opens the chat's info page: a group's members, or what
        // can be done with the person. A DM with neither a call nor a number
        // (an SMS from "HSBC UK") has nothing to show.
        onTitleClick = if (isGroup || capabilities.voiceCalls || backend.mayHaveContactPhone(jid)) onInfo else null,
        supportsReply = capabilities.reply,
        onCall = if (!isGroup && capabilities.voiceCalls) onCall else null,
        disappearingSeconds = conversation?.disappearingSeconds ?: 0,
        connection = connection,
    )

    viewingMedia?.let { media ->
        MediaViewer(
            messageId = media.id,
            mediaMime = media.mediaMime,
            existingPath = media.mediaUrl,
            // A document's text is its file name, on every platform that keeps one.
            fileName = media.textBody.takeIf { media.contentType == "document" },
            onDownloadMedia = { id -> backend.downloadMedia(id).also { stickers?.retry(id) } },
            onDismiss = { viewingMedia = null },
        )
    }
}

/** Puts [message]'s photo or video on the clipboard, downloading it if it isn't here. */
private suspend fun copyMedia(context: Context, backend: ChatBackend, message: Message) {
    val file = message.mediaUrl?.let(::File)?.takeIf { it.exists() } ?: File(backend.downloadMedia(message.id))
    val mime = message.mediaMime?.substringBefore(';')?.trim()?.takeIf(::isPhotoOrVideo)
        ?: if (message.contentType == "video") "video/mp4" else "image/jpeg"
    try {
        CopiedMedia.copy(context, file, mime)
    } catch (e: IOException) {
        throw ChatBackendException("Couldn't copy the file", e)
    }
    Toast.makeText(context, COPIED, Toast.LENGTH_SHORT).show()
}

private const val TAG = "ChatScreen"

// What the user asked a chat to do, running to its end whatever screen is up.
private val chatActions = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
