package app.sakixi.telephone

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import app.sakixi.Palette

/** Manage the phone lines (SIM cards and eSIMs); with a single line, nothing shows. */
object Lines {
    data class Line(val handle: PhoneAccountHandle, val label: String, val color: Int? = null)

    // Read at most every 2 s: the lists are drawn on every frame.
    @Volatile private var cache: Pair<Long, List<Line>>? = null
    @Volatile private var fakeMode = false

    fun all(ctx: Context): List<Line> {
        cache?.let { (t, l) -> if (System.currentTimeMillis() - t < 2000) return l }
        val f = fake(ctx)
        fakeMode = f != null
        var lines = numbered(f ?: read(ctx))
        if (!LinePrefs.showsColors(ctx)) lines = lines.map { it.copy(color = null) }
        cache = System.currentTimeMillis() to lines
        return lines
    }

    /** Read the lines again on the next call. */
    fun refresh() { cache = null }

    /** Put a number before names that look the same once shortened. */
    private fun numbered(lines: List<Line>): List<Line> = lines.mapIndexed { i, l ->
        if (lines.count { short(it.label) == short(l.label) } > 1) l.copy(label = "${i + 1} · ${l.label}") else l
    }

    @SuppressLint("MissingPermission")
    private fun read(ctx: Context): List<Line> {
        val tm = ctx.getSystemService(TelecomManager::class.java) ?: return emptyList()
        val handles = runCatching { tm.callCapablePhoneAccounts }.getOrDefault(emptyList())
        return handles.mapIndexed { i, h ->
            val label = runCatching { tm.getPhoneAccount(h)?.label?.toString() }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: ctx.getString(R.string.ap_ligne, i + 1)
            Line(h, label, simColor(ctx, h))
        }
    }

    /** Return the SIM's colour; PhoneAccount.highlightColor stays empty on Android 16. */
    @SuppressLint("MissingPermission")
    private fun simColor(ctx: Context, h: PhoneAccountHandle): Int? = runCatching {
        val sub = ctx.getSystemService(TelephonyManager::class.java).getSubscriptionId(h)
        ctx.getSystemService(SubscriptionManager::class.java).getActiveSubscriptionInfo(sub)?.iconTint?.takeIf { it != 0 }
    }.getOrNull()

    fun isMulti(ctx: Context) = all(ctx).size > 1

    /** Return the line, or null when there is only one. */
    fun of(ctx: Context, h: PhoneAccountHandle?): Line? {
        val lines = all(ctx).takeIf { it.size > 1 } ?: return null
        if (h == null) return null
        return (lines.firstOrNull { it.handle == h } ?: lines.firstOrNull { it.handle.id == h.id })
            ?: lines.first().takeIf { isFake(ctx) }
    }

    /** Return the line from CallLog.Calls.PHONE_ACCOUNT_ID, or null when there is only one line. */
    fun ofLogId(lines: List<Line>, id: String?): Line? =
        if (lines.size < 2 || id.isNullOrBlank()) null else lines.firstOrNull { it.handle.id == id }

    // ---- SIM colour

    /** Return the SIM colour set in Android, shifted until it stands out on the theme's background. */
    fun color(line: Line): Int {
        val base = (line.color ?: return Palette.TEXT_SECONDARY) or 0xFF000000.toInt()
        for (step in 0..10) {
            val c = blend(base, Palette.TEXT, step / 10f)
            if (contrast(c, Palette.BACKGROUND) >= 3f) return c
        }
        return Palette.TEXT
    }

    /** Return black or white, whichever reads better on this fill. */
    fun textOn(fill: Int): Int = if (contrast(fill, Color.BLACK) >= contrast(fill, Color.WHITE)) Color.BLACK else Color.WHITE

    /** Draw the small colour square that goes before a line's name. */
    fun drawMark(c: Canvas, line: Line, x: Float, baseline: Float, size: Float) {
        markPaint.color = color(line)
        c.drawRect(x, baseline - size, x + size, baseline, markPaint)
    }
    private val markPaint = Paint()

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun mix(x: Int, y: Int) = (x + (y - x) * t).toInt()
        return Color.rgb(mix(Color.red(a), Color.red(b)), mix(Color.green(a), Color.green(b)), mix(Color.blue(a), Color.blue(b)))
    }
    private fun contrast(a: Int, b: Int): Float {
        val x = Color.luminance(a); val y = Color.luminance(b)
        return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
    }

    // ---- Incoming line

    /** Return the line whose SIM is ringing, if exactly one is. */
    @SuppressLint("MissingPermission")
    fun ringingLine(ctx: Context): PhoneAccountHandle? = runCatching {
        val tc = ctx.getSystemService(TelecomManager::class.java)
        val tm = ctx.getSystemService(TelephonyManager::class.java)
        tc.callCapablePhoneAccounts.filter { h ->
            val sub = tm.getSubscriptionId(h)
            sub != SubscriptionManager.INVALID_SUBSCRIPTION_ID &&
                tm.createForSubscriptionId(sub).callStateForSubscription == TelephonyManager.CALL_STATE_RINGING
        }.singleOrNull()
    }.getOrNull()

    // ---- Outgoing line

    @SuppressLint("MissingPermission")
    private fun androidDefault(ctx: Context): PhoneAccountHandle? =
        runCatching { ctx.getSystemService(TelecomManager::class.java)?.getDefaultOutgoingPhoneAccount("tel") }.getOrNull()

    /** Return the line picked in the options for outgoing calls, or null. */
    fun preferred(ctx: Context): Line? = LinePrefs.outgoing(ctx).let { id -> all(ctx).firstOrNull { it.handle.id == id } }

    /** Return the line a call goes out on, or null when the choice comes at call time. */
    fun outgoing(ctx: Context, chosen: Line?): Line? {
        val lines = all(ctx).takeIf { it.size > 1 } ?: return null
        val h = (chosen ?: preferred(ctx))?.handle
            ?: if (LinePrefs.outgoing(ctx) == LinePrefs.ASK) null else androidDefault(ctx)
        return lines.firstOrNull { it.handle == h }
    }

    /** Tell whether to ask for the line before calling this number; never for emergencies. */
    fun mustAsk(ctx: Context, number: String): Boolean =
        isMulti(ctx) && LinePrefs.outgoing(ctx) == LinePrefs.ASK && !isEmergency(ctx, number) && ofNumber(ctx, number) == null

    private fun isEmergency(ctx: Context, number: String): Boolean =
        runCatching { ctx.getSystemService(TelephonyManager::class.java)?.isEmergencyNumber(number) }.getOrNull() ?: true

    /** Return the line after this one, in Android's order. */
    fun next(ctx: Context, current: Line?): Line? {
        val lines = all(ctx).takeIf { it.size > 1 } ?: return null
        return lines[(lines.indexOfFirst { it.handle == current?.handle } + 1) % lines.size]
    }

    // ---- Work line

    /** Return the line picked in the options, else guessed from its name, else the last one. */
    fun work(ctx: Context): Line? {
        val lines = all(ctx).takeIf { it.size > 1 } ?: return null
        val id = LinePrefs.workLineId(ctx)
        return lines.firstOrNull { it.handle.id == id } ?: lines.firstOrNull { WORK_NAME.containsMatchIn(it.label) } ?: lines.last()
    }
    private val WORK_NAME = Regex("\\b(pro|work|business|travail|arbeit|werk|lavoro|trabajo)\\b", RegexOption.IGNORE_CASE)

    /** Return the contact's line; the synced card wins over the phone's own choice, which a sync may erase. */
    fun ofContact(ctx: Context, contactId: Long): Line? {
        val lines = all(ctx).takeIf { it.size > 1 } ?: return null
        val local = localLine(ctx, contactId, lines)
        val shared = (if (LinePrefs.syncs(ctx)) SharedLine.isWork(ctx, contactId) else null) ?: return local
        val work = work(ctx)
        if (shared) return work
        return local?.takeIf { it.handle != work?.handle } ?: lines.firstOrNull { it.handle != work?.handle }
    }

    private fun localLine(ctx: Context, contactId: Long, lines: List<Line>): Line? = runCatching {
        ctx.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.PREFERRED_PHONE_ACCOUNT_COMPONENT_NAME, Phone.PREFERRED_PHONE_ACCOUNT_ID),
            "${Phone.CONTACT_ID} = ? AND ${Phone.PREFERRED_PHONE_ACCOUNT_ID} IS NOT NULL", arrayOf(contactId.toString()), null)?.use { c ->
            while (c.moveToNext()) {
                val cn = c.getString(0)?.let(ComponentName::unflattenFromString) ?: continue
                lines.firstOrNull { it.handle.componentName == cn && it.handle.id == c.getString(1) }?.let { return@use it }
            }
            null
        }
    }.getOrNull()

    /** Copy the choices kept on the phone into the cards that have none, once. */
    fun shareOldChoices(ctx: Context) {
        val lines = all(ctx).takeIf { it.size > 1 && !isFake(ctx) } ?: return
        if (!LinePrefs.syncs(ctx) || LinePrefs.areOldChoicesShared(ctx)) return
        runCatching {
            val ids = HashSet<Long>()
            ctx.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.CONTACT_ID), "${Phone.PREFERRED_PHONE_ACCOUNT_ID} IS NOT NULL", null, null)
                ?.use { while (it.moveToNext()) ids += it.getLong(0) }
            for (id in ids) if (SharedLine.isWork(ctx, id) == null) localLine(ctx, id, lines)?.let { SharedLine.set(ctx, id, it.handle == work(ctx)?.handle) }
            LinePrefs.setOldChoicesShared(ctx)
        }
    }

    /** Return the line of the contact who has this number, or null. */
    fun ofNumber(ctx: Context, number: String): Line? =
        if (!isMulti(ctx)) null else CallHistory.lookup(ctx, number).second?.let { ofContact(ctx, it) }

    /** Set the line for all the contact's numbers, and in its synced card if wanted; return false if Android refused. */
    fun setForContact(ctx: Context, contactId: Long, line: Line): Boolean {
        val shared = LinePrefs.syncs(ctx) && SharedLine.set(ctx, contactId, line.handle == work(ctx)?.handle)
        val local = runCatching {
            ctx.contentResolver.update(ContactsContract.Data.CONTENT_URI, ContentValues().apply {
                put(Phone.PREFERRED_PHONE_ACCOUNT_COMPONENT_NAME, line.handle.componentName.flattenToString())
                put(Phone.PREFERRED_PHONE_ACCOUNT_ID, line.handle.id)
            }, "${ContactsContract.Data.CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?", arrayOf(contactId.toString(), Phone.CONTENT_ITEM_TYPE)) > 0
        }.getOrDefault(false)
        return local || shared
    }

    /** Shorten a line's name to 12 characters. */
    fun short(label: String) = label.uppercase(java.util.Locale.FRENCH).let { if (it.length > 12) it.take(11) + "…" else it }

    /** Return the placeCall extras; emergency numbers get no line, so Android uses any that works. */
    fun callExtras(ctx: Context, number: String, chosen: Line?, calledLine: Line? = null): android.os.Bundle {
        val b = android.os.Bundle()
        if (!isMulti(ctx) || isEmergency(ctx, number)) return b
        val line = chosen ?: ofNumber(ctx, number) ?: calledLine ?: preferred(ctx)
        if (line != null && !isFake(ctx)) b.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, line.handle)
        return b
    }

    // ---- Debug builds only, fake lines: adb shell setprop debug.saki.lines "Home=#3C5ABB,Work" (empty = off)
    private fun isDebuggable(ctx: Context) = ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    private fun isFake(ctx: Context) = all(ctx).let { fakeMode }
    private fun fake(ctx: Context): List<Line>? {
        if (!isDebuggable(ctx)) return null
        val v = runCatching {
            ProcessBuilder("getprop", "debug.saki.lines").start().inputStream.bufferedReader().readText().trim()
        }.getOrNull()
        if (v.isNullOrEmpty()) return null
        val cn = ComponentName(ctx.packageName, "fake")
        return v.split(",").mapIndexed { i, s ->
            Line(PhoneAccountHandle(cn, "fake$i"), s.substringBefore('=').trim(), runCatching { Color.parseColor(s.substringAfter('=').trim()) }.getOrNull())
        }
    }
}
