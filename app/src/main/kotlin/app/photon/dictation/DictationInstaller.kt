package app.photon.dictation

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/** Where the dictation model stands on this phone. */
sealed interface DictationInstall {
    data object Absent : DictationInstall
    /** [fraction] of the download done, 0 to 1. */
    data class Downloading(val fraction: Float) : DictationInstall
    /** [fraction] of the archive unpacked, 0 to 1. */
    data class Unpacking(val fraction: Float) : DictationInstall
    data object Installed : DictationInstall
    data class Failed(val reason: String) : DictationInstall
}

/**
 * Downloads, checks and unpacks the dictation model, once per process: the
 * download carries on if Settings is left. Every file must match its pinned
 * size and SHA-256 ([DictationModel]); a model only appears in its folder once
 * it's whole, so a half-finished install never counts as installed.
 */
object DictationInstaller {
    private const val TAG = "Dictation"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<DictationInstall?>(null)
    private var job: Job? = null

    /** Null until [refresh] has looked. */
    val state: StateFlow<DictationInstall?> = _state.asStateFlow()

    /** Reads whether the model is installed, unless an install is under way. */
    fun refresh(context: Context) {
        if (job?.isActive == true) return
        _state.value = if (DictationModel.isInstalled(context)) DictationInstall.Installed else DictationInstall.Absent
    }

    fun install(context: Context) {
        if (job?.isActive == true) return
        val app = context.applicationContext
        _state.value = DictationInstall.Downloading(0f)
        job = scope.launch {
            _state.value = try {
                install(app.filesDir, ::httpFetch, report = { _state.value = it })
                Log.i(TAG, "Installed ${DictationModel.NAME}")
                DictationInstall.Installed
            } catch (e: CancellationException) {
                cleanUp(app.filesDir)
                DictationInstall.Absent
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't install ${DictationModel.NAME}: ${e.message}")
                cleanUp(app.filesDir)
                DictationInstall.Failed(e.message ?: "couldn't download")
            }
        }
    }

    /** Stops an install under way and forgets what it had downloaded. */
    fun cancel() {
        job?.cancel()
    }

    /** Deletes the model. Dictation can be turned on again by downloading it again. */
    fun remove(context: Context) {
        cancel()
        Dictation.release()
        File(context.filesDir, "dictation").deleteRecursively()
        _state.value = DictationInstall.Absent
        Log.i(TAG, "Removed ${DictationModel.NAME}")
    }

    /**
     * The install itself: [fetch] downloads a URL into a file, reporting bytes
     * as they arrive. Throws [IOException] with a reason fit to show.
     */
    internal suspend fun install(
        filesDir: File,
        fetch: suspend (url: String, into: File, onBytes: (Long) -> Unit) -> Unit,
        report: (DictationInstall) -> Unit,
        archiveDownload: ModelDownload = DictationModel.archive,
        vadDownload: ModelDownload = DictationModel.vad,
    ) {
        val work = File(filesDir, "dictation/.work").apply { deleteRecursively(); mkdirs() }
        val archive = File(work, "model.tar.bz2")
        val vad = File(work, DictationModel.VAD)
        val total = archiveDownload.bytes + vadDownload.bytes

        fetch(vadDownload.url, vad) { report(DictationInstall.Downloading(it.toFloat() / total)) }
        verify(vad, vadDownload)
        fetch(archiveDownload.url, archive) {
            report(DictationInstall.Downloading((vadDownload.bytes + it).toFloat() / total))
        }
        verify(archive, archiveDownload)

        report(DictationInstall.Unpacking(0f))
        val staging = File(work, "model").apply { mkdirs() }
        unpack(archive, staging) { report(DictationInstall.Unpacking(it)) }
        archive.delete()
        check(vad.renameTo(File(staging, DictationModel.VAD)))
        if (!DictationModel.isComplete(staging)) throw IOException("the download was incomplete")

        val dir = File(filesDir, "dictation/${DictationModel.NAME}")
        dir.deleteRecursively()
        if (!staging.renameTo(dir)) throw IOException("couldn't save the model")
        work.deleteRecursively()
    }

    /** Throws unless [file] is exactly [expected]. */
    internal fun verify(file: File, expected: ModelDownload) {
        if (file.length() != expected.bytes) throw IOException("the download was incomplete")
        if (sha256(file) != expected.sha256) throw IOException("the download didn't check out")
    }

    /** Keeps only [DictationModel.ARCHIVE_FILES] from the archive, by their own names. */
    internal suspend fun unpack(archive: File, into: File, onProgress: (Float) -> Unit = {}) {
        // Progress is how much of the compressed file has been read: bzip2
        // is slow on the LP3, so this is the step that needs a percentage.
        val total = archive.length().coerceAtLeast(1)
        var reported = 0f
        val counted = object : java.io.FilterInputStream(archive.inputStream()) {
            var read = 0L
            private fun count(n: Int): Int {
                if (n > 0) {
                    read += n
                    val fraction = read.toFloat() / total
                    if (fraction - reported >= 0.01f) {
                        reported = fraction
                        onProgress(fraction)
                    }
                }
                return n
            }
            override fun read(): Int = super.read().also { if (it >= 0) count(1) }
            override fun read(b: ByteArray, off: Int, len: Int): Int = count(super.read(b, off, len))
        }
        TarArchiveInputStream(BZip2CompressorInputStream(counted.buffered())).use { tar ->
            while (true) {
                val entry = tar.nextEntry ?: break
                coroutineContext.ensureActive()
                val name = entry.name.substringAfterLast('/')
                if (entry.isDirectory || name !in DictationModel.ARCHIVE_FILES) continue
                File(into, name).outputStream().use { tar.copyTo(it) }
            }
        }
    }

    private fun cleanUp(filesDir: File) {
        File(filesDir, "dictation/.work").deleteRecursively()
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private val http by lazy { OkHttpClient() }

    private suspend fun httpFetch(url: String, into: File, onBytes: (Long) -> Unit) {
        val response = try {
            http.newCall(Request.Builder().url(url).build()).execute()
        } catch (e: IOException) {
            throw IOException("couldn't download")
        }
        response.use {
            if (!it.isSuccessful) throw IOException("couldn't download")
            val body = it.body ?: throw IOException("couldn't download")
            into.outputStream().use { out ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(1 shl 16)
                    var done = 0L
                    var reported = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        if (done - reported >= 1_000_000) {
                            reported = done
                            onBytes(done)
                        }
                    }
                    onBytes(done)
                }
            }
        }
    }
}
