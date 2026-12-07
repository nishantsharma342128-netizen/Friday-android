package __PKG__;

import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.Looper;

/** Short system tones via ToneGenerator (no raw files needed). */
public final class SnBeep {
    private SnBeep() {}

    private static void tone(int type, final int ms) {
        try {
            final ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_MUSIC, 90);
            tg.startTone(type, ms);
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override public void run() { tg.release(); }
            }, ms + 100);
        } catch (RuntimeException ignored) { }
    }

    public static void beep() { tone(ToneGenerator.TONE_PROP_BEEP, 150); }
    public static void success() { tone(ToneGenerator.TONE_PROP_ACK, 300); }
    public static void error() { tone(ToneGenerator.TONE_PROP_NACK, 300); }
    public static void alarm() { tone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 1200); }
}
