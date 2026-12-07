package __PKG__;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.TextView;
import java.util.Locale;

/** Stopwatch updating a TextView every 100 ms. */
public final class SnStopwatch {
    private final TextView view;
    private final Handler h = new Handler(Looper.getMainLooper());
    private long startAt, elapsed;
    private boolean running;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            show(elapsed + SystemClock.elapsedRealtime() - startAt);
            if (running) h.postDelayed(this, 100);
        }
    };

    public SnStopwatch(TextView view) { this.view = view; show(0); }

    public void toggle() {
        if (running) {
            elapsed += SystemClock.elapsedRealtime() - startAt;
            running = false;
        } else {
            startAt = SystemClock.elapsedRealtime();
            running = true;
            h.post(tick);
        }
    }

    public void reset() { running = false; elapsed = 0; h.removeCallbacks(tick); show(0); }

    public boolean isRunning() { return running; }

    private void show(long ms) {
        view.setText(String.format(Locale.US, "%02d:%02d.%d", ms / 60000, (ms / 1000) % 60, (ms / 100) % 10));
    }
}
