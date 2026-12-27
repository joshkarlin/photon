package app.photon.data.model

/** [PollVote.voterJid] of the user's own vote, from any of their devices. */
const val OWN_VOTER = "me"

/**
 * A poll sent in a message ([Message.poll]) and the votes Photon has seen.
 * The message's own text says the question and options too, for quotes,
 * notifications and copying.
 */
data class Poll(
    val question: String,
    val options: List<String>,
    /** How many options a person may pick; 0 = any number. */
    val maxChoices: Int,
    /** Whoever sent it chose not to show who voted for what. */
    val hideVoters: Boolean = false,
    /** The unix second voting ends; 0 = never. */
    val endsAt: Long = 0,
    val votes: List<PollVote> = emptyList(),
) {
    /** The options the user has picked, by index. */
    val ownChoices: Set<Int> get() = votes.firstOrNull { it.isMe }?.choices.orEmpty().toSet()

    /** How many people have voted. */
    val voters: Int get() = votes.count { it.choices.isNotEmpty() }

    fun votesFor(option: Int): List<PollVote> = votes.filter { option in it.choices }

    fun hasEnded(nowSeconds: Long = System.currentTimeMillis() / 1000): Boolean = endsAt in 1..nowSeconds

    /**
     * [picked] after a tap on [option]: picked or unpicked, or in a poll that
     * takes one answer, picked in place of the last. A tap past the most
     * allowed changes nothing.
     */
    fun tapped(picked: Set<Int>, option: Int): Set<Int> = when {
        option in picked -> picked - option
        maxChoices == 1 -> setOf(option)
        maxChoices > 0 && picked.size >= maxChoices -> picked
        else -> picked + option
    }
}

/** One person's current vote: the options they picked, by index; none once withdrawn. */
data class PollVote(val voterJid: String, val choices: List<Int>) {
    val isMe: Boolean get() = voterJid == OWN_VOTER
}
