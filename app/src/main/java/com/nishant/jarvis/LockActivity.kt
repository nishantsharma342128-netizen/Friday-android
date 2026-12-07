package com.nishant.jarvis

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout

/** v1.14: which locked apps are currently unlocked (memory only — a reboot/kill locks everything again). */
object AppLockState {
    private val unlocked = HashMap<String, Long>()
    private val leftAt = HashMap<String, Long>()
    fun unlock(p: String) = synchronized(this) { unlocked[p] = System.currentTimeMillis() }
    fun left(p: String?) { if (p != null) synchronized(this) { leftAt[p] = System.currentTimeMillis() } }
    fun isUnlocked(p: String) = synchronized(this) { AppLockCore.stillUnlocked(unlocked[p], leftAt[p], System.currentTimeMillis()) }
    fun lockAll() = synchronized(this) { unlocked.clear() }
}

/**
 * v1.14 voice app-lock screen: speak the passphrase, or PIN, or fingerprint/face. A CONVENIENCE lock (it is an app on top of
 * the locked app, started by Screen Control) — not bank-grade security; the Power Pack screen says so.
 */
class LockActivity : Activity() {
    companion object { const val EXTRA_PKG = "pkg" }
    private lateinit var pkg: String
    private lateinit var status: android.widget.TextView
    private var sr: SpeechRecognizer? = null
    private var tries = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.init(this)
        pkg = intent.getStringExtra(EXTRA_PKG) ?: run { finish(); return }
        val (root, c, foot) = UiKit.screen(this)
        setContentView(root); Perms.applyInsets(root)
        val label = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }
        val icon = try { packageManager.getApplicationIcon(pkg) } catch (_: Exception) { null }
        c.addView(android.widget.Space(this), LinearLayout.LayoutParams(1, UiKit.dp(this, 40)))
        if (icon != null) c.addView(ImageView(this).apply { setImageDrawable(icon) }, LinearLayout.LayoutParams(UiKit.dp(this, 84), UiKit.dp(this, 84)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        c.addView(UiKit.text(this, "🔒 $label locked hai", 26f, UiKit.TEXT, black = true).apply { gravity = Gravity.CENTER; setPadding(0, UiKit.dp(context, 16), 0, 0) })
        status = UiKit.text(this, if (Prefs.lockPhrase.isNotBlank()) "Apna passphrase bolo 🎤" else "PIN daalo", 18f, UiKit.ACCENT, bold = true).apply { gravity = Gravity.CENTER; setPadding(0, UiKit.dp(context, 10), 0, UiKit.dp(context, 10)) }
        c.addView(status)
        if (Prefs.lockPhrase.isNotBlank()) c.addView(UiKit.primary(this, "🎤  Passphrase bolo") { listen() })
        if (Prefs.lockPinHash.isNotBlank()) {
            val pin = UiKit.field(this, "PIN", "").apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD; gravity = Gravity.CENTER; textSize = 24f }
            c.addView(pin, UiKit.lp(this, 14))
            c.addView(UiKit.secondary(this, "PIN se kholo") {
                if (AppLockCore.pinOk(pin.text.toString(), Prefs.lockPinHash)) ok() else { pin.setText(""); fail("Galat PIN") }
            })
        }
        if (Prefs.lockBiometric && Build.VERSION.SDK_INT >= 30) c.addView(UiKit.secondary(this, "👆  Fingerprint / Face") { bio() })
        foot.addView(UiKit.ghost(this, "Wapas home") { home() })
        c.addView(UiKit.helper(this, "Ye convenience lock hai (Friday app-lock), bank jaisi security nahi.").apply { gravity = Gravity.CENTER; setPadding(0, UiKit.dp(context, 24), 0, 0) })
        if (Prefs.lockPhrase.isNotBlank()) root.postDelayed({ listen() }, 450)
        else if (Prefs.lockBiometric && Build.VERSION.SDK_INT >= 30) root.postDelayed({ bio() }, 350)   // v1.46: fingerprint/face asked straight away
    }

    private fun ok() {
        AppLockState.unlock(pkg)
        status.text = "✓ Khul gaya"; status.setTextColor(UiKit.OK)
        Assistant.addLog("SYS", "App-lock: $pkg unlocked")
        finish(); overridePendingTransition(0, 0)
    }
    private fun fail(msg: String) { tries++; status.text = "$msg ($tries)"; status.setTextColor(Color.rgb(255, 99, 99)) }
    private fun home() { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish() }
    @Deprecated("back = leave the locked app") override fun onBackPressed() { home() }

    private fun listen() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { fail("Mic recognizer nahi mila, PIN use karo"); return }
        Assistant.pauseWake(true)
        sr?.destroy()
        sr = SpeechRecognizer.createSpeechRecognizer(this).also { r ->
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(p: Bundle?) { status.text = "Sun raha hoon… 🎤"; status.setTextColor(UiKit.ACCENT) }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(v: Float) {}
                override fun onBufferReceived(b: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(e: Int) { fail("Samajh nahi aaya, phir bolo") }
                override fun onResults(b: Bundle?) {
                    val alts = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: arrayListOf()
                    if (AppLockCore.matches(alts, Prefs.lockPhrase)) ok() else fail("Passphrase match nahi hua")
                }
                override fun onPartialResults(b: Bundle?) {}
                override fun onEvent(t: Int, b: Bundle?) {}
            })
            r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Prefs.speechLang).putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5))
        }
    }

    private fun bio() {
        if (Build.VERSION.SDK_INT < 30) return
        try {
            BiometricPrompt.Builder(this).setTitle("App unlock").setSubtitle("Friday app-lock")
                .setAllowedAuthenticators(android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK or android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                .build().authenticate(CancellationSignal(), mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) { ok() }
                    override fun onAuthenticationError(code: Int, msg: CharSequence?) { fail(msg?.toString() ?: "Cancel") }
                })
        } catch (e: Exception) { fail("Biometric nahi chala") }
    }

    override fun onDestroy() { sr?.destroy(); sr = null; Assistant.pauseWake(false); super.onDestroy() }
}
