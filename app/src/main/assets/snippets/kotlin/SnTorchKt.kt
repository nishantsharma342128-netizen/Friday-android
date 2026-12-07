package __PKG__

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build

class SnTorchKt(c: Context) {
    private val cm = c.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val camId: String? = try {
        cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    } catch (e: Exception) { null }

    var isOn = false
        private set

    val available get() = camId != null

    fun set(on: Boolean): Boolean {
        val id = camId ?: return false
        if (Build.VERSION.SDK_INT < 23) return false
        return try { cm.setTorchMode(id, on); isOn = on; true } catch (e: Exception) { false }
    }

    fun toggle() = set(!isOn)
}
