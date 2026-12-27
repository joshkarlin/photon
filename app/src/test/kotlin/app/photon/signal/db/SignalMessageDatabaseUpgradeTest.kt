package app.photon.signal.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import app.photon.data.model.MessageStatus
import app.photon.signal.ChatTimer
import okio.ByteString.Companion.toByteString
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.whispersystems.signalservice.internal.push.AttachmentPointer
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Upgrades in place, on databases holding real data. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class SignalMessageDatabaseUpgradeTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()

    /** The tables as v3, v4 and v5 created them. */
    private fun createOldSchema(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE conversations (jid TEXT PRIMARY KEY, name TEXT, is_group INTEGER NOT NULL DEFAULT 0, " +
                "last_message_id TEXT, last_timestamp INTEGER NOT NULL DEFAULT 0, " +
                "unread_count INTEGER NOT NULL DEFAULT 0, is_muted INTEGER NOT NULL DEFAULT 0, avatar_url TEXT, " +
                "updated_at INTEGER NOT NULL DEFAULT 0, master_key BLOB, group_revision INTEGER NOT NULL DEFAULT 0)",
        )
        db.execSQL(
            "CREATE TABLE messages (id TEXT PRIMARY KEY, conversation_jid TEXT NOT NULL, sender_jid TEXT NOT NULL, " +
                "timestamp INTEGER NOT NULL, content_type TEXT NOT NULL, text_body TEXT, media_url TEXT, " +
                "media_mime TEXT, media_size INTEGER, thumbnail_path TEXT, sticker_pack_id TEXT, reply_to_id TEXT, " +
                "edit_version INTEGER NOT NULL DEFAULT 0, is_from_me INTEGER NOT NULL DEFAULT 0, " +
                "status TEXT NOT NULL DEFAULT 'sent', raw_proto BLOB)",
        )
        db.execSQL("CREATE TABLE reactions (message_id TEXT NOT NULL, sender_jid TEXT NOT NULL, emoji TEXT NOT NULL, timestamp INTEGER NOT NULL, PRIMARY KEY (message_id, sender_jid))")
        db.execSQL("CREATE TABLE participants (conversation_jid TEXT NOT NULL, jid TEXT NOT NULL, display_name TEXT, role TEXT DEFAULT 'member', PRIMARY KEY (conversation_jid, jid))")
        db.execSQL("CREATE TABLE contacts (jid TEXT PRIMARY KEY, name TEXT, phone_number TEXT, profile_key BLOB, profile_name TEXT, profile_fetched_at INTEGER NOT NULL DEFAULT 0, updated_at INTEGER NOT NULL DEFAULT 0)")
    }

    /**
     * v3 → v4: rows the user already saw in Photon (beyond the conversation's
     * unread count) become 'seen', so a later primary read sync can't
     * subtract them from newer messages' count.
     */
    @Test
    fun upgradeMarksRowsBeyondUnreadCountSeen() {
        context.openOrCreateDatabase(SignalMessageDatabase.DATABASE_NAME, Context.MODE_PRIVATE, null).use { v3 ->
            createOldSchema(v3)
            v3.execSQL("INSERT INTO conversations (jid, name, unread_count) VALUES ('a', 'A', 1), ('b', 'B', 0)")
            for ((id, jid, ts) in listOf(Triple("a_1_x", "a", 1), Triple("a_2_x", "a", 2), Triple("a_3_x", "a", 3), Triple("b_1_x", "b", 1))) {
                v3.execSQL(
                    "INSERT INTO messages (id, conversation_jid, sender_jid, timestamp, content_type, text_body, is_from_me, status) " +
                        "VALUES (?, ?, ?, ?, 'text', 'm', 0, 'received')",
                    arrayOf<Any>(id, jid, jid, ts),
                )
            }
            v3.version = 3
        }

        val db = SignalMessageDatabase(context)
        try {
            // Conversation a had 1 unread: only its newest row is still unread.
            assertEquals(MessageStatus.SEEN, db.getMessage("a_1_x")?.status)
            assertEquals(MessageStatus.SEEN, db.getMessage("a_2_x")?.status)
            assertEquals(MessageStatus.UNREAD, db.getMessage("a_3_x")?.status)
            assertEquals(MessageStatus.SEEN, db.getMessage("b_1_x")?.status)
            assertEquals(listOf("a_1_x", "a_2_x"), db.getUnsyncedIncomingReads("a").sorted())
        } finally {
            db.close()
        }
    }

    /**
     * v4 → v5: names are resolved when read, so the names older builds
     * stored (DM titles, member labels, the group placeholder) are cleared.
     * Group subjects and every name source in contacts stay.
     */
    @Test
    fun upgradeClearsStoredNamesButKeepsGroupSubjectsAndSources() {
        context.openOrCreateDatabase(SignalMessageDatabase.DATABASE_NAME, Context.MODE_PRIVATE, null).use { v4 ->
            createOldSchema(v4)
            v4.execSQL(
                "INSERT INTO conversations (jid, name, is_group) VALUES " +
                    "('aci-dm', 'Jane (profile)', 0), ('aci-number', '+447700900123', 0), " +
                    "('grp-named', 'Climbing', 1), ('grp-placeholder', 'Signal group', 1), ('grp-raw', 'grp-raw', 1)",
            )
            v4.execSQL("INSERT INTO participants (conversation_jid, jid, display_name) VALUES ('grp-named', 'aci-dm', 'aci-dm'), ('grp-named', 'aci-x', 'Jane')")
            v4.execSQL("INSERT INTO contacts (jid, phone_number, profile_name) VALUES ('aci-dm', '+447700900123', 'Jane')")
            v4.version = 4
        }

        val db = SignalMessageDatabase(context)
        try {
            assertNull(db.getConversation("aci-dm")?.name)
            assertNull(db.getConversation("aci-number")?.name)
            assertEquals("Climbing", db.getConversation("grp-named")?.name)
            assertNull(db.getConversation("grp-placeholder")?.name)
            assertNull(db.getConversation("grp-raw")?.name)
            assertEquals(listOf(null, null), db.getParticipants("grp-named").map { it.displayName })
            assertEquals("+447700900123", db.getContact("aci-dm")?.phone)
            assertEquals("Jane", db.getContact("aci-dm")?.profileName)
        } finally {
            db.close()
        }
    }

    /**
     * v5 → v6: conversations gain muted_until (every chat unmuted until the
     * storage service is read) and the storage tables appear. Nothing else
     * changes.
     */
    @Test
    fun upgradeAddsUnmutedMuteEndsAndStorageTables() {
        context.openOrCreateDatabase(SignalMessageDatabase.DATABASE_NAME, Context.MODE_PRIVATE, null).use { v5 ->
            createOldSchema(v5)
            v5.execSQL("INSERT INTO conversations (jid, name, is_group, unread_count) VALUES ('aci-dm', NULL, 0, 2), ('grp', 'Climbing', 1, 0)")
            v5.execSQL(
                "INSERT INTO messages (id, conversation_jid, sender_jid, timestamp, content_type, text_body, is_from_me, status) " +
                    "VALUES ('aci-dm_1_x', 'aci-dm', 'aci-dm', 1, 'text', 'm', 0, 'received')",
            )
            v5.version = 5
        }

        val db = SignalMessageDatabase(context)
        try {
            assertEquals(12, db.readableDatabase.version)
            val dm = db.getConversation("aci-dm")
            assertEquals(false, dm?.isMuted)
            assertEquals(2, dm?.unreadCount)
            assertEquals("Climbing", db.getConversation("grp")?.name)
            assertEquals(MessageStatus.UNREAD, db.getMessage("aci-dm_1_x")?.status)
            assertNull(db.storageManifestVersion())

            db.applyStorageManifest(4, emptyList(), listOf(StorageMute("s1", "grp", -1)))
            assertEquals(true, db.getConversation("grp")?.isMuted)
            assertEquals(false, db.getConversation("aci-dm")?.isMuted)
        } finally {
            db.close()
        }
    }

    /** The v6 storage tables, as v6 created them. */
    private fun createV6StorageTables(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE conversations ADD COLUMN muted_until INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE TABLE storage_records (storage_id TEXT PRIMARY KEY, jid TEXT, muted_until INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE INDEX idx_storage_records_jid ON storage_records(jid)")
        db.execSQL("CREATE TABLE storage_manifest (id INTEGER PRIMARY KEY CHECK (id = 1), version INTEGER NOT NULL)")
    }

    private fun pointer(fileName: String?) =
        AttachmentPointer(cdnKey = "k", contentType = "application/pdf", key = ByteArray(64).toByteString(), fileName = fileName).encode()

    /**
     * v6 → v7, in place on real data: received documents get their names
     * from their stored pointers (a caption stays), every chat starts with
     * no timer and unarchived, mutes stay, and the storage service is read
     * again in full so archive state arrives.
     */
    @Test
    fun upgradeNamesDocumentsAndRereadsStorageKeepingEverythingElse() {
        context.openOrCreateDatabase(SignalMessageDatabase.DATABASE_NAME, Context.MODE_PRIVATE, null).use { v6 ->
            createOldSchema(v6)
            createV6StorageTables(v6)
            v6.execSQL(
                "INSERT INTO conversations (jid, name, is_group, unread_count, muted_until, master_key, group_revision) VALUES " +
                    "('aci-dm', NULL, 0, 1, -1, NULL, 0), ('grp', 'Climbing', 1, 0, 0, randomblob(32), 5)",
            )
            val insert = "INSERT INTO messages (id, conversation_jid, sender_jid, timestamp, content_type, text_body, is_from_me, status, raw_proto) " +
                "VALUES (?, 'aci-dm', 'aci-dm', 1, ?, ?, 0, 'received', ?)"
            v6.execSQL(insert, arrayOf<Any?>("aci-dm_1_a", "document", null, pointer("Minutes.pdf")))
            v6.execSQL(insert, arrayOf<Any?>("aci-dm_2_b", "document", "see attached", pointer("Plan.pdf")))
            v6.execSQL(insert, arrayOf<Any?>("aci-dm_3_c", "document", null, pointer(null)))
            v6.execSQL(insert, arrayOf<Any?>("aci-dm_4_d", "document", "", byteArrayOf(1, 2, 3)))
            v6.execSQL(insert, arrayOf<Any?>("aci-dm_5_e", "image", null, pointer("photo.pdf")))
            v6.execSQL("INSERT INTO storage_records (storage_id, jid, muted_until) VALUES ('s1', 'aci-dm', -1)")
            v6.execSQL("INSERT INTO storage_manifest (id, version) VALUES (1, 12)")
            v6.version = 6
        }

        val db = SignalMessageDatabase(context)
        try {
            assertEquals(12, db.readableDatabase.version)
            assertEquals("Minutes.pdf", db.getMessage("aci-dm_1_a")?.textBody)
            assertEquals("see attached", db.getMessage("aci-dm_2_b")?.textBody)
            assertNull(db.getMessage("aci-dm_3_c")?.textBody)
            // An unreadable pointer is left alone.
            assertEquals("", db.getMessage("aci-dm_4_d")?.textBody)
            assertNull(db.getMessage("aci-dm_5_e")?.textBody)

            val dm = db.getConversation("aci-dm")
            assertEquals(true, dm?.isMuted)
            assertEquals(false, dm?.isArchived)
            assertEquals(0, dm?.disappearingSeconds)
            assertEquals(1, dm?.unreadCount)
            // The DM's timer is unknown until learned: a send meanwhile goes at version 0.
            assertNull(db.chatTimer("aci-dm"))
            assertEquals(MessageStatus.UNREAD, db.getMessage("aci-dm_1_a")?.status)

            // Every group's state (and so its timer) is fetched once.
            assertFalse(db.groupStateCurrent("grp"))
            assertEquals(listOf("grp"), db.getGroupsNeedingMetadataRefresh().map { it.first })

            // Storage is read again from scratch.
            assertNull(db.storageManifestVersion())
            assertEquals(emptySet(), db.storageRecordIds())

            // The new tables and columns work.
            db.markConversationSeen("aci-dm")
            assertNull(db.nextExpiry())
            assertNotNull(db.applyEdit("aci-dm_2", "aci-dm_9", "aci-dm", "see attached, v2", emptyList()))
            assertEquals("aci-dm_2", db.resolveMessagePrefix("aci-dm_9"))
            db.updateTimerFromContactSync("aci-dm", 60, 2)
        } finally {
            db.close()
        }
    }

    /** A fresh install has everything an upgraded one has. */
    @Test
    fun aFreshDatabaseMatchesAnUpgradedOne() {
        val fresh = SignalMessageDatabase(context)
        val freshColumns = try {
            listOf("conversations", "messages", "contacts", "storage_records", "message_aliases").associateWith { columns(fresh.readableDatabase, it) }
        } finally {
            fresh.close()
        }
        context.deleteDatabase(SignalMessageDatabase.DATABASE_NAME)
        context.openOrCreateDatabase(SignalMessageDatabase.DATABASE_NAME, Context.MODE_PRIVATE, null).use { v5 ->
            createOldSchema(v5)
            v5.version = 5
        }
        val upgraded = SignalMessageDatabase(context)
        try {
            for ((table, cols) in freshColumns) assertEquals(cols, columns(upgraded.readableDatabase, table), table)
        } finally {
            upgraded.close()
        }
    }

    /** A table's columns, each with whether it's NOT NULL. */
    private fun columns(db: SQLiteDatabase, table: String): Set<Pair<String, Boolean>> =
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(1) to (c.getInt(c.getColumnIndexOrThrow("notnull")) == 1)) }
        }

    /**
     * The first, unreleased v7 stored every chat's timer as off at version 1
     * (NOT NULL columns), which a send carried and so turned a version-1
     * timer off. Its databases get nullable, empty timer columns: every DM
     * is unknown until learned, and every group's state is fetched again.
     * Everything else stays.
     */
    @Test
    fun upgradeFromTheFirstV7ForgetsItsGuessedTimers() {
        context.openOrCreateDatabase(SignalMessageDatabase.DATABASE_NAME, Context.MODE_PRIVATE, null).use { v6 ->
            createOldSchema(v6)
            createV6StorageTables(v6)
            for (col in listOf(
                "archived INTEGER NOT NULL DEFAULT 0",
                "expire_timer INTEGER NOT NULL DEFAULT 0",
                "expire_timer_version INTEGER NOT NULL DEFAULT 1",
                "timer_revision INTEGER NOT NULL DEFAULT -1",
            )) v6.execSQL("ALTER TABLE conversations ADD COLUMN $col")
            // As onCreate makes it, with the foreign key the rebuild must keep.
            v6.execSQL("DROP TABLE messages")
            v6.execSQL(
                "CREATE TABLE messages (id TEXT PRIMARY KEY, conversation_jid TEXT NOT NULL, sender_jid TEXT NOT NULL, " +
                    "timestamp INTEGER NOT NULL, content_type TEXT NOT NULL, text_body TEXT, media_url TEXT, " +
                    "media_mime TEXT, media_size INTEGER, thumbnail_path TEXT, sticker_pack_id TEXT, reply_to_id TEXT, " +
                    "edit_version INTEGER NOT NULL DEFAULT 0, is_from_me INTEGER NOT NULL DEFAULT 0, " +
                    "status TEXT NOT NULL DEFAULT 'sent', raw_proto BLOB, expires_in INTEGER NOT NULL DEFAULT 0, " +
                    "expires_at INTEGER NOT NULL DEFAULT 0, FOREIGN KEY (conversation_jid) REFERENCES conversations(jid))",
            )
            v6.execSQL("ALTER TABLE contacts ADD COLUMN expire_timer INTEGER")
            v6.execSQL("ALTER TABLE contacts ADD COLUMN expire_timer_version INTEGER")
            v6.execSQL("ALTER TABLE storage_records ADD COLUMN archived INTEGER NOT NULL DEFAULT 0")
            v6.execSQL("ALTER TABLE storage_records ADD COLUMN keep_muted_archived INTEGER NOT NULL DEFAULT 0")
            v6.execSQL("CREATE TABLE message_aliases (alias TEXT PRIMARY KEY, target_id TEXT NOT NULL)")
            v6.execSQL(
                "INSERT INTO conversations (jid, name, is_group, unread_count, archived, muted_until, expire_timer, " +
                    "expire_timer_version, master_key, group_revision, timer_revision) VALUES " +
                    "('aci-dm', NULL, 0, 2, 1, -1, 0, 1, NULL, 0, -1), ('grp', 'Climbing', 1, 0, 0, 0, 604800, 1, randomblob(32), 5, 5)",
            )
            v6.execSQL(
                "INSERT INTO messages (id, conversation_jid, sender_jid, timestamp, content_type, text_body, is_from_me, status, expires_in) " +
                    "VALUES ('aci-dm_1_a', 'aci-dm', 'aci-dm', 1, 'text', 'm', 0, 'received', 30)",
            )
            v6.version = 7
        }

        val db = SignalMessageDatabase(context)
        try {
            assertEquals(12, db.readableDatabase.version)
            assertNull(db.chatTimer("aci-dm"))
            assertFalse(db.groupStateCurrent("grp"))
            assertNull(db.chatTimer("grp"))
            assertEquals(listOf("grp"), db.getGroupsNeedingMetadataRefresh().map { it.first })
            val dm = db.getConversation("aci-dm")
            assertEquals(true, dm?.isArchived)
            assertEquals(true, dm?.isMuted)
            assertEquals(2, dm?.unreadCount)
            assertEquals("Climbing", db.getConversation("grp")?.name)
            assertEquals("m", db.getMessage("aci-dm_1_a")?.textBody)
            // Messages still name the rebuilt table.
            val messagesSql = db.readableDatabase.rawQuery("SELECT sql FROM sqlite_master WHERE name = 'messages'", null)
                .use { it.moveToFirst(); it.getString(0) }
            assertTrue("REFERENCES conversations(jid)" in messagesSql)
            val leftovers = db.readableDatabase.rawQuery("SELECT name FROM sqlite_master WHERE name LIKE '%_v8'", null)
                .use { it.count }
            assertEquals(0, leftovers)
            // A new chat can be stored unknown.
            db.upsertConversation(jid = "aci-new", name = null, isGroup = false)
            assertNull(db.chatTimer("aci-new"))
            assertEquals(
                setOf("expire_timer" to false, "expire_timer_version" to false),
                columns(db.readableDatabase, "conversations").filter { it.first.startsWith("expire_timer") }.toSet(),
            )
        } finally {
            db.close()
        }
    }

    /**
     * v8 → v9: senders were stored as group members and no one was removed,
     * so every group's state is read again, its members replaced; until
     * then a send fetches it first. DMs and the stored rows are untouched.
     */
    @Test
    fun upgradeToV9FetchesEveryGroupsMembersAgain() {
        SignalMessageDatabase(context).use { v8 ->
            v8.upsertConversation(jid = "aci-dm", name = null, isGroup = false)
            v8.upsertConversation(jid = "grp", name = "Climbing", isGroup = true)
            v8.updateGroupMeta("grp", ByteArray(32) { 1 }, 4)
            v8.updateGroupTimer("grp", 0, 4)
            v8.upsertParticipant("grp", "aci-left")
            assertTrue(v8.groupStateCurrent("grp"))
            v8.writableDatabase.execSQL("ALTER TABLE messages RENAME COLUMN text_styles TO before_v10")
            v8.writableDatabase.version = 8
        }

        val db = SignalMessageDatabase(context)
        try {
            assertEquals(12, db.readableDatabase.version)
            assertFalse(db.groupStateCurrent("grp"))
            assertTrue(db.groupStateCurrent("aci-dm"))
            assertEquals(listOf("grp"), db.getGroupsNeedingMetadataRefresh().map { it.first })
            assertEquals(listOf("aci-left"), db.getGroupMembers("grp").map { it.aci })
        } finally {
            db.close()
        }
    }

    /** v11 → v12: polls can be stored, and storage is read again for what read receipts need. */
    @Test
    fun upgradeToV12AddsPollsAndRereadsStorage() {
        val chat = "00000000-0000-4000-8000-00000000a11c"
        SignalMessageDatabase(context).use { v11 ->
            v11.upsertConversation(jid = chat, name = null, isGroup = false)
            v11.insertIncomingMessage("${chat}_1000_r", chat, chat, 1, "text", "hello")
            v11.applyStorageManifest(5, emptyList(), listOf(StorageMute("s", chat, -1)))
            with(v11.writableDatabase) {
                execSQL("DROP TABLE polls")
                execSQL("DROP TABLE poll_votes")
                execSQL("ALTER TABLE messages RENAME COLUMN long_text TO before_v12")
                for (col in listOf("accepted", "blocked", "read_receipts")) {
                    execSQL("ALTER TABLE storage_records RENAME COLUMN $col TO ${col}_before")
                }
                version = 11
            }
        }

        SignalMessageDatabase(context).use { db ->
            assertEquals(12, db.readableDatabase.version)
            assertEquals("hello", db.getMessages(chat).single().textBody)
            assertEquals(true, db.getConversation(chat)?.isMuted, "the mute stays until storage is read again")
            assertNull(db.storageManifestVersion())
            assertEquals(emptyMap(), db.getPolls(listOf("${chat}_1000_r")))
            assertEquals(emptyList(), db.pendingLongTexts())
            db.applyStorageManifest(5, emptyList(), listOf(StorageMute("me", "me", 0, readReceipts = true)))
            assertEquals(setOf("me"), db.storageRecordIds())
        }
    }

    /** v9 → v10: messages can hold styles; the ones stored before have none. */
    @Test
    fun upgradeToV10AddsStyles() {
        SignalMessageDatabase(context).use { v9 ->
            v9.upsertConversation(jid = "aci-dm", name = null, isGroup = false)
            v9.insertIncomingMessage("aci-dm_1000_a", "aci-dm", "aci-dm", 1, "text", "hello")
            v9.writableDatabase.execSQL("ALTER TABLE messages RENAME COLUMN text_styles TO before_v10")
            v9.writableDatabase.version = 9
        }

        SignalMessageDatabase(context).use { db ->
            assertEquals("hello", db.getMessage("aci-dm_1000_a")?.textBody)
            val bold = listOf(app.photon.data.model.TextStyleRange(app.photon.data.model.TextStyleKind.BOLD, 0, 2))
            db.applyEdit("aci-dm_1000", "aci-dm_2000", "aci-dm", "hi you", bold)
            assertEquals(bold, db.getMessage("aci-dm_1000_a")?.textStyles)
        }
    }

    /** The user's own profile key was stored as contacts'; the primary's records put that right. */
    @Test
    fun upgradeToV11ReadsEveryStorageRecordAgain() {
        SignalMessageDatabase(context).use { v10 ->
            v10.upsertConversation(jid = "aci-dm", name = null, isGroup = false)
            v10.applyStorageManifest(7, emptyList(), listOf(StorageMute("record", "aci-dm", mutedUntil = -1)))
            v10.writableDatabase.version = 10
        }

        SignalMessageDatabase(context).use { db ->
            assertEquals(null, db.storageManifestVersion())
            assertEquals(emptySet(), db.storageRecordIds())
            // Muted until the records are read again.
            assertTrue(db.isConversationMuted("aci-dm"))
        }
    }
}
