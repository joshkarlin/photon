package app.photon.ui.whatsapp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import app.photon.data.model.int
import app.photon.service.Sessions
import app.photon.service.WhatsAppUpdate
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.gridUnitsAsDp

/** The empty WhatsApp list: connecting, pairing, or history sync's progress. */
@Composable
internal fun WhatsAppSyncStatus() {
    val bridge = Sessions.whatsapp?.bridge
    val waState = bridge?.whatsappState?.collectAsState()?.value ?: "disconnected"
    val bridgeRunning = bridge?.isConnected?.collectAsState()?.value == true
    var syncProgress by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(bridge) {
        bridge?.events?.collect { evt ->
            if (evt.type == "history_sync_progress") {
                val done = evt.int("conversations_done") ?: 0
                val total = evt.int("conversations_total") ?: 0
                val msgs = evt.int("messages_total") ?: 0
                syncProgress = "$done / $total chats · $msgs messages"
            }
        }
    }

    WhatsAppSyncStatus(waState, bridgeRunning, syncProgress)
}

/**
 * History comes in parts, and nothing says which is the last, or that there
 * is none: a connected, empty list says what to expect, not that it's done.
 */
@Composable
internal fun WhatsAppSyncStatus(waState: String, bridgeRunning: Boolean, syncProgress: String?) {
    val connected = waState == "connected"
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(1f.gridUnitsAsDp()),
        ) {
            LightText(
                text = when {
                    waState == WhatsAppUpdate.OUTDATED_STATE -> "update needed"
                    connected && syncProgress != null -> "syncing"
                    connected -> "no messages yet"
                    waState == "connecting" -> "connecting"
                    bridgeRunning -> "pairing"
                    else -> "connecting"
                },
                variant = LightTextVariant.Copy,
                align = TextAlign.Center,
            )
            val detail = when {
                waState == WhatsAppUpdate.OUTDATED_STATE -> WhatsAppUpdate.EXPLANATION
                connected -> syncProgress ?: "Just linked? Your recent chats can take a few minutes to arrive."
                else -> null
            }
            if (detail != null) {
                LightText(detail, variant = LightTextVariant.Detail, lighten = true, align = TextAlign.Center)
            }
        }
    }
}
