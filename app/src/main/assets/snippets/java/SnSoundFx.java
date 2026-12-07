package __PKG__;

import android.media.AudioAttributes;
import android.media.SoundPool;

/** SoundPool wrapper for short effects loaded from file paths. */
public final class SnSoundFx {
    private final SoundPool pool;

    public SnSoundFx() {
        pool = new SoundPool.Builder()
                .setMaxStreams(4)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .build();
    }

    /** Load a sound file (e.g. getFilesDir()+"/hit.ogg"); returns sound id. */
    public int load(String path) { return pool.load(path, 1); }

    public void play(int soundId) { pool.play(soundId, 1f, 1f, 1, 0, 1f); }

    public void release() { pool.release(); }
}
