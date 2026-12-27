package app.photon.data.db

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.photon.data.model.OWN_VOTER
import app.photon.data.model.Poll
import app.photon.data.model.PollVote
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.assertEquals

/** Polls as the bridge stores them, and a database whose bridge doesn't yet. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34])
class WhatsAppPollsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val file = File(context.filesDir, "messages.db")

    @Test
    fun aPollIsReadWithItsVotes() {
        writeWhatsAppDb(file) { db ->
            createWhatsAppSchema(db)
            db.execSQL(
                "CREATE TABLE polls (message_id TEXT PRIMARY KEY, question TEXT NOT NULL, options TEXT NOT NULL, " +
                    "max_choices INTEGER NOT NULL, hide_voters INTEGER NOT NULL DEFAULT 0, ends_at INTEGER NOT NULL DEFAULT 0)",
            )
            db.execSQL(
                "CREATE TABLE poll_votes (message_id TEXT NOT NULL, voter_jid TEXT NOT NULL, choices TEXT NOT NULL, " +
                    "voted_at INTEGER NOT NULL, PRIMARY KEY (message_id, voter_jid))",
            )
            db.execSQL("INSERT INTO polls VALUES ('P1', 'Where?', '[\"Pizza\",\"Thai\"]', 1, 1, 99)")
            db.execSQL("INSERT INTO poll_votes VALUES ('P1', 'me', '[1]', 1), ('P1', 'alice', '[]', 2), ('P2', 'bob', '[0]', 3)")
        }

        assertEquals(
            mapOf(
                "P1" to Poll(
                    "Where?", listOf("Pizza", "Thai"), maxChoices = 1, hideVoters = true, endsAt = 99,
                    votes = listOf(PollVote(OWN_VOTER, listOf(1)), PollVote("alice", emptyList())),
                ),
            ),
            PhotonDatabase(context).getPolls(listOf("P1", "M2")),
        )
    }

    @Test
    fun aDatabaseWithoutPollsHasNone() {
        writeWhatsAppDb(file) { createWhatsAppSchema(it) }
        assertEquals(emptyMap(), PhotonDatabase(context).getPolls(listOf("P1")))
    }
}
