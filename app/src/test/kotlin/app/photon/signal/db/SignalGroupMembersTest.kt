package app.photon.signal.db

import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A group's members follow its state: replaced on each read, with their roles. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class SignalGroupMembersTest {

    private val group = "Z3JvdXAtaWQ="
    private val alice = "00000000-0000-4000-8000-00000000a11c"
    private val bob = "00000000-0000-4000-8000-000000000b0b"
    private val carol = "00000000-0000-4000-8000-0000000c0001"
    private val masterKey = ByteArray(32) { 3 }

    private lateinit var db: SignalMessageDatabase

    @Before
    fun setUp() {
        db = SignalMessageDatabase(ApplicationProvider.getApplicationContext())
        db.upsertConversation(jid = group, name = "Climbing", isGroup = true)
        db.updateGroupMeta(group, masterKey, 2)
    }

    @After
    fun tearDown() = db.close()

    /** Read the state at [revision], as a fetch does: members, then the timer. */
    private fun read(revision: Int, vararg members: SignalGroupMember): Boolean =
        db.replaceGroupMembers(group, revision, members.toList()).also { db.updateGroupTimer(group, 0, revision) }

    @Test
    fun theStateReplacesTheMembersWithTheirRoles() {
        db.upsertParticipant(group, carol) // a sender an older build stored
        assertTrue(read(2, SignalGroupMember(alice, admin = true), SignalGroupMember(bob)))

        assertEquals(setOf(SignalGroupMember(alice, true), SignalGroupMember(bob, false)), db.getGroupMembers(group).toSet())
    }

    @Test
    fun someoneWhoLeftIsGoneAfterTheNextRead() {
        read(2, SignalGroupMember(alice), SignalGroupMember(bob))
        db.updateGroupMeta(group, masterKey, 3) // a message at the next revision
        assertFalse(db.groupStateCurrent(group))
        assertEquals(listOf(group), db.getGroupsNeedingMetadataRefresh().map { it.first })

        read(3, SignalGroupMember(alice, admin = true))

        assertTrue(db.groupStateCurrent(group))
        assertEquals(listOf(SignalGroupMember(alice, true)), db.getGroupMembers(group))
        assertEquals(emptyList(), db.getGroupsNeedingMetadataRefresh().map { it.first })
    }

    @Test
    fun anOlderStateChangesNothing() {
        read(5, SignalGroupMember(alice))
        assertFalse(db.replaceGroupMembers(group, 4, listOf(SignalGroupMember(alice), SignalGroupMember(bob))))
        assertEquals(listOf(SignalGroupMember(alice)), db.getGroupMembers(group))
    }

    /** A read newer than any message seen moves the group's revision on, so a send carries it. */
    @Test
    fun aNewerStateRaisesTheGroupRevision() {
        read(7, SignalGroupMember(alice))
        assertEquals(7, db.getGroupMeta(group)?.revision)
        assertTrue(db.groupStateCurrent(group))
    }

    @Test
    fun otherGroupsKeepTheirMembers() {
        val other = "b3RoZXI="
        db.upsertConversation(jid = other, name = "Other", isGroup = true)
        db.replaceGroupMembers(other, 1, listOf(SignalGroupMember(carol)))
        read(2, SignalGroupMember(alice))
        assertEquals(listOf(SignalGroupMember(carol)), db.getGroupMembers(other))
    }
}
