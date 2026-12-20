package app.photon.ui.call

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/**
 * Whether a ringing call can take the screen. LightOS shows no other app's
 * notifications, so Photon needs two of Android's special permissions:
 * "display over other apps", to open the ringing page while the phone is in
 * use, and "full screen notifications", to show it over the lock screen.
 * Neither is on after install. Settings › Notifications › Call Screen opens the
 * missing one.
 */
enum class CallScreenAccess(val value: String) {
    ON("On"),
    NEEDS_OVERLAY("Allow display over other apps"),
    NEEDS_FULL_SCREEN("Allow full screen notifications"),
    ;

    /** Android's page for the missing permission, or null when nothing is missing. */
    fun settingsIntent(context: Context): Intent? {
        val pkg = Uri.parse("package:${context.packageName}")
        return when (this) {
            ON -> null
            NEEDS_OVERLAY -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)
            NEEDS_FULL_SCREEN -> Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg)
        }?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    companion object {
        fun of(context: Context): CallScreenAccess = from(
            overlay = Settings.canDrawOverlays(context),
            fullScreen = context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent(),
        )

        /** Overlay first: without it the page never opens while the phone is in use. */
        internal fun from(overlay: Boolean, fullScreen: Boolean): CallScreenAccess = when {
            !overlay -> NEEDS_OVERLAY
            !fullScreen -> NEEDS_FULL_SCREEN
            else -> ON
        }
    }
}
