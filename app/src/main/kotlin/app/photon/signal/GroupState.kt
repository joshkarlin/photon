package app.photon.signal

import app.photon.signal.db.SignalGroupMember
import app.photon.signal.db.SignalMessageDatabase
import app.photon.signal.db.replaceGroupMembers
import app.photon.signal.db.updateGroupTimer
import app.photon.signal.db.upsertConversation
import org.signal.core.models.ServiceId
import org.signal.storageservice.storage.protos.groups.Member
import org.signal.storageservice.storage.protos.groups.local.DecryptedGroup

/**
 * The members a decrypted group state lists, by ACI, with whether each is
 * an admin. The aciBytes field is libsignal's binary ServiceId format; a
 * member that doesn't parse as an ACI is left out.
 */
internal fun groupStateMembers(group: DecryptedGroup): List<SignalGroupMember> =
    group.members.mapNotNull { m ->
        val aci = try {
            ServiceId.parseOrNull(m.aciBytes.toByteArray()) as? ServiceId.ACI
        } catch (_: Exception) {
            null
        } ?: return@mapNotNull null
        SignalGroupMember(aci.toString(), admin = m.role == Member.Role.ADMINISTRATOR)
    }

/**
 * Store what a fetched group state says: its title, its members (replacing
 * the stored ones, so anyone who left or was removed goes) and its
 * disappearing-messages timer, all read at the state's revision. A state
 * older than the one stored changes neither members nor timer. Every group
 * fetch comes through here, from the receiver or before a send, so members
 * and timer are always read together. Returns the members it listed.
 */
internal fun SignalMessageDatabase.applyGroupState(conversationJid: String, group: DecryptedGroup): List<SignalGroupMember> {
    val title = group.title.takeIf { it.isNotBlank() }
    upsertConversation(jid = conversationJid, name = title, isGroup = true)
    val members = groupStateMembers(group)
    // Members first: the timer's write moves timer_revision, which guards both.
    replaceGroupMembers(conversationJid, group.revision, members)
    // The group's disappearing-messages timer: the only source Signal uses
    // for a group (it ignores the timer on group messages).
    updateGroupTimer(conversationJid, group.disappearingMessagesTimer?.duration ?: 0, group.revision)
    return members
}
