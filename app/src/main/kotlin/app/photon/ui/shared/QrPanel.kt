package app.photon.ui.shared

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable

/**
 * How many times a linking page replaces a QR code that ran out before it
 * says so and waits for a tap: at least seven minutes of codes, long enough
 * to find the other phone and its Linked devices.
 */
internal const val QR_RENEWALS = 4

internal const val QR_EXPIRED = "The QR code expired."

/**
 * Shared pairing QR panel: the QR bitmap on a light quiet zone, or what went
 * wrong with TRY AGAIN beneath, or a waiting message. An error always
 * replaces the code, which can't be scanned any more. Fills the available
 * area and centers its content — pass `Modifier.weight(1f)` from a Column.
 */
@Composable
fun QrPanel(
    bitmap: Bitmap?,
    error: String?,
    waitingText: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (error == null) KeepScreenOn()
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        when {
            error != null -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1f.gridUnitsAsDp()),
            ) {
                LightText(error, variant = LightTextVariant.Paragraph, align = TextAlign.Center)
                LightText(
                    "TRY AGAIN",
                    variant = LightTextVariant.Button,
                    modifier = Modifier.lightClickable(onClick = onRetry).padding(1f.gridUnitsAsDp()),
                )
            }
            bitmap != null -> {
                // Scanners need dark modules on a light background.
                Box(
                    modifier = Modifier
                        .background(LightThemeTokens.colors.content)
                        .padding(1f.gridUnitsAsDp()),
                ) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "QR Code",
                        modifier = Modifier.size(16f.gridUnitsAsDp()),
                    )
                }
            }
            else -> LightText(waitingText, variant = LightTextVariant.Paragraph, lighten = true, align = TextAlign.Center)
        }
    }
}

/** The LP3 locks within seconds, while the user is busy with their other phone. */
@Composable
internal fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}
