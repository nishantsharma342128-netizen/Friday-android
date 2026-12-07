package __PKG__

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView

/** 📸 Camera: phone ke camera app se photo lo aur yahin dekho. */
class MxCameraActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var img: ImageView
    private lateinit var info: TextView
    private lateinit var take: Button
    private lateinit var again: Button
    private var photo: Bitmap? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.mx_camera)
        UiKit.polish(this)
        findViewById<View>(R.id.mx_back).setOnClickListener { finish() }
        img = findViewById<ImageView>(R.id.mx_camera_img)
        info = findViewById<TextView>(R.id.mx_camera_info)
        take = findViewById<Button>(R.id.mx_camera_take)
        again = findViewById<Button>(R.id.mx_camera_again)
        take.setOnClickListener { openCamera() }
        again.setOnClickListener { openCamera() }
        @Suppress("DEPRECATION")
        photo = savedInstanceState?.getParcelable<Bitmap>("mx_camera_photo")
        show()
    }

    private fun openCamera() {
        try {
            startActivityForResult(Intent(MediaStore.ACTION_IMAGE_CAPTURE), REQ_PHOTO)
        } catch (e: ActivityNotFoundException) {
            UiKit.snack(this, "Is phone mein camera app nahi mila")
        } catch (e: SecurityException) {
            UiKit.snack(this, "Camera khul nahi paya")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PHOTO) return
        if (resultCode == RESULT_OK) {
            @Suppress("DEPRECATION")
            val bmp = data?.extras?.get("data") as? Bitmap
            if (bmp != null) {
                photo = bmp
                prefs.edit().putInt("mx_camera_count", prefs.getInt("mx_camera_count", 0) + 1).apply()
                UiKit.snack(this, "Photo aa gayi ✅")
            }
        } else if (resultCode == RESULT_CANCELED) {
            UiKit.snack(this, "Photo nahi li")
        }
        show()
    }

    private fun show() {
        val count = prefs.getInt("mx_camera_count", 0)
        val p = photo
        if (p != null) {
            img.setImageBitmap(p)
            findViewById<View>(R.id.mx_camera_empty).visibility = View.GONE
            info.text = "Photo ${p.width}×${p.height} · ab tak $count photo li"
            take.visibility = View.GONE
            again.visibility = View.VISIBLE
        } else {
            img.setImageDrawable(null)
            findViewById<View>(R.id.mx_camera_empty).visibility = View.VISIBLE
            info.text = if (count == 0) "Abhi koi photo nahi — neeche button dabao" else "Ab tak $count photo li · nayi lo"
            take.visibility = View.VISIBLE
            again.visibility = View.GONE
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        photo?.let { outState.putParcelable("mx_camera_photo", it) }
    }

    companion object {
        private const val REQ_PHOTO = 5101
    }
}
