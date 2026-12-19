package app.photon.ui.shared.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import app.photon.ui.theme.PhotonGrid
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightBottomBarItem
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable

/**
 * Clearing the draft in one go (the LP3 keyboard deletes a word at a time at
 * best), with a way back: until something is typed, [restore] puts back
 * what was cleared.
 */
@Stable
class DraftClear internal constructor(private val draft: TextFieldState) {
    var cleared by mutableStateOf<String?>(null)
        private set

    fun clear() {
        if (draft.text.isEmpty()) return
        cleared = draft.text.toString()
        draft.clearText()
    }

    fun restore() {
        val text = cleared ?: return
        draft.setTextAndPlaceCursorAtEnd(text)
        cleared = null
    }

    internal fun forget() {
        cleared = null
    }

    /** Clear while there's a draft, Undo just after clearing, else nothing. */
    fun button(): LightBarButton? = when {
        draft.text.isNotEmpty() -> LightBarButton.LightIcon(LightIcons.TRASH, onClick = ::clear, contentDescription = CLEAR_DRAFT)
        cleared != null -> LightBarButton.Text(UNDO, onClick = ::restore)
        else -> null
    }
}

@Composable
fun rememberDraftClear(draft: TextFieldState): DraftClear {
    val clear = remember(draft) { DraftClear(draft) }
    // Typing after a clear means it stays cleared.
    LaunchedEffect(draft.text.isNotEmpty()) { if (draft.text.isNotEmpty()) clear.forget() }
    return clear
}

/**
 * The full-screen editor without a keyboard: the draft filling the page
 * under the top bar, over a bottom bar. Dictation uses it while listening,
 * and the editor when its keyboard is hidden ([onTapDraft] brings it back).
 */
@Composable
internal fun DraftPage(
    title: String,
    detail: String?,
    draft: TextFieldState,
    leftButton: LightBarButton,
    rightButton: LightBarButton?,
    bottomItems: List<LightBottomBarItem?>,
    modifier: Modifier = Modifier,
    onTapDraft: (() -> Unit)? = null,
) {
    val scroll = rememberScrollState()
    LaunchedEffect(draft.text) { scroll.animateScrollTo(scroll.maxValue) }
    // A Surface, like the editors', so touches don't reach the thread.
    Surface(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            LightTopBar(
                leftButton = leftButton,
                center = if (detail == null) LightTopBarCenter.Text(title) else LightTopBarCenter.TwoLineDetail(title, detail),
                rightButton = rightButton,
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .let { if (onTapDraft != null) it.lightClickable(onClick = onTapDraft).testTag(DRAFT_TAG) else it }
                    .padding(horizontal = PhotonGrid.MARGIN.gridUnitsAsDp())
                    .padding(top = 1f.gridUnitsAsDp())
                    .verticalScroll(scroll),
            ) {
                LightText(text = draft.text.toString(), variant = LightTextVariant.Heading)
            }
            LightBottomBar(items = bottomItems)
        }
    }
}

const val CLEAR_DRAFT = "Clear draft"
const val UNDO = "UNDO"
const val HIDE_KEYBOARD = "Hide keyboard"
const val SHOW_KEYBOARD = "Show keyboard"
internal const val DRAFT_TAG = "draft"
