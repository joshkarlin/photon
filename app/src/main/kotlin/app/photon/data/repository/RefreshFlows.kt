package app.photon.data.repository

import android.util.Log
import app.photon.data.model.Conversation
import app.photon.data.model.Message
import app.photon.data.model.MessageStatus
import app.photon.data.model.Poll
import app.photon.data.model.Reaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn

/**
 * Event-driven DB-refresh flows shared by ChatRepository (WhatsApp) and
 * SignalRepository. A re-query runs on each change signal — conflated, so a
 * burst of events (history sync) collapses into one read — plus a slow
 * fallback tick so a missed event means a briefly-stale list rather than a
 * permanently-stale one. Everything stops
 * a few seconds after the last subscriber leaves.
 */
private const val FALLBACK_REFRESH_MS = 45_000L

private fun triggers(changes: Flow<Unit>): Flow<Unit> = merge(
    changes,
    flow { while (true) { emit(Unit); delay(FALLBACK_REFRESH_MS) } },
).conflate()

/**
 * Hot chat-list flow. The value survives navigation so screens never see a
 * transient null after first load.
 *
 * Resilience rules, learned the hard way:
 *  - Exceptions are swallowed (the SQLite file can be briefly inaccessible
 *    during FBE unlock after the screen turns on); the flow re-emits the last
 *    good value and retries on the next trigger.
 *  - An empty read when we previously had data is suspicious — a legit Unlink
 *    looks the same as a transient WAL-checkpoint/FBE glitch, so it's
 *    re-checked for a few seconds before the empty is believed.
 */
fun conversationsFlow(
    scope: CoroutineScope,
    tag: String,
    changes: Flow<Unit>,
    load: () -> List<Conversation>,
): StateFlow<List<Conversation>?> = flow<List<Conversation>?> {
    var last: List<Conversation>? = null
    var consecutiveErrors = 0
    triggers(changes).collect {
        try {
            var current = load()
            if (consecutiveErrors > 0) {
                Log.i(tag, "DB recovered after $consecutiveErrors errors; got ${current.size} convs")
                consecutiveErrors = 0
            }
            if (current.isEmpty() && !last.isNullOrEmpty()) {
                for (attempt in 1..4) {
                    Log.w(tag, "Suspect-empty re-check #$attempt (last had ${last!!.size})")
                    delay(1_000)
                    current = load()
                    if (current.isNotEmpty()) break
                }
            }
            last = current
            emit(current)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            consecutiveErrors++
            if (consecutiveErrors == 1 || consecutiveErrors % 20 == 0) {
                Log.w(tag, "DB read error #$consecutiveErrors (last had ${last?.size} convs): ${e.message}")
            }
            last?.let { emit(it) }
        }
    }
}.flowOn(Dispatchers.IO)
    .distinctUntilChanged()
    .stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

/**
 * Per-conversation message flow with reaction, poll and reply-preview enrichment.
 * Quoted messages are looked up afresh on every refresh (once per quoted
 * message), because they change: an edit rewrites one, and a delete or an
 * expiry must take its text out of the quotes that show it.
 */
fun messagesFlow(
    changes: Flow<Unit>,
    load: () -> List<Message>,
    loadReactions: (List<String>) -> Map<String, List<Reaction>>,
    lookupReply: (String) -> Message?,
    loadPolls: (List<String>) -> Map<String, Poll> = { emptyMap() },
    tag: String = "RefreshFlows",
): Flow<List<Message>> = flow {
    var consecutiveErrors = 0
    triggers(changes).collect {
        val enriched = try {
            val messages = load()
            val reactions = loadReactions(messages.map { it.id })
            val polls = loadPolls(messages.filter { it.contentType == "text" && it.status != MessageStatus.DELETED }.map { it.id })
            val quoted = HashMap<String, Message?>()
            messages.map { msg ->
                msg.copy(
                    reactions = reactions[msg.id] ?: emptyList(),
                    poll = polls[msg.id],
                    replyToPreview = msg.replyToId?.let { key -> quoted.getOrPut(key) { lookupReply(key) } },
                )
            }.also { consecutiveErrors = 0 }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A transient read error: keep what's shown and retry on the next trigger.
            consecutiveErrors++
            if (consecutiveErrors == 1 || consecutiveErrors % 20 == 0) {
                Log.w(tag, "Message read error #$consecutiveErrors: ${e.message}")
            }
            null
        }
        if (enriched != null) emit(enriched)
    }
}.flowOn(Dispatchers.IO).distinctUntilChanged()
