package app.photon.ui.whatsapp

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import app.photon.data.model.PairingCodeResponse
import app.photon.data.model.QrCodePayload
import app.photon.data.model.string
import app.photon.data.model.BridgeEvent
import app.photon.service.Sessions
import app.photon.service.WhatsAppUpdate
import app.photon.ui.shared.KeepScreenOn
import app.photon.ui.shared.QR_EXPIRED
import app.photon.ui.shared.QR_RENEWALS
import app.photon.ui.shared.QrPanel
import app.photon.ui.shared.components.LightInputField
import app.photon.ui.shared.components.MenuRow
import app.photon.ui.shared.components.PageScrollView
import app.photon.ui.shared.components.backButton
import app.photon.ui.shared.generateQrBitmap
import app.photon.ui.theme.PhotonGrid
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement

private enum class PairingMode { CODE, QR }

@Composable
fun PairingScreen(onPaired: () -> Unit, onBack: () -> Unit) {
    val bridge = Sessions.whatsapp?.bridge
    PairingScreen(
        events = bridge?.events,
        running = bridge?.isConnected?.collectAsState()?.value == true,
        requestQr = { bridge?.requestQr() },
        requestCode = { phone -> bridge?.requestPairingCode(phone) },
        onPaired = onPaired,
        onBack = onBack,
    )
}

/** [running] is whether the bridge is up to answer [requestQr] and [requestCode]. */
@Composable
internal fun PairingScreen(
    events: Flow<BridgeEvent>?,
    running: Boolean,
    requestQr: suspend () -> Unit,
    requestCode: suspend (phone: String) -> BridgeEvent?,
    onPaired: () -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(PairingMode.QR) }
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf<String?>(null) }
    var qr by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    // QR codes come in runs of about 160 seconds; each needs asking for.
    var runs by remember { mutableIntStateOf(0) }
    var renewals by remember { mutableIntStateOf(0) }

    // Request a pairing code for the entered phone number (CODE mode).
    fun getCode() {
        if (phone.isBlank() || loading) return
        loading = true
        error = null
        code = null
        scope.launch {
            try {
                val resp = requestCode(phone)
                // The bridge's own reason, when it refused: not a decoding error.
                val refused = resp?.string("error")
                if (refused != null) {
                    error = WhatsAppUpdate.pairErrorText(refused)
                } else {
                    code = resp?.payload?.let { Json.decodeFromJsonElement<PairingCodeResponse>(it).code }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = WhatsAppUpdate.pairErrorText(e.message.orEmpty())
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(events) {
        events?.collect { evt ->
            when (evt.type) {
                "pair_success" -> onPaired()
                "qr_code" -> try {
                    Json.decodeFromJsonElement<QrCodePayload>(evt.payload).codes.firstOrNull()?.let {
                        qr = it
                        if (mode == PairingMode.QR) error = null
                    }
                } catch (_: Exception) {
                }
                "pair_error" -> {
                    // Neither code works any more.
                    qr = null
                    val reason = evt.string("error").orEmpty()
                    when {
                        reason != WhatsAppUpdate.PAIR_ERROR_QR_TIMEOUT -> error = WhatsAppUpdate.pairErrorText(reason)
                        mode == PairingMode.CODE -> if (code != null) error = "The code expired. Tap Get Code for a new one."
                        renewals < QR_RENEWALS -> {
                            renewals++
                            runs++
                        }
                        else -> error = QR_EXPIRED
                    }
                    code = null
                }
            }
        }
    }

    when (mode) {
        PairingMode.QR -> {
            // QR mode — compact, no scrolling
            LaunchedEffect(running, runs) {
                if (!running) return@LaunchedEffect
                try {
                    requestQr()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = WhatsAppUpdate.pairErrorText(e.message.orEmpty())
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background),
            ) {
                LightTopBar(leftButton = backButton(onBack), center = LightTopBarCenter.Text("Link WhatsApp"))
                Instructions("On your phone: WhatsApp › Linked devices › Link a device")
                QrPanel(
                    bitmap = remember(qr) { qr?.let(::generateQrBitmap) },
                    error = error,
                    waitingText = "waiting for QR code…",
                    onRetry = {
                        error = null
                        renewals = 0
                        runs++
                    },
                    modifier = Modifier.weight(1f).padding(horizontal = PhotonGrid.MARGIN.gridUnitsAsDp()),
                )
                LightBottomBar(
                    items = listOf(LightBarButton.Text(text = "USE PAIRING CODE", onClick = { error = null; mode = PairingMode.CODE })),
                )
            }
        }

        PairingMode.CODE -> {
            // Code mode — scrollable for keyboard
            if (code != null) KeepScreenOn()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background),
            ) {
                LightTopBar(leftButton = backButton(onBack), center = LightTopBarCenter.Text("Link WhatsApp"))
                PageScrollView(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1f.gridUnitsAsDp()),
                ) {
                    LightText(
                        text = "Enter phone number with country code",
                        variant = LightTextVariant.Detail,
                        lighten = true,
                        modifier = Modifier.padding(top = 1f.gridUnitsAsDp()),
                    )
                    LightInputField(
                        value = phone,
                        onValueChange = { phone = it },
                        placeholder = "+1234567890",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { getCode() }),
                    )

                    MenuRow(
                        label = if (loading) "Requesting…" else "Get Code",
                        enabled = phone.isNotBlank() && !loading,
                        onClick = ::getCode,
                    )

                    code?.let { c ->
                        val formatted = if (c.length == 8) "${c.substring(0, 4)}-${c.substring(4)}" else c
                        LightText(
                            text = formatted,
                            variant = LightTextVariant.Subtitle,
                            monospace = true,
                            align = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        LightText(
                            text = "On your phone: WhatsApp › Linked devices › Link a device › Link with phone number instead",
                            variant = LightTextVariant.Detail,
                            lighten = true,
                        )
                    }

                    error?.let { LightText(text = it, variant = LightTextVariant.Paragraph) }
                }
                LightBottomBar(
                    items = listOf(LightBarButton.Text(text = "USE QR CODE", onClick = { error = null; code = null; mode = PairingMode.QR })),
                )
            }
        }
    }
}

@Composable
private fun Instructions(text: String) {
    LightText(
        text = text,
        variant = LightTextVariant.Detail,
        lighten = true,
        modifier = Modifier.padding(
            horizontal = PhotonGrid.MARGIN.gridUnitsAsDp(),
            vertical = 1f.gridUnitsAsDp(),
        ),
    )
}
