package app.photon.ui.shared.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import app.photon.data.model.Poll
import app.photon.data.names.DisplayNames
import app.photon.ui.shared.MenuScrollDialEffect
import app.photon.ui.theme.PhotonGrid
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightBottomBar
import com.thelightphone.sdk.ui.LightIcon
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable

/** "no votes yet", "1 vote", "4 votes". */
internal fun voteCount(votes: Int): String = when (votes) {
    0 -> "no votes yet"
    1 -> "1 vote"
    else -> "$votes votes"
}

/** One option in the thread: "Pizza · 2", and "Pizza · 2 · your vote" if the user picked it. */
internal fun optionLine(poll: Poll, option: Int): String = listOfNotNull(
    poll.options[option],
    poll.votesFor(option).size.takeIf { it > 0 }?.toString(),
    YOUR_VOTE.takeIf { option in poll.ownChoices },
).joinToString(" · ")

/** The line under a poll in the thread: how many voted, and what a tap does. */
internal fun pollStatus(poll: Poll): String =
    "${voteCount(poll.voters)} · ${if (poll.hasEnded()) POLL_ENDED else "tap to vote"}"

/** A poll in the thread: the question, each option with its votes, and how many people voted. */
@Composable
internal fun PollBody(poll: Poll, alignEnd: Boolean, modifier: Modifier = Modifier) {
    val align = if (alignEnd) TextAlign.End else TextAlign.Start
    Column(modifier = modifier, horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        LightText(text = poll.question, variant = LightTextVariant.Paragraph, align = align)
        poll.options.indices.forEach {
            LightText(text = optionLine(poll, it), variant = LightTextVariant.Paragraph, lighten = it !in poll.ownChoices, align = align)
        }
        LightText(text = pollStatus(poll), variant = LightTextVariant.Detail, lighten = true, align = align)
    }
}

/**
 * A poll's own page, over the thread: its options to pick from, who voted for
 * each, and VOTE in the bottom bar once what's picked isn't what the user
 * last voted. Unpicking everything withdraws their vote. An ended poll only
 * shows its results.
 *
 * @param voterName what to call a voter other than the user, by JID
 */
@Composable
internal fun PollPage(
    poll: Poll,
    voterName: (String) -> String,
    onVote: (Set<Int>) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val ended = poll.hasEnded()
    val voted = poll.ownChoices
    // Follows a vote made on another device, dropping what was picked here.
    var picked by remember(voted) { mutableStateOf(voted) }
    val scrollState = rememberScrollState()
    MenuScrollDialEffect(scrollState)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LightThemeTokens.colors.background)
            // Touches stop here, not on the messages beneath.
            .pointerInput(Unit) {},
    ) {
        val rule = when {
            ended -> POLL_ENDED
            poll.maxChoices == 1 -> "pick one"
            poll.maxChoices == 0 || poll.maxChoices >= poll.options.size -> "pick any"
            else -> "pick up to ${poll.maxChoices}"
        }
        LightTopBar(leftButton = backButton(onClose), center = LightTopBarCenter.TwoLineDetail("Poll", rule))
        PageScrollView(modifier = Modifier.weight(1f), scrollState = scrollState) {
            LightText(text = poll.question, variant = LightTextVariant.Copy)
            Spacer(Modifier.height(1f.gridUnitsAsDp()))
            poll.options.forEachIndexed { option, name ->
                OptionRow(
                    name = name,
                    detail = optionDetail(poll, option, voterName),
                    picked = option in picked,
                    onClick = if (ended) null else ({ picked = poll.tapped(picked, option) }),
                )
            }
        }
        if (!ended && picked != voted) {
            val label = if (picked.isEmpty()) "REMOVE VOTE" else "VOTE"
            LightBottomBar(
                items = listOf(
                    LightBarButton.Text(text = label, onClick = {
                        onVote(picked)
                        onClose()
                    }),
                ),
            )
        }
    }
}

/** "2 votes · You, Alice"; without the names when the poll hides them. */
internal fun optionDetail(poll: Poll, option: Int, voterName: (String) -> String): String {
    val votes = poll.votesFor(option)
    if (votes.isEmpty()) return voteCount(0)
    val names = if (poll.hideVoters) {
        listOfNotNull(DisplayNames.YOU.takeIf { votes.any { it.isMe } })
    } else {
        votes.sortedByDescending { it.isMe }.map { if (it.isMe) DisplayNames.YOU else voterName(it.voterJid) }
    }
    return listOfNotNull(voteCount(votes.size), names.joinToString(", ").takeIf { it.isNotEmpty() }).joinToString(" · ")
}

@Composable
private fun OptionRow(name: String, detail: String, picked: Boolean, onClick: (() -> Unit)?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = PhotonGrid.MENU_ROW_HEIGHT.gridUnitsAsDp())
            .let { if (onClick != null) it.lightClickable(onClick = onClick) else it },
        horizontalArrangement = Arrangement.spacedBy(1f.gridUnitsAsDp()),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LightIcon(
            icon = if (picked) LightIcons.SELECT_ON else LightIcons.SELECT_OFF,
            contentDescription = if (picked) "$name, picked" else "$name, not picked",
        )
        Column(modifier = Modifier.weight(1f)) {
            LightText(text = name, variant = LightTextVariant.Heading)
            LightText(text = detail, variant = LightTextVariant.Detail, lighten = true)
        }
    }
}

internal const val POLL_ENDED = "ended"
private const val YOUR_VOTE = "your vote"
