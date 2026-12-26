package app.sakixi.telephone

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.sakixi.Palette

/** Store the options on the device. */
object PhonePrefs {
    private const val MAX = 6
    /** Return the default messages, worded without gender agreement. */
    fun defaultMessages(ctx: Context) = listOf(
        ctx.getString(R.string.msg_1), ctx.getString(R.string.msg_2), ctx.getString(R.string.msg_3),
    )
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("tel", Context.MODE_PRIVATE)

    /** Return the quick messages; the list may be empty. */
    fun messages(ctx: Context): List<String> =
        prefs(ctx).getString("messages", null)?.split('\n')?.filter { it.isNotBlank() } ?: defaultMessages(ctx)

    fun saveMessages(ctx: Context, l: List<String>) {
        val clean = l.map { it.replace('\n', ' ').trim() }.filter { it.isNotEmpty() }.take(MAX)
        prefs(ctx).edit().putString("messages", clean.joinToString("\n")).apply()
    }

    const val MAX_MESSAGES = MAX

    /** Return the labels of the name styles: 0 = FIRST LAST (default), 1 = First LAST, 2 = First Last. */
    fun nameStyleLabels(ctx: Context) = listOf(ctx.getString(R.string.noms_0), ctx.getString(R.string.noms_1), ctx.getString(R.string.noms_2))
    fun nameStyle(ctx: Context) = prefs(ctx).getInt("noms", 0).coerceIn(0, 2)
    fun setNameStyle(ctx: Context, s: Int) { prefs(ctx).edit().putInt("noms", s).apply() }

    /** Capitalize each word, also after a hyphen (Jean-Pierre). */
    private fun capitalize(s: String): String {
        val b = StringBuilder(s.length); var atStart = true
        for (c in s) { b.append(if (atStart) c.uppercaseChar() else c); atStart = c == ' ' || c == '-' }
        return b.toString()
    }

    /** Write a name in the chosen style; without a family name, "First LAST" becomes "First Last". */
    fun displayName(ctx: Context, name: String): String = when (nameStyle(ctx)) {
        0 -> name.uppercase(java.util.Locale.FRENCH)
        1 -> {
            val family = ContactBook.familyNames[name]
            val i = if (family == null) -1 else name.lastIndexOf(family, ignoreCase = true)
            if (family == null || i < 0) capitalize(name)
            else capitalize(name.substring(0, i)) + name.substring(i, i + family.length).uppercase(java.util.Locale.FRENCH) + capitalize(name.substring(i + family.length))
        }
        else -> capitalize(name)
    }
}

/** Show the options; the quick messages are saved on closing. */
@SuppressLint("ViewConstructor")
class OptionsPanel(ctx: Context, private val mono: Typeface, private val monoLight: Typeface, private val onCloseRequest: () -> Unit) : LinearLayout(ctx) {
    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()
    val isOpen get() = visibility == VISIBLE
    var onFilterChange: () -> Unit = {}
    var onDisplayChange: () -> Unit = {}
    private val filters = LinearLayout(ctx).apply { orientation = VERTICAL }
    private val simCards = LinearLayout(ctx).apply { orientation = VERTICAL }
    /** Update the rows that depend on the lines. */
    private val refreshers = ArrayList<() -> Unit>()
    private val rows = LinearLayout(ctx).apply { orientation = VERTICAL }
    private val addButton: TextView
    private val fields = ArrayList<EditText>()

    private fun cursor() = GradientDrawable().apply { setColor(Palette.ACCENT); setSize(dp(2f), dp(22f)) }
    private fun label(t: String) = TextView(context).apply {
        text = t; typeface = mono; textSize = 12f; letterSpacing = 0.12f; setTextColor(Palette.TEXT_SECONDARY)
    }
    private fun note(t: String) = TextView(context).apply {
        text = t; typeface = mono; textSize = 11f; letterSpacing = 0.08f; setTextColor(Palette.TEXT_SECONDARY); setLineSpacing(0f, 1.3f)
    }
    private fun action(t: String, color: Int = Palette.ACCENT, run: () -> Unit) = TextView(context).apply {
        text = t; typeface = mono; textSize = 12f; letterSpacing = 0.12f; setTextColor(color)
        setPadding(0, dp(14f), 0, dp(14f))
        setOnClickListener { performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK); run() }
    }

    /** Hold what a row shows on the right. */
    private class Value(val text: String, val isLit: Boolean = true)
    private fun onOff(on: Boolean) = Value(if (on) "ON" else "OFF", on)

    /** Add a row that acts on tap; `line` puts it under the row above, with the SIM's colour. */
    private fun LinearLayout.addRow(label: String, line: Lines.Line? = null, isShown: () -> Boolean = { true }, value: () -> Value, run: () -> Unit) {
        val state = TextView(context).apply { typeface = mono; textSize = 12f; letterSpacing = 0.12f; setPadding(dp(16f), 0, 0, 0) }
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(48f); setPadding(0, dp(8f), 0, dp(8f)) }
        val mark = View(context)
        if (line != null) row.addView(mark, LayoutParams(dp(9f), dp(9f)).apply { marginEnd = dp(13f) })
        row.addView(TextView(context).apply {
            text = label; typeface = monoLight; textSize = if (line != null) 16f else 18f; setTextColor(Palette.TEXT)
        }, LayoutParams(0, -2, 1f))
        row.addView(state)
        addView(row)
        val refreshRow = {
            if (line != null) mark.setBackgroundColor(Lines.color(Lines.of(context, line.handle) ?: line))
            row.visibility = if (isShown()) VISIBLE else GONE
            val v = value()
            state.text = v.text; state.setTextColor(if (v.isLit) Palette.ACCENT else Palette.TEXT_SECONDARY)
        }
        row.setOnClickListener {
            row.performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)
            run(); refreshRow(); refreshers.toList().forEach { it() }
        }
        refreshRow(); refreshers += refreshRow
    }

    private lateinit var scrollView: ScrollView

    init {
        orientation = VERTICAL
        setBackgroundColor(Palette.BACKGROUND)
        isClickable = true
        visibility = GONE
        setPadding(dp(28f), dp(72f), dp(28f), 0)
        setOnApplyWindowInsetsListener { v, ins ->
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight,
                ins.getInsets(WindowInsets.Type.ime()).bottom)
            ins
        }
        val header = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(ctx).apply { text = context.getString(R.string.opt_titre); typeface = mono; textSize = 15f; letterSpacing = 0.08f; setTextColor(Palette.TEXT) })
        header.addView(View(ctx), LayoutParams(0, 1, 1f))
        header.addView(action(context.getString(R.string.fermer)) { onCloseRequest() })
        addView(header)
        addView(View(ctx).apply { setBackgroundColor(Palette.ACCENT_LINE) }, LayoutParams(dp(28f), dp(2f)).apply { topMargin = dp(2f) })

        val body = LinearLayout(ctx).apply { orientation = VERTICAL }

        body.addView(filters)
        body.addView(simCards)

        body.addView(label(context.getString(R.string.po_affichage)).apply { setPadding(0, dp(40f), 0, 0) })
        body.addRow(context.getString(R.string.po_noms), value = { Value(PhonePrefs.nameStyleLabels(context)[PhonePrefs.nameStyle(context)]) }) {
            PhonePrefs.setNameStyle(context, (PhonePrefs.nameStyle(context) + 1) % 3); onDisplayChange()
        }

        body.addView(label(context.getString(app.sakixi.commun.R.string.theme_title)).apply { setPadding(0, dp(40f), 0, 0) })
        body.addView(app.sakixi.ThemeOptions.tiles(context, mono) {
            save()
            app.sakixi.ThemeOptions.reopenAt = scrollView.scrollY
            (context as? android.app.Activity)?.recreate()
        })

        body.addView(label(context.getString(R.string.opt_langue)).apply { setPadding(0, dp(40f), 0, 0) })
        body.addView(app.sakixi.languageRows(context, mono, monoLight, context.getString(R.string.langue_auto)))

        body.addView(label(context.getString(R.string.po_messages)).apply { setPadding(0, dp(40f), 0, dp(4f)) })
        body.addView(note(context.getString(R.string.po_messages_note)))
        body.addView(rows)
        addButton = action(context.getString(R.string.po_ajouter_msg)) {
            read().let { l -> if (l.size < PhonePrefs.MAX_MESSAGES) fill(l + "", focusLast = true) }
        }
        body.addView(addButton)
        body.addView(action(context.getString(R.string.po_retablir), Palette.TEXT_SECONDARY) {
            PhonePrefs.defaultMessages(context).let { PhonePrefs.saveMessages(context, it); fill(it) }
        }.apply { setPadding(0, dp(24f), 0, dp(32f)) })

        body.addView(label(context.getString(R.string.opt_gestes)).apply { setPadding(0, dp(8f), 0, dp(8f)) })
        body.addView(app.sakixi.gestureRows(context, mono, listOf(
            context.getString(R.string.g_tirer_contacts) to context.getString(R.string.g_chercher),
            context.getString(R.string.g_long_recent) to context.getString(R.string.g_actions),
            context.getString(R.string.g_long_effacer) to context.getString(R.string.g_tout_effacer),
        )).apply { setPadding(0, 0, 0, dp(40f)) })

        body.addView(label(context.getString(R.string.opt_apropos)).apply { setPadding(0, dp(8f), 0, dp(4f)) })
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty()
        body.addView(TextView(ctx).apply {
            text = "Saki Phone" + if (version.isNotEmpty()) "  ·  $version" else ""
            typeface = monoLight; textSize = 18f; setTextColor(Palette.TEXT); setPadding(0, dp(8f), 0, dp(4f))
        })
        body.addView(action(context.getString(R.string.opt_par), Palette.TEXT_SECONDARY) {
            runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://sakie.me")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }.apply { setPadding(0, dp(12f), 0, dp(12f)) })
        body.addView(note(context.getString(R.string.po_credits)).apply { setPadding(0, dp(4f), 0, dp(32f)) })
        body.addView(TextView(ctx).apply {
            text = "Made with care, curiosity,\nand a little stubbornness.\nThank you for using Saki Phone ღ\n\n- Sakuya"
            typeface = monoLight; textSize = 14f; setTextColor(Palette.TEXT); gravity = Gravity.CENTER
            setLineSpacing(dp(6f).toFloat(), 1f); setPadding(0, dp(8f), 0, dp(28f))
        }, LayoutParams(-1, -2))
        body.addView(android.widget.ImageView(ctx).apply {
            setImageResource(R.drawable.chibi); adjustViewBounds = true
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LayoutParams((resources.displayMetrics.widthPixels * 0.62f).toInt(), -2).apply { gravity = Gravity.CENTER_HORIZONTAL })

        scrollView = ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; addView(body)
        }
        addView(scrollView, LayoutParams(-1, 0, 1f))
    }

    /** Rebuild the rows that depend on the SIM cards in the phone. */
    private fun buildLineRows() {
        filters.removeAllViews(); simCards.removeAllViews(); refreshers.clear()
        val lines = Lines.all(context).takeIf { it.size > 1 }.orEmpty()

        filters.addView(label(context.getString(R.string.po_filtre)).apply { setPadding(0, dp(32f), 0, 0) })
        addFilter(LinePrefs.Filter.UNKNOWN, R.string.po_refuser, R.string.po_filtre_note, lines)
        addFilter(LinePrefs.Filter.TELEMARKETING, R.string.po_telemarketing, R.string.po_telemarketing_note, lines)
        if (lines.isNotEmpty()) buildSimCards(lines)
    }

    /** Add a filter, then the lines it covers. */
    private fun addFilter(filter: LinePrefs.Filter, title: Int, explanation: Int, lines: List<Lines.Line>) {
        filters.addRow(context.getString(title), value = { onOff(LinePrefs.isOn(context, filter)) }) {
            LinePrefs.setOn(context, filter, !LinePrefs.isOn(context, filter)); onFilterChange()
        }
        for (l in lines) filters.addRow(l.label, l, isShown = { LinePrefs.isOn(context, filter) }, value = { onOff(LinePrefs.covers(context, filter, l)) }) {
            LinePrefs.toggleLine(context, filter, l); onFilterChange()
        }
        filters.addView(note(context.getString(explanation)).apply { setPadding(0, dp(4f), 0, dp(16f)) })
    }

    private fun buildSimCards(lines: List<Lines.Line>) {
        simCards.addView(label(context.getString(R.string.po_sim)).apply { setPadding(0, dp(24f), 0, 0) })
        simCards.addRow(context.getString(R.string.po_sortie), value = { Value(outgoingLabel(lines)) }) { LinePrefs.nextOutgoing(context); onDisplayChange() }
        simCards.addView(note(context.getString(R.string.po_sortie_note)).apply { setPadding(0, dp(4f), 0, dp(12f)) })
        simCards.addRow(context.getString(R.string.po_rappel), value = { onOff(LinePrefs.callsBackOnSameLine(context)) }) {
            LinePrefs.setCallsBackOnSameLine(context, !LinePrefs.callsBackOnSameLine(context))
        }
        simCards.addRow(context.getString(R.string.po_couleurs), value = { onOff(LinePrefs.showsColors(context)) }) {
            LinePrefs.setShowsColors(context, !LinePrefs.showsColors(context)); onDisplayChange()
        }
        simCards.addRow(context.getString(R.string.po_noms_sim), value = { Value("ANDROID  ›", isLit = false) }) { openSimSettings() }
        if (!SharedLine.isAvailable(context)) return
        simCards.addRow(context.getString(R.string.po_synchro), value = { onOff(LinePrefs.syncs(context)) }) {
            LinePrefs.setSyncs(context, !LinePrefs.syncs(context))
            Thread { Lines.shareOldChoices(context) }.start()
        }
        simCards.addRow(context.getString(R.string.po_ligne_pro), isShown = { LinePrefs.syncs(context) }, value = { Value(Lines.work(context)?.let { Lines.short(it.label) }.orEmpty()) }) {
            Lines.next(context, Lines.work(context))?.let { LinePrefs.setWorkLine(context, it) }
        }
        simCards.addView(note(context.getString(R.string.po_synchro_note)).apply { setPadding(0, dp(4f), 0, 0) })
    }

    private fun outgoingLabel(lines: List<Lines.Line>): String = when (val choice = LinePrefs.outgoing(context)) {
        LinePrefs.LIKE_ANDROID -> context.getString(R.string.po_sortie_android)
        LinePrefs.ASK -> context.getString(R.string.po_sortie_demander)
        else -> lines.firstOrNull { it.handle.id == choice }?.let { Lines.short(it.label) }.orEmpty()
    }

    /** Open Android's SIM settings, where the names and colours are set. */
    private fun openSimSettings() {
        val opened = runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_SIM_PROFILES_SETTINGS)) }.isSuccess
        if (!opened) runCatching { context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
    }

    private fun read(): List<String> = fields.map { it.text.toString() }

    private fun fill(l: List<String>, focusLast: Boolean = false) {
        rows.removeAllViews(); fields.clear()
        for (m in l) {
            val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            val field = EditText(context).apply {
                setText(m); typeface = monoLight; textSize = 17f; setTextColor(Palette.TEXT)
                setHintTextColor(Palette.TEXT_MUTED); hint = context.getString(R.string.po_ton_message)
                background = null; setPadding(0, dp(12f), dp(8f), dp(12f))
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
                setHorizontallyScrolling(false); maxLines = 4
                textCursorDrawable = cursor()
            }
            fields += field
            row.addView(field, LayoutParams(0, -2, 1f))
            row.addView(TextView(context).apply {
                text = "×"; typeface = mono; textSize = 20f; setTextColor(Palette.TEXT_SECONDARY)
                setPadding(dp(16f), dp(8f), 0, dp(8f))
                setOnClickListener {
                    performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)
                    val i = fields.indexOf(field); val rest = read().toMutableList().apply { removeAt(i) }
                    fill(rest)
                }
            })
            rows.addView(row)
        }
        addButton.visibility = if (l.size < PhonePrefs.MAX_MESSAGES) VISIBLE else GONE
        if (focusLast) fields.lastOrNull()?.let { v ->
            v.post { v.requestFocus(); context.getSystemService(InputMethodManager::class.java).showSoftInput(v, 0) }
        }
    }

    /** Scroll position, kept when Android rebuilds the screen. */
    val position get() = scrollView.scrollY

    fun open(position: Int = 0, @Suppress("UNUSED_PARAMETER") instant: Boolean = false) {
        buildLineRows(); fill(PhonePrefs.messages(context))
        scrollView.scrollTo(0, 0)
        if (position > 0) scrollView.post { scrollView.scrollTo(0, position) }
        visibility = VISIBLE
    }

    /** Save the messages; also call it when the app is left with the panel open. */
    fun save() { if (isOpen) PhonePrefs.saveMessages(context, read()) }

    fun close() {
        save()
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
        visibility = GONE
    }
}
