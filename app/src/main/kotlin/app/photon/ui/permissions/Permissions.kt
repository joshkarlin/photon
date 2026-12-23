package app.photon.ui.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.photon.data.PhotonPreferences
import app.photon.data.names.LocalContacts
import app.photon.service.Sessions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

// Photon asks for each permission where it's first needed, once. One that's
// refused then waits in Settings › About › Permissions. The microphone is
// asked for at each use (a voice note, a call, dictation), and saving a
// contact asks for WRITE_CONTACTS.

private val FIRST_PERMISSIONS = arrayOf(Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_CONTACTS)
private val SMS_PERMISSIONS = arrayOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS)

/**
 * Whether the chat list should ask for notifications and contacts now: once
 * only ([asked] is null until read), when a platform is linked or SMS can be
 * read, so there's something to notify and names to show, and while either
 * is [missing].
 */
internal fun shouldAskFirstPermissions(
    asked: Boolean?,
    whatsappState: String?,
    signalLinked: Boolean,
    smsAllowed: Boolean,
    missing: Boolean,
): Boolean = asked == false && missing && (whatsappState == "connected" || signalLinked || smsAllowed)

/** Whether choosing SMS should ask for its permissions first: once only, while they're missing. */
internal fun shouldAskSms(asked: Boolean?, granted: Boolean): Boolean = asked == false && !granted

/** What reads through a permission looks again, after it may have been granted. */
internal fun onPermissionsChanged(context: Context) {
    LocalContacts.get(context).invalidate()
    Sessions.sms?.repository?.onPermissionChanged()
}

/** On the main chat list: asks for notifications and contacts together, the first time there are chats to show. */
@Composable
fun FirstPermissionsEffect() {
    val context = LocalContext.current
    val prefs = remember { PhotonPreferences(context) }
    val asked = prefs.firstPermissionsAsked.collectAsState(initial = null).value
    val whatsappState by (Sessions.whatsapp?.bridge?.whatsappState ?: noBridge).collectAsState()
    val signalLinked = Sessions.signal?.credentials?.isRegistered() == true
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        onPermissionsChanged(context)
    }

    val missing = FIRST_PERMISSIONS.filterNot(context::has)
    val ask = shouldAskFirstPermissions(asked, whatsappState, signalLinked, context.has(Manifest.permission.READ_SMS), missing.isNotEmpty())
    LaunchedEffect(ask) {
        if (!ask) return@LaunchedEffect
        prefs.setFirstPermissionsAsked()
        launcher.launch(missing.toTypedArray())
    }
}

internal fun Context.hasSmsPermissions() = SMS_PERMISSIONS.all(::has)

/** Setup's ask for SMS, in place of the one for choosing SMS. */
@Composable
internal fun rememberSmsPermissionsRequest(onAnswered: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        onPermissionsChanged(context)
        onAnswered()
    }
    return {
        scope.launch { PhotonPreferences(context).setSmsPermissionAsked() }
        launcher.launch(SMS_PERMISSIONS)
    }
}

/**
 * Runs an action that leads into SMS (the SMS list, an SMS chat from New
 * message), asking for the SMS permissions first the first time, unless setup did. The action
 * runs whatever the answer: without them the list is empty and a send fails.
 */
@Composable
fun rememberSmsPermission(): (then: () -> Unit) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { PhotonPreferences(context) }
    val asked = prefs.smsPermissionAsked.collectAsState(initial = null).value
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        onPermissionsChanged(context)
        pending?.invoke()
        pending = null
    }
    return { then ->
        if (shouldAskSms(asked, granted = context.hasSmsPermissions())) {
            pending = then
            scope.launch { prefs.setSmsPermissionAsked() }
            launcher.launch(SMS_PERMISSIONS)
        } else {
            then()
        }
    }
}

private fun Context.has(permission: String): Boolean =
    checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

private val noBridge = MutableStateFlow<String?>(null)
