package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import java.io.File

/** v1.46 J2: Gallery → Share → "JARVIS: Wallpaper banao". Asks Home / Lock / Dono (confirm), then sets it (undo: "pichla wallpaper wapas"). */
class V146J2WallShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = sharedUri(intent)
        if (uri == null) { Toast.makeText(this, "Photo nahi mili", Toast.LENGTH_SHORT).show(); finish(); return }
        val opts = arrayOf("📱 Dono (Home + Lock)", "🏠 Sirf Home screen", "🔒 Sirf Lock screen")
        val targets = intArrayOf(WallTarget.BOTH, WallTarget.HOME, WallTarget.LOCK)
        AlertDialog.Builder(this).setTitle("🖼️ Is photo ko wallpaper banaun?")
            .setItems(opts) { _, w -> apply(uri, targets[w]) }
            .setNegativeButton("Nahi") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }
    private fun apply(uri: Uri, target: Int) {
        val app = applicationContext
        Thread {
            val r = try {
                val jpg = J2See.jpegFrom(app, uri, 2400) ?: throw IllegalStateException("photo padh nahi paaya")
                val f = File(app.cacheDir, "j2_wall_share.jpg"); f.writeBytes(jpg)
                WallApply.apply(app, f, target, "shared photo", "photo")
            } catch (e: Throwable) { false to "Wallpaper nahi laga: ${e.message?.take(60)}" }
            runOnUiThread { Toast.makeText(app, r.second, Toast.LENGTH_LONG).show(); finish() }
        }.start()
    }
    companion object {
        fun sharedUri(i: Intent?): Uri? {
            if (i == null) return null
            if (i.action == Intent.ACTION_SEND) return (if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_STREAM)) ?: i.data
            return i.data
        }
    }
}
