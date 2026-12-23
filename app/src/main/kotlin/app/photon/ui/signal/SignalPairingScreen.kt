package app.photon.ui.signal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.photon.service.Sessions
import app.photon.signal.LinkEvent
import app.photon.ui.shared.QR_EXPIRED
import app.photon.ui.shared.QR_RENEWALS
import app.photon.ui.shared.QrPanel
import app.photon.ui.shared.components.backButton
import app.photon.ui.shared.generateQrBitmap
import app.photon.ui.theme.PhotonGrid
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp

@Composable
fun SignalPairingScreen(onPaired: () -> Unit, onBack: () -> Unit) {
    val manager = Sessions.signal?.accountManager
    SignalPairingScreen(manager?.let { it::startProvisioning }, { manager?.cancelProvisioning() }, onPaired, onBack)
}

/** [start] begins showing a new QR code; null until the service is up. */
@Composable
internal fun SignalPairingScreen(
    start: ((onEvent: (LinkEvent) -> Unit) -> Unit)?,
    cancel: () -> Unit,
    onPaired: () -> Unit,
    onBack: () -> Unit,
) {
    // Events come from Signal's threads; what follows from one runs here.
    var event by remember { mutableStateOf<LinkEvent?>(null) }
    var codes by remember { mutableIntStateOf(0) }
    var renewals by remember { mutableIntStateOf(0) }

    LaunchedEffect(start != null, codes) {
        event = null
        start?.invoke { event = it }
    }
    LaunchedEffect(event) {
        when (event) {
            LinkEvent.Linked -> onPaired()
            LinkEvent.Expired -> if (renewals < QR_RENEWALS) {
                renewals++
                codes++
            }
            else -> {}
        }
    }
    DisposableEffect(Unit) { onDispose(cancel) }

    val url = (event as? LinkEvent.Code)?.url
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LightThemeTokens.colors.background),
    ) {
        LightTopBar(leftButton = backButton(onBack), center = LightTopBarCenter.Text("Link Signal"))

        // Instructions
        LightText(
            text = "On your phone: Signal › Settings › Linked devices › Link new device",
            variant = LightTextVariant.Detail,
            lighten = true,
            modifier = Modifier.padding(
                horizontal = PhotonGrid.MARGIN.gridUnitsAsDp(),
                vertical = 1f.gridUnitsAsDp(),
            ),
        )

        // QR code
        QrPanel(
            bitmap = remember(url) { url?.let(::generateQrBitmap) },
            error = when (val e = event) {
                is LinkEvent.Failed -> e.reason
                LinkEvent.Expired -> QR_EXPIRED.takeIf { renewals >= QR_RENEWALS }
                else -> null
            },
            waitingText = if (event == LinkEvent.Scanned || event == LinkEvent.Linked) "linking…" else "connecting…",
            onRetry = {
                renewals = 0
                codes++
            },
            modifier = Modifier.weight(1f).padding(horizontal = PhotonGrid.MARGIN.gridUnitsAsDp()),
        )
    }
}
