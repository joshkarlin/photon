package app.photon.ui.shared

import app.photon.data.model.formatTimerDuration
import app.photon.ui.settings.Connection
import com.thelightphone.sdk.ui.LightTopBarCenter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest

/**
 * The thread's top-bar title. While its platform isn't connected
 * ([connection], from [connectionLines]) or the chat's messages disappear,
 * the SDK's two-line centre says so under the name in Detail
 * ("disappearing · 1 week"), as LightOS writes a state: lower case. The
 * connection comes first, as nothing sends without it.
 */
internal fun chatTitle(
    title: String,
    disappearingSeconds: Long,
    onClick: (() -> Unit)?,
    connection: String? = null,
): LightTopBarCenter {
    val line = connection ?: disappearingLine(disappearingSeconds).takeIf { disappearingSeconds > 0 }
    return if (line != null) {
        LightTopBarCenter.TwoLineDetail(title, line, onClick = onClick)
    } else {
        LightTopBarCenter.Text(title, onClick = onClick)
    }
}

/** The line under a chat's title while its messages disappear. */
internal fun disappearingLine(seconds: Long): String = "disappearing · ${formatTimerDuration(seconds)}"

/**
 * The line under a chat's title for each of its platform's connection
 * [states]: "connecting", "disconnected", or null while connected. A
 * reconnect that takes a moment, as one does whenever the network changes,
 * isn't mentioned.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun connectionLines(states: Flow<String>): Flow<String?> = states
    .map { Connection.of(it).takeIf { connection -> connection != Connection.CONNECTED }?.value?.lowercase() }
    .distinctUntilChanged()
    .transformLatest { line ->
        if (line != null) delay(CONNECTION_LINE_DELAY_MS)
        emit(line)
    }

internal const val CONNECTION_LINE_DELAY_MS = 3_000L
