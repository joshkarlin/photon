package app.photon.ui.shared.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.KeyboardCapitalization
import app.photon.data.KeyboardStyle
import app.photon.ui.theme.PhotonGrid
import app.photon.ui.theme.lightTextStyle
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightTextInputEditor
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.defaultKeyboardOptions
import com.thelightphone.sdk.ui.designVerticalPxToDp
import com.thelightphone.sdk.ui.gridUnitsAsDp
import kotlinx.coroutines.flow.MutableStateFlow

// FULL SCREEN compose style, after LightOS Messages: the thread keeps a
// bottom bar of actions, and writing happens in a full-screen editor.

/**
 * The thread's bottom bar: attach on the left (opening the attachment sheet,
 * [onAttach]) and voice note in the middle where the platform supports them,
 * compose on the right. While a voice note records it becomes cancel, timer,
 * send.
 */
@Composable
internal fun ThreadBottomBar(media: MediaInput, onAttach: () -> Unit, onCompose: () -> Unit) {
    val items = if (media.isRecording) {
        listOf(
            LightBarButton.LightIcon(LightIcons.CLOSE, onClick = media::cancelRecording, contentDescription = "Cancel recording"),
            LightBarButton.Text(media.recordingLabel, onClick = null),
            LightBarButton.LightIcon(LightIcons.SEND, onClick = media::sendRecording, contentDescription = "Send voice note"),
        )
    } else {
        // Missing actions stay as empty slots so compose stays on the right.
        listOf(
            LightBarButton.LightIcon(LightIcons.ADD, onClick = onAttach, contentDescription = "Attach")
                .takeIf { media.canAttach },
            LightBarButton.LightIcon(VoiceNoteIcon, onClick = media::record, contentDescription = VOICE_NOTE)
                .takeIf { media.canRecord },
            LightBarButton.LightIcon(LightIcons.COMPOSE_MESSAGE, onClick = onCompose, contentDescription = "Compose"),
        )
    }
    LightBottomBar(items = items)
}

/**
 * Full-screen compose: Back and the chat's title on top (with the quoted
 * message under it when replying), the draft as underlined text, and Send.
 * Back (here or the system's) closes it and keeps the draft; blank drafts
 * don't send.
 *
 * With [KeyboardStyle.LIGHT] it is the SDK's [LightTextInputEditor] with the
 * LP3 keyboard; with [KeyboardStyle.SYSTEM] the same layout around a text
 * field that brings up the system keyboard.
 */
@Composable
internal fun ComposeEditor(
    title: String,
    draft: TextFieldState,
    keyboard: KeyboardStyle,
    replyLabel: String?,
    onSend: (String) -> Unit,
    onBack: () -> Unit,
    paste: Paste? = null,
) {
    BackHandler(onBack = onBack)
    val submit = { text: CharSequence -> text.toString().trim().takeIf { it.isNotEmpty() }?.let(onSend) }
    // The microphone sits right of Send; while it listens the keyboard gives
    // way to the dictation page.
    val dictation = rememberDictation(draft)
    PrepareDictation(dictation)
    if (dictation != null && dictation.listening) {
        DictationPage(title, draft, dictation)
        return
    }
    val mic = dictation?.let(::dictationButton)
    val detail = dictation?.failure ?: replyLabel
    // Bottom left hides the keyboard, to read the draft whole, and brings it
    // back; top right clears the draft (Undo just after), or pastes into an
    // empty one. With a draft, Paste is in the bar the hidden keyboard leaves:
    // the SDK editor's own bar has no room for it.
    var keyboardHidden by rememberSaveable { mutableStateOf(false) }
    val toggle = if (keyboardHidden) {
        LightBarButton.LightIcon(LightIcons.UP, onClick = { keyboardHidden = false }, contentDescription = SHOW_KEYBOARD)
    } else {
        LightBarButton.LightIcon(LightIcons.DOWN, onClick = { keyboardHidden = true }, contentDescription = HIDE_KEYBOARD)
    }
    val clear = rememberDraftClear(draft).button() ?: paste?.button()
    val send = LightBarButton.LightIcon(LightIcons.SEND, onClick = { submit(draft.text) }, contentDescription = "Send")
    if (keyboard == KeyboardStyle.LIGHT && keyboardHidden) {
        val pasteHere = if (draft.text.isEmpty()) null else paste?.button(onPasted = { keyboardHidden = false })
        DraftPage(
            title = title,
            detail = detail,
            draft = draft,
            leftButton = backButton(onBack),
            rightButton = clear,
            bottomItems = pasteHere?.let { listOf(toggle, it, send, mic) } ?: listOf(toggle, send, mic),
            onTapDraft = { keyboardHidden = false },
        )
        return
    }
    Box(modifier = Modifier.fillMaxSize()) {
        when (keyboard) {
            KeyboardStyle.LIGHT -> LightComposeEditor(draft, toggle, mic, onSubmit = { submit(it) }, onBack = onBack)
            KeyboardStyle.SYSTEM -> SystemComposeEditor(
                draft,
                keyboardHidden = keyboardHidden,
                onFocused = { keyboardHidden = false },
                bottomItems = listOf(toggle, send, mic),
            )
        }
        LightTopBar(
            leftButton = backButton(onBack),
            center = if (detail == null) {
                LightTopBarCenter.Text(title)
            } else {
                LightTopBarCenter.TwoLineDetail(title, detail)
            },
            rightButton = clear,
        )
    }
}

/**
 * The SDK editor. It draws the draft with `BasicText` and types into it
 * through its own keyboard, so nothing opens an input connection and the
 * system keyboard never comes up.
 */
@Composable
private fun LightComposeEditor(
    draft: TextFieldState,
    toggle: LightBarButton,
    mic: LightBarButton?,
    onSubmit: (CharSequence) -> Unit,
    onBack: () -> Unit,
) {
    val keyboardOptions = remember { MutableStateFlow(defaultKeyboardOptions()) }
    LightTextInputEditor(
        // The editor's own top bar holds one line; ComposeEditor's, drawn
        // over its empty one, has room for the reply quote.
        title = "",
        showBackButton = false,
        state = draft,
        onSubmit = onSubmit,
        onBack = onBack,
        keyboardOptionsFlow = keyboardOptions,
        submitLabel = "Send",
        submitIcon = LightIcons.SEND,
        leftBottomBarItem = toggle,
        rightBottomBarItem = mic,
        // A fresh keyboard per opening (the editor's default), bound to
        // this draft; it starts capitalised when there's nothing yet.
        initialCaps = draft.text.isEmpty(),
    )
}

/**
 * [LightTextInputEditor]'s layout around a real text field: the draft in
 * Heading type over an underline, with Send centred in the bottom bar, which
 * stays above the system keyboard. The field takes focus, and so the
 * keyboard, on open; ComposeEditor draws the top bar over the empty one here.
 */
@Composable
private fun SystemComposeEditor(
    draft: TextFieldState,
    keyboardHidden: Boolean,
    onFocused: () -> Unit,
    bottomItems: List<LightBarButton?>,
) {
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val content = LightThemeTokens.colors.content
    LaunchedEffect(keyboardHidden) {
        if (keyboardHidden) {
            keyboardController?.hide()
            focusManager.clearFocus()
        } else {
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }
    // A Surface, like the SDK editor's, so touches don't reach the thread.
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().imePadding()) {
            Spacer(Modifier.height((PhotonGrid.TOP_BAR_HEIGHT + 1f).gridUnitsAsDp()))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 2f.gridUnitsAsDp())
                    .verticalScroll(rememberScrollState()),
            ) {
                BasicTextField(
                    state = draft,
                    textStyle = lightTextStyle(LightTextVariant.Heading).copy(color = content),
                    cursorBrush = SolidColor(content),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        // Tapping the draft brings the keyboard back.
                        .onFocusChanged { if (it.isFocused) onFocused() },
                )
                Spacer(Modifier.height(0.5f.gridUnitsAsDp()))
                Spacer(
                    Modifier
                        .fillMaxWidth()
                        .height(3f.designVerticalPxToDp())
                        .background(content),
                )
            }
            LightBottomBar(items = bottomItems)
        }
    }
}
