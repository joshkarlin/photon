package app.photon.ui.call

import android.content.Intent
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], application = android.app.Application::class)
class PhoneDialerTest {
    @Test
    fun dialsTheNumberInLightOsPhone() {
        val intent = PhoneDialer.intent("+44 7700 900123")
        assertEquals(Intent.ACTION_DIAL, intent.action)
        assertEquals("tel:%2B44%207700%20900123", intent.data.toString())
        assertEquals("com.lightos", intent.`package`)
    }

    @Test
    fun withoutLightOsAnyDialerWillDo() {
        assertNull(PhoneDialer.intent("+447700900123", pkg = null).`package`)
    }
}
