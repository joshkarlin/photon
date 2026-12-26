package app.photon.ui.shared.components

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Where cameras save, Light's first: its photos go to Pictures/Light and its
 * videos to Movies.
 */
private val CAMERA_FOLDERS = listOf(
    Environment.DIRECTORY_PICTURES,
    Environment.DIRECTORY_MOVIES,
    Environment.DIRECTORY_DCIM,
)

/** The longest Photos waits for the rescan before it opens the picker anyway. */
internal const val RESCAN_TIMEOUT_MS = 2_000L

/**
 * Has Android reread the camera folders, so its photo picker shows what was
 * just taken. Light's camera can add a photo to Android's media index before
 * it writes the file and never update the entry, which then says 0 bytes, and
 * the picker leaves out anything of 0 bytes. Android would otherwise reread
 * the folders only at a restart or in its nightly upkeep. Only files that
 * differ from their entry are read again.
 *
 * It needs no storage permission, and Photon learns nothing about the files.
 * It returns once the rescan is done, or after [RESCAN_TIMEOUT_MS]: an open
 * picker doesn't pick up later changes.
 */
internal suspend fun rescanCameraFolders(context: Context) {
    val folders = CAMERA_FOLDERS.map { Environment.getExternalStoragePublicDirectory(it).absolutePath }
    val done = CompletableDeferred<Unit>()
    // Called for each folder in turn, with a null uri for one that isn't there.
    MediaScannerConnection.scanFile(context.applicationContext, folders.toTypedArray(), null) { path, _ ->
        if (path == folders.last()) done.complete(Unit)
    }
    withTimeoutOrNull(RESCAN_TIMEOUT_MS) { done.await() }
        ?: Log.w("MediaInput", "Opening Photos before the camera folders were reread")
}
