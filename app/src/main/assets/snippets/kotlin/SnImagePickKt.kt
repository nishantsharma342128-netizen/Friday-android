package __PKG__

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.provider.MediaStore
import android.widget.ImageView

/** startActivityForResult-based pickers (plain Activity, no extra libraries). */
object SnImagePickKt {
    const val REQ_GALLERY = 5101
    const val REQ_CAMERA = 5102

    fun gallery(a: Activity) {
        val i = Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
        a.startActivityForResult(Intent.createChooser(i, "Photo chuno"), REQ_GALLERY)
    }

    fun camera(a: Activity) {
        try { a.startActivityForResult(Intent(MediaStore.ACTION_IMAGE_CAPTURE), REQ_CAMERA) } catch (e: Exception) { }
    }

    /** Call from onActivityResult; returns true if it handled the result. */
    @Suppress("DEPRECATION")
    fun handle(requestCode: Int, resultCode: Int, data: Intent?, target: ImageView): Boolean {
        if (resultCode != Activity.RESULT_OK || data == null) return false
        return when (requestCode) {
            REQ_GALLERY -> { data.data?.let { target.setImageURI(it) }; true }
            REQ_CAMERA -> { (data.extras?.get("data") as? Bitmap)?.let { target.setImageBitmap(it) }; true }
            else -> false
        }
    }
}
