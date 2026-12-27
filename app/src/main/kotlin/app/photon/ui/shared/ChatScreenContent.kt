package app.photon.ui.shared

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.style.TextOverflow
import app.photon.chat.FavouriteStickers
import app.photon.chat.VoiceNoteFormat
import app.photon.data.ComposeStyle
import app.photon.data.KeyboardStyle
import app.photon.data.PhotonPreferences
import app.photon.data.model.GeoPoint
import app.photon.data.model.Message
import app.photon.data.model.Place
import app.photon.data.model.Platform
import app.photon.data.names.DisplayNames
import app.photon.ui.shared.components.AttachSheet
import app.photon.ui.shared.components.CallRow
import app.photon.ui.shared.components.ComposeEditor
import app.photon.ui.shared.components.LocationPage
import app.photon.ui.shared.components.MapApp
import app.photon.ui.shared.components.MapAppPage
import app.photon.ui.shared.components.MessageAction
import app.photon.ui.shared.components.MessageActionSupport
import app.photon.ui.shared.components.MessageActions
import app.photon.ui.shared.components.MessageInputBar
import app.photon.ui.shared.components.MessageRow
import app.photon.ui.shared.components.PastedMediaPage
import app.photon.ui.shared.components.PollPage
import app.photon.ui.shared.components.StickerPairRow
import app.photon.ui.shared.components.StickerPicker
import app.photon.ui.shared.components.Stickers
import app.photon.ui.shared.components.SwipeToReply
import app.photon.ui.shared.components.SystemRow
import app.photon.ui.shared.components.ThreadBottomBar
import app.photon.ui.shared.components.backButton
import app.photon.ui.shared.components.copyText
import app.photon.ui.shared.components.copyableText
import app.photon.ui.shared.components.isCall
import app.photon.ui.shared.components.isSystem
import app.photon.ui.shared.components.mapApps
import app.photon.ui.shared.components.messageActions
import app.photon.ui.shared.components.openInMaps
import app.photon.ui.shared.components.placeOf
import app.photon.ui.shared.components.quoteLabel
import app.photon.ui.shared.components.rememberMediaInput
import app.photon.ui.shared.components.rememberPaste
import app.photon.ui.shared.components.threadRows
import app.photon.ui.theme.PhotonGrid
import com.thelightphone.sdk.ui.LightIcon
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBarButtonDefaults
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * The thread of [app.photon.ui.chat.ChatScreen], on every platform: the top
 * bar, message list and input. Messages are laid out as in
 * the LP3 thread ([MessageRow]); groups add the sender above each incoming
 * burst, as the LP2 group thread does.
 *
 * The input follows Settings › Typing: COMPOSE puts an inline bar under the
 * thread, or (FULL SCREEN) a LightOS bottom bar whose compose action opens a
 * full-screen editor; KEYBOARD writes with the system keyboard or the LP3
 * keyboard, in either style.
 *
 * @param platform whose naming rules group senders and quotes follow
 * @param participantNames resolved names of a group's senders, by JID
 * @param conversationKey identifies the chat (its JID or address), so
 *   per-chat state such as the compose draft can't carry over to another
 *   chat shown in the same place
 * @param onCopyMedia puts a photo or video on the clipboard; null offers
 *   only its caption
 * @param stickers draws stickers in the thread; null shows "[ sticker ]"
 * @param favouriteStickers the stickers Attach offers, sent with
 *   [onSendSticker]; null offers none
 * @param onSendLocation sends where the phone is, from Attach; null doesn't
 *   offer it
 * @param onEdit changes the words of a text the user sent; offered for
 *   [editWithinSeconds] after sending it
 * @param onVote votes on a poll for the options picked, by index
 * @param canDeleteForEveryone whether the user's own sent messages can be
 *   deleted for everyone, not just here
 * @param disappearingSeconds the chat's disappearing-messages timer, shown
 *   under the title while it's on; 0 = off
 */
@Composable
fun ChatScreenContent(
    title: String,
    platform: Platform,
    messagesFlow: Flow<List<Message>>,
    isGroup: Boolean,
    participantNames: Map<String, String> = emptyMap(),
    onSendText: (text: String, replyToId: String?) -> Unit,
    onSendAudio: ((path: String, replyToId: String?) -> Unit)? = null,
    voiceNoteFormat: VoiceNoteFormat = VoiceNoteFormat.OGG_OPUS,
    onSendMedia: ((path: String, mime: String, fileName: String?, replyToId: String?) -> Unit)? = null,
    onBack: () -> Unit,
    onMediaTap: ((Message) -> Unit)? = null,
    onMessagesLoaded: ((List<Message>) -> Unit)? = null,
    onReact: ((messageId: String, senderJid: String, emoji: String) -> Unit)? = null,
    onEdit: ((messageId: String, text: String) -> Unit)? = null,
    editWithinSeconds: Long = 0,
    onVote: ((messageId: String, choices: Set<Int>) -> Unit)? = null,
    onRetry: ((messageId: String) -> Unit)? = null,
    onDelete: ((message: Message, forEveryone: Boolean) -> Unit)? = null,
    onCall: (() -> Unit)? = null,
    onCopyMedia: ((Message) -> Unit)? = null,
    stickers: Stickers? = null,
    favouriteStickers: Flow<FavouriteStickers>? = null,
    onSendSticker: ((stickerId: String, replyToId: String?) -> Unit)? = null,
    onSendLocation: ((point: GeoPoint, replyToId: String?) -> Unit)? = null,
    canDeleteForEveryone: Boolean = true,
    onTitleClick: (() -> Unit)? = null,
    supportsReply: Boolean = true,
    headerContent: (@Composable () -> Unit)? = null,
    conversationKey: String? = null,
    disappearingSeconds: Long = 0,
    connection: String? = null,
) {
    val messages by messagesFlow.collectAsState(initial = emptyList())
    val context = LocalContext.current
    // Null until the settings load, so no input style flashes first.
    val prefs = remember(context) { PhotonPreferences(context) }
    val composeStyle by remember(prefs) { prefs.composeStyle }.collectAsState(initial = null)
    val keyboardStyle by remember(prefs) { prefs.keyboardStyle }.collectAsState(initial = null)
    ChatThread(
        title = title,
        platform = platform,
        messages = messages,
        isGroup = isGroup,
        participantNames = participantNames,
        onSendText = onSendText,
        onSendAudio = onSendAudio,
        voiceNoteFormat = voiceNoteFormat,
        onSendMedia = onSendMedia,
        onBack = onBack,
        onMediaTap = onMediaTap,
        onMessagesLoaded = onMessagesLoaded,
        onReact = onReact,
        onEdit = onEdit,
        editWithinSeconds = editWithinSeconds,
        onVote = onVote,
        onRetry = onRetry,
        onDelete = onDelete,
        canDeleteForEveryone = canDeleteForEveryone,
        onTitleClick = onTitleClick,
        onCall = onCall,
        onCopyMedia = onCopyMedia,
        stickers = stickers,
        favouriteStickers = favouriteStickers,
        onSendSticker = onSendSticker,
        onSendLocation = onSendLocation,
        supportsReply = supportsReply,
        headerContent = headerContent,
        composeStyle = composeStyle,
        keyboardStyle = keyboardStyle,
        conversationKey = conversationKey,
        disappearingSeconds = disappearingSeconds,
        connection = connection,
    )
}

@Composable
internal fun ChatThread(
    title: String,
    platform: Platform,
    messages: List<Message>,
    isGroup: Boolean,
    participantNames: Map<String, String>,
    onSendText: (text: String, replyToId: String?) -> Unit,
    onSendAudio: ((path: String, replyToId: String?) -> Unit)?,
    voiceNoteFormat: VoiceNoteFormat = VoiceNoteFormat.OGG_OPUS,
    onSendMedia: ((path: String, mime: String, fileName: String?, replyToId: String?) -> Unit)?,
    onBack: () -> Unit,
    onMediaTap: ((Message) -> Unit)?,
    onMessagesLoaded: ((List<Message>) -> Unit)?,
    onReact: ((messageId: String, senderJid: String, emoji: String) -> Unit)?,
    onEdit: ((messageId: String, text: String) -> Unit)? = null,
    editWithinSeconds: Long = 0,
    onVote: ((messageId: String, choices: Set<Int>) -> Unit)? = null,
    onRetry: ((messageId: String) -> Unit)?,
    onDelete: ((message: Message, forEveryone: Boolean) -> Unit)?,
    onTitleClick: (() -> Unit)?,
    onCall: (() -> Unit)? = null,
    onCopyMedia: ((Message) -> Unit)? = null,
    stickers: Stickers? = null,
    favouriteStickers: Flow<FavouriteStickers>? = null,
    onSendSticker: ((stickerId: String, replyToId: String?) -> Unit)? = null,
    onSendLocation: ((point: GeoPoint, replyToId: String?) -> Unit)? = null,
    supportsReply: Boolean,
    headerContent: (@Composable () -> Unit)?,
    canDeleteForEveryone: Boolean = true,
    composeStyle: ComposeStyle? = ComposeStyle.INLINE,
    keyboardStyle: KeyboardStyle? = KeyboardStyle.SYSTEM,
    conversationKey: String? = null,
    disappearingSeconds: Long = 0,
    connection: String? = null,
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    // LightOS has no navigation bar to put the keyboard away, so tapping the
    // thread or turning the dial does it.
    val dismissKeyboard = remember(focusManager, keyboardController) {
        {
            focusManager.clearFocus()
            keyboardController?.hide()
            Unit
        }
    }
    val listState = rememberLazyListState()
    val scrollScope = rememberCoroutineScope()
    var replyingTo by remember { mutableStateOf<Message?>(null) }

    // One draft per conversation, shared by both input styles. FULL SCREEN
    // compose is an overlay over the thread, so Back from it keeps the draft.
    val fullScreen = composeStyle == ComposeStyle.FULL_SCREEN
    val draft = rememberSaveable(conversationKey, saver = TextFieldState.Saver) { TextFieldState() }
    var composing by rememberSaveable(conversationKey) { mutableStateOf(false) }
    val editorOpen = fullScreen && composing
    val openCompose = {
        dismissKeyboard()
        composing = true
    }
    // The attachment sheet, a page over the thread like the editor.
    var attaching by rememberSaveable(conversationKey) { mutableStateOf(false) }
    var choosingSticker by rememberSaveable(conversationKey) { mutableStateOf(false) }
    var locating by rememberSaveable(conversationKey) { mutableStateOf(false) }
    val openAttach = {
        dismissKeyboard()
        attaching = true
    }

    // Every send path consumes and clears the active reply target.
    val media = rememberMediaInput(
        voiceNoteFormat = voiceNoteFormat,
        onSendAudio = onSendAudio?.let { handler ->
            { path ->
                handler(path, replyingTo?.id)
                replyingTo = null
            }
        },
        onSendMedia = onSendMedia?.let { handler ->
            { path, mime, fileName ->
                handler(path, mime, fileName, replyingTo?.id)
                replyingTo = null
            }
        },
    )
    val context = LocalContext.current
    val paste = rememberPaste(draft, media)
    val attach = openAttach.takeIf { media.canAttach || onSendLocation != null }
    // A place opens in the map app, or with several asks which.
    var openingPlace by remember { mutableStateOf<Pair<Place, List<MapApp>>?>(null) }
    val openPlace = { place: Place ->
        val apps = mapApps(context, place)
        if (apps.size > 1) {
            dismissKeyboard()
            openingPlace = place to apps
        } else {
            openInMaps(context, place)
        }
    }
    // A poll's page follows its message, and closes if it goes.
    var pollId by rememberSaveable(conversationKey) { mutableStateOf<String?>(null) }
    val pollOpen = pollId?.let { id -> messages.firstOrNull { it.id == id }?.poll?.let { id to it } }
    // The page showing a pasted photo has the screen to itself.
    val pasted = media.pasted
    LaunchedEffect(pasted) { if (pasted != null) dismissKeyboard() }
    // Editing borrows the draft, whichever input style, and gives it back
    // after. All of it is saved with the draft: were only the text to
    // survive, sending would repeat the message instead of changing it.
    var editingId by rememberSaveable(conversationKey) { mutableStateOf<String?>(null) }
    var editedFrom by rememberSaveable(conversationKey) { mutableStateOf("") }
    var heldDraft by rememberSaveable(conversationKey) { mutableStateOf("") }
    val stopEditing = {
        editingId = null
        draft.setTextAndPlaceCursorAtEnd(heldDraft)
    }
    val sendText = { text: String ->
        val edited = editingId
        if (edited != null) {
            if (text != editedFrom.trim()) onEdit?.invoke(edited, text)
            stopEditing()
        } else {
            onSendText(text, replyingTo?.id)
            replyingTo = null
        }
    }
    // Who a group message is from; in a DM the title already names them.
    val senderName = remember(isGroup, platform, participantNames) {
        { msg: Message ->
            if (isGroup) DisplayNames.sender(platform, msg.isFromMe, participantNames[msg.senderJid], msg.senderJid) else null
        }
    }
    fun replyLabel(target: Message) = quoteLabel(target, senderName(target))

    // What a long-press offers. The menu follows its message as the thread
    // updates, and closes if the message goes.
    val actionSupport = MessageActionSupport(
        reply = supportsReply,
        react = onReact != null,
        retry = onRetry != null,
        delete = onDelete != null,
        deleteForEveryone = canDeleteForEveryone,
        copyMedia = onCopyMedia != null,
        editWithinSeconds = if (onEdit != null) editWithinSeconds else 0,
    )
    var actionsForId by remember { mutableStateOf<String?>(null) }
    val actionsFor = actionsForId?.let { id -> messages.firstOrNull { it.id == id } }
    fun reply(msg: Message) {
        if (editingId != null) stopEditing()
        replyingTo = msg
        if (fullScreen) openCompose()
    }
    fun edit(msg: Message) {
        val text = msg.typedText ?: msg.textBody ?: return
        if (editingId == null) heldDraft = draft.text.toString()
        replyingTo = null
        editingId = msg.id
        editedFrom = text
        draft.setTextAndPlaceCursorAtEnd(text)
        if (fullScreen) openCompose()
    }
    val editingLabel = editingId?.let { "editing · ${editedFrom.replace('\n', ' ').take(60)}" }

    // Notify caller when messages load (e.g., for mark-as-read)
    LaunchedEffect(messages) {
        if (messages.isNotEmpty()) {
            onMessagesLoaded?.invoke(messages)
        }
    }

    // Auto-scroll on new messages (keyed on newest message ID, not list size,
    // so it fires even if pruning keeps the count stable)
    val newestMessageId = messages.firstOrNull()?.id
    LaunchedEffect(newestMessageId) {
        if (newestMessageId != null) {
            listState.animateScrollToItem(0)
        }
    }

    val pageOpen = editorOpen || attaching || choosingSticker || locating || openingPlace != null || pollOpen != null || actionsFor != null || pasted != null
    ChatScrollDialEffect(listState, enabled = !pageOpen, onTurn = dismissKeyboard)

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(LightThemeTokens.colors.background)
                .imePadding(),
        ) {
            LightTopBar(
                leftButton = backButton(onBack),
                center = chatTitle(title, disappearingSeconds, onTitleClick, connection),
                rightButton = onCall?.let { call ->
                    LightBarButton.LightIcon(LightIcons.CALL, onClick = call, contentDescription = "Call")
                },
            )

            headerContent?.invoke()

            // One row per message, or two stickers side by side. Messages
            // arrive newest-first; reverseLayout puts the newest at the bottom.
            val rows by remember(messages, stickers) {
                derivedStateOf { threadRows(messages) { stickers?.canShow(it) == true } }
            }
            // A full-screen menu: the keyboard goes, as for any page.
            fun longPress(msg: Message): (() -> Unit)? = if (messageActions(msg, actionSupport).isEmpty()) null else {
                {
                    dismissKeyboard()
                    actionsForId = msg.id
                }
            }
            // Swiping replies wherever the menu would offer Reply.
            fun canReply(msg: Message) = MessageAction.REPLY in messageActions(msg, actionSupport)
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .observeTaps(dismissKeyboard),
                state = listState,
                reverseLayout = true,
                contentPadding = PaddingValues(
                    start = PhotonGrid.CHAT_MARGIN.gridUnitsAsDp(),
                    end = PhotonGrid.CHAT_MARGIN.gridUnitsAsDp(),
                    bottom = 0.5f.gridUnitsAsDp(),
                ),
            ) {
                items(rows, key = { it.first.id }) { row ->
                    val msg = row.first
                    val gap = if (row.startsBurst) PhotonGrid.BURST_GAP else PhotonGrid.IN_BURST_GAP
                    Box(modifier = Modifier.padding(top = gap.gridUnitsAsDp())) {
                        if (row.second != null && stickers != null) {
                            StickerPairRow(
                                first = msg,
                                second = row.second,
                                startsBurst = row.startsBurst,
                                stickers = stickers,
                                senderName = senderName(msg),
                                canReply = ::canReply,
                                onReply = ::reply,
                                onMediaTap = { onMediaTap?.invoke(it) },
                                onLongPress = ::longPress,
                            )
                            return@Box
                        }
                        MessageItem(
                            msg = msg,
                            startsBurst = row.startsBurst,
                            senderName = senderName,
                            canReply = canReply(msg),
                            onReply = { reply(msg) },
                            onMediaTap = { onMediaTap?.invoke(msg) },
                            onPlaceTap = openPlace,
                            onPollTap = {
                                dismissKeyboard()
                                pollId = msg.id
                            },
                            onLongPress = longPress(msg),
                            onReplyPreviewTap = msg.replyToPreview?.let { quoted ->
                                {
                                    val idx = rows.indexOfFirst { quoted.id == it.first.id || quoted.id == it.second?.id }
                                    if (idx >= 0) {
                                        scrollScope.launch { listState.animateScrollToItem(idx) }
                                    }
                                }
                            },
                            onRetry = onRetry?.let { cb -> { cb(msg.id) } },
                            // A call line in a chat Photon can call calls back.
                            onCallBack = onCall,
                            stickers = stickers,
                        )
                    }
                }
            }

            // Reply chip (above input) — shown when the user has picked a message to reply to.
            replyingTo?.let { target ->
                ComposeChip(label = replyLabel(target), cancel = "Cancel reply", onCancel = { replyingTo = null })
            }
            editingLabel?.let { ComposeChip(label = it, cancel = "Cancel edit", onCancel = stopEditing) }

            if (keyboardStyle != null) {
                when (composeStyle) {
                    ComposeStyle.INLINE -> MessageInputBar(draft, keyboardStyle, onSendText = sendText, media = media, onAttach = attach, paste = paste)
                    ComposeStyle.FULL_SCREEN -> ThreadBottomBar(media = media, onAttach = attach, onCompose = openCompose)
                    null -> Unit
                }
            }
        }

        if (attaching) {
            AttachSheet(
                title = title,
                media = media,
                paste = paste,
                onStickers = if (favouriteStickers != null) ({ choosingSticker = true }) else null,
                onLocation = if (onSendLocation != null) ({ locating = true }) else null,
                onClose = { attaching = false },
            )
        }
        if (choosingSticker && favouriteStickers != null) {
            StickerPicker(
                favourites = favouriteStickers,
                onPick = {
                    onSendSticker?.invoke(it.id, replyingTo?.id)
                    replyingTo = null
                },
                onClose = { choosingSticker = false },
            )
        }

        if (locating && onSendLocation != null) {
            LocationPage(
                title = title,
                onSend = {
                    onSendLocation(it, replyingTo?.id)
                    replyingTo = null
                },
                onClose = { locating = false },
            )
        }
        openingPlace?.let { (place, apps) ->
            MapAppPage(
                apps = apps,
                onPick = { openInMaps(context, place, it) },
                onClose = { openingPlace = null },
            )
        }

        pollOpen?.let { (id, poll) ->
            PollPage(
                poll = poll,
                // In a DM the other voter is who the title names.
                voterName = { jid ->
                    if (isGroup) DisplayNames.sender(platform, false, participantNames[jid], jid) else title
                },
                onVote = { onVote?.invoke(id, it) },
                onClose = { pollId = null },
            )
        }

        // The long-pressed message's actions, as full-screen LightOS pages.
        actionsFor?.let { msg ->
            MessageActions(
                message = msg,
                actions = messageActions(msg, actionSupport),
                onReply = { reply(msg) },
                onReact = { emoji -> onReact?.invoke(msg.id, msg.senderJid, emoji) },
                onEdit = { edit(msg) },
                onRetry = { onRetry?.invoke(msg.id) },
                onOpenMap = { placeOf(msg)?.let(openPlace) },
                onCopyText = {
                    copyableText(msg)?.let { copyText(context, it) }
                    Toast.makeText(context, COPIED, Toast.LENGTH_SHORT).show()
                },
                onCopyMedia = { onCopyMedia?.invoke(msg) },
                onDelete = { forEveryone -> onDelete?.invoke(msg, forEveryone) },
                onDismiss = { actionsForId = null },
            )
        }

        if (editorOpen) {
            ComposeEditor(
                title = title,
                draft = draft,
                keyboard = keyboardStyle ?: KeyboardStyle.DEFAULT,
                replyLabel = editingLabel ?: replyingTo?.let(::replyLabel),
                onSend = { text ->
                    draft.clearText()
                    sendText(text)
                    dismissKeyboard()
                    composing = false
                },
                onBack = {
                    dismissKeyboard()
                    composing = false
                },
                paste = paste,
            )
        }

        pasted?.let {
            PastedMediaPage(
                title = title,
                pasted = it,
                onSend = {
                    media.sendPasted()
                    composing = false
                },
                onBack = media::discardPasted,
            )
        }
    }
}

/** Said once something is on the clipboard. */
internal const val COPIED = "Copied"

@Composable
private fun MessageItem(
    msg: Message,
    startsBurst: Boolean,
    // Null in a DM: no sender labels, and quotes don't repeat the title.
    senderName: (Message) -> String?,
    canReply: Boolean,
    onReply: () -> Unit,
    onMediaTap: () -> Unit,
    onPlaceTap: (Place) -> Unit,
    onPollTap: () -> Unit,
    onLongPress: (() -> Unit)?,
    onReplyPreviewTap: (() -> Unit)?,
    onRetry: (() -> Unit)?,
    onCallBack: (() -> Unit)? = null,
    stickers: Stickers? = null,
) {
    if (isCall(msg)) {
        CallRow(msg, onClick = onCallBack, onLongPress = onLongPress)
        return
    }
    if (isSystem(msg)) {
        SystemRow(msg)
        return
    }
    SwipeToReply(enabled = canReply, onReply = onReply) {
        MessageRow(
            msg = msg, startsBurst = startsBurst,
            onMediaTap = onMediaTap, onPlaceTap = onPlaceTap, onPollTap = onPollTap, onLongPress = onLongPress,
            senderName = senderName(msg),
            quotedSenderName = msg.replyToPreview?.let(senderName),
            onReplyPreviewTap = onReplyPreviewTap,
            onRetry = onRetry,
            stickers = stickers,
        )
    }
}

/** Above the input: the message being replied to or edited, with a cross to stop ([cancel] says what it does). */
@Composable
private fun ComposeChip(label: String, cancel: String, onCancel: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PhotonGrid.CHAT_MARGIN.gridUnitsAsDp())
            .padding(top = 0.25f.gridUnitsAsDp()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LightText(
            text = label,
            variant = LightTextVariant.Detail,
            lighten = true,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        LightIcon(
            icon = LightIcons.CLOSE,
            size = LightBarButtonDefaults.ICON_SIZE_UNITS,
            contentDescription = cancel,
            modifier = Modifier
                .padding(start = 1f.gridUnitsAsDp())
                .lightClickable(onClick = onCancel),
        )
    }
}
