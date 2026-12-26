package app.sakixi.telephone

import android.content.Context
import android.telecom.PhoneAccountHandle

/** Store the choices made for each line. */
object LinePrefs {
    /** Call filters that can be set line by line; key = ids of the lines left out. */
    enum class Filter(val key: String) { UNKNOWN("lignes_sans_filtre"), TELEMARKETING("lines_without_telemarketing_filter") }

    /** Values of outgoing that are not a line id. */
    const val LIKE_ANDROID = ""
    const val ASK = "ask"

    private const val OUTGOING = "outgoing_line"
    private const val SAME_LINE = "call_back_same_line"
    private const val COLORS = "sim_colors"
    private const val SYNC = "sync_contact_lines"
    private const val WORK = "ligne_pro"            // line id
    private const val SHARED = "lignes_partagees"   // true once Lines.shareOldChoices has run

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tel", Context.MODE_PRIVATE)

    // ---- Filters per line

    fun isOn(ctx: Context, filter: Filter) = when (filter) {
        Filter.UNKNOWN -> CallFilter.isOn(ctx)
        Filter.TELEMARKETING -> CallerChecks.refuseTelemarketing(ctx)
    }

    /** Switch a filter; if every line was left out, it covers them all again. */
    fun setOn(ctx: Context, filter: Filter, on: Boolean) {
        if (on && leavesOutAll(ctx, leftOut(ctx, filter))) saveLeftOut(ctx, filter, emptySet())
        when (filter) {
            Filter.UNKNOWN -> CallFilter.set(ctx, on)
            Filter.TELEMARKETING -> CallerChecks.setRefuseTelemarketing(ctx, on)
        }
    }

    /** Return the ids of the lines a filter leaves out; without its own list, those of the unknown-caller filter. */
    private fun leftOut(ctx: Context, filter: Filter): Set<String> =
        prefs(ctx).run { getStringSet(filter.key, null) ?: getStringSet(Filter.UNKNOWN.key, null) }.orEmpty()

    private fun saveLeftOut(ctx: Context, filter: Filter, ids: Set<String>) {
        val telemarketing = leftOut(ctx, Filter.TELEMARKETING)
        prefs(ctx).edit().putStringSet(Filter.TELEMARKETING.key, telemarketing).putStringSet(filter.key, ids).apply()
    }

    private fun leavesOutAll(ctx: Context, ids: Set<String>) = Lines.all(ctx).let { l -> l.isNotEmpty() && l.all { it.handle.id in ids } }

    fun covers(ctx: Context, filter: Filter, line: Lines.Line) = line.handle.id !in leftOut(ctx, filter)

    /** Switch a filter on one line; leaving out the last line switches the filter off. */
    fun toggleLine(ctx: Context, filter: Filter, line: Lines.Line) {
        val id = line.handle.id
        val ids = leftOut(ctx, filter).let { if (id in it) it - id else it + id }
        if (leavesOutAll(ctx, ids)) { saveLeftOut(ctx, filter, emptySet()); setOn(ctx, filter, false) }
        else saveLeftOut(ctx, filter, ids)
    }

    /** Tell whether a filter applies to a call; an unidentified line rings when the filter leaves one out. */
    fun applies(ctx: Context, filter: Filter, h: PhoneAccountHandle?): Boolean {
        if (!isOn(ctx, filter)) return false
        if (Lines.all(ctx).size == 1) return true
        val out = leftOut(ctx, filter)
        return out.isEmpty() || (h != null && h.id !in out)
    }

    // ---- Outgoing calls

    /** Return LIKE_ANDROID, ASK or a line id; a line that is gone counts as LIKE_ANDROID. */
    fun outgoing(ctx: Context): String {
        val v = prefs(ctx).getString(OUTGOING, LIKE_ANDROID)!!
        return if (v == ASK || Lines.all(ctx).any { it.handle.id == v }) v else LIKE_ANDROID
    }

    /** Move to the next choice: like Android, each line, ask. */
    fun nextOutgoing(ctx: Context) {
        val choices = listOf(LIKE_ANDROID) + Lines.all(ctx).map { it.handle.id } + ASK
        prefs(ctx).edit().putString(OUTGOING, choices[(choices.indexOf(outgoing(ctx)) + 1) % choices.size]).apply()
    }

    fun callsBackOnSameLine(ctx: Context) = prefs(ctx).getBoolean(SAME_LINE, false)
    fun setCallsBackOnSameLine(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(SAME_LINE, on).apply()

    // ---- Display

    fun showsColors(ctx: Context) = prefs(ctx).getBoolean(COLORS, true)
    fun setShowsColors(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean(COLORS, on).apply(); Lines.refresh() }

    // ---- Contact lines in synced cards

    /** Tell whether contact lines are written in synced cards; on by default if some already were. */
    fun syncs(ctx: Context) = prefs(ctx).run { getBoolean(SYNC, getBoolean(SHARED, false) || contains(WORK)) }
    fun setSyncs(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(SYNC, on).putBoolean(SHARED, false).apply()

    fun areOldChoicesShared(ctx: Context) = prefs(ctx).getBoolean(SHARED, false)
    fun setOldChoicesShared(ctx: Context) = prefs(ctx).edit().putBoolean(SHARED, true).apply()

    fun workLineId(ctx: Context): String? = prefs(ctx).getString(WORK, null)
    fun setWorkLine(ctx: Context, line: Lines.Line) = prefs(ctx).edit().putString(WORK, line.handle.id).apply()
}
