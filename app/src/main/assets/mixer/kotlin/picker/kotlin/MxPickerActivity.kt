package __PKG__

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import java.util.Locale

/** 🖼️ Gallery: phone se photo chuno, bina crash ke dikhao (bade photo chhote karke). */
class MxPickerActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var img: ImageView
    private lateinit var info: TextView
    private val main = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.mx_picker)
        UiKit.polish(this)
        findViewById<View>(R.id.mx_back).setOnClickListener { finish() }
        img = findViewById<ImageView>(R.id.mx_picker_img)
        info = findViewById<TextView>(R.id.mx_picker_info)
        findViewById<View>(R.id.mx_picker_pick).setOnClickListener { pick() }
        val last = prefs.getString("mx_picker_last", "") ?: ""
        if (last.isNotEmpty()) info.text = "Pichhli baar chuni: $last"
    }

    private fun pick() {
        val i = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            startActivityForResult(i, REQ_PICK)
        } catch (e: ActivityNotFoundException) {
            UiKit.snack(this, "Gallery app nahi mila")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        info.text = "Photo khul rahi hai…"
        Thread {
            val meta = describe(uri)
            val bmp = decode(uri)
            main.post {
                if (isFinishing) return@post
                if (bmp == null) {
                    info.text = "Ye photo khul nahi payi 😕"
                } else {
                    img.setImageBitmap(bmp)
                    findViewById<View>(R.id.mx_picker_empty).visibility = View.GONE
                    UiKit.pop(img)
                    info.text = "$meta · dikha rahe ${bmp.width}×${bmp.height}"
                    prefs.edit().putString("mx_picker_last", meta).apply()
                }
            }
        }.start()
    }

    private fun describe(uri: Uri): String {
        var name: String = uri.lastPathSegment ?: "photo"
        var size = -1L
        try {
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni)
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                }
            }
        } catch (e: Exception) {
        }
        return if (size >= 0) "$name (${human(size)})" else name
    }

    private fun human(b: Long): String = when {
        b < 1024 -> "$b B"
        b < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", b / 1024.0)
        else -> String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024.0))
    }

    private fun decode(uri: Uri): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= MAX_SIDE || bounds.outHeight / (sample * 2) >= MAX_SIDE) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    companion object {
        private const val REQ_PICK = 5201
        private const val MAX_SIDE = 1600
    }
}
