package app.photon.ui.shared.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import app.photon.data.model.Message
import app.photon.data.model.MessageStatus
import app.photon.signal.MessageKeys
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable

/** The emoji a message can be reacted with. */
internal val REACTION_EMOJIS = listOf("❤️", "👍", "😂", "😮", "😢", "🙏", "🤙")

/** What a long-pressed message's menu offers, in the order it lists them. */
internal enum class MessageAction(val label: String) {
    REPLY("Reply"),
    REACT("React"),

    /** Changes the words of a text the user sent, for everyone ([canEdit]). */
    EDIT("Edit"),
    RETRY("Retry"),

    /** The place in a message a tap doesn't open it from ([isPlaceAlone]). */
    OPEN_MAP("Open Map"),
    COPY("Copy"),
    COPY_PHOTO("Copy Photo"),
    COPY_VIDEO("Copy Video"),

    /** A photo's or video's caption, beside copying the thing itself. */
    COPY_TEXT("Copy Text"),

    /** Removes the message from Photon, on this phone only. */
    DELETE("Delete"),
    DELETE_FOR_EVERYONE("Delete for Everyone"),
}

/** What the chat lets the user do to its messages, from its platform's capabilities. */
internal data class MessageActionSupport(
    val reply: Boolean = false,
    val react: Boolean = false,
    val retry: Boolean = false,
    val delete: Boolean = false,
    val deleteForEveryone: Boolean = false,
    /** Whether a photo or video can be fetched to copy it. */
    val copyMedia: Boolean = false,
    /** How long after sending it a text can be edited, in seconds; 0 = never. */
    val editWithinSeconds: Long = 0,
)

/**
 * The actions [msg] offers. Reply, React and Delete for Everyone need a
 * message the others have: not a call row (Photon's own record), not one of
 * the user's still unsent, and not one already deleted. Reactions go on
 * other people's messages only, on every platform, and Edit on a text the
 * user sent recently ([canEdit]). Copy is on anything with
 * words to copy ([copyableText]), and a photo or video can be copied itself,
 * its caption apart. A map link among other words, or in a caption, opens
 * from here. A system line offers nothing, and a message only the phone has
 * ([isPhoneOnly]) can only be deleted here.
 */
internal fun messageActions(
    msg: Message,
    support: MessageActionSupport,
    nowSeconds: Long = System.currentTimeMillis() / 1000,
): List<MessageAction> = when {
    isSystem(msg) -> emptyList()
    isPhoneOnly(msg) -> if (support.delete) listOf(MessageAction.DELETE) else emptyList()
    else -> contentActions(msg, support, nowSeconds)
}

/**
 * Whether the user can still change [msg]'s words: a text of theirs that's
 * been sent, within the platform's time. Not the words sent with a Signal
 * message's documents (its later rows), a poll, a place, or a note of
 * Photon's own, and not past [MAX_EDITS] changes, where Signal stops too.
 */
internal fun canEdit(msg: Message, support: MessageActionSupport, nowSeconds: Long): Boolean =
    msg.isFromMe && msg.contentType == "text" && msg.poll == null &&
        !msg.status.isUnsent && msg.status != MessageStatus.DELETED && !MessageKeys.isExtraPart(msg.id) &&
        nowSeconds - msg.timestamp < support.editWithinSeconds && msg.editVersion < MAX_EDITS &&
        copyableText(msg) != null && !isPlaceAlone(msg)

private const val MAX_EDITS = 10

private fun contentActions(msg: Message, support: MessageActionSupport, nowSeconds: Long): List<MessageAction> = buildList {
    val call = isCall(msg)
    val delivered = !call && !msg.status.isUnsent && msg.status != MessageStatus.DELETED
    if (support.reply && delivered) add(MessageAction.REPLY)
    if (support.react && delivered && !msg.isFromMe) add(MessageAction.REACT)
    if (canEdit(msg, support, nowSeconds)) add(MessageAction.EDIT)
    if (support.retry && !call && msg.isFromMe && msg.status == MessageStatus.FAILED) add(MessageAction.RETRY)
    if (placeOf(msg) != null && !isPlaceAlone(msg)) add(MessageAction.OPEN_MAP)
    val media = support.copyMedia && hasCopyableMedia(msg)
    if (media) add(if (msg.contentType == "video") MessageAction.COPY_VIDEO else MessageAction.COPY_PHOTO)
    if (copyableText(msg) != null) add(if (media) MessageAction.COPY_TEXT else MessageAction.COPY)
    if (support.delete) add(MessageAction.DELETE)
    if (support.delete && support.deleteForEveryone && delivered && msg.isFromMe) add(MessageAction.DELETE_FOR_EVERYONE)
}

private enum class ActionPage { MENU, REACT, CONFIRM_DELETE }

/**
 * The pages behind a long-pressed message, over the thread: its [actions]
 * as a LightOS menu titled with the message. React opens a page of emoji,
 * and Delete for Everyone a page that says what it does before it does it.
 * Back on any of them, or finishing an action, returns to the thread
 * ([onDismiss]).
 */
@Composable
internal fun MessageActions(
    message: Message,
    actions: List<MessageAction>,
    onReply: () -> Unit,
    onReact: (emoji: String) -> Unit,
    onEdit: () -> Unit,
    onRetry: () -> Unit,
    onOpenMap: () -> Unit,
    onCopyText: () -> Unit,
    onCopyMedia: () -> Unit,
    onDelete: (forEveryone: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var page by remember(message.id) { mutableStateOf(ActionPage.MENU) }
    fun finish(action: () -> Unit) {
        action()
        onDismiss()
    }

    BackHandler(onBack = onDismiss)
    // A page over the thread: touches stop here, not on the messages beneath.
    Box(modifier = Modifier.fillMaxSize().pointerInput(Unit) {}) {
        when (page) {
            ActionPage.MENU -> MenuScreen(title = formatContent(message.copy(textBody = message.previewText)).replace('\n', ' '), onBack = onDismiss) {
                actions.forEach { action ->
                    MenuRow(action.label) {
                        when (action) {
                            MessageAction.REPLY -> finish(onReply)
                            MessageAction.REACT -> page = ActionPage.REACT
                            MessageAction.EDIT -> finish(onEdit)
                            MessageAction.RETRY -> finish(onRetry)
                            MessageAction.OPEN_MAP -> finish(onOpenMap)
                            MessageAction.COPY, MessageAction.COPY_TEXT -> finish(onCopyText)
                            MessageAction.COPY_PHOTO, MessageAction.COPY_VIDEO -> finish(onCopyMedia)
                            MessageAction.DELETE -> finish { onDelete(false) }
                            MessageAction.DELETE_FOR_EVERYONE -> page = ActionPage.CONFIRM_DELETE
                        }
                    }
                }
            }
            ActionPage.REACT -> ReactionPicker(onPick = { emoji -> finish { onReact(emoji) } }, onBack = onDismiss)
            // Delete for Everyone can't be undone, and the others see that a
            // message was deleted, so this says so first.
            ActionPage.CONFIRM_DELETE -> ConfirmPage(
                title = MessageAction.DELETE_FOR_EVERYONE.label,
                text = DELETE_FOR_EVERYONE_WARNING,
                action = "DELETE",
                onConfirm = { finish { onDelete(true) } },
                onBack = onDismiss,
            )
        }
    }
}

/** The emoji to react with, each a large tap target, centred under the top bar. */
@Composable
private fun ReactionPicker(onPick: (String) -> Unit, onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LightThemeTokens.colors.background),
    ) {
        LightTopBar(leftButton = backButton(onBack), center = LightTopBarCenter.Text(MessageAction.REACT.label))
        Box(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                REACTION_EMOJIS.chunked(REACTIONS_PER_ROW).forEach { row ->
                    Row {
                        row.forEach { emoji ->
                            Box(
                                modifier = Modifier
                                    .size(REACTION_CELL_UNITS.gridUnitsAsDp())
                                    .lightClickable { onPick(emoji) },
                                contentAlignment = Alignment.Center,
                            ) {
                                LightText(emoji, variant = LightTextVariant.Subtitle)
                            }
                        }
                    }
                }
            }
        }
    }
}

internal const val DELETE_FOR_EVERYONE_WARNING =
    "Delete this message for everyone in the chat? They'll see that it was deleted."

private const val REACTIONS_PER_ROW = 4

/** Side of each emoji's tap target. */
private const val REACTION_CELL_UNITS = 5f
