package app.photon.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.junit.Test
import kotlin.test.assertEquals

class WhatsAppGroupMembersTest {
    @Test
    fun readsTheBridgesMembers() {
        val members = Json.parseToJsonElement(
            """[
                {"jid":"447700900001@s.whatsapp.net","name":"Ann","admin":true,"me":false},
                {"jid":"333@lid","admin":false,"me":false},
                {"jid":"447700900999@s.whatsapp.net","admin":true,"me":true},
                {"admin":false}
            ]""",
        ).jsonArray
        val got = whatsAppGroupMembers(members) { jid, name -> name ?: "WhatsApp contact ($jid)" }
        assertEquals(
            listOf(
                GroupMember("447700900001@s.whatsapp.net", "Ann", admin = true),
                GroupMember("333@lid", "WhatsApp contact (333@lid)"),
                GroupMember("447700900999@s.whatsapp.net", "You", admin = true, isMe = true),
            ),
            got,
        )
    }
}
