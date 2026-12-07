package __PKG__;

import android.content.Context;
import android.speech.tts.TextToSpeech;
import java.util.Locale;

/** TextToSpeech wrapper; queues text spoken before engine is ready. */
public final class SnSpeaker implements TextToSpeech.OnInitListener {
    private final TextToSpeech tts;
    private final boolean hindi;
    private boolean ready;
    private String pending;

    public SnSpeaker(Context c, boolean hindi) {
        this.hindi = hindi;
        tts = new TextToSpeech(c.getApplicationContext(), this);
    }

    @Override public void onInit(int status) {
        if (status != TextToSpeech.SUCCESS) return;
        tts.setLanguage(hindi ? new Locale("hi", "IN") : Locale.US);
        ready = true;
        if (pending != null) { say(pending); pending = null; }
    }

    public void say(String text) {
        if (!ready) { pending = text; return; }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "sn");
    }

    public void setSpeed(float rate) { tts.setSpeechRate(rate); }

    public void shutdown() { tts.stop(); tts.shutdown(); }
}
