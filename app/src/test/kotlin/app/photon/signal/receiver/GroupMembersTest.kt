package app.photon.signal.receiver

import app.photon.signal.db.SignalGroupMember
import app.photon.signal.db.getGroupMembers
import app.photon.signal.db.getGroupPeople
import app.photon.signal.db.groupStateCurrent
import app.photon.signal.db.updateGroupMeta
import app.photon.signal.db.upsertConversation
import app.photon.signal.groupStateMembers
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.signal.storageservice.storage.protos.groups.Member
import org.signal.storageservice.storage.protos.groups.local.DecryptedGroup
import org.signal.storageservice.storage.protos.groups.local.DecryptedMember
import org.whispersystems.signalservice.internal.push.DataMessage
import org.whispersystems.signalservice.internal.push.GroupContextV2
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A group's members come from its fetched state: who left goes, admins are
 * marked, and someone who only wrote in it is named but never a member.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class GroupMembersTest {
    private val local = "00000000-0000-4000-8000-00000000000a"
    private val alice = "00000000-0000-4000-8000-00000000a11c"
    private val bob = "00000000-0000-4000-8000-000000000b0b"
    private val masterKey = ByteArray(32) { 7 }
    private lateinit var fx: ReceiverFixture
    private lateinit var h: Handlers
    private lateinit var group: String

    @Before
    fun setUp() {
        fx = ReceiverFixture(local)
        h = Handlers(fx)
        group = app.photon.signal.SignalGroupV2Manager.jidFromMasterKey(masterKey)
        fx.db.upsertConversation(jid = group, name = "Climbing", isGroup = true)
        fx.db.updateGroupMeta(group, masterKey, 1)
    }

    @After
    fun tearDown() = fx.close()

    private fun member(aci: String, role: Member.Role = Member.Role.DEFAULT) = DecryptedMember(
        aciBytes = UUID.fromString(aci).let {
            ByteBuffer.allocate(16).putLong(it.mostSignificantBits).putLong(it.leastSignificantBits).array()
        }.toByteString(),
        role = role,
    )

    @Test
    fun theStateGivesMembersAndAdmins() {
        val state = DecryptedGroup(
            title = "Climbing", revision = 1,
            members = listOf(member(local), member(alice, Member.Role.ADMINISTRATOR), member(bob)),
        )
        assertEquals(
            listOf(SignalGroupMember(local), SignalGroupMember(alice, admin = true), SignalGroupMember(bob)),
            groupStateMembers(state),
        )

        fx.groupMetadata.applyGroupState(group, state)

        assertEquals(
            setOf(SignalGroupMember(local), SignalGroupMember(alice, true), SignalGroupMember(bob)),
            fx.db.getGroupMembers(group).toSet(),
        )
        assertTrue(fx.db.groupStateCurrent(group))
    }

    @Test
    fun someoneRemovedIsNoLongerAMemberButKeepsTheirName() {
        fx.groupMetadata.applyGroupState(
            group, DecryptedGroup(title = "Climbing", revision = 1, members = listOf(member(local), member(alice), member(bob))),
        )
        receiveFrom(bob, "bye all", revision = 1)

        fx.groupMetadata.applyGroupState(
            group, DecryptedGroup(title = "Climbing", revision = 2, members = listOf(member(local), member(alice))),
        )

        assertEquals(setOf(local, alice), fx.db.getGroupMembers(group).map { it.aci }.toSet())
        assertTrue(bob in fx.db.getGroupPeople(group).map { it.first }, "their messages still name them")
    }

    @Test
    fun aSenderIsNotStoredAsAMember() {
        fx.groupMetadata.applyGroupState(
            group, DecryptedGroup(title = "Climbing", revision = 1, members = listOf(member(local), member(alice))),
        )
        receiveFrom(bob, "hi", revision = 1)
        assertEquals(setOf(local, alice), fx.db.getGroupMembers(group).map { it.aci }.toSet())
    }

    private fun receiveFrom(sender: String, body: String, revision: Int) = h.data.processDataMessage(
        DataMessage(
            body = body, timestamp = System.currentTimeMillis(),
            groupV2 = GroupContextV2(masterKey = masterKey.toByteString(), revision = revision),
        ),
        h.from(sender),
    )
}
