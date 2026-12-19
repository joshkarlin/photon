package app.photon.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Whether Photon's main screen is in front of the user. WhatsApp shows the
 * user as online only then: the bridge is connected all day to receive
 * messages, which isn't the user being there.
 */
object AppVisibility {
    private val _open = MutableStateFlow(false)
    val open: StateFlow<Boolean> = _open

    fun set(open: Boolean) {
        _open.value = open
    }
}
