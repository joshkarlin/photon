package app.photon.ui.shared.components

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import app.photon.data.model.ContentTypes
import app.photon.data.model.Message
import app.photon.data.model.MessageStatus
import app.photon.data.model.Place
import app.photon.data.model.formatCoordinates
import app.photon.data.model.parseGeo
import app.photon.data.model.placeInText
import app.photon.data.model.placeOfLinkAlone
import app.photon.data.names.DisplayNames
import app.photon.service.UNAVAILABLE_LABEL
import app.photon.service.locationLabel
import app.photon.service.notificationPreview
import app.photon.service.viewOnceLabel
import app.photon.ui.theme.PhotonColors
import app.photon.ui.theme.PhotonGrid
import app.photon.ui.theme.lightTextStyle
import com.thelightphone.sdk.ui.LightHapticFeedback
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LocalHapticsEnabled
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// Message rows are assembled from small pieces — timestamp, sender label,
// body, meta (status + reactions), reply quote — so the arrangement can change
// without touching the pieces. Typography follows the LP3 thread: message text
// in Paragraph, everything around it in Detail.

private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
private val dayTimeFormat = SimpleDateFormat("MMM d HH:mm", Locale.getDefault())

/** A gap longer than this between two messages starts a new burst. */
internal const val BURST_GAP_SECONDS = 15 * 60

/** "14:02" for today, "May 11 14:02" for earlier days, as the LP3 thread shows it. */
internal fun formatMessageTime(epochSeconds: Long, nowMillis: Long = System.currentTimeMillis()): String {
    val date = Date(epochSeconds * 1000)
    val now = Calendar.getInstance().apply { timeInMillis = nowMillis }
    val then = Calendar.getInstance().apply { time = date }
    val sameDay = now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
    return if (sameDay) timeFormat.format(date) else dayTimeFormat.format(date)
}

/**
 * Whether [msg] begins a new burst: a run of messages from one sender with no
 * gap over [BURST_GAP_SECONDS]. [previous] is the message shown just above it
 * (the next older one). Call rows and system lines always stand alone.
 */
internal fun startsBurst(msg: Message, previous: Message?): Boolean = when {
    previous == null -> true
    standsAlone(msg) || standsAlone(previous) -> true
    msg.isFromMe != previous.isFromMe -> true
    !msg.isFromMe && msg.senderJid != previous.senderJid -> true
    else -> msg.timestamp - previous.timestamp > BURST_GAP_SECONDS
}

/** A row of the thread: a message, or two stickers side by side, [first] on the left. */
internal data class ThreadRow(val first: Message, val second: Message? = null, val startsBurst: Boolean)

/**
 * [messages] (newest first) as the thread's rows, newest first. Stickers sent
 * one after the other in a burst go two to a row, as on WhatsApp, paired from
 * the oldest so that a new one doesn't move those already there. One that
 * replies to something keeps a row of its own, under its quote.
 * [showsSticker]: whether a message is a sticker that can be drawn.
 */
internal fun threadRows(messages: List<Message>, showsSticker: (Message) -> Boolean): List<ThreadRow> {
    fun pairs(msg: Message) = msg.replyToPreview == null && showsSticker(msg)
    val rows = ArrayList<ThreadRow>(messages.size)
    var i = messages.lastIndex
    while (i >= 0) {
        val msg = messages[i]
        val next = messages.getOrNull(i - 1)?.takeIf { !startsBurst(it, msg) && pairs(msg) && pairs(it) }
        rows += ThreadRow(msg, next, startsBurst(msg, messages.getOrNull(i + 1)))
        i -= if (next == null) 1 else 2
    }
    return rows.asReversed()
}

internal fun formatContent(msg: Message): String {
    val body = msg.textBody?.takeIf { it.isNotBlank() }
    return when (msg.contentType) {
        // Styles mark parts of the body, so it has to be there for them.
        "text" -> body?.takeIf { msg.textStyles.isEmpty() }?.let(::placeOfLinkAlone)?.let { locationLabel(it.label) }
            ?: body ?: "[ deleted ]"
        "image" -> if (body != null) "[ image ] $body" else "[ image ]"
        "video" -> if (body != null) "[ video ] $body" else "[ video ]"
        "audio" -> "[ audio ]"
        // A document's body is its file name: WhatsApp's, and those Photon sends.
        "document" -> if (body != null) "[ document: $body ]" else "[ document ]"
        "sticker" -> "[ sticker ]"
        ContentTypes.LOCATION -> locationLabel(body)
        "contact" -> "[ contact: ${body ?: ""} ]"
        "call" -> body ?: "Call"
        ContentTypes.SYSTEM -> body.orEmpty()
        // Content that's only on the user's phone: say what it is and where it is.
        ContentTypes.VIEW_ONCE -> "[ ${viewOnceLabel(body)} · $ON_YOUR_PHONE ]"
        ContentTypes.UNAVAILABLE -> "[ $UNAVAILABLE_LABEL · $ON_YOUR_PHONE ]"
        // Unknown types: the platforms store a readable placeholder (e.g.
        // "[ unsupported message ]") in the body when they have one.
        else -> body ?: "[ ${msg.contentType} ]"
    }
}

private const val ON_YOUR_PHONE = "open on your phone"

/**
 * Bodies with no message content of their own — a deleted message, a
 * bracketed placeholder such as "[ unsupported message ]", or content only
 * the user's phone has ([isPhoneOnly]) — which recede.
 */
internal fun isPlaceholder(msg: Message): Boolean {
    val body = msg.textBody?.trim()
    val isBracketed = body != null && body.startsWith("[") && body.endsWith("]")
    return when (msg.contentType) {
        "text" -> body.isNullOrEmpty() || isBracketed
        "image", "video", "audio", "document", "sticker", "contact", "call",
        ContentTypes.LOCATION, ContentTypes.SYSTEM -> false
        ContentTypes.VIEW_ONCE, ContentTypes.UNAVAILABLE -> true
        else -> body.isNullOrEmpty() || isBracketed
    }
}

internal fun isCall(msg: Message): Boolean = msg.contentType == "call"

/** Both platforms store a call row's outcome as its text. */
internal fun isMissedCall(msg: Message): Boolean = isCall(msg) && msg.textBody.orEmpty().startsWith("Missed")

/** A centred informational line, such as a disappearing-messages change. */
internal fun isSystem(msg: Message): Boolean = msg.contentType == ContentTypes.SYSTEM

/** Rows that never join a burst: calls and system lines. */
private fun standsAlone(msg: Message): Boolean = isCall(msg) || isSystem(msg)

/**
 * A message whose content only the user's phone has: view-once media, which
 * Photon never downloads, and a message not yet delivered to this device.
 * Photon can show that it's there, and delete it here, nothing more.
 */
internal fun isPhoneOnly(msg: Message): Boolean =
    msg.contentType == ContentTypes.VIEW_ONCE || msg.contentType == ContentTypes.UNAVAILABLE

internal fun isLocation(msg: Message): Boolean = msg.contentType == ContentTypes.LOCATION

/**
 * The place [msg] shares, to open in a map app: a location, or a text,
 * photo or video whose words have a map link ([placeInText]). Null when
 * there's no point to open, and while a spoiler covers some of the words.
 */
internal fun placeOf(msg: Message): Place? = when {
    msg.status == MessageStatus.DELETED -> null
    isLocation(msg) -> parseGeo(msg.mediaUrl)?.let { Place(msg.textBody, it) }
    hasSpoiler(msg) -> null
    msg.contentType in listOf("text", "image", "video") -> placeInText(msg.textBody)
    else -> null
}

/**
 * Whether [msg] is a place and nothing more: a location, or a text that's
 * only a map link. A tap opens it. With other words or a photo, a tap does
 * what it does to them, and the long-press menu has Open Map.
 */
internal fun isPlaceAlone(msg: Message): Boolean = placeOf(msg) != null &&
    (isLocation(msg) || (msg.contentType == "text" && placeOfLinkAlone(msg.textBody) != null))

internal fun isMedia(msg: Message): Boolean =
    msg.contentType in listOf("image", "video", "audio", "document", "sticker")

private fun formatReactions(msg: Message): String =
    msg.reactions.groupBy { it.emoji }.entries.joinToString(" ") { (emoji, rs) ->
        if (rs.size > 1) "$emoji${rs.size}" else emoji
    }

/**
 * One-line "↳ who: preview" label for a quoted/replied-to message. Shared by
 * the per-message reply quote lines, the reply chip above the input and the
 * full-screen editor.
 *
 * @param quotedSenderName who sent the quoted message, as DisplayNames.sender
 *   resolves it; null in a DM, where the title already names them
 *   ("↳ preview"). A quote of your own message always says "You".
 */
fun quoteLabel(quoted: Message, quotedSenderName: String?): String {
    val who = if (quoted.isFromMe) DisplayNames.YOU else quotedSenderName?.takeIf { it.isNotBlank() }
    val preview = (notificationPreview(quoted.previewText, quoted.contentType) ?: "[ ${quoted.contentType} ]")
        .replace('\n', ' ')
        .take(60)
    return if (who == null) "↳ $preview" else "↳ $who: $preview"
}

/**
 * Tap and long-press without a press indication, like `lightClickable`. The
 * haptic fires on long-press only: message rows are touched constantly while
 * scrolling, so a finger-down buzz would be noise. No [onLongClick], no
 * long-press (and no buzz for nothing).
 */
internal fun Modifier.lightCombinedClickable(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
): Modifier = composed {
    val context = LocalContext.current
    val hapticsEnabled = LocalHapticsEnabled.current
    combinedClickable(
        interactionSource = null,
        indication = null,
        onClick = onClick,
        onLongClick = onLongClick?.let { longClick ->
            {
                if (hapticsEnabled) LightHapticFeedback.click(context)
                longClick()
            }
        },
    )
}

// ─── Pieces ─────────────────────────────────────────────────────

/** Time (and date, if not today) above a message, on the message's side. */
@Composable
fun MessageTimestamp(msg: Message, modifier: Modifier = Modifier, lighten: Boolean = false) {
    LightText(
        text = formatMessageTime(msg.timestamp),
        variant = LightTextVariant.Detail,
        lighten = lighten,
        maxLines = 1,
        modifier = modifier,
    )
}

/** A group sender's name: one line, ellipsized. */
@Composable
fun SenderLabel(name: String, modifier: Modifier = Modifier) {
    LightText(
        text = name,
        variant = LightTextVariant.Detail,
        lighten = true,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/**
 * The message text itself. Placeholders recede. A message that shares a
 * place ([placeOf]) adds its coordinates beneath, in Detail. A poll shows its
 * options and votes ([PollBody]).
 */
@Composable
fun MessageBody(msg: Message, modifier: Modifier = Modifier, alignEnd: Boolean = false, spoilersShown: Boolean = false) {
    if (msg.poll != null) {
        PollBody(msg.poll, alignEnd, modifier)
        return
    }
    val align = if (alignEnd) TextAlign.End else TextAlign.Start
    val point = remember(msg) { placeOf(msg) }?.point
    if (point == null) {
        MessageText(msg, align, modifier, spoilersShown)
        return
    }
    Column(modifier = modifier, horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        MessageText(msg, align, spoilersShown = spoilersShown)
        LightText(text = formatCoordinates(point), variant = LightTextVariant.Detail, lighten = true, align = align)
    }
}

@Composable
private fun MessageText(msg: Message, align: TextAlign, modifier: Modifier = Modifier, spoilersShown: Boolean = false) {
    val color = if (isPlaceholder(msg)) PhotonColors.Faint else null
    if (msg.textStyles.isEmpty()) {
        LightText(
            text = formatContent(msg),
            variant = LightTextVariant.Paragraph,
            color = color,
            align = align,
            modifier = modifier,
        )
        return
    }
    // LightText takes a plain string only.
    Text(
        text = styledContent(msg, spoilersShown),
        color = color ?: LightThemeTokens.colors.content,
        style = lightTextStyle(LightTextVariant.Paragraph).copy(textAlign = align),
        modifier = modifier,
    )
}

/**
 * The line under a message: reactions, then delivery status. Sending and
 * failed always show (a failed send must be noticed and retried); sent /
 * delivered / read only when the message's details are [revealed], as is
 * whether it was edited.
 */
@Composable
fun MessageMeta(
    msg: Message,
    revealed: Boolean,
    onRetry: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val reactions = formatReactions(msg)
    val status = if (msg.isFromMe) {
        when (msg.status) {
            MessageStatus.SENDING -> "sending…"
            MessageStatus.FAILED -> "failed · tap to retry"
            MessageStatus.SENT, MessageStatus.DELIVERED, MessageStatus.READ ->
                msg.status.name.lowercase().takeIf { revealed }
            else -> null
        }
    } else null
    val edited = "edited".takeIf { revealed && msg.editVersion > 0 && msg.status != MessageStatus.DELETED }
    val details = listOfNotNull(edited, status).joinToString(" · ")
    if (reactions.isEmpty() && details.isEmpty()) return

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(0.5f.gridUnitsAsDp()),
    ) {
        if (reactions.isNotEmpty()) {
            LightText(text = reactions, variant = LightTextVariant.Detail)
        }
        if (details.isNotEmpty()) {
            val failed = msg.status == MessageStatus.FAILED
            LightText(
                text = details,
                variant = LightTextVariant.Detail,
                lighten = !failed,
                modifier = if (failed && onRetry != null) Modifier.lightClickable(onClick = onRetry) else Modifier,
            )
        }
    }
}

/** Compact one-line quote shown above a message that is a reply. */
@Composable
fun ReplyQuoteLine(
    quoted: Message,
    quotedSenderName: String?,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    LightText(
        text = quoteLabel(quoted, quotedSenderName),
        variant = LightTextVariant.Detail,
        lighten = true,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.let { if (onClick != null) it.lightClickable(onClick = onClick) else it },
    )
}

/** The line above a burst: its time, after the sender's name in a group ([showName]). */
@Composable
private fun BurstHeader(msg: Message, senderName: String?, showName: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(0.75f.gridUnitsAsDp())) {
        if (showName) SenderLabel(senderName.orEmpty())
        MessageTimestamp(msg, lighten = senderName != null)
    }
}

// ─── Rows ───────────────────────────────────────────────────────

/**
 * A system line, such as "Disappearing messages · 1 week": centred and
 * secondary, like a call row, and inert: no long-press, swipe or tap.
 */
@Composable
fun SystemRow(msg: Message) {
    LightText(
        text = formatContent(msg),
        variant = LightTextVariant.Detail,
        lighten = true,
        align = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * A call log entry: one centred line, e.g. "Missed voice call · 14:02". No
 * reply or reaction; long-press offers delete only. A missed call is drawn in
 * the content colour, so it stands out from the thread's grey details. A tap calls back
 * ([onClick]) where the chat can be called.
 */
@Composable
fun CallRow(msg: Message, onClick: (() -> Unit)? = null, onLongPress: (() -> Unit)? = null) {
    LightText(
        text = "${formatContent(msg)} · ${formatMessageTime(msg.timestamp)}",
        variant = LightTextVariant.Detail,
        lighten = !isMissedCall(msg),
        align = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .lightCombinedClickable(onClick = onClick ?: {}, onLongClick = onLongPress),
    )
}

/**
 * One message in the thread, laid out like the LP3 thread: no bubbles;
 * received messages on the left, sent on the right. The first message of a
 * burst carries its timestamp above it; tapping any other message reveals its
 * timestamp in the same place (and delivery status below). A message with a
 * spoiler uncovers it on the first tap. Tapping media opens it
 * ([onMediaTap]), and tapping a place sent alone ([isPlaceAlone]) opens it in
 * a map app ([onPlaceTap]), and a poll opens its page ([onPollTap]), so those
 * always show their timestamp and status.
 *
 * Groups pass [senderName], which puts the sender before the timestamp on
 * incoming bursts, as the LP2 group thread does ("Name  12:36"). DMs pass null.
 *
 * A sticker is drawn in place through [stickers]; without it, or when it can't
 * be shown, it reads "[ sticker ]".
 */
@Composable
fun MessageRow(
    msg: Message,
    startsBurst: Boolean,
    onMediaTap: () -> Unit,
    onPlaceTap: ((Place) -> Unit)? = null,
    onPollTap: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    senderName: String? = null,
    quotedSenderName: String? = null,
    onReplyPreviewTap: (() -> Unit)? = null,
    onRetry: (() -> Unit)? = null,
    stickers: Stickers? = null,
) {
    var revealed by remember { mutableStateOf(false) }
    // An edit can bring a new spoiler, so it covers them again.
    var spoilersShown by remember(msg.id, msg.textBody, msg.textStyles) { mutableStateOf(false) }
    // A location without a usable point taps like text.
    val place = remember(msg) { placeOf(msg).takeIf { isPlaceAlone(msg) } }
    val opensPage = (place != null && onPlaceTap != null) || (msg.poll != null && onPollTap != null)
    val fromMe = msg.isFromMe
    val showName = senderName != null && !fromMe && startsBurst

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .lightCombinedClickable(
                onClick = {
                    when {
                        hasSpoiler(msg) && !spoilersShown -> spoilersShown = true
                        isMedia(msg) -> onMediaTap()
                        place != null && onPlaceTap != null -> onPlaceTap(place)
                        msg.poll != null && onPollTap != null -> onPollTap()
                        else -> revealed = !revealed
                    }
                },
                onLongClick = onLongPress,
            ),
        horizontalAlignment = if (fromMe) Alignment.End else Alignment.Start,
    ) {
        if (startsBurst || revealed || opensPage) {
            BurstHeader(msg, senderName, showName)
        }
        msg.replyToPreview?.let { quoted ->
            ReplyQuoteLine(
                quoted = quoted,
                quotedSenderName = quotedSenderName,
                onClick = onReplyPreviewTap,
                modifier = Modifier.widthIn(max = PhotonGrid.MESSAGE_MAX_WIDTH.gridUnitsAsDp()),
            )
        }
        if (stickers != null && stickers.canShow(msg)) {
            StickerImage(msg, stickers)
        } else {
            MessageBody(
                msg = msg,
                alignEnd = fromMe,
                spoilersShown = spoilersShown,
                modifier = Modifier.widthIn(max = PhotonGrid.MESSAGE_MAX_WIDTH.gridUnitsAsDp()),
            )
        }
        MessageMeta(msg, revealed = revealed || opensPage, onRetry = onRetry)
    }
}

/**
 * Two stickers sent one after the other, side by side ([threadRows]) on their
 * sender's side. Each is still its own message: a tap, a long-press, a swipe
 * and its reactions are its own.
 */
@Composable
internal fun StickerPairRow(
    first: Message,
    second: Message,
    startsBurst: Boolean,
    stickers: Stickers,
    senderName: String?,
    canReply: (Message) -> Boolean,
    onReply: (Message) -> Unit,
    onMediaTap: (Message) -> Unit,
    onLongPress: (Message) -> (() -> Unit)?,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (first.isFromMe) Alignment.End else Alignment.Start,
    ) {
        if (startsBurst) BurstHeader(first, senderName, showName = senderName != null && !first.isFromMe)
        Row(horizontalArrangement = Arrangement.spacedBy(PhotonGrid.STICKER_GAP.gridUnitsAsDp())) {
            for (msg in listOf(first, second)) {
                key(msg.id) {
                    SwipeToReply(
                        enabled = canReply(msg),
                        onReply = { onReply(msg) },
                        modifier = Modifier.width(PhotonGrid.STICKER_SIZE.gridUnitsAsDp()),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .lightCombinedClickable(onClick = { onMediaTap(msg) }, onLongClick = onLongPress(msg)),
                            horizontalAlignment = if (msg.isFromMe) Alignment.End else Alignment.Start,
                        ) {
                            StickerImage(msg, stickers)
                            MessageMeta(msg, revealed = false, onRetry = null)
                        }
                    }
                }
            }
        }
    }
}
