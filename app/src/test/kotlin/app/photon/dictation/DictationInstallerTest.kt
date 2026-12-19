package app.photon.dictation

import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DictationInstallerTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** A .tar.bz2 laid out like k2-fsa's: a top folder, the model files and extras. */
    private fun archive(files: Map<String, String>): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        TarArchiveOutputStream(BZip2CompressorOutputStream(out)).use { tar ->
            for ((name, body) in files) {
                val bytes = body.toByteArray()
                tar.putArchiveEntry(TarArchiveEntry("sherpa-onnx-model/$name").apply { size = bytes.size.toLong() })
                tar.write(bytes)
                tar.closeArchiveEntry()
            }
        }
        return out.toByteArray()
    }

    private val modelFiles = DictationModel.ARCHIVE_FILES.associateWith { "weights of $it" } + mapOf("test_wavs/0.wav" to "audio", "README.md" to "x")

    @Test
    fun unpackKeepsOnlyTheModelFilesByTheirOwnNames() = runBlocking {
        val file = tmp.newFile("model.tar.bz2").apply { writeBytes(archive(modelFiles)) }
        val into = tmp.newFolder("out")
        DictationInstaller.unpack(file, into)
        assertEquals(DictationModel.ARCHIVE_FILES, into.list()!!.toSet())
        assertEquals("weights of tokens.txt", File(into, "tokens.txt").readText())
    }

    @Test
    fun verifyRejectsAWrongSizeOrHash() {
        val bytes = "model".toByteArray()
        val file = tmp.newFile("f").apply { writeBytes(bytes) }
        DictationInstaller.verify(file, ModelDownload("u", bytes.size.toLong(), sha(bytes)))
        assertFailsWith<IOException> { DictationInstaller.verify(file, ModelDownload("u", 99, sha(bytes))) }
        assertFailsWith<IOException> { DictationInstaller.verify(file, ModelDownload("u", bytes.size.toLong(), "0".repeat(64))) }
    }

    @Test
    fun aDownloadThatDoesntCheckOutInstallsNothing() = runBlocking {
        val filesDir = tmp.newFolder("files")
        val reports = mutableListOf<DictationInstall>()
        val failure = assertFailsWith<IOException> {
            DictationInstaller.install(filesDir, fetch = { _, into, onBytes -> into.writeText("not the model"); onBytes(13) }, report = { reports += it })
        }
        assertEquals("the download was incomplete", failure.message)
        assertFalse(DictationModel.isComplete(File(filesDir, "dictation/${DictationModel.NAME}")))
        assertTrue(reports.first() is DictationInstall.Downloading)
    }

    @Test
    fun aCheckedDownloadInstallsTheModelAndTidiesUp() = runBlocking {
        val filesDir = tmp.newFolder("files")
        val model = archive(modelFiles)
        val vad = "silero".toByteArray()
        val served = mapOf("https://a/model" to model, "https://a/vad" to vad)
        val reports = mutableListOf<DictationInstall>()
        DictationInstaller.install(
            filesDir,
            fetch = { url, into, onBytes -> into.writeBytes(served.getValue(url)); onBytes(into.length()) },
            report = { reports += it },
            archiveDownload = ModelDownload("https://a/model", model.size.toLong(), sha(model)),
            vadDownload = ModelDownload("https://a/vad", vad.size.toLong(), sha(vad)),
        )
        val dir = File(filesDir, "dictation/${DictationModel.NAME}")
        assertTrue(DictationModel.isComplete(dir))
        assertEquals(DictationModel.ARCHIVE_FILES + DictationModel.VAD, dir.list()!!.toSet())
        assertFalse(File(filesDir, "dictation/.work").exists())
        val unpacking = reports.filterIsInstance<DictationInstall.Unpacking>()
        assertEquals(0f, unpacking.first().fraction)
        assertEquals(1f, unpacking.last().fraction, 0.001f)
        assertEquals(1f, reports.filterIsInstance<DictationInstall.Downloading>().last().fraction)
    }

    @Test
    fun theModelFolderOnlyCountsWhenEveryFileIsThere() {
        val dir = tmp.newFolder("m")
        (DictationModel.ARCHIVE_FILES).forEach { File(dir, it).writeText("x") }
        assertFalse(DictationModel.isComplete(dir))
        File(dir, DictationModel.VAD).writeText("x")
        assertTrue(DictationModel.isComplete(dir))
        File(dir, DictationModel.TOKENS).writeText("")
        assertFalse(DictationModel.isComplete(dir))
    }
}
