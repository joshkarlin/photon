package app.photon.ui.shared.components

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import androidx.core.content.FileProvider
import app.photon.data.model.ContentTypes
import app.photon.data.model.Message
import app.photon.data.model.MessageStatus
import app.photon.data.model.formatCoordinates
import app.photon.data.model.parseGeo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * What copying [msg]'s words puts on the clipboard: a text, a photo's
 * caption, a shared contact, or a place with its coordinates. Null when it
 * has no words of its own: a deleted message, a placeholder, a call, a voice
 * note, or a document, whose text is only its file name.
 */
internal fun copyableText(msg: Message): String? {
    if (msg.status == MessageStatus.DELETED) return null
    val body = msg.textBody?.takeIf { it.isNotBlank() }
    return when (msg.contentType) {
        // Photon's own bracketed notes ("[ unsupported message ]") aren't the sender's words.
        "text" -> body?.takeUnless { it.startsWith("[ ") && it.endsWith(" ]") }
        "image", "video", "contact" -> body
        ContentTypes.LOCATION -> listOfNotNull(body, parseGeo(msg.mediaUrl)?.let(::formatCoordinates))
            .joinToString("\n").takeIf { it.isNotEmpty() }
        else -> null
    }
}

/** Whether [msg] is a photo or video, which can be copied itself. */
internal fun hasCopyableMedia(msg: Message): Boolean =
    msg.status != MessageStatus.DELETED && (msg.contentType == "image" || msg.contentType == "video")

private fun clipboard(context: Context) = context.getSystemService(ClipboardManager::class.java)

internal fun copyText(context: Context, text: String) {
    clipboard(context).setPrimaryClip(ClipData.newPlainText(CLIP_LABEL, text))
    CopiedMedia.clear(context)
}

/**
 * The copied photo or video. The clipboard holds a link to a file, so this
 * keeps one of its own: the message's is deleted soon after it's viewed. Only
 * the last one copied is kept, and at most a day ([prune]). Another app can
 * read it only when the user pastes it there (`FileProvider`, whose one
 * folder is this).
 */
internal object CopiedMedia {
    private const val MAX_AGE_MS = 24L * 60 * 60 * 1000

    private fun dir(context: Context) = File(context.cacheDir, "copied")

    @Throws(IOException::class)
    suspend fun copy(context: Context, source: File, mime: String) {
        val file = withContext(Dispatchers.IO) {
            clear(context)
            val kind = if (mime.startsWith("video/")) "video" else "photo"
            val copy = File(dir(context).apply { mkdirs() }, "${kind}_${System.currentTimeMillis()}${stagedExtension(mime)}")
            source.copyTo(copy)
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.copied", file)
        clipboard(context).setPrimaryClip(ClipData(ClipDescription(CLIP_LABEL, arrayOf(mime)), ClipData.Item(uri)))
    }

    fun clear(context: Context) {
        dir(context).deleteRecursively()
    }

    fun prune(context: Context) {
        val cutoff = System.currentTimeMillis() - MAX_AGE_MS
        dir(context).listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
    }
}

/** What Android calls the copied thing, to apps that ask. */
private const val CLIP_LABEL = "Photon"
