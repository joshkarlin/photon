package app.photon.service

import android.util.Log
import app.photon.data.model.BridgeEvent
import app.photon.data.model.BridgeRequest
import app.photon.data.model.GeoPoint
import app.photon.data.model.string
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.Writer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** There's no WhatsApp bridge to answer a request: it isn't running, or stopped before it answered. */
class BridgeStoppedException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Connection to the WhatsApp bridge over its process's stdin/stdout: one JSON
 * envelope per line each way (the bridge logs to stderr). Only Photon holds
 * these pipes — the localhost WebSocket this replaced was open to every app
 * on the device. Responses are matched to requests by id; everything else the
 * bridge sends is an event.
 */
class BridgeClient(private val bridge: GoBridge) {
    private val json = Json { ignoreUnknownKeys = true }

    // UI subscribers are best effort: under a burst (history sync) the oldest
    // undelivered events go, and the repositories' fallback re-query covers a
    // missed refresh. Anything that must not be missed uses subscribeLossless.
    private val _events = MutableSharedFlow<BridgeEvent>(
        extraBufferCapacity = 256,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val events: SharedFlow<BridgeEvent> = _events

    private val lossless = CopyOnWriteArrayList<Pair<Set<String>, Channel<BridgeEvent>>>()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected

    /** WhatsApp connection state: "connecting", "connected", "disconnected", "logged_out" */
    private val _whatsappState = MutableStateFlow("disconnected")
    val whatsappState: StateFlow<String> = _whatsappState

    private val pendingRequests = ConcurrentHashMap<String, CompletableDeferred<BridgeEvent>>()

    // Serializes starting and stopping the bridge.
    private val lifecycle = Mutex()

    // The bridge being read from, if any. Only it is written to, and only its
    // lines count: a stopped bridge's reader can still be draining its last
    // output. It changes under writeLock together with isConnected, so a
    // stale reader winding down can't undo a newer attach.
    private class Attachment(val stdin: Writer)
    private val writeLock = Any()
    @Volatile private var attached: Attachment? = null

    /** Start the bridge if it isn't running and attach to it. */
    suspend fun connect() = withContext(Dispatchers.IO) {
        lifecycle.withLock { connectLocked() }
    }

    private suspend fun connectLocked() {
        if (attached != null && bridge.isRunning()) return
        // Whatever is left of the last bridge goes first: two must never
        // share the WhatsApp session.
        stopLocked()
        val process = bridge.start() ?: return
        attach(process.inputStream, process.outputStream)
    }

    /**
     * Stop the bridge and wait for it to exit (a few seconds at most);
     * nothing restarts it until [connect].
     */
    suspend fun disconnect() = withContext(Dispatchers.IO) {
        lifecycle.withLock { stopLocked() }
    }

    private fun stopLocked() {
        attached?.let(::detach)
        bridge.stop()
    }

    /**
     * Stop the bridge, run [block] (e.g. wipe its files), then start it again.
     * Nothing can restart the bridge in between. Runs on the IO dispatcher:
     * stopping waits for the old bridge to exit.
     */
    suspend fun whileStopped(block: suspend () -> Unit) = withContext(Dispatchers.IO) {
        lifecycle.withLock {
            stopLocked()
            try {
                block()
            } finally {
                connectLocked()
            }
        }
    }

    /**
     * Read events and responses from [stdout] and write requests to [stdin],
     * until stdout ends (the process exited) or the bridge is stopped. One
     * bridge at a time. Internal for tests.
     */
    internal fun attach(stdout: InputStream, stdin: OutputStream) {
        val attachment = Attachment(stdin.bufferedWriter(Charsets.UTF_8))
        synchronized(writeLock) {
            check(attached == null) { "already attached to a WhatsApp bridge" }
            attached = attachment
            _isConnected.value = true
        }
        thread(isDaemon = true, name = "gobridge-stdout") {
            try {
                stdout.bufferedReader(Charsets.UTF_8).forEachLine { onLine(attachment, it) }
            } catch (_: IOException) {
                // Pipe closed under us: the process died or was stopped.
            }
            Log.w("BridgeClient", "WhatsApp bridge output ended")
            detach(attachment)
        }
    }

    /** Stop reading [from] and fail its pending requests, unless it's already gone. */
    private fun detach(from: Attachment) {
        synchronized(writeLock) {
            if (attached !== from) return
            attached = null
            _isConnected.value = false
            // The bridge reports the real state again once it's back.
            _whatsappState.value = "connecting"
            val failure = BridgeStoppedException("WhatsApp bridge stopped")
            pendingRequests.values.forEach { it.completeExceptionally(failure) }
            pendingRequests.clear()
        }
    }

    private fun onLine(from: Attachment, line: String) {
        if (attached !== from) return
        val event = try {
            json.decodeFromString<BridgeEvent>(line)
        } catch (e: Exception) {
            Log.w("BridgeClient", "Unparseable bridge line (${line.length} chars)", e)
            return
        }
        if (event.type == "connection_state") {
            synchronized(writeLock) {
                if (attached !== from) return
                val state = event.string("state") ?: "disconnected"
                if (state != _whatsappState.value) {
                    val reason = event.string("reason").orEmpty()
                    Log.i("BridgeClient", "WhatsApp is $state${if (reason.isEmpty()) "" else " ($reason)"}")
                }
                _whatsappState.value = state
            }
        }
        if (event.type == "voice_audio") {
            // 16 a second during a call: straight to the speaker, never through
            // the event flows, whose buffers would drop other events for them.
            voiceAudio?.invoke(event)
            return
        }
        val id = event.id
        if (id != null && pendingRequests.remove(id)?.complete(event) == true) return
        _events.tryEmit(event)
        for ((types, channel) in lossless) {
            if (event.type in types) channel.trySend(event)
        }
    }

    /**
     * Every event of [types] from now on, across bridge restarts, with none
     * dropped however slowly it's consumed. Cancelling the channel unsubscribes.
     */
    fun subscribeLossless(types: Set<String>): ReceiveChannel<BridgeEvent> {
        val channel = Channel<BridgeEvent>(Channel.UNLIMITED)
        val entry = types to channel
        lossless += entry
        channel.invokeOnClose { lossless.remove(entry) }
        return channel
    }

    /**
     * Ask the bridge for [type] and wait for its answer, up to [timeoutMs]:
     * longer than the bridge's own limit for the request, so the bridge has
     * marked a failed send before this gives up.
     */
    suspend fun request(
        type: String,
        payload: JsonObject = buildJsonObject {},
        timeoutMs: Long = REQUEST_TIMEOUT_MS,
    ): BridgeEvent {
        val id = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<BridgeEvent>()
        pendingRequests[id] = deferred
        try {
            val line = json.encodeToString(BridgeRequest(id, type, payload))
            withContext(Dispatchers.IO) { send(line) }
            return try {
                withTimeout(timeoutMs) { deferred.await() }
            } catch (e: TimeoutCancellationException) {
                Log.w("BridgeClient", "The bridge didn't answer $type within ${timeoutMs / 1000}s")
                throw e
            }
        } finally {
            pendingRequests.remove(id)
        }
    }

    private fun send(line: String) {
        synchronized(writeLock) {
            val w = attached?.stdin ?: throw BridgeStoppedException("WhatsApp bridge not running")
            try {
                w.write(line)
                w.write("\n")
                w.flush()
            } catch (e: IOException) {
                throw BridgeStoppedException("WhatsApp bridge stopped", e)
            }
        }
    }

    /**
     * Tell the bridge that Android's default network changed, so it replaces
     * a socket made on the old one. Unlike [reconnectWhatsApp] it leaves a
     * paused reconnect (a replaced stream, a ban) alone.
     */
    suspend fun networkChanged(): BridgeEvent = request("network_changed")

    /** Tell the bridge whether Photon is on screen, which is when the user shows as online. */
    suspend fun setPresence(available: Boolean): BridgeEvent =
        request("set_presence", buildJsonObject { put("available", available) })

    /** Ask the Go bridge to repair the WhatsApp socket/session connection. */
    suspend fun reconnectWhatsApp(): BridgeEvent {
        if (!_isConnected.value) {
            connect()
            withTimeout(5_000) { isConnected.first { it } }
        }
        return request("reconnect")
    }

    // Convenience methods for common requests

    // A send's messageId is the id to send it under (Outbox).
    suspend fun sendMessage(jid: String, text: String, replyToId: String? = null, messageId: String? = null): BridgeEvent {
        return request("send_message", buildJsonObject {
            put("jid", jid)
            if (messageId != null) put("message_id", messageId)
            put("text", text)
            if (replyToId != null) put("reply_to_id", replyToId)
        })
    }

    suspend fun retryMessage(messageId: String): BridgeEvent {
        // A retried photo or file is uploaded again.
        return request("retry_message", buildJsonObject {
            put("message_id", messageId)
        }, MEDIA_REQUEST_TIMEOUT_MS)
    }

    suspend fun deleteMessage(jid: String, messageId: String, forEveryone: Boolean): BridgeEvent {
        return request("delete_message", buildJsonObject {
            put("jid", jid)
            put("message_id", messageId)
            put("for_everyone", forEveryone)
        })
    }

    suspend fun resolveParticipants(jid: String): BridgeEvent {
        return request("resolve_participants", buildJsonObject {
            put("jid", jid)
        })
    }

    suspend fun sendReaction(jid: String, messageId: String, senderJid: String, emoji: String): BridgeEvent {
        return request("send_reaction", buildJsonObject {
            put("jid", jid)
            put("message_id", messageId)
            put("sender_jid", senderJid)
            put("emoji", emoji)
        })
    }

    /** Replace the text of a message of the user's, recent enough for WhatsApp to take it. */
    suspend fun editMessage(jid: String, messageId: String, text: String): BridgeEvent =
        request("edit_message", buildJsonObject {
            put("jid", jid)
            put("message_id", messageId)
            put("new_text", text)
        })

    /** Vote on a poll for the options at [choices], in place of any earlier vote; none withdraws it. */
    suspend fun votePoll(jid: String, messageId: String, choices: List<Int>): BridgeEvent =
        request("vote_poll", buildJsonObject {
            put("jid", jid)
            put("message_id", messageId)
            put("choices", kotlinx.serialization.json.JsonArray(choices.map { kotlinx.serialization.json.JsonPrimitive(it) }))
        })

    suspend fun markRead(jid: String, messageIds: List<String>): BridgeEvent {
        return request("mark_read", buildJsonObject {
            put("jid", jid)
            put("message_ids", kotlinx.serialization.json.JsonArray(
                messageIds.map { kotlinx.serialization.json.JsonPrimitive(it) }
            ))
        })
    }

    /**
     * Send the staged file [filePath]. [fileName] is the name the user's
     * file had: a document goes out under it, other media ignore it.
     */
    suspend fun sendMedia(
        jid: String,
        filePath: String,
        mimeType: String,
        caption: String?,
        replyToId: String?,
        fileName: String? = null,
        messageId: String? = null,
    ): BridgeEvent {
        return request("send_media", buildJsonObject {
            put("jid", jid)
            if (messageId != null) put("message_id", messageId)
            put("file_path", filePath)
            put("mime_type", mimeType)
            if (caption != null) put("caption", caption)
            if (replyToId != null) put("reply_to_id", replyToId)
            if (fileName != null) put("file_name", fileName)
        }, MEDIA_REQUEST_TIMEOUT_MS)
    }

    /** The favourite stickers whose images are here: `stickers` of `{id, path}`, and `loading`. */
    suspend fun favouriteStickers(): BridgeEvent = request("favourite_stickers")

    /** Send the favourite sticker [stickerId]. */
    suspend fun sendSticker(jid: String, stickerId: String, replyToId: String?, messageId: String? = null): BridgeEvent =
        request("send_sticker", buildJsonObject {
            put("jid", jid)
            if (messageId != null) put("message_id", messageId)
            put("sticker_id", stickerId)
            if (replyToId != null) put("reply_to_id", replyToId)
        }, MEDIA_REQUEST_TIMEOUT_MS)

    /** Share a point as a pin. */
    suspend fun sendLocation(jid: String, point: GeoPoint, replyToId: String?, messageId: String? = null): BridgeEvent =
        request("send_location", buildJsonObject {
            put("jid", jid)
            if (messageId != null) put("message_id", messageId)
            put("latitude", point.latitude)
            put("longitude", point.longitude)
            if (replyToId != null) put("reply_to_id", replyToId)
        })

    suspend fun downloadMedia(messageId: String): BridgeEvent {
        return request("download_media", buildJsonObject {
            put("message_id", messageId)
        })
    }

    /**
     * Whether each of [phones] (international format) is on WhatsApp, and the
     * chat to open: `results`, one `{phone, jid, on_whatsapp, existing}` per
     * number. A number with a chat is answered from the bridge's database;
     * asking about the rest needs WhatsApp connected, else the response is
     * the error "WhatsApp disconnected".
     */
    suspend fun checkOnWhatsApp(phones: List<String>): BridgeEvent {
        return request("check_on_whatsapp", buildJsonObject {
            put("phones", kotlinx.serialization.json.JsonArray(
                phones.map { kotlinx.serialization.json.JsonPrimitive(it) }
            ))
        })
    }

    /** A group's members, fetched from WhatsApp: `members` of {jid, name, admin, me}. */
    suspend fun groupMembers(jid: String): BridgeEvent {
        return request("group_members", buildJsonObject { put("jid", jid) })
    }

    suspend fun requestPairingCode(phone: String): BridgeEvent {
        return request("get_pairing_code", buildJsonObject {
            put("phone", phone)
        })
    }

    suspend fun requestQr(): BridgeEvent {
        return request("get_qr")
    }

    /** Receives each voice_audio event (a call's incoming audio), on the reader thread. */
    @Volatile var voiceAudio: ((BridgeEvent) -> Unit)? = null

    /**
     * One frame of mic audio for [callId] ([pcmBase64]: 60 ms of 16 kHz mono
     * s16le). Unanswered and in order; dropped if the bridge isn't running.
     */
    fun sendVoiceMic(callId: String, pcmBase64: String) {
        val line = json.encodeToString(
            BridgeRequest(
                "", "voice_mic",
                buildJsonObject {
                    put("call_id", callId)
                    put("pcm", pcmBase64)
                },
            ),
        )
        try {
            send(line)
        } catch (_: BridgeStoppedException) {
        } catch (_: IOException) {
        }
    }

    suspend fun voiceRequest(type: String, callId: String): BridgeEvent =
        request(type, buildJsonObject { put("call_id", callId) })

    suspend fun placeVoiceCall(jid: String): BridgeEvent =
        request("voice_call", buildJsonObject { put("jid", jid) })
}

// The bridge gives a text send 25s and a media upload and send 3 minutes
// (gobridge/connection.go); each wait here is a little longer.
private const val REQUEST_TIMEOUT_MS = 30_000L
private const val MEDIA_REQUEST_TIMEOUT_MS = 200_000L
