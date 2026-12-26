package app.photon.ui.shared.components

import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import app.photon.chat.ChatBackendException
import app.photon.data.model.Message
import app.photon.ui.theme.PhotonGrid
import coil.compose.AsyncImage
import com.thelightphone.sdk.ui.gridUnitsAsDp
import java.io.File

/**
 * The stickers of the chat on screen. Most are downloaded as they arrive; one
 * that isn't here (it came with the history, or offline) is fetched with
 * [download] when it scrolls into view. One that can't be shown reads
 * "[ sticker ]" and isn't tried again until its file turns up or [retry].
 */
class Stickers(private val download: suspend (messageId: String) -> String?) {
    // Message id to the media_url it had when it couldn't be shown.
    private val failed = mutableStateMapOf<String, String>()

    fun canShow(msg: Message): Boolean =
        msg.contentType == "sticker" &&
            // An animation, not an image: nothing here can draw it.
            msg.mediaMime != LOTTIE_STICKER &&
            failed[msg.id] != msg.mediaUrl.orEmpty()

    /** Tries every sticker again: the platform has reconnected. */
    fun retry() = failed.clear()

    /** Tries one again: opening it downloaded it. */
    fun retry(messageId: String) {
        failed.remove(messageId)
    }

    internal suspend fun fetch(msg: Message): File? {
        val file = try {
            download(msg.id)?.let(::File)
        } catch (e: ChatBackendException) {
            Log.w(TAG, "A sticker couldn't be fetched: ${e.message}")
            null
        }
        if (file == null) cantShow(msg)
        return file
    }

    internal fun cantShow(msg: Message) {
        failed[msg.id] = msg.mediaUrl.orEmpty()
    }
}

/**
 * A sticker in the thread: still, in its own colours, in a square of
 * [PhotonGrid.STICKER_SIZE] that's empty while it loads, so the thread
 * doesn't move.
 */
@Composable
internal fun StickerImage(msg: Message, stickers: Stickers, modifier: Modifier = Modifier) {
    var fetched by remember(msg.id) { mutableStateOf<File?>(null) }
    val file = remember(msg.mediaUrl, fetched) { msg.mediaUrl?.let(::File)?.takeIf { it.exists() } ?: fetched }
    LaunchedEffect(msg.id, msg.mediaUrl) {
        if (file == null) fetched = stickers.fetch(msg)
    }
    Box(
        modifier = modifier.size(PhotonGrid.STICKER_SIZE.gridUnitsAsDp()),
    ) {
        if (file != null) {
            AsyncImage(
                model = file,
                contentDescription = "Sticker",
                contentScale = ContentScale.Fit,
                alignment = if (msg.isFromMe) Alignment.CenterEnd else Alignment.CenterStart,
                onError = {
                    // The kind of error only: its text can name the file, and so the sender.
                    Log.w(TAG, "A sticker (${msg.mediaMime}) couldn't be drawn: ${it.result.throwable.javaClass.simpleName}")
                    stickers.cantShow(msg)
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private const val TAG = "Stickers"

/** WhatsApp's animated Lottie stickers. */
private const val LOTTIE_STICKER = "application/was"
