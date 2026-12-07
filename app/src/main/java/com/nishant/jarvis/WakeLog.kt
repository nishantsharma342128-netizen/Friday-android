package com.nishant.jarvis

import android.content.Context
import android.media.AudioManager
import android.os.PowerManager

/** v1.28: wake settings + trigger log (SharedPreferences "jarvis_v128"), read by Assistant and the Wake test screen. */
object WakeLog {
    private fun sp() = (JarvisApp.ctx ?: Assistant.app).getSharedPreferences("jarvis_v128", Context.MODE_PRIVATE)
    var sensitivity: Int get() = try { sp().getInt("wake_sens", WakeGate.DEFAULT_SENS) } catch (_: Throwable) { WakeGate.DEFAULT_SENS }; set(v) = sp().edit().putInt("wake_sens", v.coerceIn(1, 10)).apply()
    var confirm: Boolean get() = try { sp().getBoolean("wake_confirm", true) } catch (_: Throwable) { true }; set(v) = sp().edit().putBoolean("wake_confirm", v).apply()
    var strictMedia: Boolean get() = try { sp().getBoolean("wake_strict_media", true) } catch (_: Throwable) { true }; set(v) = sp().edit().putBoolean("wake_strict_media", v).apply()
    /** Default OFF: a wake never lights up a dark screen; JARVIS answers by voice. */
    var wakeScreenOn: Boolean get() = try { sp().getBoolean("wake_screen_on", false) } catch (_: Throwable) { false }; set(v) = sp().edit().putBoolean("wake_screen_on", v).apply()
    var fastFace: Boolean get() = try { sp().getBoolean("wake_fast_face", false) } catch (_: Throwable) { false }; set(v) = sp().edit().putBoolean("wake_fast_face", v).apply()
    /** Default ON: a partial CPU wakelock while the wake word is on, so listening continues with the screen off. */
    var screenOffListen: Boolean get() = try { sp().getBoolean("wake_screen_off_listen", true) } catch (_: Throwable) { true }; set(v) = sp().edit().putBoolean("wake_screen_off_listen", v).apply()

    fun settings() = WakeGate.Settings(sensitivity, confirm, strictMedia)
    @Volatile private var cache: List<WakeGate.Event>? = null
    fun events(): List<WakeGate.Event> = cache ?: WakeGate.decode(try { sp().getString("wake_events", "[]") } catch (_: Throwable) { "[]" }).also { cache = it }
    fun add(e: WakeGate.Event) { val l = WakeGate.add(events(), e); cache = l; try { sp().edit().putString("wake_events", WakeGate.encode(l)).apply() } catch (_: Throwable) {}; listener?.invoke() }
    fun clear() { cache = emptyList(); try { sp().edit().putString("wake_events", "[]").apply() } catch (_: Throwable) {} }
    @Volatile var listener: (() -> Unit)? = null

    fun mediaActive(): Boolean = try { (Assistant.app.getSystemService(Context.AUDIO_SERVICE) as AudioManager).isMusicActive && !MusicHooksSafe.ourMusicPlaying() } catch (_: Throwable) { false }
    fun screenOn(): Boolean = try { (Assistant.app.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive } catch (_: Throwable) { true }
}

/** JARVIS Music's own playback is not "TV in the background". */
object MusicHooksSafe { fun ourMusicPlaying(): Boolean = false }
