package app.photon.nav

import android.content.Intent
import app.photon.data.model.Platform
import app.photon.service.NotificationHelper
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** A call notification's intents open the chat with the call page over it. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class CallDeepLinkTest {
    private val alice = "447700900123@s.whatsapp.net"

    private fun intent(vararg extras: Pair<String, Any>) = Intent().apply {
        putExtra(NotificationHelper.EXTRA_PLATFORM, Platform.WHATSAPP.name)
        putExtra(NotificationHelper.EXTRA_CONVERSATION, alice)
        extras.forEach { (k, v) -> if (v is Boolean) putExtra(k, v) else putExtra(k, v as String) }
    }

    @Test
    fun answerOpensTheAnsweringCallPage() {
        val link = ChatDeepLink.from(intent(NotificationHelper.EXTRA_ANSWER_CALL to "C1"))!!
        assertEquals(Routes.chat(Platform.WHATSAPP, alice), link.route)
        assertEquals(Routes.call(alice, answer = "C1"), link.callRoute)
    }

    @Test
    fun tappingARingingCallOpensTheRingingPage() {
        val link = ChatDeepLink.from(intent(NotificationHelper.EXTRA_RING_CALL to "C1"))!!
        assertEquals(Routes.call(alice, ring = "C1"), link.callRoute)
    }

    @Test
    fun theOngoingCallsNotificationReturnsToTheCall() {
        val link = ChatDeepLink.from(intent(NotificationHelper.EXTRA_OPEN_CALL to true))!!
        assertEquals(Routes.call(alice), link.callRoute)
    }

    @Test
    fun aMessageNotificationOpensOnlyTheChat() {
        assertNull(ChatDeepLink.from(intent())!!.callRoute)
        assertNull(ChatDeepLink.from(intent(NotificationHelper.EXTRA_ANSWER_CALL to ""))!!.callRoute)
    }

    @Test
    fun callRoutesKeepAJidWithReservedCharacters() {
        assertEquals("call/a%2Fb%40lid?answer=X&ring=&place=false", Routes.call("a/b@lid", answer = "X"))
        assertEquals("call/a?answer=&ring=&place=true", Routes.call("a", place = true))
    }
}
