package app.photon.signal

import android.util.Log as AndroidLog

private val ACCOUNT_ID = Regex("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}")
private val GROUP_ID = Regex("[A-Za-z0-9+/_-]{43}=")
private val PHONE_NUMBER = Regex("\\+[0-9]{8,15}")

/** [text] with account ids, group ids and phone numbers cut to their last four characters. */
internal fun withoutIds(text: String): String =
    listOf(ACCOUNT_ID, GROUP_ID, PHONE_NUMBER).fold(text) { t, id ->
        id.replace(t) { "…" + it.value.trimEnd('=').takeLast(4) }
    }

/**
 * Android's log for everything Signal, naming no one: ids are cut
 * ([withoutIds]), in the line and in an exception's text, since a log can
 * end up in a public bug report. Import this, not android.util.Log.
 */
internal object Log {
    fun d(tag: String, message: String): Int = AndroidLog.d(tag, withoutIds(message))
    fun i(tag: String, message: String): Int = AndroidLog.i(tag, withoutIds(message))
    fun w(tag: String, message: String, e: Throwable? = null): Int = AndroidLog.w(tag, withoutIds(message + trace(e)))
    fun e(tag: String, message: String, e: Throwable? = null): Int = AndroidLog.e(tag, withoutIds(message + trace(e)))

    private fun trace(e: Throwable?) = if (e == null) "" else "\n" + AndroidLog.getStackTraceString(e)
}
