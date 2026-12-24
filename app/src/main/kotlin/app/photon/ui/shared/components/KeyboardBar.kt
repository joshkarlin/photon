package app.photon.ui.shared.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.photon.ui.theme.PhotonGrid
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBarButtonDefaults
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightIcon
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable

/**
 * The bar under the docked LP3 keyboard, as the SDK editor has one: hide the
 * keyboard on the left, paste while there's something to ([Paste]), clear the
 * draft in the middle (Undo just after) and,
 * with dictation on, the microphone on the right. While it listens the keys
 * give way and this bar stays, with what it's doing on the left and Stop on
 * the right. If dictation fails, the reason shows on the left until tapped.
 */
@Composable
internal fun KeyboardBar(control: DictationControl?, clear: DraftClear, paste: Paste? = null, onHideKeyboard: () -> Unit) {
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
        val mic = control?.let(::dictationButton)
        val pasteButton = paste?.button()
        if (failure != null) {
            listOf(LightBarButton.Text(failure, onClick = control::dismissFailure), clear.button(), mic)
        } else {
            val hide = LightBarButton.LightIcon(LightIcons.DOWN, onClick = onHideKeyboard, contentDescription = HIDE_KEYBOARD)
            if (pasteButton == null) {
                listOf(hide, clear.button(), mic)
            } else {
                FourButtonBar(listOf(hide, pasteButton, clear.button(), mic))
                return
            }
        }
    }
    LightBottomBar(items = items)
}

/**
 * [LightBottomBar]'s four-item row, which the SDK allows only for icons:
 * Undo is text, and has to share the bar with Paste and the microphone just
 * after a clear.
 */
@Composable
private fun FourButtonBar(items: List<LightBarButton?>) {
    Row(
        modifier = Modifier.fillMaxWidth().height(BAR_HEIGHT_UNITS.gridUnitsAsDp()).padding(horizontal = PhotonGrid.MARGIN.gridUnitsAsDp()),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { item ->
            val size = LightBarButtonDefaults.ICON_SIZE_UNITS
            val tap = Modifier.lightClickable { item?.onClick?.invoke() }
            when (item) {
                null -> Spacer(Modifier.size(size.gridUnitsAsDp()))
                is LightBarButton.Text -> LightText(item.text, variant = LightTextVariant.Button, maxLines = 1, modifier = tap)
                is LightBarButton.Icon -> Image(item.painter, item.contentDescription, modifier = tap.size(size.gridUnitsAsDp()))
                is LightBarButton.LightIcon -> LightIcon(item.icon, size = size, contentDescription = item.contentDescription, modifier = tap)
            }
        }
    }
}

/** The SDK bottom bar's height. */
private const val BAR_HEIGHT_UNITS = 4f
