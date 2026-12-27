package app.photon.ui.shared.components

import app.photon.data.model.ContentTypes
import app.photon.data.model.Message
import app.photon.data.model.MessageStatus
import app.photon.data.model.Poll
import app.photon.ui.shared.components.MessageAction.COPY
import app.photon.ui.shared.components.MessageAction.COPY_PHOTO
import app.photon.ui.shared.components.MessageAction.COPY_TEXT
import app.photon.ui.shared.components.MessageAction.COPY_VIDEO
import app.photon.ui.shared.components.MessageAction.DELETE
import app.photon.ui.shared.components.MessageAction.DELETE_FOR_EVERYONE
import app.photon.ui.shared.components.MessageAction.EDIT
import app.photon.ui.shared.components.MessageAction.OPEN_MAP
import app.photon.ui.shared.components.MessageAction.REACT
import app.photon.ui.shared.components.MessageAction.REPLY
import app.photon.ui.shared.components.MessageAction.RETRY
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Which rows a long-pressed message's menu offers, by message and platform. */
class MessageActionRulesTest {
    /** WhatsApp and Signal. */
    private val full = MessageActionSupport(reply = true, react = true, retry = true, delete = true, deleteForEveryone = true, copyMedia = true)

    /** SMS: Photon isn't the default SMS app, so it can only copy and resend. */
    private val sms = MessageActionSupport(retry = true)

    private fun message(
        fromMe: Boolean,
        status: MessageStatus = if (fromMe) MessageStatus.SENT else MessageStatus.UNREAD,
        contentType: String = "text",
        body: String? = "hello",
        mediaUrl: String? = null,
    ) = Message(
        id = "m", conversationJid = "chat", senderJid = if (fromMe) "me" else "them", timestamp = 1_700_000_000,
        contentType = contentType, textBody = body, mediaUrl = mediaUrl, mediaMime = null, mediaSize = null,
        thumbnailPath = null, stickerPackId = null, replyToId = null, editVersion = 0, isFromMe = fromMe,
        status = status,
    )

    @Test
    fun incomingMessagesCanBeRepliedToReactedToAndDeleted() {
        assertEquals(listOf(REPLY, REACT, COPY, DELETE), messageActions(message(fromMe = false), full))
        assertEquals(listOf(REPLY, REACT, COPY, DELETE), messageActions(message(fromMe = false, MessageStatus.READ), full))
    }

    @Test
    fun ownSentMessagesCanBeDeletedForEveryoneButNotReactedTo() {
        listOf(MessageStatus.SENT, MessageStatus.DELIVERED, MessageStatus.READ).forEach { status ->
            assertEquals(listOf(REPLY, COPY, DELETE, DELETE_FOR_EVERYONE), messageActions(message(fromMe = true, status), full))
        }
    }

    @Test
    fun aPlatformWithoutDeleteForEveryoneOffersOnlyDelete() {
        val noRevoke = full.copy(deleteForEveryone = false)
        assertEquals(listOf(REPLY, COPY, DELETE), messageActions(message(fromMe = true), noRevoke))
    }

    @Test
    fun ownFailedMessagesCanBeRetriedOrDeleted() {
        assertEquals(listOf(RETRY, COPY, DELETE), messageActions(message(fromMe = true, MessageStatus.FAILED), full))
        // Still on its way: nothing others have yet, so nothing to reply to or revoke.
        assertEquals(listOf(COPY, DELETE), messageActions(message(fromMe = true, MessageStatus.SENDING), full))
    }

    @Test
    fun deletedMessagesCanOnlyBeRemoved() {
        assertEquals(listOf(DELETE), messageActions(message(fromMe = false, MessageStatus.DELETED), full))
        assertEquals(listOf(DELETE), messageActions(message(fromMe = true, MessageStatus.DELETED), full))
    }

    @Test
    fun callRowsCanOnlyBeDeleted() {
        assertEquals(listOf(DELETE), messageActions(message(fromMe = false, contentType = "call"), full))
        assertEquals(listOf(DELETE), messageActions(message(fromMe = true, contentType = "call"), full))
    }

    @Test
    fun smsOffersCopyAndRetryOnAFailedSend() {
        assertEquals(listOf(COPY), messageActions(message(fromMe = false), sms))
        assertEquals(listOf(COPY), messageActions(message(fromMe = true), sms))
        assertEquals(listOf(RETRY, COPY), messageActions(message(fromMe = true, MessageStatus.FAILED), sms))
        assertEquals(emptyList(), messageActions(message(fromMe = false, contentType = "call"), sms))
    }

    @Test
    fun reactionsNeverGoOnYourOwnMessages() {
        MessageStatus.entries.forEach { status ->
            assert(REACT !in messageActions(message(fromMe = true, status), full)) { "own $status message offers React" }
        }
    }

    @Test
    fun systemLinesOfferNothing() {
        assertEquals(emptyList(), messageActions(message(fromMe = false, contentType = ContentTypes.SYSTEM), full))
        assertEquals(emptyList(), messageActions(message(fromMe = true, contentType = ContentTypes.SYSTEM), full))
    }

    /** View-once media and undelivered messages: no reply, reaction or anything else but Delete. */
    @Test
    fun phoneOnlyContentCanOnlyBeDeleted() {
        listOf(ContentTypes.VIEW_ONCE, ContentTypes.UNAVAILABLE).forEach { type ->
            assertEquals(listOf(DELETE), messageActions(message(fromMe = false, contentType = type), full), type)
            assertEquals(listOf(DELETE), messageActions(message(fromMe = true, contentType = type), full), type)
            assertEquals(emptyList(), messageActions(message(fromMe = false, contentType = type), sms), type)
        }
    }

    @Test
    fun locationsAreMessagesLikeAnyOther() {
        assertEquals(listOf(REPLY, REACT, COPY, DELETE), messageActions(message(fromMe = false, contentType = ContentTypes.LOCATION), full))
        assertEquals(
            listOf(REPLY, COPY, DELETE, DELETE_FOR_EVERYONE),
            messageActions(message(fromMe = true, contentType = ContentTypes.LOCATION), full),
        )
    }

    @Test
    fun aPhotoIsCopiedApartFromItsCaption() {
        val photo = message(fromMe = false, contentType = "image", body = "Lunch")
        assertEquals(listOf(REPLY, REACT, COPY_PHOTO, COPY_TEXT, DELETE), messageActions(photo, full))
        assertEquals(listOf(REPLY, REACT, COPY_PHOTO, DELETE), messageActions(photo.copy(textBody = null), full))
        assertEquals(
            listOf(REPLY, COPY_VIDEO, COPY_TEXT, DELETE, DELETE_FOR_EVERYONE),
            messageActions(message(fromMe = true, contentType = "video", body = "Goal"), full),
        )
    }

    /** A tap opens the photo, or shows the text's details, so the map is here. A place alone opens on a tap. */
    @Test
    fun aMapLinkWithAnythingElseOpensFromTheMenu() {
        val link = "https://maps.google.com/maps?q=51.5,-0.12"
        val photo = message(fromMe = false, contentType = "image", body = link)
        assertEquals(listOf(REPLY, REACT, OPEN_MAP, COPY_PHOTO, COPY_TEXT, DELETE), messageActions(photo, full))
        assertEquals(listOf(REPLY, REACT, OPEN_MAP, COPY, DELETE), messageActions(message(fromMe = false, body = "Here: $link"), full))
        assertEquals(listOf(REPLY, REACT, COPY, DELETE), messageActions(message(fromMe = false, body = link), full))
    }

    @Test
    fun whatHasNoWordsOffersNoCopy() {
        listOf("audio" to null, "sticker" to null, "document" to "Report.pdf", "call" to "Missed voice call").forEach { (type, body) ->
            assertNull(copyableText(message(fromMe = false, contentType = type, body = body)), type)
        }
        assertNull(copyableText(message(fromMe = false, body = "[ unsupported message ]")))
        assertNull(copyableText(message(fromMe = false, MessageStatus.DELETED)))
        assertNull(copyableText(message(fromMe = false, body = " ")))
        // Brackets somebody typed are their words.
        assertEquals("[draft]", copyableText(message(fromMe = false, body = "[draft]")))
    }

    @Test
    fun aPlaceIsCopiedWithItsCoordinatesAndAContactWithTheirNumber() {
        val place = message(fromMe = false, contentType = ContentTypes.LOCATION, body = "The park", mediaUrl = "geo:51.5,-0.12")
        assertEquals("The park\n51.5000, -0.1200", copyableText(place))
        assertEquals("51.5000, -0.1200", copyableText(place.copy(textBody = null)))
        assertEquals("Sam · 555 0100", copyableText(message(fromMe = false, contentType = "contact", body = "Sam · 555 0100")))
    }

    @Test
    fun aTextOfYoursCanBeEditedWhileItsRecentEnough() {
        val support = full.copy(editWithinSeconds = 900)
        fun offered(msg: Message, age: Long = 899) = EDIT in messageActions(msg, support, nowSeconds = msg.timestamp + age)
        val own = message(fromMe = true)

        assertTrue(offered(own))
        assertFalse(offered(own, age = 900))
        assertFalse(EDIT in messageActions(own, full, nowSeconds = own.timestamp), "a platform without editing")
        assertFalse(offered(message(fromMe = false)))
        assertFalse(offered(message(fromMe = true, MessageStatus.FAILED)))
        assertFalse(offered(message(fromMe = true, MessageStatus.DELETED)))
        assertFalse(offered(message(fromMe = true, contentType = "image")))
        assertFalse(offered(own.copy(editVersion = 10)))
        assertFalse(offered(own.copy(poll = Poll("Q", listOf("A"), 1))))
        assertFalse(offered(own.copy(id = "aci_1700000000000_abcd.2")), "the words sent after a document")
        assertFalse(offered(message(fromMe = true, body = "https://maps.google.com/maps?q=51.5,-0.14")), "a place")
    }
}
