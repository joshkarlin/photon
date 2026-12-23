package app.photon.signal.receiver

import app.photon.signal.SignalMessageSender
import app.photon.signal.store.PhotonProtocolStore
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.signal.libsignal.protocol.groups.GroupSessionBuilder
import org.whispersystems.signalservice.api.SignalSessionLock
import org.whispersystems.signalservice.api.crypto.SignalGroupSessionBuilder
import org.whispersystems.signalservice.api.crypto.SignalServiceCipher
import org.whispersystems.signalservice.api.crypto.SignalServiceCipherResult
import org.whispersystems.signalservice.api.messages.EnvelopeResponse
import org.whispersystems.signalservice.internal.push.Content
import org.whispersystems.signalservice.internal.push.Envelope
import org.whispersystems.signalservice.internal.websocket.WebSocketRequestMessage
import java.util.concurrent.locks.ReentrantLock
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a hostile client could send to take Photon down. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class HostileEnvelopeTest {
    private val fx = ReceiverFixture("00000000-0000-4000-8000-00000000000a")
    private val h = Handlers(fx)
    private val store = PhotonProtocolStore(fx.protocolDb)
    private val lock = ReentrantLock().let { l -> SignalSessionLock { l.lock(); SignalSessionLock.Lock { l.unlock() } } }
    private val processor = EnvelopeProcessor(
        Any(), SignalGroupSessionBuilder(lock, GroupSessionBuilder(store)), Receipts(fx.credentials, fx.db),
        h.data, h.sync, h.calls, SignalMessageSender(fx.credentials, store, fx.db), fx.names,
    )

    /** Decrypts to [plaintext], decoded as the library does. */
    private inner class Cipher(private val plaintext: ByteArray) : SignalServiceCipher(null, 1, store, lock, null) {
        var decrypts = 0
        override fun decrypt(envelope: Envelope?, serverDeliveredTimestamp: Long): SignalServiceCipherResult? {
            decrypts++
            Content.ADAPTER.decode(plaintext)
            return null
        }
    }

    @After
    fun tearDown() = fx.close()

    /** Groups nested by the thousand overflow the decoder's stack: an Error, which nothing caught. */
    @Test
    fun aMessageNestedTooDeeplyIsDroppedNotFatal() {
        val startGroup100 = byteArrayOf(0xA3.toByte(), 0x06)
        val cipher = Cipher(ByteArray(400_000) { startGroup100[it % 2] })
        var held = 0
        val response = EnvelopeResponse(Envelope(clientTimestamp = 1), 2, WebSocketRequestMessage())

        assertTrue(processor.process(response, cipher) { held++ }, "acked, so it isn't sent again")
        assertEquals(1, cipher.decrypts)
        assertEquals(0, held)
    }
}
