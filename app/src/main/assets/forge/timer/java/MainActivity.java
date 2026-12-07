package __PKG__;

import android.app.Activity;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.SystemClock;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {
    private SharedPreferences prefs;
    private TextView watch, countdown, status, lapCountView;
    private LinearLayout laps;
    private long lastLap = 0L;
    private Button startStop;
    private EditText minutes;
    private final Handler handler = new Handler();
    private long base = 0L, accumulated = 0L;
    private boolean running = false;
    private int lapCount = 0;
    private CountDownTimer timer;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            watch.setText(fmt(elapsed(), true));
            if (running) handler.postDelayed(this, 30);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        prefs = getSharedPreferences("app", MODE_PRIVATE);
        UiKit.theme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        watch = (TextView) findViewById(R.id.watch);
        laps = (LinearLayout) findViewById(R.id.laps);
        status = (TextView) findViewById(R.id.status);
        lapCountView = (TextView) findViewById(R.id.lapCount);
        countdown = (TextView) findViewById(R.id.countdown);
        startStop = (Button) findViewById(R.id.startStop);
        minutes = (EditText) findViewById(R.id.minutes);
        startStop.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (running) { accumulated = elapsed(); running = false; startStop.setText(R.string.start); status.setText(R.string.paused); }
                else { base = SystemClock.elapsedRealtime(); running = true; startStop.setText(R.string.stop); status.setText(R.string.running); handler.post(tick); }
                UiKit.pop(startStop);
            }
        });
        findViewById(R.id.lap).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!running) return;
                lapCount++;
                long now = elapsed();
                addLapRow(lapCount, now, now - lastLap);
                lastLap = now;
            }
        });
        findViewById(R.id.reset).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                running = false; accumulated = 0L; lapCount = 0; lastLap = 0L;
                startStop.setText(R.string.start); laps.removeAllViews(); watch.setText(fmt(0, true));
                status.setText(R.string.ready); updateLaps(); UiKit.pop(watch);
            }
        });
        findViewById(R.id.cdStart).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startCountdown(); }
        });
        findViewById(R.id.cdCancel).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (timer != null) timer.cancel(); countdown.setText(fmt(0, false)); UiKit.pop(countdown); }
        });
        findViewById(R.id.theme).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { UiKit.toggleDark(MainActivity.this); }
        });
        int[] quick = {R.id.q1, R.id.q5, R.id.q10, R.id.q25};
        final int[] mins = {1, 5, 10, 25};
        for (int i = 0; i < quick.length; i++) {
            final int m = mins[i];
            findViewById(quick[i]).setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { minutes.setText(String.valueOf(m)); UiKit.pop(v); startCountdown(); }
            });
        }
        watch.setText(fmt(0, true));
        countdown.setText(fmt(0, false));
        updateLaps();
        UiKit.polish(this);
    }

    private void addLapRow(int n, long total, long split) {
        View row = UiKit.row(this, "🏁", getString(R.string.lap_title, n) + "   " + fmt(total, true), getString(R.string.lap_split, fmt(split, true)), false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = UiKit.dp(this, 10);
        laps.addView(row, 0, lp);
        UiKit.enter(row, 0);
        updateLaps();
    }

    private void updateLaps() {
        findViewById(R.id.lapsEmpty).setVisibility(lapCount == 0 ? View.VISIBLE : View.GONE);
        lapCountView.setText(lapCount == 0 ? getString(R.string.no_laps) : getString(R.string.laps_fmt, lapCount));
    }

    private long elapsed() { return accumulated + (running ? SystemClock.elapsedRealtime() - base : 0L); }

    private void startCountdown() {
        int m;
        try { m = Integer.parseInt(minutes.getText().toString().trim()); } catch (Exception e) { m = 0; }
        if (m <= 0) { UiKit.snack(this, getString(R.string.need_minutes)); return; }
        if (timer != null) timer.cancel();
        timer = new CountDownTimer(m * 60_000L, 250) {
            @Override public void onTick(long left) { countdown.setText(fmt(left, false)); }
            @Override public void onFinish() {
                countdown.setText(getString(R.string.done));
                UiKit.pop(countdown);
                UiKit.snack(MainActivity.this, getString(R.string.done));
                try { new ToneGenerator(AudioManager.STREAM_ALARM, 100).startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 1500); } catch (Exception ignored) { }
            }
        }.start();
        UiKit.snack(this, getString(R.string.cd_running));
    }

    static String fmt(long ms, boolean centis) {
        long s = ms / 1000;
        String base = String.format(java.util.Locale.US, "%02d:%02d", s / 60, s % 60);
        if (s >= 3600) base = String.format(java.util.Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60);
        return centis ? base + String.format(java.util.Locale.US, ".%02d", (ms % 1000) / 10) : base;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(tick);
        if (timer != null) timer.cancel();
    }
}
