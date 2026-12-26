package app.photon.ui.shared.components

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import app.photon.chat.FavouriteSticker
import app.photon.chat.FavouriteStickers
import app.photon.ui.shared.ListScrollDialEffect
import app.photon.ui.theme.PhotonGrid
import coil.compose.AsyncImage
import com.thelightphone.sdk.ui.LightLazyScrollView
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * The user's favourite stickers, three to a line and in their own colours: a
 * page over the thread, from the attachment sheet. A tap sends one ([onPick])
 * and returns to the thread. Nothing shows until they've been read.
 */
@Composable
internal fun StickerPicker(favourites: Flow<FavouriteStickers>, onPick: (FavouriteSticker) -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val shown by remember(favourites) { favourites }.collectAsState(initial = null)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LightThemeTokens.colors.background)
            // A page over the thread: touches stop here.
            .pointerInput(Unit) {},
    ) {
        LightTopBar(leftButton = backButton(onClose), center = LightTopBarCenter.Text(STICKERS))
        val current = shown ?: return@Column
        if (current.stickers.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(horizontal = PhotonGrid.MARGIN.gridUnitsAsDp()),
                contentAlignment = Alignment.Center,
            ) {
                LightText(
                    if (current.loading) "downloading…" else NO_FAVOURITES,
                    variant = LightTextVariant.Copy,
                    align = TextAlign.Center,
                )
            }
            return@Column
        }
        val listState = rememberLazyListState()
        ListScrollDialEffect(listState)
        val rows = remember(current) { current.stickers.chunked(STICKERS_PER_ROW) }
        LightLazyScrollView(
            modifier = Modifier.fillMaxSize(),
            scrollBarPosition = PageScrollBar,
            listState = listState,
            uniformItemHeightGridUnits = ROW_HEIGHT,
        ) {
            items(rows, key = { it.first().id }) { row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(ROW_HEIGHT.gridUnitsAsDp())
                        .padding(horizontal = PhotonGrid.MARGIN.gridUnitsAsDp()),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    row.forEach { sticker -> StickerChoice(sticker) { onPick(sticker); onClose() } }
                    // A short last line keeps to the columns.
                    repeat(STICKERS_PER_ROW - row.size) { Spacer(Modifier.size(PhotonGrid.STICKER_SIZE.gridUnitsAsDp())) }
                }
            }
        }
    }
}

@Composable
private fun StickerChoice(sticker: FavouriteSticker, onClick: () -> Unit) {
    AsyncImage(
        model = File(sticker.path),
        contentDescription = "Send sticker",
        contentScale = ContentScale.Fit,
        onError = { Log.w("Stickers", "A favourite couldn't be drawn: ${it.result.throwable.javaClass.simpleName}") },
        modifier = Modifier.lightClickable(onClick = onClick).size(PhotonGrid.STICKER_SIZE.gridUnitsAsDp()),
    )
}

internal const val STICKERS = "Stickers"

internal const val NO_FAVOURITES = "No favourite stickers. Star one in WhatsApp on your phone and it shows here."

/** As many [PhotonGrid.STICKER_SIZE] squares as fit between the margins. */
private const val STICKERS_PER_ROW = 3

/** A sticker and the space beneath it, as wide as the one beside it. */
private const val ROW_HEIGHT = PhotonGrid.STICKER_SIZE + 1f
