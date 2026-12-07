package __PKG__;

import android.app.Activity;
import android.content.SharedPreferences;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Bundle;
import android.os.Handler;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.util.TypedValue;

public class MainActivity extends Activity {
    private SharedPreferences prefs;
    private CameraManager cam;
    private String torchId;
    private boolean on = false;
    private boolean sos = false;
    private boolean strobe = false;
    private View glow;
    private TextView sub;
    private Button sosBtn, strobeBtn;
    private Button power;
    private TextView status;
    private final Handler handler = new Handler();
    private int sosStep = 0;
    // SOS: ... --- ...  (on/off durations in ms)
    private static final int[] SOS = {200, 200, 200, 200, 200, 600, 600, 200, 600, 200, 600, 600, 200, 200, 200, 200, 200, 1400};

    private final Runnable sosTick = new Runnable() {
        @Override public void run() {
            if (!sos) return;
            setTorch(sosStep % 2 == 0);
            handler.postDelayed(this, SOS[sosStep % SOS.length]);
            sosStep++;
        }
    };

    private final Runnable strobeTick = new Runnable() {
        @Override public void run() {
            if (!strobe) return;
            setTorch(!on);
            handler.postDelayed(this, 90);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        power = (Button) findViewById(R.id.power);
        status = (TextView) findViewById(R.id.status);
        sub = (TextView) findViewById(R.id.sub);
        glow = findViewById(R.id.glow);
        sosBtn = (Button) findViewById(R.id.sos);
        strobeBtn = (Button) findViewById(R.id.strobe);
        cam = (CameraManager) getSystemService(CAMERA_SERVICE);
        try {
            for (String id : cam.getCameraIdList()) {
                Boolean f = cam.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (f != null && f) { torchId = id; break; }
            }
        } catch (Exception ignored) { }
        power.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                UiKit.pop(power);
                if (torchId == null) { UiKit.snack(MainActivity.this, getString(R.string.no_flash)); return; }
                stopSos(); stopStrobe(); setTorch(!on);
            }
        });
        findViewById(R.id.sos).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (torchId == null) { UiKit.snack(MainActivity.this, getString(R.string.no_flash)); return; }
                if (sos) { stopSos(); setTorch(false); }
                else { stopStrobe(); sos = true; sosStep = 0; handler.post(sosTick); status.setText(R.string.sos_on); sub.setText(R.string.stop_mode); }
                chips();
            }
        });
        strobeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (torchId == null) { UiKit.snack(MainActivity.this, getString(R.string.no_flash)); return; }
                if (strobe) { stopStrobe(); setTorch(false); }
                else { stopSos(); strobe = true; handler.post(strobeTick); status.setText(R.string.strobe_on); sub.setText(R.string.stop_mode); }
                chips();
            }
        });
        findViewById(R.id.theme).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { UiKit.toggleDark(MainActivity.this); }
        });
        status.setText(R.string.off);
        if (torchId == null) sub.setText(R.string.no_flash);
        UiKit.polish(this);
    }

    private void stopSos() { sos = false; handler.removeCallbacks(sosTick); chips(); }

    private void stopStrobe() { strobe = false; handler.removeCallbacks(strobeTick); chips(); }

    private void chips() {
        if (sosBtn == null) return;
        styleChip(sosBtn, sos);
        styleChip(strobeBtn, strobe);
        if (!sos && !strobe) sub.setText(torchId == null ? R.string.no_flash : R.string.tap_hint);
    }

    private void styleChip(Button b, boolean active) {
        b.setBackgroundResource(active ? R.drawable.kit_btn : R.drawable.kit_btn_soft);
        b.setTextColor(attr(active ? R.attr.kitOnPrimary : R.attr.kitPrimary));
    }

    private int attr(int id) {
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(id, tv, true);
        return tv.data;
    }

    private void showState(boolean value) {
        power.setBackgroundResource(value ? R.drawable.flash_on : R.drawable.flash_off);
        power.setTextColor(value ? 0xFFFFFFFF : attr(R.attr.kitPrimary));
        glow.animate().alpha(value ? 1f : 0f).setDuration(sos || strobe ? 60 : 250).start();
    }

    private void setTorch(boolean value) {
        if (torchId == null) return;
        try {
            cam.setTorchMode(torchId, value);
            on = value;
            power.setText(value ? R.string.turn_off : R.string.turn_on);
            showState(value);
            if (!sos) status.setText(value ? R.string.on : R.string.off);
        } catch (CameraAccessException e) {
            UiKit.snack(this, getString(R.string.busy));
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopSos();
        stopStrobe();
        setTorch(false);
    }
}
