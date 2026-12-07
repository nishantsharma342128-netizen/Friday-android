package __PKG__;

import android.content.Context;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Build;

/** Torch toggle with CameraManager.setTorchMode. */
public final class SnFlashlight {
    private final CameraManager cm;
    private String camId;
    private boolean on;

    public SnFlashlight(Context c) {
        cm = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
        try {
            for (String id : cm.getCameraIdList()) {
                Boolean flash = cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (flash != null && flash) { camId = id; break; }
            }
        } catch (Exception ignored) { }
    }

    public boolean available() { return camId != null; }

    public boolean set(boolean enable) {
        if (camId == null || Build.VERSION.SDK_INT < 23) return false;
        try {
            cm.setTorchMode(camId, enable);
            on = enable;
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public boolean toggle() { return set(!on); }

    public boolean isOn() { return on; }
}
