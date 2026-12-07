package com.nishant.jarvis

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * v1.68 review fix: API keys / tokens (Gemini, Hugging Face, Pexels, YouTube, Pixabay) are stored in EncryptedSharedPreferences
 * (AES256-SIV keys, AES256-GCM values, master key in the Android Keystore). One-time migration moves them out of the plain
 * "jarvis" prefs. If the keystore / Tink init throws (some OEM keystores, Robolectric), the plain prefs keep working as before.
 */
object SecretPrefs {
    const val FILE = "jarvis_secrets"
    val KEYS = listOf("gemini_key", "hf_token", "pexels_key", "youtube_key", "pixabay_key")
    @Volatile var encrypted = false; private set

    fun open(ctx: Context, plain: SharedPreferences): SharedPreferences = try {
        val mk = MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        val enc = EncryptedSharedPreferences.create(ctx, FILE, mk,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV, EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
        migrate(plain, enc)
        encrypted = true
        enc
    } catch (t: Throwable) {
        encrypted = false
        try { Log.w("Karen", "SecretPrefs: encrypted prefs unavailable, using plain prefs (${t.javaClass.simpleName})") } catch (_: Throwable) {}
        plain
    }

    /** Pure-ish (any two SharedPreferences): copy each secret that is not already in [to], then remove it from [from]. */
    fun migrate(from: SharedPreferences, to: SharedPreferences) {
        if (from === to) return
        val e = to.edit(); val r = from.edit(); var any = false
        for (k in KEYS) {
            val v = from.getString(k, null) ?: continue
            if (!to.contains(k) && v.isNotBlank()) e.putString(k, v)
            r.remove(k); any = true
        }
        if (any) { e.commit(); r.commit() }
    }
}
