package app.photon.signal

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.photon.signal.db.SignalGroupMember
import app.photon.signal.db.SignalMessageDatabase
import app.photon.signal.db.replaceGroupMembers
import app.photon.signal.db.updateGroupMeta
import app.photon.signal.db.updateGroupTimer
import app.photon.signal.db.upsertConversation
import app.photon.signal.store.PhotonProtocolStore
import app.photon.signal.store.SignalProtocolDatabase
import io.reactivex.rxjava3.core.Observable
import io.reactivex.rxjava3.core.Single
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.signal.core.models.ServiceId
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.SessionBuilder
import org.signal.libsignal.protocol.SessionCipher
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyType
import org.signal.libsignal.protocol.message.PreKeySignalMessage
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyBundle
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import org.signal.libsignal.protocol.state.impl.InMemorySignalProtocolStore
import org.whispersystems.signalservice.api.SignalServiceAccountDataStore
import org.whispersystems.signalservice.api.SignalServiceDataStore
import org.whispersystems.signalservice.api.SignalServiceMessageSender
import org.whispersystems.signalservice.api.attachment.AttachmentApi
import org.whispersystems.signalservice.api.keys.KeysApi
import org.whispersystems.signalservice.api.message.MessageApi
import org.whispersystems.signalservice.api.websocket.SignalWebSocket
import org.whispersystems.signalservice.api.websocket.WebSocketConnectionState
import org.whispersystems.signalservice.api.websocket.WebSocketFactory
import org.whispersystems.signalservice.internal.push.Content
import org.whispersystems.signalservice.internal.push.PushServiceSocket
import org.whispersystems.signalservice.internal.push.PushTransportDetails
import org.whispersystems.signalservice.internal.websocket.WebSocketConnection
import org.whispersystems.signalservice.internal.websocket.WebSocketRequestMessage
import org.whispersystems.signalservice.internal.websocket.WebSocketResponseMessage
import org.whispersystems.signalservice.internal.websocket.WebsocketResponse
import java.io.IOException
import java.util.Base64
import java.util.Optional
import java.util.concurrent.Executors
import java.util.concurrent.TimeoutException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * What each phone gets from a send, through the real library: its messages go
 * to a stand-in for Signal's server and are decrypted as the phones would.
 * The user's other devices must get exactly one transcript of each message.
 * Signal on Android crashes on a second one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SignalWireTest {

    private val me = "00000000-0000-4000-8000-00000000000a"
    private val alice = "00000000-0000-4000-8000-00000000a11c"
    private val bob = "00000000-0000-4000-8000-000000000b0b"
    private val group = "Z3JvdXAtaWQtZm9yLXRlc3RzLTMyLWJ5dGVzLWxvbmc="
    private val masterKey = ByteArray(32) { 9 }
    private val sentAt = 1_700_000_000_000
    private val week = 604_800

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val executor = Executors.newCachedThreadPool()
    private val server = FakeServer()
    private lateinit var db: SignalMessageDatabase
    private lateinit var protocolDb: SignalProtocolDatabase
    private lateinit var auth: SignalWebSocket.AuthenticatedWebSocket
    private lateinit var unauth: SignalWebSocket.UnauthenticatedWebSocket
    private lateinit var transport: LibraryTransport

    /** Each phone's keys, by account: the user's main phone, and other people's. */
    private lateinit var phones: Map<String, InMemorySignalProtocolStore>

    @Before
    fun setUp() {
        SignalConfig.init(context)
        db = SignalMessageDatabase(context)
        protocolDb = SignalProtocolDatabase(context)
        val myKeys = IdentityKeyPair.generate()
        protocolDb.putState("identity_key_pair", myKeys.serialize())
        protocolDb.putStateInt("registration_id", 123)
        val credentials = SignalCredentials(protocolDb).apply {
            aciString = me
            storedDeviceId = 2
            storedPassword = "password"
        }
        val store = PhotonProtocolStore(protocolDb)
        phones = mapOf(
            me to phone(myKeys, me, store),
            alice to phone(IdentityKeyPair.generate(), alice, store),
            bob to phone(IdentityKeyPair.generate(), bob, store),
        )

        auth = SignalWebSocket.AuthenticatedWebSocket(WebSocketFactory { server }, { true }, SignalConfig.sleepTimer, 30_000L)
        unauth = SignalWebSocket.UnauthenticatedWebSocket(WebSocketFactory { server }, { true }, SignalConfig.sleepTimer, 30_000L)
        // Held open, or each starts a thread to close itself when idle.
        auth.registerKeepAliveToken("test")
        unauth.registerKeepAliveToken("test")
        val pushSocket = PushServiceSocket(SignalConfig.createConfiguration(), credentials, SignalConfig.USER_AGENT, false)
        val library = SignalServiceMessageSender(
            pushSocket,
            object : SignalServiceDataStore {
                override fun get(serviceId: ServiceId): SignalServiceAccountDataStore = store
                override fun aci(): SignalServiceAccountDataStore = store
                override fun pni(): SignalServiceAccountDataStore = store
                override fun isMultiDevice() = true
            },
            SignalConfig.newSessionLock(),
            AttachmentApi(auth, pushSocket), MessageApi(auth, unauth), KeysApi(auth, unauth),
            Optional.empty(), executor, 0L, 0,
            // No fallback to HTTP: it would reach the real Signal.
            { false },
            true, true,
        )
        transport = LibraryTransport(
            credentials, db, store.identityStore,
            config = { SignalConfig.createConfiguration() },
            sender = { library },
            groupManager = { null },
        )

        db.upsertConversation(jid = group, name = "Group", isGroup = true)
        db.updateGroupMeta(group, masterKey, 4)
        db.replaceGroupMembers(group, 4, listOf(SignalGroupMember(me), SignalGroupMember(alice), SignalGroupMember(bob)))
        db.updateGroupTimer(group, 0, 4)
    }

    @After
    fun tearDown() {
        auth.disconnect()
        unauth.disconnect()
        executor.shutdownNow()
        db.close()
        protocolDb.close()
    }

    /** A phone (device 1 of [account]) that Photon already has a session with. */
    private fun phone(keys: IdentityKeyPair, account: String, photon: PhotonProtocolStore): InMemorySignalProtocolStore {
        val phone = InMemorySignalProtocolStore(keys, 456)
        val signed = ECKeyPair.generate()
        val kyber = KEMKeyPair.generate(KEMKeyType.KYBER_1024)
        val signedSignature = keys.privateKey.calculateSignature(signed.publicKey.serialize())
        val kyberSignature = keys.privateKey.calculateSignature(kyber.publicKey.serialize())
        phone.storeSignedPreKey(1, SignedPreKeyRecord(1, sentAt, signed, signedSignature))
        phone.storeKyberPreKey(1, KyberPreKeyRecord(1, sentAt, kyber, kyberSignature))
        SessionBuilder(photon, SignalProtocolAddress(account, 1)).process(
            PreKeyBundle(
                456, 1, PreKeyBundle.NULL_PRE_KEY_ID, null, 1, signed.publicKey,
                signedSignature, keys.publicKey, 1, kyber.publicKey, kyberSignature,
            ),
        )
        return phone
    }

    private fun aci(account: String) = ServiceId.ACI.parseOrNull(account)!!

    private fun dm(account: String) = Recipient.Dm(account, aci(account))

    private fun text(body: String) = OutgoingContent.Message(body, null, timer = ChatTimer(week, 3))

    /** What reached [account]'s phone since the last look, decrypted, in order. */
    private fun received(account: String): List<Content> {
        val cipher = SessionCipher(phones.getValue(account), SignalProtocolAddress(account, 1), SignalProtocolAddress(me, 2))
        val mine = server.messages.filter { it.first == account }
        server.messages.removeAll(mine)
        return mine.map { (_, ciphertext) ->
            Content.ADAPTER.decode(PushTransportDetails().getStrippedPaddingMessageBody(cipher.decrypt(PreKeySignalMessage(ciphertext))))
        }
    }

    /** The one transcript the user's main phone got, and nothing else. */
    private fun transcript() = received(me).single().also { assertNull(it.dataMessage) }.syncMessage!!.sent!!

    @Test
    fun aTextReachesThemOnceAndTheUsersPhoneOnce() {
        transport.send(dm(alice), text("hello"), sentAt)

        assertEquals("hello", received(alice).single().dataMessage!!.body)
        val sent = transcript()
        assertEquals(sentAt, sent.timestamp)
        assertEquals(alice, sent.destinationServiceId)
        assertEquals(aci(alice).toByteString(), sent.destinationServiceIdBinary)
        assertEquals("hello", sent.message!!.body)
        assertEquals(week, sent.message!!.expireTimer)
        assertEquals(3, sent.message!!.expireTimerVersion)
        assertEquals(listOf<Boolean?>(false), sent.unidentifiedStatus.map { it.unidentified })
    }

    @Test
    fun aGroupMessageReachesEachMemberOnceAndTheUsersPhoneOnce() {
        transport.send(Recipient.Group(group, SignalMessageDatabase.GroupMeta(masterKey, 4)), text("hi all"), sentAt)

        assertEquals("hi all", received(alice).single().dataMessage!!.body)
        assertEquals("hi all", received(bob).single().dataMessage!!.body)
        val sent = transcript()
        assertEquals("hi all", sent.message!!.body)
        assertEquals(week, sent.message!!.expireTimer)
        assertNotNull(sent.message!!.groupV2)
        assertNull(sent.destinationServiceId)
    }

    /** As a plain message to the user's own account it showed as received, on the left. */
    @Test
    fun aNoteToSelfIsOnlyATranscript() {
        transport.send(dm(me), text("milk"), sentAt)

        val sent = transcript()
        assertEquals(sentAt, sent.timestamp)
        assertEquals(me, sent.destinationServiceId)
        assertEquals("milk", sent.message!!.body)
        assertEquals(week, sent.message!!.expireTimer)
    }

    @Test
    fun editsAndDeletesReachTheUsersPhoneOnceToo() {
        transport.send(dm(alice), OutgoingContent.Edit(text("fixed"), targetSentTimestamp = sentAt), sentAt + 1)
        assertEquals("fixed", received(alice).single().editMessage!!.dataMessage!!.body)
        assertEquals(sentAt, transcript().editMessage!!.targetSentTimestamp)

        transport.send(dm(me), OutgoingContent.Edit(text("oat milk"), targetSentTimestamp = sentAt), sentAt + 2)
        val edit = transcript().editMessage!!
        assertEquals(sentAt, edit.targetSentTimestamp)
        assertEquals("oat milk", edit.dataMessage!!.body)

        transport.send(dm(alice), OutgoingContent.RemoteDelete(sentAt), sentAt + 3)
        assertEquals(sentAt, received(alice).single().dataMessage!!.delete!!.targetSentTimestamp)
        assertEquals(sentAt, transcript().message!!.delete!!.targetSentTimestamp)

        transport.send(dm(me), OutgoingContent.RemoteDelete(sentAt), sentAt + 4)
        assertEquals(sentAt, transcript().message!!.delete!!.targetSentTimestamp)
    }

    /** Its transcript is the message, so one that doesn't go out is a failed send, not a logged warning. */
    @Test
    fun aNoteToSelfThatDoesntGoOutFails() {
        server.status = 500
        assertFailsWith<IOException> { transport.send(dm(me), text("milk"), sentAt) }
    }

    @Test
    fun aMessageThatDoesntGoOutLeavesNoTranscript() {
        server.status = 500
        assertFailsWith<IOException> { transport.send(dm(alice), text("hello"), sentAt) }
        assertEquals(emptyList(), received(me))
    }

    /** Signal's server, as far as a send goes: it takes messages, and answers with [status]. */
    private class FakeServer : WebSocketConnection {
        /** Each message taken: the account it's for, and its ciphertext. */
        val messages = java.util.concurrent.CopyOnWriteArrayList<Pair<String, ByteArray>>()
        @Volatile var status = 200

        override val name = "fake"
        override fun connect(): Observable<WebSocketConnectionState> = Observable.just(WebSocketConnectionState.CONNECTED)
        override fun isDead() = false
        override fun disconnect() {}
        override fun sendKeepAlive() {}
        override fun readRequestIfAvailable(): Optional<WebSocketRequestMessage> = Optional.empty()
        override fun readRequest(timeoutMillis: Long): WebSocketRequestMessage = throw TimeoutException()
        override fun sendResponse(response: WebSocketResponseMessage) {}

        override fun sendRequest(request: WebSocketRequestMessage, timeoutSeconds: Long): Single<WebsocketResponse> {
            val account = request.path?.takeIf { request.verb == "PUT" && it.startsWith("/v1/messages/") }
                ?.removePrefix("/v1/messages/")?.substringBefore('?')
                ?: return Single.just(response(404, ""))
            if (status == 200) {
                val sent = JSONObject(request.body!!.utf8()).getJSONArray("messages")
                for (i in 0 until sent.length()) {
                    messages += account to Base64.getMimeDecoder().decode(sent.getJSONObject(i).getString("content"))
                }
            }
            return Single.just(response(status, """{"needsSync":true}"""))
        }

        // Its constructors are the library's own.
        private fun response(status: Int, body: String): WebsocketResponse =
            WebsocketResponse::class.java
                .getDeclaredConstructor(Int::class.java, String::class.java, List::class.java, Boolean::class.java)
                .apply { isAccessible = true }
                .newInstance(status, body, emptyList<String>(), false)
    }
}
