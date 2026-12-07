package com.nishant.jarvis

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.*
import android.provider.Settings
import android.service.notification.StatusBarNotification
import java.util.concurrent.atomic.AtomicBoolean

object RemoteLocation {
    /** GMS Fused high-accuracy fix when installed; LocationManager GPS/network and age-stamped last fix otherwise. */
    fun fix(c: Context, done: (Pair<Location, Boolean>?) -> Unit) {
        if (c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED ||
            c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) { done(null); return }
        val available = try { com.google.android.gms.common.GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(c) == com.google.android.gms.common.ConnectionResult.SUCCESS } catch (_: Exception) { false }
        if (!available) { viaManager(c, 30_000L, done); return }
        val handler = Handler(Looper.getMainLooper()); val token = com.google.android.gms.tasks.CancellationTokenSource()
        val once = AtomicBoolean(false)
        val fallback = Runnable { if (once.compareAndSet(false, true)) { token.cancel(); viaManager(c, 18_000L, done) } }
        handler.postDelayed(fallback, 12_000L)
        try { com.google.android.gms.location.LocationServices.getFusedLocationProviderClient(c)
            .getCurrentLocation(com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY, token.token)
            .addOnSuccessListener { loc -> if (loc != null && once.compareAndSet(false, true)) { handler.removeCallbacks(fallback); done(loc to false) } else if (loc == null) { handler.removeCallbacks(fallback); fallback.run() } }
            .addOnFailureListener { handler.removeCallbacks(fallback); fallback.run() }
        } catch (_: Exception) { handler.removeCallbacks(fallback); fallback.run() }
    }
    private fun viaManager(c: Context, timeout: Long, done: (Pair<Location, Boolean>?) -> Unit) {
        val ctx = c.applicationContext; val handler = Handler(Looper.getMainLooper())
        handler.post {
            if (ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED ||
                ctx.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) { done(null); return@post }
            val lm = ctx.getSystemService(LocationManager::class.java)
            if (!Compat.locationOn(lm)) { done(null); return@post }
            val providers = listOf("fused", LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).filter { try { lm.isProviderEnabled(it) } catch (_: Exception) { false } }
            val last = providers.mapNotNull { try { lm.getLastKnownLocation(it) } catch (_: Exception) { null } }.maxByOrNull { it.time }
            val complete = AtomicBoolean(false); val callbacks = ArrayList<LocationListener>()
            fun finish(result: Pair<Location, Boolean>?) {
                if (!complete.compareAndSet(false, true)) return
                callbacks.forEach { try { lm.removeUpdates(it) } catch (e: Exception) { Err.log("RemoteDevices", e) } }
                done(result)
            }
            handler.postDelayed({ finish(last?.let { it to true }) }, timeout)
            for (provider in providers) {
                val listener = object : LocationListener { override fun onLocationChanged(location: Location) { finish(location to false) } }
                try { lm.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper()); callbacks.add(listener) } catch (e: Exception) { Err.log("RemoteDevices", e) }
            }
            if (callbacks.isEmpty()) finish(last?.let { it to true })
        }
    }
}

/** Tracking is best effort: Doze can delay the 2-minute ticks. Never persist a WhatsApp PendingIntent to disk. */
object RemoteTracker {
    private data class Job(val sender: RemoteEngine.Source, val until: Long, val started: Long)
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var job: Job? = null
    @Volatile private var listener: JarvisNotifListener? = null
    fun attach(l: JarvisNotifListener) { listener = l }
    fun detach(l: JarvisNotifListener) { if (listener == l) listener = null }
    fun findReply(key: String): RemoteWhatsApp.Reply? = try {
        listener?.activeNotifications?.firstOrNull { it.key == key }?.notification?.let(RemoteWhatsApp::quickReply)
    } catch (_: Exception) { null }
    fun begin(c: Context, src: RemoteEngine.Source, minutes: Int) {
        job = Job(src, System.currentTimeMillis() + minutes * 60_000L, System.currentTimeMillis())
        RemoteEngine.location(c, src)
        tick(c.applicationContext, src)
    }
    private fun tick(c: Context, src: RemoteEngine.Source) {
        handler.postDelayed({
            val j = job
            if (j == null || j.sender.sender != src.sender || !RemoteState.on(c)) return@postDelayed
            if (System.currentTimeMillis() >= j.until) { RemoteEngine.send(c, src, "🤖 Karen: Tracking khatam."); job = null; return@postDelayed }
            RemoteEngine.location(c, src); tick(c, src)
        }, 120_000L)
    }
    fun stop() { job = null }
}

object RemoteRinger {
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var player: MediaPlayer? = null
    private var oldVolume = -1
    private var generation = 0
    fun stop(c: Context) {
        generation++
        try { player?.stop(); player?.release() } catch (e: Exception) { Err.log("RemoteDevices", e) }
        player = null
        if (oldVolume >= 0) try { c.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, oldVolume, 0) } catch (e: Exception) { Err.log("RemoteDevices", e) }
        oldVolume = -1
    }
    fun ring(c: Context, lost: Boolean) {
        stop(c)
        val am = c.getSystemService(AudioManager::class.java)
        oldVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
        try { am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0) } catch (e: Exception) { Err.log("RemoteDevices", e) }
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: Settings.System.DEFAULT_ALARM_ALERT_URI
        try { player = MediaPlayer().apply { setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()); setDataSource(c, uri); isLooping = true; prepare(); start() } }
        catch (_: Exception) { RemoteState.log(c, "Local", "Alarm playback unavailable") }
        val launch = Intent(c, RemoteLostActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("lost", lost)
        val pi = PendingIntent.getActivity(c, 55117, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val ch = NotificationChannel("remote_alarm", "Remote Karen alarm", NotificationManager.IMPORTANCE_HIGH).apply { lockscreenVisibility = Notification.VISIBILITY_PUBLIC }
        val nm = c.getSystemService(NotificationManager::class.java); nm.createNotificationChannel(ch)
        val n = Notification.Builder(c, "remote_alarm").setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle("This phone belongs to Nishant")
            .setContentText(RemoteState.ownerMessage(c)).setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(pi).setFullScreenIntent(pi, true).setAutoCancel(false).build()
        try { nm.notify(55117, n) } catch (_: Exception) { RemoteState.log(c, "Local", "Alarm notification denied; ringtone may still play") }
        // Android may deny full-screen intents; alarm notification remains tappable.
        val thisRing = generation
        handler.postDelayed({ if (thisRing == generation) { stop(c); nm.cancel(55117) } }, 60_000L)
    }
}

class RemoteLostActivity : Activity() {
    private val receiver = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { if (i.action == Intent.ACTION_USER_PRESENT) { RemoteState.markUnlock(c); RemoteRinger.stop(c); finish() } } }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        val box = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(40, 80, 40, 60); setBackgroundColor(android.graphics.Color.rgb(10, 52, 63)) }
        fun label(s: String, size: Float) = android.widget.TextView(this).apply { text = s; textSize = size; setTextColor(-1); setPadding(0, 15, 0, 15) }
        box.addView(label("📱 This phone belongs to Nishant", 27f))
        box.addView(label(RemoteState.ownerMessage(this), 21f))
        val alt = RemoteState.alt(this); if (alt.isNotBlank()) box.addView(label("Please call: $alt", 23f))
        box.addView(android.widget.Button(this).apply { text = "Alarm band karo"; setOnClickListener { RemoteRinger.stop(this@RemoteLostActivity); finish() } })
        setContentView(box)
        Rx.register(this, receiver, IntentFilter(Intent.ACTION_USER_PRESENT))
    }
    override fun onDestroy() { try { unregisterReceiver(receiver) } catch (e: Exception) { Err.log("RemoteDevices", e) }; super.onDestroy() }
}

class RemoteWatchService : Service() {
    companion object {
        fun sync(c: Context) {
            val i = Intent(c, RemoteWatchService::class.java)
            try { if (RemoteState.on(c)) c.startForegroundService(i) else c.stopService(i) }
            catch (_: Exception) { RemoteState.log(c, "Local", "Background watch couldn't start; open Remote Karen screen") }
        }
    }
    override fun onBind(i: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("remote_watch", "Remote Karen on", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 117, Intent(this, RemoteActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        try { startForeground(1117, Notification.Builder(this, "remote_watch").setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("Remote Karen ON").setContentText("PIN-protected WhatsApp/SMS commands").setOngoing(true).setContentIntent(open).build()) }
        catch (_: Exception) { RemoteState.log(this, "Local", "Background watch notification denied; service stopped"); stopSelf() }
    }
    // v1.20: Android 8+ never delivers USER_PRESENT to a manifest receiver, so "ring until unlocked" and the "last unlock"
    // status never worked. While Remote JARVIS is ON this service is running, so listen here at runtime.
    private val unlock = RemoteUnlockReceiver(); private var unlockOn = false
    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        if (!RemoteState.on(this)) { stopSelf(); return START_NOT_STICKY }
        if (!unlockOn) try { Rx.register(this, unlock, IntentFilter(Intent.ACTION_USER_PRESENT)); unlockOn = true } catch (e: Exception) { Err.log("RemoteDevices", e) }
        return START_STICKY
    }
    override fun onDestroy() { if (unlockOn) try { unregisterReceiver(unlock) } catch (e: Exception) { Err.log("RemoteDevices", e) }; unlockOn = false; super.onDestroy() }
}

class RemoteSmsReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != "android.provider.Telephony.SMS_RECEIVED" || !RemoteState.on(ctx)) return
        val pending = goAsync()
        Thread {
            try {
                val msgs = android.provider.Telephony.Sms.Intents.getMessagesFromIntent(intent)
                msgs.groupBy { it.originatingAddress ?: "" }.forEach { (number, parts) ->
                    val normalized = RemoteCore.normalizedNumber(number) ?: return@forEach
                    val text = parts.joinToString("") { it.messageBody.orEmpty() }
                    val stamp = parts.minOfOrNull { it.timestampMillis } ?: System.currentTimeMillis()
                    if (stamp < System.currentTimeMillis() - 5 * 60_000L) return@forEach
                    RemoteEngine.incoming(ctx, RemoteEngine.Source("sms", normalized, normalized, null), text, "sms:$normalized:$stamp:${text.hashCode()}")
                }
            } catch (e: Exception) { Err.log("RemoteDevices", e) } finally { pending.finish() }
        }.start()
    }
}

class RemoteUnlockReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { if (i.action == Intent.ACTION_USER_PRESENT) { RemoteState.markUnlock(c); RemoteRinger.stop(c) } } }
