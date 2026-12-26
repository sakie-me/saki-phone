package app.sakixi.telephone

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.sakixi.Palette

/** Search the contacts by name. */
@SuppressLint("ViewConstructor")
class ContactSearch(ctx: Context, private val mono: Typeface, private val onPick: (Contact) -> Unit) : LinearLayout(ctx) {
    var contacts: List<Contact> = emptyList()
    private var found: List<Contact> = emptyList()
    private var keyboardShown = false
    private val field = EditText(ctx)
    private val results = LinearLayout(ctx).apply { orientation = VERTICAL }
    val isOpen get() = visibility == VISIBLE

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()

    init {
        orientation = VERTICAL
        setBackgroundColor(Palette.BACKGROUND)
        visibility = GONE
        isClickable = true
        setPadding(dp(28f), dp(72f), dp(28f), 0)
        setOnApplyWindowInsetsListener { v, ins ->
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight,
                ins.getInsets(WindowInsets.Type.ime() or WindowInsets.Type.navigationBars()).bottom)
            // Android's back gesture only closes the keyboard: close the search with it.
            val keyboard = ins.isVisible(WindowInsets.Type.ime())
            if (keyboardShown && !keyboard && isOpen) post { close() }
            keyboardShown = keyboard
            ins
        }
        val row = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(TextView(ctx).apply {
            text = "›"; typeface = mono; textSize = 22f; setTextColor(Palette.ACCENT); setPadding(0, 0, dp(12f), 0)
        })
        field.apply {
            typeface = mono; textSize = 20f; letterSpacing = 0.06f
            setTextColor(Palette.TEXT); setHintTextColor(Palette.TEXT_MUTED); hint = context.getString(R.string.ta_hint)
            background = null; setPadding(0, dp(10f), 0, dp(10f)); isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_PERSON_NAME
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            textCursorDrawable = GradientDrawable().apply { setColor(Palette.ACCENT); setSize(dp(2f), dp(24f)) }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) = filter(s.toString())
            })
            setOnEditorActionListener { _, _, _ -> found.firstOrNull()?.let(onPick); true }
        }
        row.addView(field, LayoutParams(0, -2, 1f))
        addView(row)
        addView(View(ctx).apply { setBackgroundColor(Palette.ACCENT_LINE) },
            LayoutParams(-1, dp(1f)).apply { bottomMargin = dp(8f) })
        addView(ScrollView(ctx).apply {
            isVerticalScrollBarEnabled = false; overScrollMode = OVER_SCROLL_NEVER; addView(results)
        }, LayoutParams(-1, 0, 1f))
    }

    private fun filter(typed: String) {
        val t = stripAccents(typed.trim())
        found = if (t.isEmpty()) emptyList() else contacts.filter { it.key.contains(t) }
            .sortedBy { if (it.key.startsWith(t)) 0 else if (it.key.contains(" $t")) 1 else 2 }
        results.removeAllViews()
        for ((i, c) in found.withIndex()) {
            results.addView(TextView(context).apply {
                text = c.name.uppercase(java.util.Locale.FRENCH); typeface = mono; textSize = 18f; letterSpacing = 0.06f
                setTextColor(if (i == 0) Palette.TEXT else Palette.TEXT_SECONDARY)
                isSingleLine = true
                if (i == 0) { ellipsize = android.text.TextUtils.TruncateAt.MARQUEE; marqueeRepeatLimit = -1; isSelected = true }
                else ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL
                background = StateListDrawable().apply { addState(intArrayOf(android.R.attr.state_pressed), ColorDrawable(Palette.PRESSED)) }
                setOnClickListener { onPick(c) }
            }, LayoutParams(-1, dp(52f)))
        }
    }

    fun open() {
        if (contacts.isEmpty()) return
        field.setText(""); filter("")
        visibility = VISIBLE
        field.requestFocus()
        field.post { context.getSystemService(InputMethodManager::class.java).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT) }
    }

    fun close() {
        if (!isOpen) return
        hideKeyboard()
        keyboardShown = false
        field.clearFocus()
        visibility = GONE
    }

    fun hideKeyboard() {
        context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(windowToken, 0)
    }
}
