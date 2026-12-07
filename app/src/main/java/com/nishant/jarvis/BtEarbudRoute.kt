package com.nishant.jarvis

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

/**
 * v2.2 Bluetooth earbuds routing. Replies already play on the earbuds whenever they are the phone's media output
 * (A2DP). While ISHA listens for a command, the earbuds' own mic is picked as the communication device (Android 12+),
 * so "ISHA" / a command spoken into the earbuds reaches the recognizer. Nothing changes when no earbuds are connected.
 * Phone-only: not yet tested on real earbuds (the TEST_REPORT says so).
 */
object BtEarbudRoute {
    /** Pure: the headset to prefer among connected output devices, as (type, name) pairs; null when none. */
    fun preferred(devices: List<Pair<Int, String>>): Pair<Int, String>? {
        val order = listOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        for (t in order) devices.firstOrNull { it.first == t }?.let { return it }
        return null
    }

    /** Pure: whether a route change is needed for a state (listening takes the earbuds mic; idle/wake gives it back). */
    fun wantsRoute(state: JState): Boolean? = when (state) {
        JState.LISTENING -> true
        JState.IDLE, JState.WAKE -> false
        else -> null
    }

    @Volatile private var active = false

    fun status(ctx: Context): String {
        val d = connected(ctx) ?: return "Earbuds: nahi jude"
        return "Earbuds: ${d.second}"
    }

    private fun connected(ctx: Context): Pair<Int, String>? {
        val am = ctx.getSystemService(AudioManager::class.java) ?: return null
        val list = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type to (it.productName?.toString() ?: "Bluetooth") }
        return preferred(list)
    }

    /** Listening: prefer the earbuds' mic as the communication device (Android 12+). No-op without earbuds. */
    fun apply(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return false
        return try {
            val am = ctx.getSystemService(AudioManager::class.java) ?: return false
            val dev = am.availableCommunicationDevices.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            } ?: return false
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            val ok = am.setCommunicationDevice(dev)
            active = ok
            ok
        } catch (_: Throwable) { false }
    }

    /** Back to the phone's own mic and normal audio mode. Safe to call when nothing was applied. */
    fun release(ctx: Context) {
        if (!active || Build.VERSION.SDK_INT < 31) return
        try {
            val am = ctx.getSystemService(AudioManager::class.java) ?: return
            am.clearCommunicationDevice()
            am.mode = AudioManager.MODE_NORMAL
        } catch (_: Throwable) {}
        active = false
    }
}
