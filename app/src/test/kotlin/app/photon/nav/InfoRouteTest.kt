package app.photon.nav

import app.photon.data.model.Platform
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], application = android.app.Application::class)
class InfoRouteTest {
    @Test
    fun aChatsInfoNeedsOnlyItsChat() {
        assertEquals("info/SIGNAL/ab%2Fc%2Bd%3D%3D?member=false", Routes.info(Platform.SIGNAL, "ab/c+d=="))
    }

    @Test
    fun aMembersPageCarriesTheirName() {
        assertEquals(
            "info/WHATSAPP/447700900002%40s.whatsapp.net?member=true&name=Bea%20%26%20Co",
            Routes.info(Platform.WHATSAPP, "447700900002@s.whatsapp.net", "Bea & Co", member = true),
        )
    }
}
