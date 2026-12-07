package __PKG__;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/** Timer block (ISHA App Mixer): countdown (vibrates at zero) + stopwatch with laps. */
public class MxTimerActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView cdText, swText, laps;
    private EditText minIn, secIn;
    private Button cdStart, swStart;
    private long cdLeft = 0, cdEnd = 0;
    private boolean cdRunning = false;
    private long swBase = 0, swAcc = 0;
    private boolean swRunning = false;
    private int lapNo = 0;
    private final StringBuilder lapText = new StringBuilder();

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            long now = SystemClock.elapsedRealtime();
            if (cdRunning) {
                cdLeft = Math.max(0, cdEnd - now);
                cdText.setText(fmtCd(cdLeft));
                if (cdLeft == 0) { cdRunning = false; cdStart.setText("▶ Start"); done(); }
            }
            if (swRunning) swText.setText(fmtSw(swAcc + now - swBase));
            if (cdRunning || swRunning) handler.postDelayed(this, 100);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SharedPreferences prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.mx_timer);
        UiKit.polish(this);
        findViewById(R.id.mx_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        cdText = (TextView) findViewById(R.id.mx_timer_cd);
        swText = (TextView) findViewById(R.id.mx_timer_sw);
        laps = (TextView) findViewById(R.id.mx_timer_laps);
        minIn = (EditText) findViewById(R.id.mx_timer_min);
        secIn = (EditText) findViewById(R.id.mx_timer_sec);
        cdStart = (Button) findViewById(R.id.mx_timer_cd_start);
        swStart = (Button) findViewById(R.id.mx_timer_sw_start);
        cdStart.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleCountdown(); }
        });
        findViewById(R.id.mx_timer_cd_reset).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { cdRunning = false; cdLeft = 0; cdText.setText("00:00"); cdStart.setText("▶ Start"); }
        });
        swStart.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                long now = SystemClock.elapsedRealtime();
                if (swRunning) { swAcc += now - swBase; swRunning = false; swStart.setText("▶ Start"); }
                else { swBase = now; swRunning = true; swStart.setText("⏸ Pause"); kick(); }
            }
        });
        findViewById(R.id.mx_timer_sw_lap).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!swRunning) return;
                lapNo++;
                lapText.insert(0, "Lap " + lapNo + ":  " + fmtSw(swAcc + SystemClock.elapsedRealtime() - swBase) + "\n");
                laps.setText(lapText.toString());
            }
        });
        findViewById(R.id.mx_timer_sw_reset).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                swRunning = false; swAcc = 0; lapNo = 0; lapText.setLength(0);
                swText.setText("00:00.0"); laps.setText(""); swStart.setText("▶ Start");
            }
        });
    }

    private void toggleCountdown() {
        long now = SystemClock.elapsedRealtime();
        if (cdRunning) { cdLeft = Math.max(0, cdEnd - now); cdRunning = false; cdStart.setText("▶ Start"); return; }
        if (cdLeft == 0) {
            int m = num(minIn), s = num(secIn);
            cdLeft = (m * 60L + s) * 1000L;
            if (cdLeft == 0) { UiKit.snack(this, "Minute ya second daalo"); return; }
        }
        cdEnd = now + cdLeft;
        cdRunning = true;
        cdStart.setText("⏸ Pause");
        kick();
    }

    private void kick() { handler.removeCallbacks(tick); handler.post(tick); }

    private int num(EditText e) {
        try { return Integer.parseInt(e.getText().toString().trim()); } catch (NumberFormatException x) { return 0; }
    }

    @SuppressWarnings("deprecation")
    private void done() {
        UiKit.snack(this, "⏰ Time khatam!");
        Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        if (v == null || !v.hasVibrator()) return;
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(new long[]{0, 400, 200, 400, 200, 600}, -1));
        else v.vibrate(new long[]{0, 400, 200, 400, 200, 600}, -1);
    }

    private static String fmtCd(long ms) {
        long s = (ms + 999) / 1000;
        return String.format(Locale.US, "%02d:%02d", s / 60, s % 60);
    }

    private static String fmtSw(long ms) {
        return String.format(Locale.US, "%02d:%02d.%d", ms / 60000, (ms / 1000) % 60, (ms / 100) % 10);
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(tick);
        super.onDestroy();
    }
}
