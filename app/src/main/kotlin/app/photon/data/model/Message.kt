package app.photon.data.model

data class Message(
    val id: String,
    val conversationJid: String,
    val senderJid: String,
    val timestamp: Long,
    val contentType: String,
    val textBody: String?,
    val mediaUrl: String?,
    val mediaMime: String?,
    val mediaSize: Long?,
    val thumbnailPath: String?,
    val stickerPackId: String?,
    val replyToId: String?,
    val editVersion: Int,
    val isFromMe: Boolean,
    val status: MessageStatus,
    val reactions: List<Reaction> = emptyList(),
    val replyToPreview: Message? = null,
    /** How parts of [textBody] are drawn (bold, a spoiler and so on). */
    val textStyles: List<TextStyleRange> = emptyList(),
    /** The text as its sender typed it, where [textBody] leaves out its markers (WhatsApp's `*bold*`). */
    val typedText: String? = null,
    /** The poll this message asks, whose words [textBody] has too. */
    val poll: Poll? = null,
) {
    /** [textBody] for a notification or a quote: a spoiler stays covered there. */
    val previewText: String? get() = textBody?.let { hideSpoilers(it, textStyles) }
}
