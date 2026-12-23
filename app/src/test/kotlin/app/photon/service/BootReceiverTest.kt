package app.photon.service

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BootReceiverTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    /** An update stops Photon; without this, messages and calls waited until it was opened. */
    @Test
    fun photonStartsAfterARestartAndAnUpdate() {
        listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED).forEach { action ->
            val receivers = app.packageManager.queryBroadcastReceivers(Intent(action).setPackage(app.packageName), 0)
            assertEquals(1, receivers.count { it.activityInfo.name == BootReceiver::class.java.name }, action)
            BootReceiver().onReceive(app, Intent(action))
            assertEquals(PhotonService::class.java.name, shadowOf(app).nextStartedService.component?.className, action)
        }
        BootReceiver().onReceive(app, Intent(Intent.ACTION_SCREEN_ON))
        assertNull(shadowOf(app).nextStartedService)
    }
}
