package com.nishant.jarvis

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle

/** v1.9: share a reel into JARVIS ("Reference add karo") -> the editor learns its style locally and saves it as a preset. */
class RefShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri: Uri? = when {
            intent?.action == Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") (intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri)
            else -> intent?.data
        }
        if (uri != null) {
            val i = Intent(this, AutoEditActivity::class.java).setDataAndType(uri, "video/*").putExtra(AutoEditActivity.EXTRA_REF_SHARED, true)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            try { startActivity(i) } catch (_: Exception) { }
        }
        finish()
    }
}
