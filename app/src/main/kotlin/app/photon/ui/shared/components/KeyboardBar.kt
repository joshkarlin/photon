package app.photon.ui.shared.components

import androidx.compose.runtime.Composable
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightIcons

/**
 * The bar under the docked LP3 keyboard, as the SDK editor has one: hide the
 * keyboard on the left, clear the draft in the middle (Undo just after) and,
 * with dictation on, the microphone on the right. While it listens the keys
 * give way and this bar stays, with what it's doing on the left and Stop on
 * the right. If dictation fails, the reason shows on the left until tapped.
 */
@Composable
internal fun KeyboardBar(control: DictationControl?, clear: DraftClear, onHideKeyboard: () -> Unit) {
    PrepareDictation(control)
    val items = if (control != null && control.listening) {
        listOf(
            LightBarButton.Text(dictationStatus(control) ?: "", onClick = null),
            null,
            LightBarButton.LightIcon(LightIcons.STOP, onClick = control::stop, contentDescription = STOP_DICTATING),
        )
    } else {
        // Why dictation stopped takes the left slot until the next tap.
        val failure = control?.failure
        listOf(
            if (failure != null) {
                LightBarButton.Text(failure, onClick = control::dismissFailure)
            } else {
                LightBarButton.LightIcon(LightIcons.DOWN, onClick = onHideKeyboard, contentDescription = HIDE_KEYBOARD)
            },
            clear.button(),
            control?.let(::dictationButton),
        )
    }
    LightBottomBar(items = items)
}
