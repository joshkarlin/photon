package app.photon.ui.shared.components

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextRange
import app.photon.R
import coil.compose.AsyncImage
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp

/**
 * Pasting into one chat, which the LP3 keyboard has no key for. Text goes in
 * at the [draft]'s cursor. A photo or video opens a page that shows it before
 * it's sent ([PastedMediaPage]), where the platform can send one. Create it
 * with [rememberPaste].
 */
@Stable
class Paste internal constructor(
    private val context: Context,
    private val draft: TextFieldState,
    private val media: MediaInput,
) {
    private val clipboard = context.getSystemService(ClipboardManager::class.java)
    private var offersText by mutableStateOf(false)
    private var offersMedia by mutableStateOf(false)

    /** Whether the clipboard holds a photo or video this chat can send. */
    val hasMedia: Boolean get() = offersMedia && media.canAttach

    /** Whether the clipboard holds anything this chat can take. */
    val available: Boolean get() = offersText || hasMedia

    /**
     * Looks at what kind of thing is on the clipboard, not at the thing:
     * Android tells the user when an app reads another's clip, which should
     * only be when they paste.
     */
    internal fun refresh() {
        val description = clipboard.primaryClipDescription
        offersMedia = description?.mediaType() != null
        offersText = description != null &&
            (description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) || description.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML))
    }

    fun paste() {
        val clip = clipboard.primaryClip ?: return refresh()
        val items = (0 until clip.itemCount).map(clip::getItemAt)
        val type = clip.description.mediaType()
        // Only another app's content: a file: link would be opened as
        // Photon, and could name Photon's own private files.
        val uri = items.firstNotNullOfOrNull { item -> item.uri?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT } }
        if (type != null && uri != null && media.canAttach) {
            media.paste(uri, type)
            return
        }
        items.firstNotNullOfOrNull { item -> item.text?.toString()?.takeIf { it.isNotEmpty() } }
            ?.let { draft.pasteText(it) }
    }

    /** Paste while there's something to paste, else nothing. */
    @Composable
    fun button(onPasted: () -> Unit = {}): LightBarButton? = if (!available) null else {
        LightBarButton.Icon(
            painter = painterResource(R.drawable.ic_paste),
            onClick = { paste(); onPasted() },
            contentDescription = PASTE,
        )
    }

    /** The photo or video type this describes, if it does. */
    private fun ClipDescription.mediaType(): String? = (0 until mimeTypeCount).map(::getMimeType).firstOrNull(::isPhotoOrVideo)
}

@Composable
internal fun rememberPaste(draft: TextFieldState, media: MediaInput): Paste {
    val context = LocalContext.current
    val paste = remember(context, draft, media) { Paste(context, draft, media) }
    // Android only lets the app in front look, so look again on each return.
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(paste, focused) { paste.refresh() }
    DisposableEffect(paste) {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val listener = ClipboardManager.OnPrimaryClipChangedListener { paste.refresh() }
        clipboard.addPrimaryClipChangedListener(listener)
        onDispose { clipboard.removePrimaryClipChangedListener(listener) }
    }
    return paste
}

internal fun isPhotoOrVideo(mime: String): Boolean = mime.startsWith("image/") || mime.startsWith("video/")

/** Puts [text] at the cursor, over any selection, and leaves the cursor after it. */
internal fun TextFieldState.pasteText(text: String) = edit {
    val pasted = text.take(MAX_PASTED_LENGTH)
    val start = selection.min
    replace(start, selection.max, pasted)
    selection = TextRange(start + pasted.length)
}

/**
 * A pasted photo or video, shown before it goes: one tap on Paste shouldn't
 * send whatever was copied last. Send is in the bottom bar, and Back drops it.
 */
@Composable
internal fun PastedMediaPage(title: String, pasted: StagedMedia, onSend: () -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LightThemeTokens.colors.background)
            .pointerInput(Unit) {},
    ) {
        LightTopBar(leftButton = backButton(onBack), center = LightTopBarCenter.Text(title))
        Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (pasted.mime.startsWith("video/")) {
                VideoPlayer(file = pasted.file)
            } else {
                AsyncImage(
                    model = pasted.file,
                    contentDescription = PASTED_PHOTO,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(1f.gridUnitsAsDp()),
                )
            }
        }
        LightBottomBar(items = listOf(LightBarButton.LightIcon(LightIcons.SEND, onClick = onSend, contentDescription = SEND_PASTED)))
    }
}

/** WhatsApp's longest message; far more would freeze the text field. */
private const val MAX_PASTED_LENGTH = 65_536

internal const val PASTE = "Paste"
internal const val PASTED_PHOTO = "Pasted photo"
internal const val SEND_PASTED = "Send pasted"
