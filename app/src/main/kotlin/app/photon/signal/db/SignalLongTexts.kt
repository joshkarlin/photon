package app.photon.signal.db

import app.photon.data.model.TextStyleRange
import app.photon.data.model.encodeTextStyles

// Messages showing only the start of their text (LongText.kt): long_text
// holds what it takes to fetch the rest, until it's in.

/** A row whose text is cut short, with what fetches the rest. */
internal class CutShort(val id: String, val timestamp: Long, val longText: ByteArray)

internal fun SignalMessageDatabase.pendingLongTexts(): List<CutShort> =
    readableDatabase.rawQuery("SELECT id, timestamp, long_text FROM messages WHERE long_text IS NOT NULL ORDER BY timestamp DESC", null)
        .use { c -> buildList { while (c.moveToNext()) add(CutShort(c.getString(0), c.getLong(1), c.getBlob(2))) } }

/** The whole [text] of [row], unless an edit or a delete has replaced what it was. */
internal fun SignalMessageDatabase.setWholeText(row: CutShort, text: String, styles: List<TextStyleRange>) {
    writableDatabase.execSQL(
        "UPDATE messages SET text_body = ?, text_styles = ?, long_text = NULL WHERE id = ? AND long_text = ?",
        arrayOf<Any?>(text, encodeTextStyles(styles), row.id, row.longText),
    )
    notifyChanged()
}

/** The rest of [row]'s text can't be had: what there is ends in "…". */
internal fun SignalMessageDatabase.dropPendingLongText(row: CutShort) {
    writableDatabase.execSQL(
        "UPDATE messages SET text_body = text_body || '…', long_text = NULL WHERE id = ? AND long_text = ?",
        arrayOf<Any?>(row.id, row.longText),
    )
    notifyChanged()
}
