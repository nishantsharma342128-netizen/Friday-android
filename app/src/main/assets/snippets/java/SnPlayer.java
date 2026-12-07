package __PKG__;

import android.media.AudioAttributes;
import android.media.MediaPlayer;

/** Minimal async audio player for a URL or file path. */
public final class SnPlayer {
    private MediaPlayer mp;

    public void play(String urlOrPath) {
        release();
        mp = new MediaPlayer();
        try {
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            mp.setDataSource(urlOrPath);
            mp.setOnPreparedListener(new MediaPlayer.OnPreparedListener() {
                @Override public void onPrepared(MediaPlayer m) { m.start(); }
            });
            mp.prepareAsync();
        } catch (Exception e) {
            release();
        }
    }

    public void toggle() {
        if (mp == null) return;
        if (mp.isPlaying()) mp.pause(); else mp.start();
    }

    public boolean isPlaying() { return mp != null && mp.isPlaying(); }

    public void release() {
        if (mp != null) { mp.release(); mp = null; }
    }
}
