package app.sakixi.telephone

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.window.OnBackInvokedDispatcher
import app.sakixi.EASE_OUT

/** Survives theme recreations, resets on the next launch. */
private var rolesRequested = false

/** Show the main screen; ask for the default phone app and call screener roles. */
class TelephoneActivity : Activity() {
    override fun attachBaseContext(base: android.content.Context) = super.attachBaseContext(app.sakixi.FontScale.wrap(base))

    private lateinit var list: ContactList
    private lateinit var card: ContactCard
    private lateinit var editor: ContactEditor
    private lateinit var options: OptionsPanel
    private lateinit var dialpad: Dialpad
    private lateinit var tabBar: TabBar
    private lateinit var recents: RecentsList
    private lateinit var blocked: RecentsList
    private lateinit var menu: ActionMenu
    private lateinit var search: ContactSearch
    private lateinit var mono: Typeface

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        app.sakixi.Palette.applyToWindow(this)
        app.sakixi.ThemeSync.track(this)
        mono = Typeface.createFromAsset(assets, "mono.ttf")
        val monoLight = Typeface.createFromAsset(assets, "mono-light.ttf")
        list = ContactList(this, mono) { openCard(it) }
        card = ContactCard(this, mono, monoLight, onBack = { closeCard() }, onCall = { call(it, card.line, card.calledLine) }, onMessage = { message(it) },
            onOpenAppLine = { (id, type), pkg ->
                // Retry without the package: app variants (Threema Libre...) use another name.
                val i = Intent(Intent.ACTION_VIEW).setDataAndType(
                    android.content.ContentUris.withAppendedId(android.provider.ContactsContract.Data.CONTENT_URI, id), type)
                runCatching { startActivity(Intent(i).setPackage(pkg)) }.onFailure { runCatching { startActivity(i) } }
            })
        card.visibility = View.GONE
        card.onEdit = { card.contact?.let { editContact(it.id) } }
        card.onOpenAddress = { a ->
            val ok = runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(a.text)))) }.isSuccess
            if (!ok) android.widget.Toast.makeText(this, getString(R.string.fc_pas_de_carte), android.widget.Toast.LENGTH_SHORT).show()
        }
        card.onOpenLink = { r ->
            val url = SocialLinks.url(r.service, r.value)
            // Prefer the service's own app: Android may hand the link to the browser (seen with discord.com).
            val view = url?.let { Intent(Intent.ACTION_VIEW, Uri.parse(it)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            val opened = view != null && (SocialLinks.pkg(this, r.service)?.let { p -> runCatching { startActivity(Intent(view).setPackage(p)) }.isSuccess } == true
                || runCatching { startActivity(view) }.isSuccess)
            if (!opened) {
                getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText(r.service, r.value))
                val appIntent = SocialLinks.appIntent(this, r.service)
                val launched = appIntent != null && runCatching { startActivity(appIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
                android.widget.Toast.makeText(this, if (launched) getString(R.string.ta_copie_colle, ContactBook.displayService(r.service))
                    else getString(R.string.ta_copie, r.service), android.widget.Toast.LENGTH_LONG).show()
            }
        }
        card.onSwitchLine = {
            card.contact?.let { ct ->
                val l = Lines.next(this, card.outgoingLine)
                if (l != null && canWriteContacts()) {
                    if (Lines.setForContact(this, ct.id, l)) card.line = l
                    else android.widget.Toast.makeText(this, getString(R.string.ta_ligne_refusee), android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        card.onToggleStar = {
            card.contact?.let { ct ->
                if (checkSelfPermission(Manifest.permission.WRITE_CONTACTS) != PackageManager.PERMISSION_GRANTED)
                    requestPermissions(arrayOf(Manifest.permission.WRITE_CONTACTS), 3)
                else if (ContactBook.setStarred(this, ct.id, !card.isStarred)) {
                    card.isStarred = !card.isStarred
                    Thread { val l = ContactBook.contacts(this); runOnUiThread { showContacts(l) } }.start()
                }
            }
        }
        search = ContactSearch(this, mono) { openCard(it) }
        list.onOpenSearch = { search.open() }
        dialpad = Dialpad(this, mono, monoLight, onCall = { n, line, calledLine -> call(n, line, calledLine) }, onVoicemail = { line ->
            // Android dials the carrier's voicemail number.
            callUri(Uri.fromParts("voicemail", "", null), line)
        })
        dialpad.visibility = View.GONE
        recents = RecentsList(this, mono, monoLight) { r ->
            val c = CallHistory.lookup(this, r.number).second?.let { ContactBook.contact(this, it) }
            val line = r.line?.takeIf { LinePrefs.callsBackOnSameLine(this) }
            if (c != null) { openCard(c); card.origin = getString(R.string.tab_recents); card.calledLine = line }
            else { dialpad.prefill(r.number, line); tabBar.select(1); showTab(1) }
        }
        recents.visibility = View.GONE
        menu = ActionMenu(this, mono, monoLight).apply { visibility = View.GONE }
        recents.onLongPress = { recentMenu(it) }
        recents.onLink = { openBlocked() }
        recents.onLeftLink = {
            LinePrefs.setOn(this, LinePrefs.Filter.UNKNOWN, !CallFilter.isOn(this)); updateFilter()
            android.widget.Toast.makeText(this, filterSummary(), android.widget.Toast.LENGTH_SHORT).show()
        }
        updateFilter()
        editor = ContactEditor(this, mono, monoLight,
            onCancel = { leaveEditor() },
            onSave = { saveContact(it) },
            onDelete = { e -> e.id?.let { id ->
                menu.confirmDelete(e) {
                    Thread { val ok = ContactWriter.delete(this, id); runOnUiThread {
                        if (ok) { editor.close(); card.visibility = View.GONE; reloadContacts() }
                    } }.start()
                } } },
            pickService = { menu.chooseService(it) })
        list.link = getString(R.string.ta_nouveau)
        list.onLink = { newContact(null) }
        blocked = RecentsList(this, mono, monoLight) { blockedMenu(it) }.apply {
            visibility = View.GONE; backLabel = getString(R.string.tab_recents); title = getString(R.string.ta_bloques_titre); emptyText = getString(R.string.ta_aucun_bloque)
            info = { r -> if (r.name != null) ContactBook.formatNumber(this@TelephoneActivity, r.number).ifEmpty { r.number } else getString(R.string.re_bloque) }
            onBack = { closeBlocked() }
        }
        blocked.onLongPress = { blockedMenu(it) }
        tabBar = TabBar(this, mono, listOf(getString(R.string.tab_contacts), getString(R.string.tab_clavier), getString(R.string.tab_recents))) { showTab(it) }
        options = OptionsPanel(this, mono, monoLight) { options.close() }
        options.onFilterChange = { updateFilter() }
        options.onDisplayChange = { list.invalidate(); recents.invalidate(); blocked.invalidate(); if (recents.visibility == View.VISIBLE) loadRecents() }
        tabBar.onOpenOptions = { search.close(); options.open() }
        val optionsY = if (app.sakixi.ThemeOptions.reopenAt >= 0) app.sakixi.ThemeOptions.reopenAt else state?.getInt("options_y", -1) ?: -1
        app.sakixi.ThemeOptions.reopenAt = -1
        if (optionsY >= 0) options.open(optionsY, instant = true)
        app.sakixi.ThemeOptions.offerIfNeeded(this, mono, monoLight)
        tabBar.onOpenCall = { startActivity(Intent(this, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        setContentView(FrameLayout(this).also { root ->
            root.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {   // Runs once, after all layers are in place.
                    root.viewTreeObserver.removeOnPreDrawListener(this)
                    app.sakixi.hideCovered(root, listOf(search, blocked, card, editor, options, menu))
                    return true
                }
            })
        }.apply {
            addView(list, FrameLayout.LayoutParams(-1, -1))
            addView(dialpad, FrameLayout.LayoutParams(-1, -1))
            addView(recents, FrameLayout.LayoutParams(-1, -1))
            addView(tabBar, FrameLayout.LayoutParams(-1, -1))
            addView(search, FrameLayout.LayoutParams(-1, -1))
            addView(blocked, FrameLayout.LayoutParams(-1, -1))
            addView(card, FrameLayout.LayoutParams(-1, -1))
            addView(editor, FrameLayout.LayoutParams(-1, -1))
            addView(options, FrameLayout.LayoutParams(-1, -1))
            addView(menu, FrameLayout.LayoutParams(-1, -1))
            // Keep the mouse wheel from scrolling the list behind a panel.
            for (panel in listOf(search, card, editor, options, menu)) panel.setOnGenericMotionListener { _, e -> e.actionMasked == android.view.MotionEvent.ACTION_SCROLL }
        })
        checkLaunchedFromLauncher(); handleRequest(intent)
        window.insetsController?.hide(WindowInsets.Type.statusBars())
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
            if (menu.isOpen) menu.close()
            else if (editor.isOpen) leaveEditor()
            else if (options.isOpen) options.close()
            else if (card.visibility == View.VISIBLE) { if (cardForOtherApp) { cardForOtherApp = false; finish() } else closeCard() }
            else if (blocked.visibility == View.VISIBLE) closeBlocked()
            else if (search.isOpen) search.close()
            else if (tabHistory.isNotEmpty()) { val i = tabHistory.removeLast(); tabBar.select(i); showTab(i, isBack = true) }
            else if (openedByOtherApp) { openedByOtherApp = false; finish() }
        }
    }

    private val permissions = arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE, Manifest.permission.POST_NOTIFICATIONS)
    private fun hasContacts() = checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    // ---- Ongoing call: the "CALL 01:23" tab
    private val callListener = { updateCallTab() }
    private val callTick = object : Runnable { override fun run() { updateCallTab(); tabBar.postDelayed(this, 1000) } }
    private fun updateCallTab() {
        val c = Calls.mainCall?.takeIf { it.state != android.telecom.Call.STATE_DISCONNECTED }
        tabBar.callLabel = c?.let { a ->
            if (a.state == android.telecom.Call.STATE_RINGING) getString(R.string.ap_entrant)
            else Calls.startTimes[a]?.let { val t = (System.currentTimeMillis() - it) / 1000; getString(R.string.ta_appel_chrono, t / 60, t % 60) } ?: getString(R.string.ap_appel_pp)
        }
    }
    override fun onStart() { super.onStart(); Calls.listen(callListener); tabBar.post(callTick); refreshLines() }
    /** Read the open card's line again: a sync may have changed it. */
    private fun refreshLines() {
        if (!hasContacts() || !Lines.isMulti(this)) return
        val c = card.contact
        Thread {
            if (checkSelfPermission(Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED) Lines.shareOldChoices(this)
            val l = c?.let { Lines.ofContact(this, it.id) } ?: return@Thread
            runOnUiThread { if (card.contact === c) card.line = l }
        }.start()
    }
    override fun onStop() { options.save(); Calls.unlisten(callListener); tabBar.removeCallbacks(callTick); super.onStop() }

    /** Hide the search keyboard, which takes the back gesture and cannot be hidden before the window has the focus. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && cardForOtherApp && !editor.isOpen) search.hideKeyboard()
    }

    /** Say who rings, with the filtered lines when some are left out. */
    private fun filterSummary(): String {
        if (!CallFilter.isOn(this)) return getString(R.string.ta_filtre_off)
        val filtered = Lines.all(this).filter { LinePrefs.covers(this, LinePrefs.Filter.UNKNOWN, it) }
        val lines = if (filtered.size == Lines.all(this).size) "" else filtered.joinToString(", ", prefix = " · ") { it.label }
        return getString(R.string.ta_filtre_on) + lines
    }

    private fun updateFilter() {
        val on = CallFilter.isOn(this)
        recents.leftLink = if (on) getString(R.string.ta_inconnus_filtres) else getString(R.string.ta_filtre_non)
        recents.leftLinkLit = on
    }

    /** Show the call log, or ask for its access. */
    private fun loadRecents() {
        if (checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            recents.empty = getString(R.string.ta_autoriser_journal)
            recents.onEmptyTap = { requestPermissions(arrayOf(Manifest.permission.READ_CALL_LOG), 2) }
            return
        }
        recents.empty = null
        CallHistory.lastRead?.let { if (recents.recents !== it) recents.recents = it }
        Thread {
            val l = CallHistory.read(this); CallHistory.lastRead = l
            val b = CallHistory.blockedCalls(this)
            runOnUiThread {
                recents.recents = l
                recents.link = if (b.isEmpty()) null else getString(R.string.ta_bloques_lien, b.size)
                if (blocked.visibility == View.VISIBLE) blocked.recents = b
            }
        }.start()
        if (recents.visibility == View.VISIBLE) markMissedCallsSeen()
    }

    /** Mark the missed calls as seen and clear their notification, which needs the default-app role. */
    private fun markMissedCallsSeen() {
        runCatching { getSystemService(android.telecom.TelecomManager::class.java)?.cancelMissedCallsNotification() }
        CallFilter.clearNotification(this)
        Thread {
            runCatching {
                contentResolver.update(android.provider.CallLog.Calls.CONTENT_URI,
                    android.content.ContentValues().apply { put(android.provider.CallLog.Calls.NEW, 0); put(android.provider.CallLog.Calls.IS_READ, 1) },
                    "${android.provider.CallLog.Calls.NEW} = 1 AND ${android.provider.CallLog.Calls.TYPE} = ${android.provider.CallLog.Calls.MISSED_TYPE}", null)
            }
        }.start()
    }

    override fun onDestroy() { app.sakixi.ThemeOptions.forgetDialog(this); app.sakixi.ThemeSync.forget(this); super.onDestroy() }

    override fun onSaveInstanceState(b: Bundle) {
        super.onSaveInstanceState(b)
        if (::options.isInitialized && options.isOpen) b.putInt("options_y", options.position)
    }

    override fun onResume() {
        super.onResume()
        if (app.sakixi.Palette.isStale(this)) { recreate(); return }
        // Roles first; the contacts prompt comes on the next resume.
        if (requestRoles()) return
        loadRecents()
        if (!hasContacts()) {
            list.empty = getString(R.string.ta_autoriser_contacts)
            list.onEmptyTap = {
                if (shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS) ||
                    !getSharedPreferences("tel", MODE_PRIVATE).getBoolean("demande", false)) {
                    getSharedPreferences("tel", MODE_PRIVATE).edit().putBoolean("demande", true).apply()
                    requestPermissions(permissions, 1)
                } else startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            }
            if (!getSharedPreferences("tel", MODE_PRIVATE).getBoolean("demande", false)) list.onEmptyTap()
            return
        }
        Thread {
            val l = ContactBook.contacts(this)
            runOnUiThread { showContacts(l) }
        }.start()
    }

    /** Ask for the default phone app role, then the call screener one; return true if a window opened. */
    private fun requestRoles(): Boolean {
        if (rolesRequested) return false
        rolesRequested = true
        val rm = getSystemService(android.app.role.RoleManager::class.java) ?: return false
        val role = when {
            !rm.isRoleHeld(android.app.role.RoleManager.ROLE_DIALER) -> android.app.role.RoleManager.ROLE_DIALER
            !rm.isRoleHeld(android.app.role.RoleManager.ROLE_CALL_SCREENING) -> android.app.role.RoleManager.ROLE_CALL_SCREENING
            else -> return false
        }
        @Suppress("DEPRECATION")
        return runCatching { startActivityForResult(rm.createRequestRoleIntent(role), if (role == android.app.role.RoleManager.ROLE_DIALER) 7 else 8) }.isSuccess
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 7) {
            val rm = getSystemService(android.app.role.RoleManager::class.java)
            if (rm != null && rm.isRoleHeld(android.app.role.RoleManager.ROLE_DIALER) &&
                !rm.isRoleHeld(android.app.role.RoleManager.ROLE_CALL_SCREENING))
                @Suppress("DEPRECATION") runCatching { startActivityForResult(rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_CALL_SCREENING), 8) }
        }
    }

    // ---- Contact management
    private fun canWriteContacts(): Boolean {
        if (checkSelfPermission(Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED) return true
        requestPermissions(arrayOf(Manifest.permission.WRITE_CONTACTS), 3); return false
    }
    private fun editContact(id: Long) {
        if (!canWriteContacts()) return
        Thread { val e = ContactWriter.read(this, id); runOnUiThread { if (e != null) editor.open(e) } }.start()
    }
    private fun newContact(number: String?) {
        if (!canWriteContacts()) return
        editor.open(ContactEdit(null, null, null, "",
            mutableListOf(NumberEdit(null, number.orEmpty(), android.provider.ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE))))
    }
    /** Close the editor, asking first if changes are unsaved. */
    private fun leaveEditor() {
        if (editor.isModified) menu.confirmDiscard { editor.close() } else editor.close()
    }
    private fun saveContact(e: ContactEdit) {
        if (e.name.isBlank() && e.numbers.all { it.number.isBlank() }) { editor.close(); return }
        val before = if (e.id == null) null else ContactWriter.read(this, e.id)
        Thread {
            val id = ContactWriter.save(this, e, before)
            val c = id?.let { ContactBook.contact(this, it) }
            runOnUiThread {
                if (id == null) {
                    android.widget.Toast.makeText(this, getString(R.string.ta_contact_refuse), android.widget.Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                editor.close()
                reloadContacts()
                if (c != null) { val o = if (card.visibility == View.VISIBLE) card.origin else getString(R.string.tab_contacts); openCard(c, animate = card.visibility != View.VISIBLE); card.origin = o }
            }
        }.start()
    }
    private fun showContacts(l: List<Contact>) {
        list.empty = if (l.isEmpty()) getString(R.string.ta_aucun_contact) else null
        list.contacts = l; search.contacts = l
    }
    private fun reloadContacts() {
        Thread { val l = ContactBook.contacts(this); runOnUiThread { showContacts(l) } }.start()
    }

    private fun openBlocked() {
        Thread { val b = CallHistory.blockedCalls(this); runOnUiThread { blocked.recents = b } }.start()
        blocked.visibility = View.VISIBLE
    }
    private fun closeBlocked() { blocked.visibility = View.GONE }

    private fun blockedMenu(r: Recent) {
        val n = r.number
        val readable = ContactBook.formatNumber(this, n).ifEmpty { n }
        menu.open(r.name ?: readable, if (r.name != null) readable else getString(R.string.re_bloque), listOf(
            ActionMenu.Action(getString(R.string.ta_debloquer)) {
                runCatching { android.provider.BlockedNumberContract.unblock(this, n) }
                loadRecents()
                Thread { val b = CallHistory.blockedCalls(this); runOnUiThread { blocked.recents = b } }.start()
            },
            ActionMenu.Action(getString(R.string.ta_copier)) {
                getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("numéro", n))
            },
        ))
    }

    private fun recentMenu(r: Recent) {
        val n = r.number
        val readable = ContactBook.formatNumber(this, n).ifEmpty { n }
        if (n.isBlank()) return
        val isBlocked = runCatching { android.provider.BlockedNumberContract.isBlocked(this, n) }.getOrDefault(false)
        val l = mutableListOf<ActionMenu.Action>()
        l += if (isBlocked) ActionMenu.Action(getString(R.string.ta_debloquer)) {
            runCatching { android.provider.BlockedNumberContract.unblock(this, n) }
            loadRecents()
        } else ActionMenu.Action(getString(R.string.ta_bloquer), isDanger = true) {
            runCatching { contentResolver.insert(android.provider.BlockedNumberContract.BlockedNumbers.CONTENT_URI,
                android.content.ContentValues().apply { put(android.provider.BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, n) }) }
            loadRecents()
        }
        if (CallHistory.lookup(this, n).second == null) l += ActionMenu.Action(getString(R.string.ta_ajouter_contacts)) { newContact(n) }
        l += ActionMenu.Action(getString(R.string.ta_sms)) { message(n) }
        l += ActionMenu.Action(getString(R.string.ta_copier)) {
            getSystemService(android.content.ClipboardManager::class.java)
                .setPrimaryClip(android.content.ClipData.newPlainText("numéro", n))
        }
        l += ActionMenu.Action(getString(R.string.ta_suppr_hist)) { if (CallHistory.delete(this, r)) loadRecents() }
        menu.open(r.name ?: readable, if (r.name != null) readable else (if (isBlocked) getString(R.string.re_bloque) else ""), l)
    }

    // Visited tabs, for the back gesture.
    private val tabHistory = ArrayDeque<Int>()
    private var currentTab = 0
    private var openedByOtherApp = false
    /** Make back return to the app that asked for the card. */
    private var cardForOtherApp = false

    private fun showTab(i: Int, isBack: Boolean = false) {
        if (!isBack && i != currentTab) {
            tabHistory.remove(i); tabHistory.remove(currentTab)
            tabHistory.addLast(currentTab)
        }
        currentTab = i
        list.visibility = if (i == 0) View.VISIBLE else View.GONE
        dialpad.visibility = if (i == 1) View.VISIBLE else View.GONE
        recents.visibility = if (i == 2) View.VISIBLE else View.GONE
        if (i == 2) loadRecents()
        if (i != 2) blocked.visibility = View.GONE
    }

    // ---- Launch extras: "contact" = contact id, "clavier" = empty dialpad, "role" = default phone app request
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); checkLaunchedFromLauncher(); handleRequest(i) }

    /** Make back return to the launcher when it opened the app. */
    private fun checkLaunchedFromLauncher() {
        if (referrer?.host == "app.saki.launcher") { openedByOtherApp = true; tabHistory.clear() }
        else if (intent?.action == Intent.ACTION_MAIN) openedByOtherApp = false
    }
    private fun handleRequest(i: Intent?) {
        if (i?.getBooleanExtra("clavier", false) == true) {
            i.removeExtra("clavier")
            search.close(); if (card.visibility == View.VISIBLE) card.visibility = View.GONE
            dialpad.prefill(""); tabBar.select(1, animate = false); showTab(1)
            return
        }
        if (i?.action == Intent.ACTION_VIEW && i.type == android.provider.CallLog.Calls.CONTENT_TYPE) {
            search.close(); if (card.visibility == View.VISIBLE) card.visibility = View.GONE
            tabBar.select(2, animate = false); showTab(2)
            i.action = Intent.ACTION_MAIN
            return
        }
        if (i != null && ContactRequests.isForContacts(i)) { showRequestedContact(i.data); intent = Intent(Intent.ACTION_MAIN); return }
        if (i?.action == Intent.ACTION_DIAL || i?.action == Intent.ACTION_VIEW) {
            search.close(); if (card.visibility == View.VISIBLE) card.visibility = View.GONE
            tabBar.select(1, animate = false); showTab(1); tabHistory.clear(); openedByOtherApp = true
            dialpad.prefill(i.data?.schemeSpecificPart.orEmpty())
            i.action = Intent.ACTION_MAIN
            return
        }
        if (i?.getBooleanExtra("role", false) == true) {
            i.removeExtra("role")
            val rm = getSystemService(android.app.role.RoleManager::class.java)
            if (!rm.isRoleHeld(android.app.role.RoleManager.ROLE_DIALER))
                startActivityForResult(rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_DIALER), 7)
        }
        val id = i?.getLongExtra("contact", -1L) ?: -1L
        if (id < 0 || !hasContacts()) return
        i?.removeExtra("contact")
        Thread {
            val c = ContactBook.contact(this, id) ?: return@Thread
            runOnUiThread { search.close(); openCard(c, animate = false) }
        }.start()
    }

    /** Show the contact another app points to, or the list. */
    private fun showRequestedContact(uri: Uri?) {
        search.close(); card.visibility = View.GONE; blocked.visibility = View.GONE
        options.close(); if (menu.isOpen) menu.close()
        if (!editor.isModified) editor.close()   // Unsaved changes stay on top.
        tabBar.select(0, animate = false); showTab(0); tabHistory.clear(); openedByOtherApp = true
        if (!hasContacts()) return
        Thread {
            val c = ContactRequests.contactId(this, uri)?.let { ContactBook.contact(this, it) } ?: return@Thread
            runOnUiThread { openCard(c, animate = false); cardForOtherApp = true }
        }.start()
    }

    private fun openCard(c: Contact, animate: Boolean = true) {
        cardForOtherApp = false
        card.origin = getString(R.string.tab_contacts)
        card.isStarred = ContactBook.isStarred(this, c.id)
        card.contact = c
        card.numbers = emptyList(); card.messagingApps = emptyList(); card.history = emptyList(); card.links = emptyList()
        card.addresses = emptyList(); card.birthday = null; card.line = null; card.calledLine = null
        Thread {
            val n = ContactBook.numbers(this, c.id); val m = ContactBook.messagingApps(this, c.id); val r = ContactBook.links(this, c.id)
            val ad = ContactBook.addresses(this, c.id); val an = ContactBook.birthday(this, c.id)
            val li = Lines.ofContact(this, c.id)
            runOnUiThread { if (card.contact === c) { card.numbers = n; card.line = li; card.messagingApps = m; card.links = r; card.addresses = ad; card.birthday = an } }
            if (checkSelfPermission(Manifest.permission.READ_CALL_LOG) == PackageManager.PERMISSION_GRANTED) {
                val h = CallHistory.history(this, n.map { it.number })
                runOnUiThread { if (card.contact === c) card.history = h }
            }
        }.start()
        search.hideKeyboard()
        card.animate().cancel()
        card.visibility = View.VISIBLE
        if (!animate) { card.alpha = 1f; card.translationX = 0f; return }
        card.alpha = 0f; card.translationX = 28f * resources.displayMetrics.density
        card.animate().alpha(1f).translationX(0f).setDuration(180).setInterpolator(EASE_OUT).start()
    }

    private fun closeCard() {
        cardForOtherApp = false
        card.animate().cancel()
        card.animate().alpha(0f).translationX(28f * resources.displayMetrics.density).setDuration(130).setInterpolator(EASE_OUT)
            .withEndAction { card.visibility = View.GONE }.start()
    }

    /** Open the default SMS app with the recipient filled in. */
    private fun message(number: String) {
        runCatching { startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))) }
    }

    /** Call a number on the picked line, else the contact's, else the one it called, else the default one. */
    private fun call(number: String, line: Lines.Line?, calledLine: Lines.Line?) = callUri(Uri.fromParts("tel", number, null), line, calledLine)

    /** Call with placeCall: with ACTION_CALL, Android sends 112 back to the default phone app, in a loop. */
    private fun callUri(uri: Uri, line: Lines.Line?, calledLine: Lines.Line? = null) {
        val number = uri.schemeSpecificPart.orEmpty()
        if (line == null && calledLine == null && Lines.mustAsk(this, number)) {
            menu.chooseLine(ContactBook.formatNumber(this, number)) { callUri(uri, it) }
            return
        }
        val tm = getSystemService(android.telecom.TelecomManager::class.java)
        val isDefault = tm?.defaultDialerPackage == packageName
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
            if (isDefault && runCatching { tm!!.placeCall(uri, Lines.callExtras(this, number, line, calledLine)) }.isSuccess) return
            if (runCatching { startActivity(Intent(Intent.ACTION_CALL, uri)) }.isSuccess) return
        }
        runCatching { startActivity(Intent(Intent.ACTION_DIAL, uri)) }
    }
}
