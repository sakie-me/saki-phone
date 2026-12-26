package app.sakixi.telephone

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.CommonDataKinds.Website
import android.provider.ContactsContract.Intents.Insert

/** Read the contact requests sent by other apps. */
object ContactRequests {
    private val VIEW_TYPES = setOf(ContactsContract.Contacts.CONTENT_ITEM_TYPE, ContactsContract.Contacts.CONTENT_TYPE)

    /** Tell whether another app wants to see a contact or the list. */
    fun isForContacts(i: Intent) = i.action == ContactsContract.QuickContact.ACTION_QUICK_CONTACT ||
        (i.selector ?: i).hasCategory(Intent.CATEGORY_APP_CONTACTS) ||
        i.action == Intent.ACTION_VIEW && (i.type in VIEW_TYPES || i.data?.authority == ContactsContract.AUTHORITY)

    /** Return the id behind a contact address, null if it is gone or is not a contact. */
    fun contactId(ctx: Context, uri: Uri?): Long? {
        if (uri?.authority != ContactsContract.AUTHORITY || uri.pathSegments.firstOrNull() != "contacts" || uri.pathSegments.size < 2) return null
        return runCatching { ContactsContract.Contacts.lookupContact(ctx.contentResolver, uri)?.let(android.content.ContentUris::parseId) }.getOrNull()
    }

    /** Return the stable address of a contact. */
    fun contactUri(ctx: Context, id: Long): Uri? = runCatching {
        ContactsContract.Contacts.getLookupUri(ctx.contentResolver, android.content.ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id))
    }.getOrNull()

    /** Return the contact that owns a "tel:" number or a "mailto:" address. */
    fun owner(ctx: Context, uri: Uri?): Long? {
        val value = uri?.schemeSpecificPart?.takeIf { it.isNotBlank() } ?: return null
        val (table, column) = if (uri.scheme == "mailto") Email.CONTENT_LOOKUP_URI to Email.CONTACT_ID
            else ContactsContract.PhoneLookup.CONTENT_FILTER_URI to ContactsContract.PhoneLookup.CONTACT_ID
        return runCatching {
            ctx.contentResolver.query(Uri.withAppendedPath(table, Uri.encode(value)), arrayOf(column), null, null, null)
                ?.use { if (it.moveToFirst()) it.getLong(0) else null }
        }.getOrNull()
    }

    /** Add the details sent with a request, without the ones the contact already has. */
    fun fill(e: ContactEdit, i: Intent) {
        i.getStringExtra(Insert.NAME)?.let { if (e.name.isBlank()) e.name = it.trim() }
        addNumber(e, i.getStringExtra(Insert.PHONE), i.extras?.get(Insert.PHONE_TYPE))
        addNumber(e, i.getStringExtra(Insert.SECONDARY_PHONE), i.extras?.get(Insert.SECONDARY_PHONE_TYPE))
        addNumber(e, i.getStringExtra(Insert.TERTIARY_PHONE), i.extras?.get(Insert.TERTIARY_PHONE_TYPE))
        for (key in listOf(Insert.EMAIL, Insert.SECONDARY_EMAIL, Insert.TERTIARY_EMAIL)) addLink(e, SocialLinks.EMAIL, i.getStringExtra(key))
        addAddress(e, i.getStringExtra(Insert.POSTAL), i.extras?.get(Insert.POSTAL_TYPE))
        for (row in i.getParcelableArrayListExtra(Insert.DATA, ContentValues::class.java).orEmpty()) addRow(e, row)
        i.data?.takeIf { it.scheme == "tel" }?.let { addNumber(e, it.schemeSpecificPart, null) }
        i.data?.takeIf { it.scheme == "mailto" }?.let { addLink(e, SocialLinks.EMAIL, it.schemeSpecificPart) }
    }

    private fun addRow(e: ContactEdit, row: ContentValues) {
        val value = row.getAsString(ContactsContract.Data.DATA1)
        val type = row.getAsInteger(ContactsContract.Data.DATA2)
        when (row.getAsString(ContactsContract.Data.MIMETYPE)) {
            StructuredName.CONTENT_ITEM_TYPE -> if (e.name.isBlank()) e.name = value?.trim()
                ?: listOfNotNull(row.getAsString(StructuredName.GIVEN_NAME), row.getAsString(StructuredName.FAMILY_NAME)).joinToString(" ").trim()
            Phone.CONTENT_ITEM_TYPE -> addNumber(e, value, type)
            Email.CONTENT_ITEM_TYPE -> addLink(e, SocialLinks.EMAIL, value)
            Website.CONTENT_ITEM_TYPE -> addLink(e, SocialLinks.WEB, value)
            StructuredPostal.CONTENT_ITEM_TYPE -> addAddress(e, value, type)
        }
    }

    private fun addNumber(e: ContactEdit, number: String?, type: Any?) {
        val n = number?.trim().orEmpty()
        if (n.isEmpty() || e.numbers.any { ContactBook.isSameNumber(it.number, n) }) return
        e.numbers += NumberEdit(null, n, type as? Int ?: Phone.TYPE_MOBILE)
    }

    private fun addLink(e: ContactEdit, service: String, value: String?) {
        val v = value?.trim().orEmpty()
        if (v.isNotEmpty() && e.links.none { it.value.equals(v, true) }) e.links += LinkEdit(null, service, v)
    }

    private fun addAddress(e: ContactEdit, text: String?, type: Any?) {
        val t = text?.trim().orEmpty()
        if (t.isNotEmpty() && e.addresses.none { it.text.equals(t, true) }) e.addresses += AddressEdit(null, t, type as? Int ?: StructuredPostal.TYPE_HOME)
    }
}
