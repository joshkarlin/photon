package app.photon.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.photon.ui.permissions.onPermissionsChanged
import app.photon.ui.shared.components.MenuRow
import app.photon.ui.shared.components.MenuScreen
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.gridUnitsAsDp

@Composable
internal fun AboutPage(onBack: () -> Unit, onNav: (Page) -> Unit) {
    val context = LocalContext.current
    val version = remember { appVersion(context) }

    // Re-read on every return, as the user may have just granted one in Android's settings.
    var missing by remember { mutableStateOf(missingPermissions(context)) }
    LifecycleResumeEffect(Unit) {
        val now = missingPermissions(context)
        if (now != missing) {
            missing = now
            onPermissionsChanged(context)
        }
        onPauseOrDispose {}
    }

    BackHandler { onBack() }
    AboutContent(
        version = version,
        missingPermissions = missing,
        onBack = onBack,
        onPermissions = { context.startActivity(appDetailsIntent(context)) },
        onPrivacy = { onNav(Page.PRIVACY) },
        onLicences = { onNav(Page.LICENCES) },
    )
}

/**
 * Settings › About: the version under the title, then Permissions (only
 * while Android withholds one Photon uses; it opens Android's page for
 * Photon), Privacy and Licences.
 */
@Composable
internal fun AboutContent(
    version: String?,
    missingPermissions: List<String>,
    onBack: () -> Unit,
    onPermissions: () -> Unit,
    onPrivacy: () -> Unit,
    onLicences: () -> Unit,
) {
    MenuScreen("About", onBack, subtitle = aboutValue(version)) {
        if (missingPermissions.isNotEmpty()) {
            MenuRow("Permissions", permissionsValue(missingPermissions), onClick = onPermissions)
        }
        MenuRow("Privacy", onClick = onPrivacy)
        MenuRow("Licences", onClick = onLicences)
    }
}

/** A page of text under Back and a title, one paragraph after another. */
@Composable
internal fun TextPage(title: String, paragraphs: List<String>, onBack: () -> Unit) {
    BackHandler { onBack() }
    MenuScreen(title, onBack) {
        paragraphs.forEach {
            LightText(
                text = it,
                variant = LightTextVariant.Copy,
                modifier = Modifier.padding(bottom = 1f.gridUnitsAsDp()),
            )
        }
    }
}

/** "Photon 0.7.0". */
internal fun aboutValue(version: String?): String = if (version.isNullOrBlank()) "Photon" else "Photon $version"

internal fun appVersion(context: Context): String? =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()

// ─── Permissions ────────────────────────────────────────────────

// Each runtime permission Photon uses, by the name Android's page gives it.
// Saving a contact asks for WRITE_CONTACTS itself, under the same name.
private val PERMISSIONS = listOf(
    "Notifications" to listOf(Manifest.permission.POST_NOTIFICATIONS),
    "Contacts" to listOf(Manifest.permission.READ_CONTACTS),
    "SMS" to listOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS),
    "Microphone" to listOf(Manifest.permission.RECORD_AUDIO),
    "Location" to listOf(Manifest.permission.ACCESS_FINE_LOCATION),
)

/** The permissions not granted, by name: one is missing while any of its parts is. */
internal fun missingPermissions(granted: (String) -> Boolean): List<String> =
    PERMISSIONS.filter { (_, parts) -> !parts.all(granted) }.map { it.first }

private fun missingPermissions(context: Context): List<String> =
    missingPermissions { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

/** The missing permissions as a value: "Contacts, microphone". */
internal fun permissionsValue(missing: List<String>): String =
    missing.mapIndexed { i, name -> if (i == 0 || name == "SMS") name else name.lowercase() }.joinToString(", ")

private fun appDetailsIntent(context: Context): Intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

// ─── Privacy and Licences ───────────────────────────────────────

internal val PRIVACY_TEXT = listOf(
    "Photon has no servers and no account of its own. There are no analytics, ads or crash reports.",
    "It connects to WhatsApp and Signal, as their own apps do, to Google's DNS (8.8.8.8) to look up WhatsApp's " +
        "servers, and to GitHub once if you turn on Dictation, to download the speech model. A Signal call goes through the relays Signal names. Nothing else.",
    "Messages and keys stay in Photon's private storage on this phone, outside Android's backups. History is " +
        "pruned by Settings › History. Unlinking a platform deletes its data; uninstalling removes everything.",
    "Photos, videos and files are downloaded when you open them and deleted a few minutes later. Stickers and " +
        "voice notes are downloaded as they arrive, and a sticker is kept as long as its message. " +
        "The stickers you've starred in WhatsApp are kept until you unstar them.",
    "A photo or video you copy is kept for the clipboard until you copy something else, for a day at most.",
    "Your location is read only while the page for sending it is open, and goes only to the chat you send it to.",
    "Dictation runs on the phone. Nothing you say leaves it.",
)

/** What Photon bundles or downloads, each with its licence. */
internal val THIRD_PARTY_LICENCES = listOf(
    "whatsmeow · MPL-2.0",
    "meowcaller · MIT",
    "libsignal · AGPL-3.0",
    "RingRTC · AGPL-3.0, with WebRTC · BSD-3-Clause",
    "signal-service-java (Turasa) · GPL-3.0",
    "Light SDK and keyboard · MIT",
    "sherpa-onnx · Apache-2.0",
    "ONNX Runtime · MIT",
    "Parakeet TDT 110M (NVIDIA; ONNX int8 by k2-fsa) · CC-BY-4.0",
    "Silero VAD · MIT",
    "zxing · Apache-2.0",
    "Apache Commons Compress · Apache-2.0",
    "OkHttp, Coil, AndroidX, Kotlin, Jackson, RxJava, libphonenumber, Wire · Apache-2.0",
    "modernc SQLite · BSD-3-Clause",
    "go.mau.fi/libsignal · GPL-3.0",
    "Pion · MIT",
    "go.mau.fi/util · MPL-2.0",
    "Go and golang.org/x · BSD-3-Clause",
    "desugar_jdk_libs · GPL-2.0 with Classpath exception",
)

internal val LICENCES_TEXT = listOf(
    "Photon is free software under the GNU Affero General Public License, version 3, with no warranty. " +
        "Its source is at github.com/joshkarlin/photon.",
    "Photon is an unofficial client. It isn't affiliated with WhatsApp, Meta, Signal or Light.",
    THIRD_PARTY_LICENCES.joinToString("\n"),
    "Versions, copyright notices and attributions for everything bundled are in THIRD_PARTY_NOTICES.md in the source.",
)
