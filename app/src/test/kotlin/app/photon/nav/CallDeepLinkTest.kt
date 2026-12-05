package app.photon.nav

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import app.photon.data.model.Platform
import app.photon.service.NotificationHelper
import app.photon.ui.call.CallActivity
import app.photon.ui.call.CallRequest
import app.photon.ui.call.CallTarget
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Call pages open in CallActivity; a message notification opens only the chat. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class CallDeepLinkTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val alice = "447700900123@s.whatsapp.net"

    private fun roundTrip(request: CallRequest) = CallTarget.from(CallActivity.intent(context, alice, request))

    @Test
    fun everyCallRequestSurvivesItsIntent() {
        for (request in listOf(CallRequest.Answer("C1"), CallRequest.Ring("C1"), CallRequest.Place, CallRequest.Show)) {
            assertEquals(CallTarget(alice, request), roundTrip(request))
        }
    }

    @Test
    fun callPagesOpenInTheirOwnTask() {
        val intent = CallActivity.intent(context, alice, CallRequest.Ring("C1"))
        assertEquals(CallActivity::class.java.name, intent.component?.className)
        assertEquals(Intent.FLAG_ACTIVITY_NEW_TASK, intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    @Test
    fun anIntentWithoutAChatOpensNoCallPage() {
        assertNull(CallTarget.from(Intent()))
        assertNull(CallTarget.from(null))
    }

    @Test
    fun aMessageNotificationOpensOnlyTheChat() {
        val intent = Intent().apply {
            putExtra(NotificationHelper.EXTRA_PLATFORM, Platform.WHATSAPP.name)
            putExtra(NotificationHelper.EXTRA_CONVERSATION, alice)
        }
        assertEquals(Routes.chat(Platform.WHATSAPP, alice), ChatDeepLink.from(intent)!!.route)
    }
}
