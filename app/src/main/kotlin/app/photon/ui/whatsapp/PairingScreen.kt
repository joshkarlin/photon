package app.photon.ui.whatsapp

import android.graphics.Bitmap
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
import androidx.compose.runtime.getValue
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
import app.photon.service.Sessions
import app.photon.service.WhatsAppUpdate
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
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement

private enum class PairingMode { CODE, QR }

@Composable
fun PairingScreen(onPaired: () -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val session = Sessions.whatsapp
    val bridge = session?.bridge
    var mode by remember { mutableStateOf(PairingMode.QR) }
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf<String?>(null) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    // Request a pairing code for the entered phone number (CODE mode).
    fun requestCode() {
        if (phone.isBlank() || loading) return
        loading = true; error = null
        scope.launch {
            try {
                val resp = bridge?.requestPairingCode(phone)
                val payload = resp?.payload
                // The bridge's own reason, when it refused: not a decoding error.
                val refused = resp?.string("error")
                if (refused != null) {
                    error = refused
                } else if (payload != null) {
                    code = Json.decodeFromJsonElement<PairingCodeResponse>(payload).code
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message
            }
            finally { loading = false }
        }
    }

    // Load cached QR on entry, clear cache on exit
    LaunchedEffect(Unit) {
        val cached = session?.cachedQrCode()
        if (cached != null) qrBitmap = generateQrBitmap(cached)
    }

    LaunchedEffect(bridge) {
        bridge?.events?.collect { evt ->
            when (evt.type) {
                "pair_success" -> {
                    session?.clearQrCode()
                    onPaired()
                }
                "qr_code" -> {
                    try {
                        val payload = Json.decodeFromJsonElement<QrCodePayload>(evt.payload)
                        val qrText = payload.codes.firstOrNull()
                        if (qrText != null) {
                            session?.cacheQrCode(qrText)
                            qrBitmap = generateQrBitmap(qrText)
                        }
                    } catch (_: Exception) {}
                }
                "pair_error" -> {
                    WhatsAppUpdate.pairErrorText(evt.string("error") ?: "")?.let { text ->
                        // The code shown can't be scanned any more.
                        session?.clearQrCode()
                        qrBitmap = null
                        error = text
                    }
                }
            }
        }
    }

    when (mode) {
        PairingMode.QR -> {
            // QR mode — compact, no scrolling
            LaunchedEffect(Unit) {
                try { bridge?.requestQr() } catch (_: Exception) {}
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background),
            ) {
                LightTopBar(leftButton = backButton(onBack), center = LightTopBarCenter.Text("Link WhatsApp"))
                Instructions("WhatsApp > Linked Devices > Link a Device")
                QrPanel(
                    bitmap = qrBitmap,
                    error = error,
                    waitingText = "waiting for QR code…",
                    modifier = Modifier.weight(1f).padding(horizontal = PhotonGrid.MARGIN.gridUnitsAsDp()),
                )
                LightBottomBar(
                    items = listOf(LightBarButton.Text(text = "USE PAIRING CODE", onClick = { mode = PairingMode.CODE })),
                )
            }
        }

        PairingMode.CODE -> {
            // Code mode — scrollable for keyboard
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
                        keyboardActions = KeyboardActions(onDone = { requestCode() }),
                    )

                    MenuRow(
                        label = if (loading) "Requesting…" else "Get Code",
                        enabled = phone.isNotBlank() && !loading,
                        onClick = ::requestCode,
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
                            text = "WhatsApp > Linked Devices > Link with phone number",
                            variant = LightTextVariant.Detail,
                            lighten = true,
                        )
                    }

                    error?.let { LightText(text = it, variant = LightTextVariant.Paragraph) }
                }
                LightBottomBar(
                    items = listOf(LightBarButton.Text(text = "USE QR CODE", onClick = { mode = PairingMode.QR })),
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
