package com.nishant.jarvis

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.WindowInsets

object Perms {
    data class Step(
        val title: String,
        val why: String,
        val required: Boolean,
        val isDone: (Context) -> Boolean,
        val runtime: Array<String>? = null,
        val intent: ((Context) -> Intent)? = null,
        val extraNote: String? = null
    )

    fun has(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun a11yEnabled(ctx: Context): Boolean {
        if (JarvisAccessibilityService.instance != null) return true
        val flat = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(ctx, JarvisAccessibilityService::class.java)
        return flat.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    fun batteryExempt(ctx: Context): Boolean =
        (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)

    fun appDetails(ctx: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))

    val steps: List<Step> = buildList {
        add(Step("Microphone", "Aapki awaaz sunne ke liye (wake word \"Friday\" aur commands).", true,
            { has(it, Manifest.permission.RECORD_AUDIO) }, arrayOf(Manifest.permission.RECORD_AUDIO)))
        if (Build.VERSION.SDK_INT >= 33) add(Step("Notifications", "\"Friday online\" notification dikhane ke liye, isse background mein zinda rehta hai.", true,
            { has(it, Manifest.permission.POST_NOTIFICATIONS) }, arrayOf(Manifest.permission.POST_NOTIFICATIONS)))
        add(Step("Contacts", "\"Rahul ko call karo\" / WhatsApp message ke liye naam se number dhoondhna.", false,
            { has(it, Manifest.permission.READ_CONTACTS) }, arrayOf(Manifest.permission.READ_CONTACTS)))
        add(Step("Phone calls", "Seedha call lagane ke liye (warna sirf dialer khulega).", false,
            { has(it, Manifest.permission.CALL_PHONE) }, arrayOf(Manifest.permission.CALL_PHONE)))
        add(Step("Location (approx)", "Aapke area ka mausam batane ke liye. Chaho toh skip karke Settings mein city likh do.", false,
            { has(it, Manifest.permission.ACCESS_COARSE_LOCATION) }, arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION)))
        add(Step("Accessibility: Friday Screen Control", "Screen pe tap/scroll/type, screenshot, home/back, lock screen, WhatsApp auto-send aur background se apps kholne ke liye.", true,
            { a11yEnabled(it) }, null, { Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS) },
            "Samsung pe pehle \"Restricted setting\" aa sakta hai: niche wala \"App info\" button dabao → upar right ⋮ → \"Allow restricted settings\" → phir yahan wapas aake Accessibility kholo → Installed apps → Friday Screen Control → On."))
        add(Step("Display over other apps", "Floating Friday orb aur background se apps kholne ke liye.", false,
            { Settings.canDrawOverlays(it) }, null, { Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + it.packageName)) }))
        add(Step("Modify system settings", "Voice se brightness kam/zyada karne ke liye.", false,
            { Settings.System.canWrite(it) }, null, { Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + it.packageName)) }))
        add(Step("Battery: Unrestricted", "Samsung background apps band kar deta hai. Isse \"Friday\" wake word chalta rahega.", true,
            { batteryExempt(it) }, null,
            { @Suppress("BatteryLife") Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + it.packageName)) },
            "Extra (Samsung): App info → Battery → \"Unrestricted\" choose karo, aur Settings → Battery → Background usage limits → \"Never auto sleeping apps\" mein Friday add karo."))
        add(Step("Gemini API key (AI answers)", "Free key: 1) aistudio.google.com/apikey kholo  2) Google se sign in → \"Create API key\"  3) Key copy karke Friday Settings mein paste karo.", false,
            { Prefs.apiKey.isNotBlank() }, null, { Intent(it, SettingsActivity::class.java) }))
    }

    fun missingRequired(ctx: Context) = steps.count { it.required && !it.isDone(ctx) }
    fun missingAny(ctx: Context) = steps.count { !it.isDone(ctx) }

    /** Pad a root view for system bars / keyboard (targetSdk 35 is edge-to-edge). */
    fun applyInsets(root: View) {
        val l = root.paddingLeft; val t = root.paddingTop; val r = root.paddingRight; val b = root.paddingBottom
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val i = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
                v.setPadding(l + i.left, t + i.top, r + i.right, b + i.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(l + insets.systemWindowInsetLeft, t + insets.systemWindowInsetTop, r + insets.systemWindowInsetRight, b + insets.systemWindowInsetBottom)
            }
            insets
        }
        root.requestApplyInsets()
    }

    fun request(a: Activity, perms: Array<String>, code: Int) = a.requestPermissions(perms, code)
}
