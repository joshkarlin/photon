package app.photon.ui.shared.components

import android.Manifest
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightBottomBar
import androidx.compose.material3.Surface
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.activity.compose.BackHandler
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.core.content.ContextCompat
import app.photon.dictation.Dictation
import app.photon.dictation.DictationInstall
import app.photon.dictation.DictationInstaller
import app.photon.dictation.insertDictated
import app.photon.ui.theme.PhotonGrid
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightIcon
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable

/**
 * Dictation into a draft: each phrase goes in at the cursor as soon as it's
 * written down. [listening] is true from [toggle] until the last phrase is in.
 */
@Stable
class DictationControl internal constructor(private val context: Context, private val draft: TextFieldState) {
    var listening by mutableStateOf(false)
        private set

    /** Stop was pressed: the last phrase is still being written down. */
    var stopping by mutableStateOf(false)
        private set

    /** Why the last session stopped early, until the next starts. */
    var failure by mutableStateOf<String?>(null)
        private set

    private var session: Dictation.Session? = null
    internal var askPermission: () -> Unit = {}

    /** Starts listening, or stops: what was said still goes in. */
    fun toggle() {
        if (listening) stop() else start()
    }

    internal fun start() {
        if (listening) return
        failure = null
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            askPermission()
            return
        }
        val started = Dictation.start(
            context,
            onPhrase = ::insert,
            onEnd = { reason ->
                session = null
                listening = false
                stopping = false
                failure = reason
            },
        )
        if (started == null) {
            failure = "couldn't use the microphone"
            return
        }
        session = started
        listening = true
    }

    fun stop() {
        val current = session ?: return
        stopping = true
        current.stop()
    }

    private fun insert(phrase: String) {
        draft.edit {
            val result = insertDictated(toString(), selection.start, selection.end, phrase)
            replace(0, length, result.text)
            selection = TextRange(result.cursor)
        }
    }
}

/**
 * Dictation for [draft], or null while the model isn't installed (Settings ›
 * Chat › Dictation), so nothing offers it. Asks for the microphone on first
 * use, and stops listening when it leaves the screen.
 */
@Composable
fun rememberDictation(draft: TextFieldState): DictationControl? {
    val context = LocalContext.current
    val install by DictationInstaller.state.collectAsState()
    LaunchedEffect(Unit) { DictationInstaller.refresh(context) }
    val control = remember(draft) { DictationControl(context, draft) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) control.start()
    }
    control.askPermission = { permission.launch(Manifest.permission.RECORD_AUDIO) }
    DisposableEffect(control) { onDispose { control.stop() } }
    return control.takeIf { install == DictationInstall.Installed }
}

/** The microphone for a bottom bar, which starts dictating. */
fun dictationButton(control: DictationControl): LightBarButton =
    LightBarButton.LightIcon(icon = LightIcons.MICROPHONE, onClick = control::start, contentDescription = DICTATE)

/** What dictation is doing, for a line under the title. */
fun dictationStatus(control: DictationControl): String? = when {
    control.stopping -> "writing it down…"
    control.listening -> "listening…"
    control.failure != null -> control.failure
    else -> null
}

/**
 * The full-screen editor while it listens: the keyboard gives way to the
 * draft as it fills, with Stop in the bottom bar. Back stops too, and both
 * return to the editor with what was said in the draft.
 */
@Composable
internal fun DictationPage(title: String, draft: TextFieldState, control: DictationControl) {
    BackHandler { control.stop() }
    val scroll = rememberScrollState()
    LaunchedEffect(draft.text) { scroll.animateScrollTo(scroll.maxValue) }
    // A Surface, like the editors', so touches don't reach the thread.
    Surface(modifier = Modifier.fillMaxSize().testTag(DICTATION_PAGE_TAG)) {
        Column(modifier = Modifier.fillMaxSize()) {
            LightTopBar(
                leftButton = backButton { control.stop() },
                center = LightTopBarCenter.TwoLineDetail(title, dictationStatus(control) ?: ""),
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = PhotonGrid.MARGIN.gridUnitsAsDp())
                    .padding(top = 1f.gridUnitsAsDp())
                    .verticalScroll(scroll),
            ) {
                LightText(text = draft.text.toString(), variant = LightTextVariant.Heading)
            }
            LightBottomBar(
                items = listOf(
                    null,
                    LightBarButton.LightIcon(icon = LightIcons.STOP, onClick = control::stop, contentDescription = STOP_DICTATING),
                    null,
                ),
            )
        }
    }
}

/**
 * The row under the docked LP3 keyboard: the microphone. While it listens the
 * keys give way and this row stays, with Stop and "listening…".
 */
@Composable
internal fun DictationKeyboardBar(control: DictationControl) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(PhotonGrid.DICTATION_BAR_HEIGHT.gridUnitsAsDp())
            .padding(horizontal = PhotonGrid.MARGIN.gridUnitsAsDp())
            .testTag(DICTATION_BAR_TAG),
        horizontalArrangement = Arrangement.spacedBy(0.75f.gridUnitsAsDp(), Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LightIcon(
            icon = if (control.listening) LightIcons.STOP else LightIcons.MICROPHONE,
            contentDescription = if (control.listening) STOP_DICTATING else DICTATE,
            modifier = Modifier.lightClickable(onClick = control::toggle),
        )
        dictationStatus(control)?.let {
            LightText(text = it, variant = LightTextVariant.Detail, lighten = true, maxLines = 1)
        }
    }
}

const val DICTATE = "Dictate"
const val STOP_DICTATING = "Stop dictating"
internal const val DICTATION_BAR_TAG = "dictationBar"
internal const val DICTATION_PAGE_TAG = "dictationPage"
