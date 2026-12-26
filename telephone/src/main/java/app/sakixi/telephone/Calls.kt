package app.sakixi.telephone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.VideoProfile

// Receive every call from Android, as the default phone app.
class CallService : InCallService() {
    override fun onCreate() { super.onCreate(); Calls.service = this }
    override fun onDestroy() { if (Calls.service === this) Calls.service = null; super.onDestroy() }

    override fun onCallAdded(call: Call) {
        Calls.add(this, call)
        // An incoming call opens the screen through its full-screen notification.
        if (call.details.callDirection != Call.Details.DIRECTION_INCOMING)
            runCatching { startActivity(Intent(this, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    override fun onCallRemoved(call: Call) = Calls.remove(this, call)

    @Deprecated("Replaced by onCallEndpointChanged, but still delivered by Android 17")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) { Calls.audio = audioState; Calls.notifyListeners() }
}

object Calls {
    var service: CallService? = null
    val calls = mutableListOf<Call>()
    var audio: CallAudioState? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<() -> Unit>()
    /** Time each call was answered. */
    val startTimes = HashMap<Call, Long>()

    fun listen(f: () -> Unit) { listeners += f }
    fun unlisten(f: () -> Unit) { listeners -= f }
    fun notifyListeners() = mainHandler.post { listeners.toList().forEach { it() } }

    private val tracker = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            if (state == Call.STATE_ACTIVE) startTimes.putIfAbsent(call, System.currentTimeMillis())
            service?.let { CallNotifications.update(it) }
            notifyListeners()
        }
        override fun onDetailsChanged(call: Call, details: Call.Details) { notifyListeners() }
    }

    fun add(ctx: Context, call: Call) {
        calls += call
        call.registerCallback(tracker)
        if (call.state == Call.STATE_ACTIVE) startTimes.putIfAbsent(call, System.currentTimeMillis())
        CallNotifications.update(ctx)
        notifyListeners()
    }

    fun remove(ctx: Context, call: Call) {
        call.unregisterCallback(tracker)
        calls -= call
        startTimes -= call
        CallNotifications.update(ctx)
        notifyListeners()
    }

    /** Top-level calls: a conference stands for its participants. */
    private val visible get() = calls.filter { it.parent == null && it.state != Call.STATE_DISCONNECTED }

    /** Return the main call: ringing, waiting for a line choice, dialing, active, else the first one. */
    val mainCall: Call?
        get() = visible.let { v ->
            v.firstOrNull { it.state == Call.STATE_RINGING }
                ?: v.firstOrNull { it.state == Call.STATE_SELECT_PHONE_ACCOUNT }
                ?: v.firstOrNull { it.state in setOf(Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_NEW) }
                ?: v.firstOrNull { it.state == Call.STATE_ACTIVE } ?: v.firstOrNull()
                ?: calls.firstOrNull()
        }

    /** Return the other call: on hold, or in progress while one rings. */
    val otherCall: Call?
        get() { val p = mainCall; return visible.firstOrNull { it !== p } }

    fun swap() {
        val p = mainCall ?: return; val a = otherCall ?: return
        if (p.details.can(Call.Details.CAPABILITY_SWAP_CONFERENCE)) p.swapConference()
        else if (a.state == Call.STATE_HOLDING) a.unhold()            // Android puts the other one on hold by itself.
        else if (p.state == Call.STATE_HOLDING) p.unhold()
    }

    /** Tell whether the carrier allows merging the two calls. */
    fun canMerge(): Boolean {
        val p = mainCall ?: return false; val a = otherCall ?: return false
        return p.details.can(Call.Details.CAPABILITY_MERGE_CONFERENCE) || p.conferenceableCalls.contains(a)
    }
    fun merge() {
        val p = mainCall ?: return; val a = otherCall ?: return
        if (p.conferenceableCalls.contains(a)) p.conference(a) else p.mergeConference()
    }

    fun answer(c: Call) = c.answer(VideoProfile.STATE_AUDIO_ONLY)
    fun reject(c: Call) = c.reject(false, null)
    fun hangUp(c: Call) = c.disconnect()
    fun setMuted(muted: Boolean) = service?.setMuted(muted)
    @Suppress("DEPRECATION")
    fun setRoute(route: Int) = service?.setAudioRoute(route)

    /** Return the number of a call, empty if hidden. */
    fun number(c: Call): String = c.details.handle?.schemeSpecificPart.orEmpty()
    fun name(ctx: Context, c: Call): String? {
        if (c.details.hasProperty(Call.Details.PROPERTY_CONFERENCE)) return ctx.getString(R.string.conference) + if (c.children.isNotEmpty()) " (${c.children.size})" else ""
        val n = number(c).ifEmpty { return null }
        if (isVoicemail(ctx, n)) return ctx.getString(R.string.messagerie)
        return runCatching {
            ctx.contentResolver.query(
                Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(n)),
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null,
            )?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
    }
}

/** Return the voicemail number of every line; Android lets the default phone app read them. */
@android.annotation.SuppressLint("MissingPermission")
fun voicemailNumbers(ctx: Context): Set<String> {
    val telecom = ctx.getSystemService(android.telecom.TelecomManager::class.java)
    val numbers = Lines.all(ctx).map { l -> runCatching { telecom.getVoiceMailNumber(l.handle) }.getOrNull() } +
        runCatching { ctx.getSystemService(android.telephony.TelephonyManager::class.java).voiceMailNumber }.getOrNull()
    return numbers.filterNot { it.isNullOrEmpty() }.filterNotNull().toSet()
}

/** Tell whether n is the voicemail of one of the lines. */
fun isVoicemail(ctx: Context, n: String): Boolean = CountryCodes.country(ctx).let { country ->
    voicemailNumbers(ctx).any { android.telephony.PhoneNumberUtils.areSamePhoneNumber(it, n, country) }
}

/** Show the notifications of incoming (full screen) and ongoing calls. */
object CallNotifications {
    private const val INCOMING = "appel_entrant"
    private const val ONGOING = "appel_en_cours"
    private const val ID = 1

    private fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(INCOMING) == null)
            nm.createNotificationChannel(NotificationChannel(INCOMING, ctx.getString(R.string.ap_canal_entrant), NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)              // Android plays the ringtone itself.
                enableVibration(false)
            })
        if (nm.getNotificationChannel(ONGOING) == null)
            nm.createNotificationChannel(NotificationChannel(ONGOING, ctx.getString(R.string.ap_canal_cours), NotificationManager.IMPORTANCE_LOW))
    }

    private fun action(ctx: Context, what: String) = PendingIntent.getBroadcast(
        ctx, what.hashCode(), Intent(ctx, CallActionReceiver::class.java).setAction(what), PendingIntent.FLAG_IMMUTABLE)

    fun update(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val c = Calls.mainCall
        if (c == null || c.state == Call.STATE_DISCONNECTED) {
            runCatching { Calls.service?.stopForeground(android.app.Service.STOP_FOREGROUND_REMOVE) }
            nm.cancel(ID); return
        }
        channels(ctx)
        val screen = PendingIntent.getActivity(ctx, 0,
            Intent(ctx, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        val line = Lines.of(ctx, c.details.accountHandle)?.takeIf { c.state == Call.STATE_RINGING }
        val caller = Calls.name(ctx, c) ?: ContactBook.formatNumber(ctx, Calls.number(c)).ifEmpty { ctx.getString(R.string.numero_masque) }
        val who = Person.Builder().setName(if (line != null) "${line.label} · $caller" else caller).setImportant(true).build()
        val b = if (c.state == Call.STATE_RINGING) {
            Notification.Builder(ctx, INCOMING)
                .setStyle(Notification.CallStyle.forIncomingCall(who, action(ctx, "refuser"), action(ctx, "repondre")))
                .setFullScreenIntent(screen, true)
                .setCategory(Notification.CATEGORY_CALL)
        } else {
            Notification.Builder(ctx, ONGOING)
                .setStyle(Notification.CallStyle.forOngoingCall(who, action(ctx, "raccrocher")))
                .setUsesChronometer(Calls.startTimes[c] != null)
                .setWhen(Calls.startTimes[c] ?: System.currentTimeMillis())
                .setCategory(Notification.CATEGORY_CALL)
        }
        if (line?.color != null) b.setColor(line.color).setColorized(true)
        b.setSmallIcon(android.R.drawable.sym_action_call).setOngoing(true).setContentIntent(screen)
        // Android 14+ silently refuses call-style notifications that are not from a foreground service.
        val ok = runCatching {
            val sv = Calls.service ?: error("no service")
            sv.startForeground(ID, b.build(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL)
        }.isSuccess || runCatching { nm.notify(ID, b.build()) }.isSuccess
        if (!ok) runCatching {
            nm.notify(ID, Notification.Builder(ctx, ONGOING).setContentTitle(who.name).setContentText(ctx.getString(R.string.ap_canal_cours))
                .addAction(Notification.Action.Builder(null, ctx.getString(R.string.ap_raccrocher), action(ctx, "raccrocher")).build())
                .setSmallIcon(android.R.drawable.sym_action_call).setOngoing(true).setContentIntent(screen).build())
        }
    }
}

/** Handle the notification buttons. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val c = Calls.mainCall ?: return
        when (i.action) {
            "repondre" -> {
                Calls.answer(c)
                ctx.startActivity(Intent(ctx, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            "refuser" -> Calls.reject(c)
            "raccrocher" -> Calls.hangUp(c)
        }
    }
}
