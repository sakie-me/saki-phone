package app.sakixi.telephone

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts

/** Store a contact's line, work or home, in the card data DAVx5 keeps for properties it does not know. */
object SharedLine {
    private const val ROW = "x.davdroid/unknown-properties"
    private const val ACCOUNTS = "at.bitfire.davdroid%"
    private const val PROPERTY = "X-SAKI-LINE"
    private val LINE = Regex("(?im)^$PROPERTY(?:;[^:\\r\\n]*)?:[ \\t]*(work|home)[ \\t]*$")
    private val ANY = Regex("(?im)^$PROPERTY[;:][^\\r\\n]*(?:\\r?\\n[ \\t][^\\r\\n]*)*\\r?\\n")

    /** Tell whether some contacts come from an address book synced by DAVx5. */
    fun isAvailable(ctx: Context): Boolean = runCatching {
        ctx.contentResolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID),
            "${RawContacts.DELETED} = 0 AND ${RawContacts.ACCOUNT_TYPE} LIKE ?", arrayOf(ACCOUNTS), "${RawContacts._ID} LIMIT 1")?.use { it.moveToFirst() }
    }.getOrNull() ?: false

    /** Return true for work, false for home, null when the card does not say. */
    fun isWork(ctx: Context, contactId: Long): Boolean? = runCatching {
        ctx.contentResolver.query(Data.CONTENT_URI, arrayOf(Data.DATA1), "${Data.CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?",
            arrayOf(contactId.toString(), ROW), null)?.use { c ->
            while (c.moveToNext()) valueIn(c.getString(0))?.let { return@use it }
            null
        }
    }.getOrNull()

    /** Write the choice in each synced card of the contact; return true if there was one. */
    fun set(ctx: Context, contactId: Long, work: Boolean): Boolean = runCatching {
        val cards = ArrayList<Long>()
        ctx.contentResolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID),
            "${RawContacts.CONTACT_ID} = ? AND ${RawContacts.DELETED} = 0 AND ${RawContacts.ACCOUNT_TYPE} LIKE ?",
            arrayOf(contactId.toString(), ACCOUNTS), null)?.use { while (it.moveToNext()) cards += it.getLong(0) }
        for (card in cards) {
            var row: Long? = null; var text: String? = null
            ctx.contentResolver.query(Data.CONTENT_URI, arrayOf(Data._ID, Data.DATA1), "${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?",
                arrayOf(card.toString(), ROW), null)?.use { if (it.moveToFirst()) { row = it.getLong(0); text = it.getString(1) } }
            if (valueIn(text) == work) continue   // Writing the same value would trigger a sync.
            val v = ContentValues().apply { put(Data.DATA1, withValue(text, work)) }
            row?.let { ctx.contentResolver.update(ContentUris.withAppendedId(Data.CONTENT_URI, it), v, null, null) }
                ?: ctx.contentResolver.insert(Data.CONTENT_URI, v.apply { put(Data.RAW_CONTACT_ID, card); put(Data.MIMETYPE, ROW) })
        }
        cards.isNotEmpty()
    }.getOrDefault(false)

    private fun valueIn(vcard: String?): Boolean? = vcard?.let { LINE.find(it) }?.let { it.groupValues[1].equals("work", ignoreCase = true) }

    /** Return the vCard with the line property set, the rest unchanged. */
    private fun withValue(vcard: String?, work: Boolean): String {
        val property = "$PROPERTY:${if (work) "work" else "home"}\r\n"
        val kept = vcard?.replace(ANY, "").orEmpty()
        val end = kept.lastIndexOf("END:VCARD", ignoreCase = true)
        return if (end < 0) "BEGIN:VCARD\r\nVERSION:3.0\r\n${property}END:VCARD\r\n" else kept.substring(0, end) + property + kept.substring(end)
    }
}
