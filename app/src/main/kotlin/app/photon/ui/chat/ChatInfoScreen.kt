package app.photon.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.photon.chat.ChatBackend
import app.photon.chat.ChatBackendException
import app.photon.chat.GroupMember
import app.photon.data.model.Conversation
import app.photon.data.model.Platform
import app.photon.data.model.formatTimerDuration
import app.photon.data.names.DisplayNames
import app.photon.data.names.LocalContacts
import app.photon.service.Sessions
import app.photon.service.isSignalPerson
import app.photon.ui.call.PhoneDialer
import app.photon.ui.shared.components.MenuRow
import app.photon.ui.shared.components.MenuScreen
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A chat's info page, opened from its title: for a person, what can be done
 * with them (call, call by phone, their contact); for a group, its members,
 * each opening their own page. [member] marks a person's page opened from a
 * group, which also offers Message. [name] titles a person known only
 * from the group.
 *
 * Muting and the timer only show, in the top bar: Photon follows the
 * phone's settings and never sets them.
 */
@Composable
fun ChatInfoScreen(
    platform: Platform,
    jid: String,
    name: String?,
    member: Boolean,
    onMessage: (Platform, String) -> Unit,
    onCall: (jid: String) -> Unit,
    onMember: (jid: String, name: String) -> Unit,
    onContact: (phone: String, name: String) -> Unit,
    onBack: () -> Unit,
) {
    val backend = Sessions.backend(platform) ?: return
    ChatInfoScreen(backend, jid, name, member, onMessage, onCall, onMember, onContact, onBack)
}

@Composable
internal fun ChatInfoScreen(
    backend: ChatBackend,
    jid: String,
    name: String?,
    member: Boolean,
    onMessage: (Platform, String) -> Unit,
    onCall: (jid: String) -> Unit,
    onMember: (jid: String, name: String) -> Unit,
    onContact: (phone: String, name: String) -> Unit,
    onBack: () -> Unit,
) {
    val platform = backend.platform
    val conversations by backend.conversations.collectAsState()
    val conversation = conversations?.firstOrNull { it.jid == jid } ?: remember(backend, jid) { backend.conversation(jid) }
    val isGroup = conversation?.isGroup ?: jid.endsWith("@g.us")
    if (isGroup) {
        GroupInfo(backend, jid, conversation, onMember, onBack)
    } else {
        val title = name ?: if (conversation == null) {
            remember(backend, jid) { backend.newChatTitle(jid) }
        } else {
            DisplayNames.title(jid, conversation.name, isGroup = false, platform)
        }
        PersonInfo(backend, jid, title, conversation, member, onMessage, onCall, onContact, onBack)
    }
}

@Composable
private fun PersonInfo(
    backend: ChatBackend,
    jid: String,
    title: String,
    conversation: Conversation?,
    member: Boolean,
    onMessage: (Platform, String) -> Unit,
    onCall: (String) -> Unit,
    onContact: (String, String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val phone = remember(backend, jid) { if (backend.mayHaveContactPhone(jid)) backend.contactPhone(jid) else null }
    // Null until looked up, so the row doesn't change its label on arrival.
    val saved by produceState<Boolean?>(null, phone) {
        value = phone?.let { withContext(Dispatchers.IO) { LocalContacts.get(context).nameFor(it) != null } }
    }
    MenuScreen(title, onBack, subtitle = infoLine(conversation, members = null)) {
        if (member) MenuRow("Message", onClick = { onMessage(backend.platform, jid) })
        if (canCall(backend, jid)) MenuRow("Call", callValue(backend.platform), onClick = { onCall(jid) })
        if (phone != null) {
            MenuRow("Call by Phone", DisplayNames.number(phone), onClick = { PhoneDialer.dial(context, phone) })
            if (backend.capabilities.contactEditing) {
                saved?.let { isSaved ->
                    MenuRow(if (isSaved) "Edit Contact" else "Add Contact", onClick = { onContact(phone, title) })
                }
            }
        }
    }
}

@Composable
private fun GroupInfo(
    backend: ChatBackend,
    jid: String,
    conversation: Conversation?,
    onMember: (String, String) -> Unit,
    onBack: () -> Unit,
) {
    val title = DisplayNames.title(jid, conversation?.name, isGroup = true, backend.platform)
    val members by produceState<List<GroupMember>?>(null, backend, jid) {
        value = try {
            listedMembers(backend.groupMembers(jid))
        } catch (_: ChatBackendException) {
            emptyList()
        }
    }
    MenuScreen(title, onBack, subtitle = infoLine(conversation, members?.size)) {
        val list = members ?: return@MenuScreen
        if (list.isEmpty()) {
            LightText("no members found", variant = LightTextVariant.Copy, lighten = true)
            return@MenuScreen
        }
        for (m in list) {
            MenuRow(
                label = m.name,
                value = if (m.admin) "admin" else null,
                enabled = !m.isMe,
                onClick = { onMember(m.jid, m.name) },
            )
        }
    }
}

/** Whether Photon can call [jid] on its platform: a person, where calls are supported. */
internal fun canCall(backend: ChatBackend, jid: String): Boolean =
    backend.capabilities.voiceCalls &&
        (jid.endsWith("@s.whatsapp.net") || jid.endsWith("@lid") || isSignalPerson(jid))

private fun callValue(platform: Platform) = "${platform.label} voice"

/**
 * The line under an info page's title, in lower case as LightOS writes
 * states: "6 members · muted · disappearing 1 week". Null when there's nothing.
 */
internal fun infoLine(conversation: Conversation?, members: Int?): String? = listOfNotNull(
    members?.let { if (it == 1) "1 member" else "$it members" },
    "muted".takeIf { conversation?.isMuted == true },
    conversation?.disappearingSeconds?.takeIf { it > 0 }?.let { "disappearing ${formatTimerDuration(it)}" },
).joinToString(" · ").ifEmpty { null }

/** Members as the group page lists them: by name, the user last. */
internal fun listedMembers(members: List<GroupMember>): List<GroupMember> =
    members.sortedWith(compareBy<GroupMember> { it.isMe }.thenBy { it.name.lowercase() })
