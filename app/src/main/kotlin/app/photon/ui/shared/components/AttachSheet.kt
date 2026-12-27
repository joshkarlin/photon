package app.photon.ui.shared.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import app.photon.R
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable

/**
 * The attachment sheet, as LightOS Messages draws it over a thread: the
 * thread's title in the top bar, a row of unlabelled icons in the lower part
 * of the page, and a chevron at the bottom that closes it. The icons are what
 * [media] can do, Photos and Files; Location ([onLocation]); Stickers where
 * there are favourites to send ([onStickers]); and Paste while a photo or video is on the clipboard
 * ([paste]).
 *
 * Each hands over to a picker or a page and closes the sheet; what
 * comes back is sent to the thread. Back, here or the system's, returns to
 * the thread.
 */
@Composable
internal fun AttachSheet(
    title: String,
    media: MediaInput,
    paste: Paste? = null,
    onStickers: (() -> Unit)? = null,
    onLocation: (() -> Unit)? = null,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    fun choose(action: () -> Unit) {
        action()
        onClose()
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LightThemeTokens.colors.background)
            // A page over the thread: touches stop here.
            .pointerInput(Unit) {},
    ) {
        LightTopBar(leftButton = backButton(onClose), center = LightTopBarCenter.Text(title))

        // LightOS puts the row about three quarters of the way down the page's body.
        Spacer(Modifier.weight(3f))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(ATTACH_ICON_GAP_UNITS.gridUnitsAsDp(), Alignment.CenterHorizontally),
        ) {
            if (media.canAttach) {
                AttachIcon(painterResource(LightIcons.MEDIA.drawableResource), "Photos") { choose(media::pickPhoto) }
                AttachIcon(painterResource(LightIcons.LARGE_LIST.drawableResource), "Files") { choose(media::pickFile) }
            }
            onLocation?.let { AttachIcon(painterResource(LightIcons.MAP.drawableResource), LOCATION) { choose(it) } }
            if (media.canAttach) {
                onStickers?.let { AttachIcon(painterResource(R.drawable.ic_sticker), STICKERS) { choose(it) } }
                if (paste?.hasMedia == true) AttachIcon(painterResource(R.drawable.ic_paste), PASTE) { choose(paste::paste) }
            }
        }
        Spacer(Modifier.weight(1f))

        LightBottomBar(items = listOf(LightBarButton.LightIcon(LightIcons.DOWN, onClick = onClose, contentDescription = "Close")))
    }
}

@Composable
private fun AttachIcon(painter: Painter, description: String, onClick: () -> Unit) {
    Image(
        painter = painter,
        contentDescription = description,
        contentScale = ContentScale.Fit,
        modifier = Modifier.lightClickable(onClick = onClick).size(ATTACH_ICON_UNITS.gridUnitsAsDp()),
    )
}

/** The icons' size: the SDK bar buttons'. */
private const val ATTACH_ICON_UNITS = 2f

/** Between icons, as LightOS spaces them: 220px apart, centre to centre. */
private const val ATTACH_ICON_GAP_UNITS = 3.5f
