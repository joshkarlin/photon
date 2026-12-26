package app.photon.service

import app.photon.data.model.string
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.BufferedWriter
import java.io.IOException
import java.nio.channels.Channels
import java.nio.channels.Pipe
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** BridgeClient against a fake bridge on a pair of pipes. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class BridgeClientTest {
    private lateinit var client: BridgeClient
    private lateinit var bridgeOut: BufferedWriter      // what the "bridge" prints
    private lateinit var bridgeIn: java.io.BufferedReader // what the client sent

    @Before
    fun setUp() {
        client = BridgeClient(GoBridge({ null }))
        val toClient = Pipe.open()
        val toBridge = Pipe.open()
        bridgeOut = Channels.newOutputStream(toClient.sink()).bufferedWriter()
        bridgeIn = Channels.newInputStream(toBridge.source()).bufferedReader()
        client.attach(Channels.newInputStream(toClient.source()), Channels.newOutputStream(toBridge.sink()))
    }

    @After
    fun tearDown() {
        try { bridgeOut.close() } catch (_: IOException) {}
    }

    private fun bridgePrints(line: String) {
        synchronized(bridgeOut) {
            bridgeOut.write(line)
            bridgeOut.write("\n")
            bridgeOut.flush()
        }
    }

    @Test
    fun requestGetsTheResponseWithItsId() = runBlocking {
        // Answer each request line with its id, echoing the type.
        thread(isDaemon = true) {
            bridgeIn.forEachLine { line ->
                val req = Json.parseToJsonElement(line).jsonObject
                val id = req["id"]!!.jsonPrimitive.content
                val type = req["type"]!!.jsonPrimitive.content
                bridgePrints("""{"id":"$id","type":"${type}_response","payload":{"echo":"$type"}}""")
            }
        }
        val responses = List(20) { i -> async { client.request("ping_$i") } }.map { it.await() }
        responses.forEachIndexed { i, resp -> assertEquals("ping_$i", resp.string("echo")) }
    }

    @Test
    fun checkOnWhatsAppAsksAboutThePhones() = runBlocking {
        val response = async { client.checkOnWhatsApp(listOf("+447700900123", "+447700900999")) }
        val request = Json.parseToJsonElement(withContext(Dispatchers.IO) { bridgeIn.readLine() }).jsonObject
        assertEquals("check_on_whatsapp", request["type"]!!.jsonPrimitive.content)
        assertEquals("""{"phones":["+447700900123","+447700900999"]}""", request["payload"].toString())
        val id = request["id"]!!.jsonPrimitive.content
        bridgePrints("""{"id":"$id","type":"check_on_whatsapp_response","payload":{"results":[]}}""")
        assertEquals("[]", withTimeout(5_000) { response.await() }.payload["results"].toString())
    }

    /** The staged copy's path, and the name the user's file had for a document to go out under. */
    @Test
    fun sendMediaCarriesTheFilesOwnName() = runBlocking {
        suspend fun sent(fileName: String?): String {
            val response = async { client.sendMedia("a@s.whatsapp.net", "/files/send_media_1.pdf", "application/pdf", null, null, fileName) }
            val request = Json.parseToJsonElement(withContext(Dispatchers.IO) { bridgeIn.readLine() }).jsonObject
            assertEquals("send_media", request["type"]!!.jsonPrimitive.content)
            val id = request["id"]!!.jsonPrimitive.content
            bridgePrints("""{"id":"$id","type":"send_media_response","payload":{"message_id":"m1","timestamp":1}}""")
            withTimeout(5_000) { response.await() }
            return request["payload"].toString()
        }

        assertEquals(
            """{"jid":"a@s.whatsapp.net","file_path":"/files/send_media_1.pdf","mime_type":"application/pdf","file_name":"Q1 report.pdf"}""",
            sent("Q1 report.pdf"),
        )
        assertEquals(
            """{"jid":"a@s.whatsapp.net","file_path":"/files/send_media_1.pdf","mime_type":"application/pdf"}""",
            sent(null),
        )
    }

    @Test
    fun losslessSubscribersGetEveryEventOfTheirTypes() = runBlocking {
        val channel = client.subscribeLossless(setOf("new_message"))
        thread {
            repeat(1_000) { i ->
                bridgePrints("""{"type":"typing","payload":{}}""")
                bridgePrints("""{"type":"new_message","payload":{"message_id":"m$i"}}""")
            }
        }
        // Nobody reads the UI flow and this consumer is slow to start, yet
        // nothing is dropped.
        val ids = withTimeout(10_000) { List(1_000) { channel.receive().string("message_id") } }
        assertEquals(List(1_000) { "m$it" }, ids)
    }

    @Test
    fun connectionStateIsTracked() = runBlocking {
        bridgePrints("""{"type":"connection_state","payload":{"state":"connected"}}""")
        withTimeout(5_000) { client.whatsappState.first { it == "connected" } }
        Unit
    }

    @Test
    fun bridgeExitFailsPendingRequestsAndDisconnects() = runBlocking {
        assertTrue(client.isConnected.value)
        val pending = async(Dispatchers.IO) { runCatching { client.request("send_message") } }
        withContext(Dispatchers.IO) { bridgeIn.readLine() } // the request went out...
        bridgeOut.close() // ...and the bridge dies before answering

        val result = withTimeout(5_000) { pending.await() }
        assertTrue(result.exceptionOrNull() is IOException, "pending request failed with ${result.exceptionOrNull()}")
        withTimeout(5_000) { client.isConnected.first { !it } }
        assertFalse(client.isConnected.value)
        assertEquals("connecting", client.whatsappState.value)
        assertFailsWith<BridgeStoppedException> { client.request("send_message") }
        Unit
    }

    @Test
    fun callAudioSkipsTheEventFlowsAndReachesTheSpeaker() = runBlocking {
        val heard = kotlinx.coroutines.CompletableDeferred<String>()
        client.voiceAudio = { heard.complete(it.string("pcm") ?: "") }
        val next = async { withTimeout(3_000) { client.events.first() } }
        kotlinx.coroutines.yield()
        bridgePrints("""{"type":"voice_audio","payload":{"call_id":"C1","pcm":"AAAA"}}""")
        bridgePrints("""{"type":"names_changed","payload":{}}""")
        assertEquals("AAAA", withTimeout(3_000) { heard.await() })
        assertEquals("names_changed", next.await().type)
    }

    @Test
    fun micAudioGoesOutAsAnUnansweredVoiceMicLine() = runBlocking {
        client.sendVoiceMic("C1", "UFVN")
        val line = Json.parseToJsonElement(withContext(Dispatchers.IO) { bridgeIn.readLine() }).jsonObject
        assertEquals("voice_mic", line["type"]!!.jsonPrimitive.content)
        assertEquals("""{"call_id":"C1","pcm":"UFVN"}""", line["payload"].toString())
    }
}
