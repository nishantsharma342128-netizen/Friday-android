package com.nishant.jarvis

import android.app.Activity
import android.os.Bundle

/** v1.13: a home-screen app made by EDITH — opens one project full screen (offline, its own localStorage). */
class EdithRunActivity : Activity() {
    companion object { const val EXTRA_ID = "edith_id" }
    private var web: EdithWebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = intent.getStringExtra(EXTRA_ID)?.let { EdithStore.load(this, it) }
        if (p == null || p.files.isEmpty()) { android.widget.Toast.makeText(this, "Ye project ab nahi hai (Friday mein delete hua?)", android.widget.Toast.LENGTH_LONG).show(); finish(); return }
        title = p.name
        val w = EdithWebView(this)
        web = w
        setContentView(w)
        w.show(p.files, EdithStore.icons(p), p.entry)
        if (android.os.Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
            if (w.canGoBack()) w.goBack() else finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { val w = web; if (w != null && w.canGoBack()) w.goBack() else @Suppress("DEPRECATION") super.onBackPressed() }
    override fun onDestroy() { try { web?.destroy() } catch (_: Exception) {}; super.onDestroy() }
}
