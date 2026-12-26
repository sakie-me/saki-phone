package app.sakixi.telephone

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.ContactsContract.Intents.Insert
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import app.sakixi.Palette

private val PICK_ACTIONS = setOf(Intent.ACTION_PICK, Intent.ACTION_GET_CONTENT)

/** Choose, create or edit a contact for another app, then return to it. */
class ContactRequestActivity : Activity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(app.sakixi.FontScale.wrap(base))

    private lateinit var mono: Typeface
    private lateinit var list: ContactList
    private lateinit var search: ContactSearch
    private lateinit var editor: ContactEditor
    private lateinit var menu: ActionMenu
    private var isSaving = false
    private val isPick get() = intent.action in PICK_ACTIONS
    /** Kind of detail wanted, such as a phone number; null = the whole contact. */
    private val wantedType by lazy {
        val kind = (intent.type ?: intent.resolveType(this)).orEmpty().substringAfter('/')
        if (isPick && kind != "contact") "vnd.android.cursor.item/$kind" else null
    }
    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Palette.applyToWindow(this)
        app.sakixi.ThemeSync.track(this)
        mono = Typeface.createFromAsset(assets, "mono.ttf")
        val monoLight = Typeface.createFromAsset(assets, "mono-light.ttf")
        list = ContactList(this, mono) { choose(it) }
        search = ContactSearch(this, mono) { search.close(); choose(it) }
        list.onOpenSearch = { search.open() }
        menu = ActionMenu(this, mono, monoLight).apply { visibility = View.GONE }
        editor = ContactEditor(this, mono, monoLight,
            onCancel = { leaveEditor() },
            onSave = { save(it) },
            onDelete = { e -> e.id?.let { id -> menu.confirmDelete(e) {
                Thread { val ok = ContactWriter.delete(this, id); runOnUiThread { if (ok) finish() } }.start()
            } } },
            pickService = { menu.chooseService(it) })
        val root = FrameLayout(this).apply {
            setBackgroundColor(Palette.BACKGROUND)
            for (v in listOf(list, buildHeader(), search, editor, menu))
                addView(v, FrameLayout.LayoutParams(-1, if (v is TextView || v.tag == HEADER) -2 else -1))
            for (panel in listOf(search, editor, menu)) panel.setOnGenericMotionListener { _, e -> e.actionMasked == android.view.MotionEvent.ACTION_SCROLL }
        }
        app.sakixi.hideCovered(root, listOf(search, editor, menu))
        setContentView(root)
        window.insetsController?.hide(WindowInsets.Type.statusBars())
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
            if (menu.isOpen) menu.close()
            else if (editor.isOpen) leaveEditor()
            else if (search.isOpen) search.close()
            else finish()
        }
        val missing = arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) start() else requestPermissions(missing.toTypedArray(), 1)
    }

    override fun onDestroy() { app.sakixi.ThemeSync.forget(this); super.onDestroy() }

    override fun onRequestPermissionsResult(code: Int, asked: Array<out String>, results: IntArray) {
        if (results.isNotEmpty() && results.all { it == PackageManager.PERMISSION_GRANTED }) start() else finish()
    }

    /** Show the cancel link and what the choice is for. */
    private fun buildHeader() = LinearLayout(this).apply {
        tag = HEADER
        orientation = LinearLayout.VERTICAL
        setPadding(dp(28f), dp(72f), dp(28f), 0)
        addView(TextView(context).apply {
            text = getString(R.string.ed_annuler); typeface = mono; textSize = 12f; letterSpacing = 0.12f; setTextColor(Palette.ACCENT)
            setPadding(0, dp(14f), dp(28f), dp(14f))
            setOnClickListener { performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK); finish() }
        }, LinearLayout.LayoutParams(-2, -2))
        val added = intent.getStringExtra(Insert.PHONE)?.let { ContactBook.formatNumber(context, it).ifEmpty { it } } ?: intent.getStringExtra(Insert.EMAIL)
        addView(TextView(context).apply {
            text = if (isPick || added == null) getString(R.string.rq_choisir) else "+  $added"
            typeface = mono; textSize = 12f; letterSpacing = 0.12f; setTextColor(Palette.TEXT_SECONDARY); isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(if (isPick) -1 else resources.displayMetrics.widthPixels / 2, -2))
    }

    private fun start() {
        when (intent.action) {
            Intent.ACTION_INSERT -> openEditor(null)
            Intent.ACTION_EDIT -> withId({ ContactRequests.contactId(this, intent.data) }) { if (it == null) finish() else openEditor(it) }
            ContactsContract.Intents.SHOW_OR_CREATE_CONTACT -> withId({ ContactRequests.owner(this, intent.data) }) { if (it == null) openEditor(null) else show(it) }
            else -> loadList()
        }
    }

    private fun withId(find: () -> Long?, use: (Long?) -> Unit) = Thread { val id = find(); runOnUiThread { use(id) } }.start()

    /** Show the card in the main screen. */
    private fun show(id: Long) {
        startActivity(Intent(this, TelephoneActivity::class.java).setAction(Intent.ACTION_VIEW).setData(ContactRequests.contactUri(this, id)))
        finish()
    }

    private fun loadList() {
        if (!isPick) { list.link = getString(R.string.ta_nouveau); list.onLink = { openEditor(null) } }
        Thread {
            val wanted = wantedType?.let { ContactBook.idsWith(this, it) }
            val l = ContactBook.contacts(this).filter { wanted == null || it.id in wanted }
            runOnUiThread { list.contacts = l; search.contacts = l; list.empty = if (l.isEmpty()) getString(R.string.ta_aucun_contact) else null }
        }.start()
    }

    private fun choose(c: Contact) {
        val type = wantedType
        if (!isPick) openEditor(c.id)
        else if (type == null) answer(ContactRequests.contactUri(this, c.id))
        else {
            val rows = ContactBook.rows(this, c.id, type)
            if (rows.size == 1) answer(rowUri(rows[0].first))
            else menu.open(c.name, "", rows.map { (id, text) -> ActionMenu.Action(text) { answer(rowUri(id)) } })
        }
    }

    private fun rowUri(id: Long) = android.content.ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, id)

    /** Return an address to the calling app, which may read this contact only. */
    private fun answer(uri: Uri?) {
        if (uri != null) setResult(RESULT_OK, Intent().setData(uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        finish()
    }

    private fun openEditor(id: Long?) {
        Thread {
            val e = if (id == null) ContactEdit(null, null, null, "", mutableListOf()) else ContactWriter.read(this, id)
            runOnUiThread { if (e == null) finish() else { ContactRequests.fill(e, intent); editor.open(e) } }
        }.start()
    }

    /** Close the editor: back to the list if there is one, else to the calling app. */
    private fun leaveEditor() {
        val leave = { if (list.contacts.isEmpty()) finish() else editor.close() }
        if (editor.isModified) menu.confirmDiscard(leave) else leave()
    }

    private fun save(e: ContactEdit) {
        if (isSaving) return
        if (e.name.isBlank() && e.numbers.all { it.number.isBlank() }) { leaveEditor(); return }
        isSaving = true
        Thread {
            val id = ContactWriter.save(this, e, e.id?.let { ContactWriter.read(this, it) })
            val uri = id?.let { ContactRequests.contactUri(this, it) }
            runOnUiThread {
                isSaving = false
                if (id != null) answer(uri)
                else Toast.makeText(this, getString(R.string.ta_contact_refuse), Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private companion object { const val HEADER = "header" }
}
