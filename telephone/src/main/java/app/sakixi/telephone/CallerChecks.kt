package app.sakixi.telephone

import android.content.Context
import android.telecom.Call
import android.telecom.Connection

// Detect, offline, failed caller IDs (STIR/SHAKEN) and French automated-call ranges (ARCEP 2022-1583, 2.3.7a).
object CallerChecks {
    private const val OPTION = "refuse_telemarketing"

    /** Mainland France, national format (0ZAB). */
    private val FRANCE = setOf("0162", "0163", "0270", "0271", "0377", "0378", "0424", "0425", "0568", "0569", "0948", "0949")

    /** Overseas, national format (0ZABP), by country code. Saint-Pierre-et-Miquelon has none. */
    private val OVERSEAS = mapOf(
        "590" to setOf("09475"),            // Guadeloupe, Saint-Martin, Saint-Barthélemy
        "594" to setOf("09476"),            // French Guiana
        "596" to setOf("09477"),            // Martinique
        "262" to setOf("09478", "09479"),   // Mayotte, La Réunion
    )

    /** Calling codes, for numbers in national format (0...). */
    private val LOCAL_CODES = mapOf("fr" to "33", "gp" to "590", "mf" to "590", "bl" to "590", "gf" to "594", "mq" to "596", "re" to "262", "yt" to "262")

    fun refuseTelemarketing(ctx: Context) = ctx.getSharedPreferences("tel", Context.MODE_PRIVATE).getBoolean(OPTION, false)
    fun setRefuseTelemarketing(ctx: Context, on: Boolean) = ctx.getSharedPreferences("tel", Context.MODE_PRIVATE).edit().putBoolean(OPTION, on).apply()

    fun isSpoofed(d: Call.Details?): Boolean = d?.callerNumberVerificationStatus == Connection.VERIFICATION_STATUS_FAILED

    /** Tell whether a number is in a French range reserved for automated calls. */
    fun isLikelyTelemarketing(raw: String, country: String): Boolean {
        val digits = raw.filter { it.isDigit() }
        if (digits.isEmpty()) return false
        val international = raw.trimStart().startsWith("+") || digits.startsWith("00")
        val (code, national) = if (international) {
            val rest = digits.removePrefix("00")
            val cc = (OVERSEAS.keys + "33").firstOrNull { rest.startsWith(it) } ?: return false
            cc to "0" + rest.removePrefix(cc)
        } else {
            (LOCAL_CODES[country] ?: return false) to digits
        }
        return if (code == "33") national.take(4) in FRANCE else national.take(5) in OVERSEAS[code].orEmpty()
    }

    fun isLikelyTelemarketing(ctx: Context, raw: String) = isLikelyTelemarketing(raw, CountryCodes.country(ctx))
}
