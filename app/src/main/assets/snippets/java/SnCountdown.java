package __PKG__;

import android.os.CountDownTimer;
import android.widget.TextView;
import java.util.Locale;

/** CountDownTimer that shows mm:ss in a TextView. */
public final class SnCountdown {
    private final long totalSec;
    private final TextView view;
    private final Runnable onFinish;
    private CountDownTimer timer;

    public SnCountdown(long seconds, TextView view, Runnable onFinish) {
        this.totalSec = seconds;
        this.view = view;
        this.onFinish = onFinish;
    }

    public void start() {
        cancel();
        timer = new CountDownTimer(totalSec * 1000, 250) {
            @Override public void onTick(long left) {
                long s = (left + 999) / 1000;
                view.setText(String.format(Locale.US, "%02d:%02d", s / 60, s % 60));
            }
            @Override public void onFinish() {
                view.setText("00:00");
                if (onFinish != null) onFinish.run();
            }
        }.start();
    }

    public void cancel() {
        if (timer != null) { timer.cancel(); timer = null; }
    }
}
