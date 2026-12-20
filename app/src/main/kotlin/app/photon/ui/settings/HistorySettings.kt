package app.photon.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import app.photon.data.HistoryPolicy
import app.photon.data.PhotonPreferences
import app.photon.ui.shared.components.ConfirmPage
import app.photon.ui.shared.components.MenuRow
import app.photon.ui.shared.components.MenuScreen
import app.photon.ui.theme.PhotonTheme
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.gridUnitsAsDp
import kotlinx.coroutines.launch

@Composable
internal fun HistoryPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { PhotonPreferences(context) }

    // Null until read, so no default flashes before the stored value.
    val policy = prefs.history.collectAsState(initial = null).value
    if (policy == null) {
        BackHandler { onBack() }
        MenuScreen("History", onBack) {}
        return
    }
    HistorySettingsContent(
        policy = policy,
        onBack = onBack,
        onSet = { chosen -> settingsWork.launch { applyHistory(prefs, chosen) } },
    )
}

internal const val HISTORY_INTRO =
    "How much WhatsApp and Signal history Photon keeps on this phone. Your other phone keeps everything."

/** One of History's two limits: its title, the values offered, and how each reads. */
internal enum class HistoryLimit(val title: String, val options: List<Int>) {
    KEEP("Keep", listOf(0, 365, 90, 30, 7, 1)),
    PER_CHAT("Per Chat", listOf(0, 500, 200, 100, 50, 25));

    fun of(policy: HistoryPolicy): Int = if (this == KEEP) policy.days else policy.perChat

    fun with(policy: HistoryPolicy, value: Int): HistoryPolicy =
        if (this == KEEP) policy.copy(days = value) else policy.copy(perChat = value)

    fun value(n: Int): String = if (this == KEEP) keepValue(n) else perChatValue(n)

    fun confirmTitle(n: Int): String = if (this == KEEP) "Keep ${titleCase(keepValue(n))}" else "$n per Chat"
}

/** A Keep value: "Everything", "1 week"; one no longer offered reads in weeks or days ("2 weeks", "3 days"). */
internal fun keepValue(days: Int): String = when {
    days == 0 -> "Everything"
    days == 365 -> "1 year"
    days == 90 -> "3 months"
    days == 30 -> "1 month"
    days == 7 -> "1 week"
    days == 1 -> "1 day"
    days % 7 == 0 -> "${days / 7} weeks"
    else -> "$days days"
}

internal fun perChatValue(messages: Int): String = if (messages == 0) "No limit" else "$messages messages"

/**
 * What choosing [chosen] over [current] deletes. It can't be undone, so
 * it's said before it happens. A shorter Keep can also bring back the
 * per-chat limit that keeping everything had set aside.
 */
internal fun shrinkWarning(limit: HistoryLimit, current: HistoryPolicy, chosen: HistoryPolicy): String = when (limit) {
    HistoryLimit.PER_CHAT ->
        "Photon will keep only the newest ${chosen.perChat} messages in each WhatsApp and Signal chat and delete " +
            "the rest from this phone. Your other phone keeps them."
    HistoryLimit.KEEP -> {
        val perChatToo = current.maxMessages == 0 && chosen.maxMessages != 0
        "Photon will delete WhatsApp and Signal messages older than ${keepValue(chosen.days)} from this phone" +
            (if (perChatToo) ", and keep only the newest ${chosen.maxMessages} in each chat" else "") +
            ". Your other phone keeps them."
    }
}

/**
 * Settings › History: how much WhatsApp and Signal history Photon keeps.
 * Each limit opens a page of its values rather than cycling, because one
 * that keeps less deletes messages at the next prune: choosing it asks
 * first ([ConfirmPage]), and one that keeps as much or more applies at
 * once. Keeping everything has no per-chat limit, so Per Chat is then off.
 */
@Composable
internal fun HistorySettingsContent(
    policy: HistoryPolicy,
    onBack: () -> Unit,
    onSet: (HistoryPolicy) -> Unit,
) {
    var picking by remember { mutableStateOf<HistoryLimit?>(null) }
    var shrinkingTo by remember { mutableStateOf<HistoryPolicy?>(null) }
    val limit = picking
    if (limit == null) {
        BackHandler { onBack() }
        MenuScreen("History", onBack) {
            LightText(
                text = HISTORY_INTRO,
                variant = LightTextVariant.Copy,
                modifier = Modifier.padding(bottom = 1f.gridUnitsAsDp()),
            )
            MenuRow(HistoryLimit.KEEP.title, keepValue(policy.days)) { picking = HistoryLimit.KEEP }
            if (policy.days == 0) {
                MenuRow(HistoryLimit.PER_CHAT.title, perChatValue(0), enabled = false)
            } else {
                MenuRow(HistoryLimit.PER_CHAT.title, perChatValue(policy.perChat)) { picking = HistoryLimit.PER_CHAT }
            }
            MenuRow("Photos and Files", "Deleted after viewing", enabled = false)
        }
        return
    }

    val smaller = shrinkingTo
    if (smaller != null) {
        ConfirmPage(
            title = limit.confirmTitle(limit.of(smaller)),
            text = shrinkWarning(limit, policy, smaller),
            action = "DELETE",
            onConfirm = {
                onSet(smaller)
                shrinkingTo = null
                picking = null
            },
            onBack = { shrinkingTo = null },
        )
        return
    }

    BackHandler { picking = null }
    MenuScreen(limit.title, onBack = { picking = null }) {
        limit.options.forEach { option ->
            val chosen = limit.with(policy, option)
            MenuRow(titleCase(limit.value(option)), if (chosen == policy) "Current" else null) {
                when {
                    chosen == policy -> picking = null
                    chosen.keepsLessThan(policy) -> shrinkingTo = chosen
                    else -> {
                        onSet(chosen)
                        picking = null
                    }
                }
            }
        }
    }
}

/** A value as a menu label: "1 week" is "1 Week". */
private fun titleCase(value: String): String =
    value.split(' ').joinToString(" ") { word -> word.replaceFirstChar { it.titlecase() } }

@Preview(name = "Settings – history", widthDp = 360, heightDp = 413, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun HistorySettingsPreview() = PhotonTheme {
    HistorySettingsContent(policy = HistoryPolicy.ONE_WEEK, onBack = {}, onSet = {})
}
