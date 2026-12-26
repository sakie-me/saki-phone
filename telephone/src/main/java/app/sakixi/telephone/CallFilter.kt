package app.sakixi.telephone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallScreeningService
import android.telecom.PhoneAccountHandle

// Silently reject unknown callers, spoofed numbers and French telemarketing, as set in OPTIONS.
class CallFilterService : CallScreeningService() {
    override fun onScreenCall(d: Call.Details) {
        val allow = CallResponse.Builder().build()
        if (d.callDirection != Call.Details.DIRECTION_INCOMING) { respondToCall(d, allow); return }
        // Android 16 gives screening apps no line: ask which SIM is ringing.
        val line = d.accountHandle ?: Lines.ringingLine(this)
        val n = d.handle?.schemeSpecificPart.orEmpty()
        val telemarketing = LinePrefs.applies(this, LinePrefs.Filter.TELEMARKETING, line) &&
            (CallerChecks.isSpoofed(d) || CallerChecks.isLikelyTelemarketing(this, n))
        if (!telemarketing && !LinePrefs.applies(this, LinePrefs.Filter.UNKNOWN, line)) { respondToCall(d, allow); return }
        if (n.isNotBlank() && CallFilter.isKnown(this, n)) { respondToCall(d, allow); return }
        respondToCall(d, CallResponse.Builder()
            .setDisallowCall(true)
            .setRejectCall(true)
            .setSkipCallLog(false)
            .setSkipNotification(true)
            .build())
        CallFilter.notifyBlocked(this, n, line)
    }
}

object CallFilter {
    private const val CHANNEL = "appel_filtre"

    fun isOn(ctx: Context) = ctx.getSharedPreferences("tel", Context.MODE_PRIVATE).getBoolean("filtre", false)
    fun set(ctx: Context, on: Boolean) = ctx.getSharedPreferences("tel", Context.MODE_PRIVATE).edit().putBoolean("filtre", on).apply()

    /** Tell whether n is a contact, the voicemail or a number called in the last 30 days. */
    fun isKnown(ctx: Context, n: String): Boolean {
        if (isVoicemail(ctx, n)) return true
        val contact = runCatching {
            ctx.contentResolver.query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(n)),
                arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)?.use { it.moveToFirst() }
        }.getOrNull()
        // Contacts not readable: let it ring.
        if (contact == null || contact) return true
        val country = CountryCodes.country(ctx)
        val since = System.currentTimeMillis() - 30L * 86_400_000L
        return runCatching {
            ctx.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER),
                "${CallLog.Calls.TYPE} = ? AND ${CallLog.Calls.DATE} > ?", arrayOf(CallLog.Calls.OUTGOING_TYPE.toString(), since.toString()), null)
                ?.use { c ->
                    var found = false
                    while (!found && c.moveToNext()) found = android.telephony.PhoneNumberUtils.areSamePhoneNumber(c.getString(0).orEmpty(), n, country)
                    found
                } ?: false
        }.getOrDefault(false)
    }

    /** Notify a rejected call without sound or vibration. */
    fun notifyBlocked(ctx: Context, n: String, line: PhoneAccountHandle?) = runCatching {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.fi_canal), NotificationManager.IMPORTANCE_LOW))
        val who = if (n.isBlank()) ctx.getString(R.string.numero_masque) else ContactBook.formatNumber(ctx, n).ifEmpty { n }
        val recents = PendingIntent.getActivity(ctx, 3,
            Intent(Intent.ACTION_VIEW).setClass(ctx, TelephoneActivity::class.java).setType(CallLog.Calls.CONTENT_TYPE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.sym_call_missed)
            .setContentTitle(ctx.getString(R.string.fi_titre))
            .setContentText(who)
            .setContentIntent(recents)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_MISSED_CALL)
        if (n.isNotBlank()) b.addAction(Notification.Action.Builder(null, ctx.getString(R.string.fi_rappeler), PendingIntent.getActivity(ctx, n.hashCode(),
            callBack(ctx, n, line).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)).build())
        nm.notify("filtre", n.hashCode(), b.build())
    }

    /** Build the call-back request; when the line is to be asked, it opens the dialpad. */
    private fun callBack(ctx: Context, n: String, line: PhoneAccountHandle?): Intent {
        val uri = Uri.fromParts("tel", n, null)
        val called = line?.takeIf { LinePrefs.callsBackOnSameLine(ctx) }?.let { Lines.of(ctx, it) }
        if (called == null && Lines.mustAsk(ctx, n)) return Intent(Intent.ACTION_DIAL, uri).setClass(ctx, TelephoneActivity::class.java)
        return Intent(Intent.ACTION_CALL, uri).putExtras(Lines.callExtras(ctx, n, null, called))
    }

    fun clearNotification(ctx: Context) = runCatching {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.activeNotifications.filter { it.tag == "filtre" }.forEach { nm.cancel(it.tag, it.id) }
    }
}
