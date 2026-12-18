package app.photon.ui.shared.components

import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightIconConfiguration
import com.thelightphone.sdk.ui.LightIcons

/** Top-left Back for secondary screens. */
fun backButton(onBack: () -> Unit): LightBarButton =
    LightBarButton.LightIcon(icon = LightIcons.BACK, onClick = onBack, contentDescription = "Back")

/**
 * A top bar's right-hand icon (Call, Save). The SDK draws every bar icon in
 * a 2-unit box, but the Back chevron fills only 73% of its box's height
 * (58px) while Call and Save fill all of theirs (80px), so at the default
 * size they stood 38% taller than Back. At 1.5 units they match it.
 */
internal const val TOP_BAR_ICON_UNITS = 1.5f

fun topBarIcon(icon: LightIconConfiguration, contentDescription: String, onClick: (() -> Unit)?): LightBarButton =
    LightBarButton.LightIcon(icon = icon, onClick = onClick, contentDescription = contentDescription, sizeUnits = TOP_BAR_ICON_UNITS)

/**
 * Voice note, the same in the inline bar and the full-screen thread's bottom
 * bar: the microphone reads as "record".
 */
internal val VoiceNoteIcon: LightIconConfiguration = LightIcons.MICROPHONE
internal const val VOICE_NOTE = "Voice note"

/** Settings, bottom-left in the chat list's bottom bar, as in LightOS Calendar and Weather. */
fun settingsButton(onSettings: () -> Unit): LightBarButton =
    LightBarButton.LightIcon(icon = LightIcons.SETTINGS, onClick = onSettings, contentDescription = "Settings")

/** New message, bottom-right in the chat list's bottom bar. */
fun newMessageButton(onNewMessage: () -> Unit): LightBarButton =
    LightBarButton.LightIcon(icon = LightIcons.COMPOSE_MESSAGE, onClick = onNewMessage, contentDescription = "New message")
