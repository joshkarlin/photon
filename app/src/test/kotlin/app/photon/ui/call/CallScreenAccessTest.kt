package app.photon.ui.call

import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class CallScreenAccessTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun overlayIsAskedForFirstThenFullScreen() {
        assertEquals(CallScreenAccess.NEEDS_OVERLAY, CallScreenAccess.from(overlay = false, fullScreen = false))
        assertEquals(CallScreenAccess.NEEDS_OVERLAY, CallScreenAccess.from(overlay = false, fullScreen = true))
        assertEquals(CallScreenAccess.NEEDS_FULL_SCREEN, CallScreenAccess.from(overlay = true, fullScreen = false))
        assertEquals(CallScreenAccess.ON, CallScreenAccess.from(overlay = true, fullScreen = true))
    }

    @Test
    fun eachMissingPermissionOpensItsOwnPage() {
        val overlay = CallScreenAccess.NEEDS_OVERLAY.settingsIntent(context)!!
        assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, overlay.action)
        assertEquals("package:${context.packageName}", overlay.dataString)
        val fullScreen = CallScreenAccess.NEEDS_FULL_SCREEN.settingsIntent(context)!!
        assertEquals(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, fullScreen.action)
        assertNull(CallScreenAccess.ON.settingsIntent(context))
    }
}
