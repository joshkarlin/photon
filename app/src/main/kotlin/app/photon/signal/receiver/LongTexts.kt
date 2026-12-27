package app.photon.signal.receiver

import app.photon.signal.Log
import app.photon.signal.PendingLongText
import app.photon.signal.SignalMessageReceiver
import app.photon.signal.db.SignalMessageDatabase
import app.photon.signal.db.dropPendingLongText
import app.photon.signal.db.pendingLongTexts
import app.photon.signal.db.setWholeText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.whispersystems.signalservice.internal.push.AttachmentPointer

private const val TAG = SignalMessageReceiver.TAG

// Signal deletes attachments from its servers after 45 days.
private const val MAX_AGE_SECONDS = 45L * 24 * 60 * 60

/**
 * The whole text of messages too long to carry it (LongText.kt). A message
 * shows its start until then. One that couldn't be fetched is tried again
 * after the next long message, and after a connect.
 *
 * @param download the attachment's contents
 */
internal class LongTexts(
    private val messageDb: SignalMessageDatabase,
    private val nameOf: (String) -> String,
    private val download: (AttachmentPointer) -> Download,
    private val scope: CoroutineScope,
) {
    sealed interface Download {
        class Done(val bytes: ByteArray) : Download

        /** Not there any more, or not what the message said. */
        data object Gone : Download

        /** Couldn't be reached now. */
        data object Failed : Download
    }

    /** Fetch what's missing, in the background. */
    fun fetch() {
        scope.launch {
            try {
                fetchPending()
            } catch (e: Exception) {
                Log.w(TAG, "Fetching long messages failed: ${e.message}")
            }
        }
    }

    @Synchronized
    internal fun fetchPending(nowSeconds: Long = System.currentTimeMillis() / 1000) {
        for (row in messageDb.pendingLongTexts()) {
            val pending = try {
                PendingLongText(row.longText)
            } catch (_: Exception) {
                null
            }
            val attachment = pending?.attachment
            val result = if (attachment == null || nowSeconds - row.timestamp > MAX_AGE_SECONDS) Download.Gone else download(attachment)
            when (result) {
                is Download.Done -> {
                    val (text, styles) = pending!!.read(result.bytes.decodeToString(), nameOf)
                    if (text.isBlank()) {
                        messageDb.dropPendingLongText(row)
                    } else {
                        messageDb.setWholeText(row, text, styles)
                    }
                }
                Download.Gone -> {
                    Log.w(TAG, "The rest of ${row.id} is no longer available")
                    messageDb.dropPendingLongText(row)
                }
                Download.Failed -> Log.w(TAG, "Couldn't fetch the rest of ${row.id}; trying again later")
            }
        }
    }
}
