package __PKG__;

import android.app.Activity;
import android.content.SharedPreferences;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Bundle;
import android.util.TypedValue;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;

/** 🔦 Torch: flash light ON/OFF + SOS blink. Koi permission nahi chahiye. */
public class MxTorchActivity extends Activity {
    // SOS = ... --- ... (on/off milliseconds)
    private static final int[] SOS = {200, 200, 200, 200, 200, 600, 600, 200, 600, 200, 600, 600, 200, 200, 200, 200, 200, 1400};
    private SharedPreferences prefs;
    private CameraManager cm;
    private String camId;
    private boolean on;
    private boolean sos;
    private int sosStep;
    private Button toggle, sosBtn;
    private TextView status, count;
    private View ring;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable blink = new Runnable() {
        @Override public void run() {
            if (!sos) return;
            setTorch(sosStep % 2 == 0);
            handler.postDelayed(this, SOS[sosStep % SOS.length]);
            sosStep++;
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.mx_torch);
        UiKit.polish(this);
        findViewById(R.id.mx_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        toggle = (Button) findViewById(R.id.mx_torch_toggle);
        sosBtn = (Button) findViewById(R.id.mx_torch_sos);
        status = (TextView) findViewById(R.id.mx_torch_status);
        count = (TextView) findViewById(R.id.mx_torch_count);
        ring = findViewById(R.id.mx_torch_ring);
        cm = (CameraManager) getSystemService(CAMERA_SERVICE);
        camId = findFlash();
        if (camId == null) {
            status.setText("Is phone mein flash nahi mila 😕");
            toggle.setEnabled(false);
            sosBtn.setEnabled(false);
            UiKit.snack(this, "Flash light available nahi hai");
        }
        toggle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                stopSos();
                setTorch(!on);
                if (on) prefs.edit().putInt("mx_torch_uses", prefs.getInt("mx_torch_uses", 0) + 1).apply();
                UiKit.pop(toggle);
                refresh();
            }
        });
        sosBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (sos) { stopSos(); setTorch(false); }
                else { sos = true; sosStep = 0; sosBtn.setText("⏹ SOS band karo"); status.setText("🆘 SOS chal raha hai"); handler.post(blink); }
            }
        });
        refresh();
    }

    private String findFlash() {
        if (cm == null) return null;
        try {
            for (String id : cm.getCameraIdList()) {
                Boolean f = cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (f != null && f) return id;
            }
        } catch (CameraAccessException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        }
        return null;
    }

    private void setTorch(boolean want) {
        if (camId == null || cm == null) return;
        try {
            cm.setTorchMode(camId, want);
            on = want;
        } catch (CameraAccessException e) {
            on = false;
            if (!sos) UiKit.snack(this, "Camera abhi busy hai, torch nahi jali");
        } catch (RuntimeException e) {
            on = false;
        }
        refresh();
    }

    private void stopSos() {
        if (!sos) return;
        sos = false;
        handler.removeCallbacks(blink);
        sosBtn.setText("🆘 SOS");
    }

    private void refresh() {
        int uses = prefs.getInt("mx_torch_uses", 0);
        count.setText(uses == 0 ? "Bada button dabao, flash jal jayegi" : "Ab tak " + uses + " baar torch jalayi");
        toggle.setBackgroundResource(on ? R.drawable.kit_fab : R.drawable.mx_torch_off);
        toggle.setTextColor(on ? 0xFFFFFFFF : attrColor(R.attr.kitPrimary));
        ring.setAlpha(on ? 1f : 0.55f);
        if (camId == null) return;
        toggle.setText(on ? "🔦\nOFF" : "🔦\nON");
        if (!sos) status.setText(on ? "💡 Torch jal rahi hai" : "Torch band hai");
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopSos();
        if (on) setTorch(false);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(blink);
        if (on) setTorch(false);
        super.onDestroy();
    }
    private int attrColor(int attr) {
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }
}
